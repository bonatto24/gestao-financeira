package com.gestaofinanceira.config;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.fin.Seed;
import com.gestaofinanceira.importar.ImportadorLegado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Primeira subida: cria o administrador (login e alias configuráveis, SENHA SEMPRE VINDA DO AMBIENTE)
 * e, se APP_LEGACY_IMPORT_FILE apontar para o backup JSON da versão Python, importa os dados dele
 * (sem investimentos) para a conta do administrador. Só roda se a conta ainda não tem pessoas.
 */
@Component
@Order(10)
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UsuarioService usuarios;
    private final Db db;
    private final Seed seed;
    private final ImportadorLegado importador;
    private final TransactionTemplate tx;
    private final String login;
    private final String alias;
    private final String email;
    private final String nome;
    private final String senha;
    private final String arquivoLegado;
    private final int cicloDiaMercado;

    public DataInitializer(UsuarioService usuarios, Db db, Seed seed, ImportadorLegado importador,
                           TransactionTemplate tx,
                           @Value("${app.admin.username:pedro.bonatto}") String login,
                           @Value("${app.admin.alias:admin}") String alias,
                           @Value("${app.admin.email:}") String email,
                           @Value("${app.admin.nome:Pedro Bonatto}") String nome,
                           @Value("${app.admin.password:}") String senha,
                           @Value("${app.legacy-import.file:}") String arquivoLegado,
                           @Value("${app.legacy-import.mercado-ciclo-dia:20}") int cicloDiaMercado) {
        this.usuarios = usuarios;
        this.db = db;
        this.seed = seed;
        this.importador = importador;
        this.tx = tx;
        this.login = login;
        this.alias = alias;
        this.email = email;
        this.nome = nome;
        this.senha = senha;
        this.arquivoLegado = arquivoLegado;
        this.cicloDiaMercado = cicloDiaMercado;
    }

    @Override
    public void run(String... args) throws Exception {
        if (senha == null || senha.isBlank()) {
            if (!usuarios.buscar(login).isPresent()) {
                log.warn("APP_ADMIN_PASSWORD não definida: administrador '{}' NÃO foi criado.", login);
            }
            return;
        }
        Usuario admin = usuarios.garantirAdmin(login, alias, email, nome, senha);
        if (admin == null) {
            admin = usuarios.buscar(login).orElse(null);
        } else {
            log.info("Administrador '{}' criado (alias '{}').", login, alias);
        }
        if (admin == null) {
            return;
        }
        Long contaId = admin.getId();
        if (db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", contaId) > 0) {
            log.info("Conta do administrador já tem dados: nada a importar.");
            return;
        }
        if (arquivoLegado != null && !arquivoLegado.isBlank()) {
            Path arq = Path.of(arquivoLegado);
            if (Files.isRegularFile(arq)) {
                var resumo = tx.execute(st -> {
                    var r = importador.importar(contaId, arq);
                    // o mercado da casa do dono começa no ciclo dele (padrão: do dia 20 ao 19); 1 = mês de calendário
                    int dia = Math.min(Math.max(cicloDiaMercado, 1), 28);
                    db.exec("UPDATE mercado_config SET ciclo_dia_inicio=? WHERE conta_id=?", dia, contaId);
                    return r;
                });
                log.info("Importação legada concluída: {} (ciclo do mercado: dia {})", resumo, Math.min(Math.max(cicloDiaMercado, 1), 28));
                return;
            }
            log.warn("APP_LEGACY_IMPORT_FILE não encontrado: {}", arquivoLegado);
        }
        // sem backup para importar: a conta começa com uma pessoa, como qualquer conta nova
        tx.executeWithoutResult(st -> seed.criarPessoa(contaId, nome, Seed.CORES_PESSOAS[0]));
        log.info("Conta do administrador criada com uma pessoa inicial.");
    }
}
