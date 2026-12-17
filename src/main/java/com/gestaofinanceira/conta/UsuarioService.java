package com.gestaofinanceira.conta;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.fin.Seed;
import com.gestaofinanceira.security.PasswordPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class UsuarioService implements UserDetailsService {

    public static final int MAX_FALHAS = 5;
    public static final int MINUTOS_BLOQUEIO = 15;
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]{1,64}@[^\\s@]{1,120}\\.[^\\s@]{2,20}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UsuarioRepository repo;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final Seed seed;
    private final MailService mail;
    private final Clock clock;
    private final int testeDias;
    private final String baseUrl;

    public UsuarioService(UsuarioRepository repo, PasswordEncoder encoder, AuditService audit, Seed seed,
                          MailService mail, Clock clock,
                          @Value("${app.planos.teste-dias:14}") int testeDias,
                          @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.repo = repo;
        this.encoder = encoder;
        this.audit = audit;
        this.seed = seed;
        this.mail = mail;
        this.clock = clock;
        this.testeDias = testeDias;
        this.baseUrl = baseUrl;
    }

    private LocalDateTime agora() {
        return LocalDateTime.now(clock);
    }

    static String normalizar(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------ login
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String informado) {
        return buscar(informado).orElseThrow(() -> new UsernameNotFoundException("Usuário ou senha inválidos."));
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscar(String informado) {
        String k = normalizar(informado);
        if (k.isEmpty()) {
            return Optional.empty();
        }
        return repo.findByLogin(k).or(() -> repo.findByLoginAlt(k)).or(() -> repo.findByEmail(k));
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> porId(Long id) {
        return id == null ? Optional.empty() : repo.findById(id);
    }

    /** Conta tentativas erradas e bloqueia por alguns minutos (a resposta ao usuário é sempre a mesma). */
    @Transactional
    public void registrarFalha(String informado, String ip) {
        Optional<Usuario> u = buscar(informado);
        if (u.isEmpty()) {
            audit.registrar(null, normalizar(informado), "LOGIN_FALHA", "usuario", null, "usuário inexistente", ip);
            return;
        }
        Usuario x = u.get();
        x.setFalhasLogin(x.getFalhasLogin() + 1);
        boolean bloqueou = false;
        if (x.getFalhasLogin() >= MAX_FALHAS) {
            x.setBloqueadoAte(agora().plusMinutes(MINUTOS_BLOQUEIO));
            x.setFalhasLogin(0);
            bloqueou = true;
        }
        repo.save(x);
        audit.registrar(x.getId(), x.getLogin(), bloqueou ? "LOGIN_BLOQUEADO" : "LOGIN_FALHA", "usuario",
                String.valueOf(x.getId()), null, ip);
    }

    @Transactional
    public void registrarSucesso(Usuario usuario, String ip) {
        repo.findById(usuario.getId()).ifPresent(x -> {
            x.setFalhasLogin(0);
            x.setBloqueadoAte(null);
            x.setUltimoAcesso(agora());
            repo.save(x);
        });
        audit.registrar(usuario.getId(), usuario.getLogin(), "LOGIN", "usuario", String.valueOf(usuario.getId()), null, ip);
    }

    // ------------------------------------------------------------ cadastro
    @Transactional
    public Usuario registrar(String nome, String email, String senha, boolean aceitouTermos, String ip) {
        nome = nome == null ? "" : nome.trim();
        String mail = normalizar(email);
        if (nome.isEmpty() || nome.length() > 120) {
            throw new ErroApi("Informe seu nome (até 120 caracteres).");
        }
        if (!EMAIL.matcher(mail).matches() || mail.length() > 160) {
            throw new ErroApi("Informe um e-mail válido.");
        }
        if (!aceitouTermos) {
            throw new ErroApi("É preciso aceitar os Termos de Uso e a Política de Privacidade.");
        }
        Optional<String> erro = PasswordPolicy.validate(senha, PasswordPolicy.MIN_LENGTH_USER, mail, nome);
        if (erro.isPresent()) {
            throw new ErroApi(erro.get());
        }
        if (repo.findByEmail(mail).isPresent() || repo.findByLogin(mail).isPresent() || repo.findByLoginAlt(mail).isPresent()) {
            // resposta genérica o bastante para não ajudar a enumerar contas, mas útil a quem se esqueceu
            throw new ErroApi("Não foi possível criar a conta com esses dados. Se você já tem conta, entre ou recupere a senha.");
        }
        Usuario u = new Usuario();
        u.setLogin(mail);
        u.setEmail(mail);
        u.setNome(nome);
        u.setSenhaHash(encoder.encode(senha));
        u.setAceitouTermosEm(agora());
        u.setTesteAte(agora().plusDays(testeDias));
        u = repo.save(u);
        seed.criarPessoa(u.getId(), nome, null);
        audit.registrar(u.getId(), mail, "CADASTRO", "usuario", String.valueOf(u.getId()), null, ip);
        return u;
    }

    // ------------------------------------------------------------ senha
    @Transactional
    public void trocarSenha(Long id, String atual, String nova, String ip) {
        Usuario u = repo.findById(id).orElseThrow(() -> new ErroApi("Conta não encontrada.", 404));
        if (!encoder.matches(atual == null ? "" : atual, u.getSenhaHash())) {
            throw new ErroApi("A senha atual não confere.");
        }
        validarSenhaNova(u, nova);
        u.setSenhaHash(encoder.encode(nova));
        repo.save(u);
        audit.registrar(u.getId(), u.getLogin(), "SENHA_ALTERADA", "usuario", String.valueOf(u.getId()), null, ip);
    }

    private void validarSenhaNova(Usuario u, String nova) {
        int min = u.isAdmin() ? PasswordPolicy.MIN_LENGTH_ADMIN : PasswordPolicy.MIN_LENGTH_USER;
        Optional<String> erro = PasswordPolicy.validate(nova, min, u.getLogin(), u.getEmail(), u.getNome());
        if (erro.isPresent()) {
            throw new ErroApi(erro.get());
        }
    }

    /** Envia o link de redefinição. Sempre responde igual, exista a conta ou não. */
    @Transactional
    public void solicitarReset(String email, String ip) {
        Optional<Usuario> u = buscar(email);
        if (u.isEmpty() || u.get().getEmail() == null) {
            return;
        }
        Usuario x = u.get();
        byte[] bruto = new byte[32];
        RANDOM.nextBytes(bruto);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bruto);
        x.setTokenReset(hash(token));
        x.setTokenResetAte(agora().plusHours(1));
        repo.save(x);
        audit.registrar(x.getId(), x.getLogin(), "RESET_SOLICITADO", "usuario", String.valueOf(x.getId()), null, ip);
        mail.enviar(x.getEmail(), "Redefinição de senha",
                "Para criar uma nova senha, abra o link abaixo (vale por 1 hora):\n\n"
                        + baseUrl + "/redefinir-senha?token=" + token
                        + "\n\nSe não foi você, ignore este e-mail.");
    }

    public boolean tokenValido(String token) {
        return token != null && !token.isBlank() && repo.findByTokenReset(hash(token))
                .filter(u -> u.getTokenResetAte() != null && u.getTokenResetAte().isAfter(agora())).isPresent();
    }

    @Transactional
    public void redefinirSenha(String token, String nova, String ip) {
        Usuario u = repo.findByTokenReset(hash(token == null ? "" : token))
                .filter(x -> x.getTokenResetAte() != null && x.getTokenResetAte().isAfter(agora()))
                .orElseThrow(() -> new ErroApi("Link inválido ou expirado. Peça um novo."));
        validarSenhaNova(u, nova);
        u.setSenhaHash(encoder.encode(nova));
        u.setTokenReset(null);
        u.setTokenResetAte(null);
        u.setFalhasLogin(0);
        u.setBloqueadoAte(null);
        repo.save(u);
        audit.registrar(u.getId(), u.getLogin(), "SENHA_REDEFINIDA", "usuario", String.valueOf(u.getId()), null, ip);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------ administrador
    /** Cria o administrador na primeira subida (senha vem do ambiente, nunca do código). Devolve null se já existe. */
    @Transactional
    public Usuario garantirAdmin(String login, String alias, String email, String nome, String senha) {
        if (repo.existsByPapel("ADMIN")) {
            return null;
        }
        String l = normalizar(login);
        Optional<String> erro = PasswordPolicy.validate(senha, PasswordPolicy.MIN_LENGTH_ADMIN, l, normalizar(alias), email);
        if (erro.isPresent()) {
            throw new IllegalStateException("APP_ADMIN_PASSWORD recusada: " + erro.get());
        }
        Usuario u = new Usuario();
        u.setLogin(l);
        u.setLoginAlt(normalizar(alias).isEmpty() ? null : normalizar(alias));
        u.setEmail(normalizar(email).isEmpty() ? null : normalizar(email));
        u.setNome(nome == null || nome.isBlank() ? l : nome.trim());
        u.setSenhaHash(encoder.encode(senha));
        u.setPapel("ADMIN");
        u.setPlano("FAMILIA");
        u.setAssinaturaStatus("ACTIVE");
        u.setEmailVerificado(1);
        u.setAceitouTermosEm(agora());
        u = repo.save(u);
        audit.registrar(u.getId(), l, "ADMIN_CRIADO", "usuario", String.valueOf(u.getId()), null, null);
        return u;
    }

    // ------------------------------------------------------------ assinatura
    /** Aplica o resultado de uma notificação do Mercado Pago (já validada e consultada na API deles). */
    @Transactional
    public boolean aplicarAssinatura(Long usuarioId, Plano plano, String preapprovalId, String statusMp) {
        Optional<Usuario> o = repo.findById(usuarioId);
        if (o.isEmpty()) {
            return false;
        }
        Usuario u = o.get();
        AssinaturaStatus novo = AssinaturaStatus.doMercadoPago(statusMp, AssinaturaStatus.valueOf(u.getAssinaturaStatus()));
        u.setAssinaturaStatus(novo.name());
        if (novo == AssinaturaStatus.ACTIVE) {
            u.setPlano(plano.name());
            u.setMpPlanoPendente(null);
        }
        if (preapprovalId != null && !preapprovalId.isBlank()) {
            u.setMpPreapprovalId(preapprovalId);
        }
        repo.save(u);
        audit.registrar(u.getId(), u.getLogin(), "ASSINATURA_" + novo.name(), "usuario", String.valueOf(u.getId()),
                plano.name(), null);
        return true;
    }

    @Transactional
    public void marcarPlanoPendente(Long id, Plano plano) {
        repo.findById(id).ifPresent(u -> {
            u.setMpPlanoPendente(plano.name());
            repo.save(u);
        });
    }

    // ------------------------------------------------------------ conta e administração
    @Transactional(readOnly = true)
    public java.util.List<Usuario> listarTodos() {
        return repo.findAll(org.springframework.data.domain.Sort.by("id"));
    }

    /** Estende (ou inicia) o período de teste do Plus; uso do administrador, com registro em auditoria. */
    @Transactional
    public void estenderTeste(Long id, int dias, String adminLogin, String ip) {
        if (dias < 1 || dias > 365) {
            throw new ErroApi("Informe de 1 a 365 dias.");
        }
        Usuario u = repo.findById(id).orElseThrow(() -> new ErroApi("Conta não encontrada.", 404));
        LocalDateTime base = u.getTesteAte() != null && u.getTesteAte().isAfter(agora()) ? u.getTesteAte() : agora();
        u.setTesteAte(base.plusDays(dias));
        repo.save(u);
        audit.registrar(u.getId(), adminLogin, "ADMIN_TESTE_ESTENDIDO", "usuario", String.valueOf(id), dias + " dias", ip);
    }

    @Transactional
    public void definirAtivo(Long id, boolean ativo, String adminLogin, String ip) {
        Usuario u = repo.findById(id).orElseThrow(() -> new ErroApi("Conta não encontrada.", 404));
        if (u.isAdmin()) {
            throw new ErroApi("A conta de administrador não pode ser desativada por aqui.");
        }
        u.setAtivo(ativo ? 1 : 0);
        repo.save(u);
        audit.registrar(u.getId(), adminLogin, ativo ? "ADMIN_CONTA_ATIVADA" : "ADMIN_CONTA_DESATIVADA", "usuario", String.valueOf(id), null, ip);
    }

    /** Direito de exclusão (LGPD): apaga a conta e, em cascata, todos os dados financeiros dela. Exige a senha. */
    @Transactional
    public void excluirConta(Long id, String senha, String ip) {
        Usuario u = repo.findById(id).orElseThrow(() -> new ErroApi("Conta não encontrada.", 404));
        if (u.isAdmin()) {
            throw new ErroApi("A conta de administrador não pode ser excluída por aqui.");
        }
        if (!encoder.matches(senha == null ? "" : senha, u.getSenhaHash())) {
            throw new ErroApi("A senha não confere.");
        }
        audit.registrar(null, u.getLogin(), "CONTA_EXCLUIDA", "usuario", String.valueOf(id), null, ip);
        repo.delete(u);
    }
}
