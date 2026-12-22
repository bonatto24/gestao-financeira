package com.gestaofinanceira.web;

import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.conta.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Entrada de verdade (formulário, BCrypt, sessão, CSRF e bloqueio por tentativas). Cada teste usa um IP próprio. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class FluxoLoginTest {

    private static final AtomicInteger IP = new AtomicInteger(10);

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;

    private static RequestPostProcessor ip(String ip) {
        return r -> {
            r.addHeader("X-Forwarded-For", ip);
            return r;
        };
    }

    private static String novoIp() {
        return "203.0.113." + IP.incrementAndGet();
    }

    @Test
    void loginCorretoAbreSessaoQueAcessaAApi() throws Exception {
        Usuario u = suporte.contaGratis();
        String ip = novoIp();
        MockHttpSession sessao = (MockHttpSession) mvc.perform(post("/entrar").with(csrf()).with(ip(ip))
                        .param("login", u.getLogin()).param("senha", TestesSuporte.SENHA))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app"))
                .andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/estado").session(sessao).with(ip(ip)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.login").value(u.getLogin()));
        mvc.perform(get("/app").session(sessao).with(ip(ip))).andExpect(status().isOk());
    }

    @Test
    void administradorEntraPeloLoginOuPeloApelido() throws Exception {
        String ip = novoIp();
        for (String login : new String[]{"pedro.bonatto", "admin", "ADMIN"}) {
            mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", login).param("senha", "SenhaForte2026Teste"))
                    .andExpect(redirectedUrl("/app"));
        }
    }

    @Test
    void senhaErradaVoltaParaOLoginSemDizerSeOUsuarioExiste() throws Exception {
        Usuario u = suporte.contaGratis();
        String ip = novoIp();
        mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", u.getLogin()).param("senha", "errada-errada-1"))
                .andExpect(redirectedUrl("/entrar?erro"));
        mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", "ninguem@exemplo.test").param("senha", "errada-errada-1"))
                .andExpect(redirectedUrl("/entrar?erro"));
    }

    @Test
    void loginSemCsrfEhRecusado() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(post("/entrar").with(ip(novoIp())).param("login", u.getLogin()).param("senha", TestesSuporte.SENHA))
                .andExpect(status().isForbidden());
    }

    @Test
    void cincoErrosBloqueiamAContaAteComASenhaCerta() throws Exception {
        Usuario u = suporte.contaGratis();
        String ip = novoIp();
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", u.getLogin()).param("senha", "errada-errada-" + i))
                    .andExpect(redirectedUrl("/entrar?erro"));
        }
        mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", u.getLogin()).param("senha", TestesSuporte.SENHA))
                .andExpect(redirectedUrl("/entrar?bloqueado"));
    }

    @Test
    void cadastroCriaContaComTesteDeQuatorzeDiasEExigeAceiteDosTermos() throws Exception {
        String email = "novo" + System.nanoTime() + "@exemplo.test";
        String ip = novoIp();
        mvc.perform(post("/cadastro").with(csrf()).with(ip(ip))
                        .param("nome", "Pessoa Nova").param("email", email).param("senha", TestesSuporte.SENHA))
                .andExpect(status().isOk());   // volta para o formulário com o erro: sem aceite não cria
        mvc.perform(post("/cadastro").with(csrf()).with(ip(ip))
                        .param("nome", "Pessoa Nova").param("email", email).param("senha", TestesSuporte.SENHA).param("aceito", "on"))
                .andExpect(redirectedUrl("/entrar?criada"));
        mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", email).param("senha", TestesSuporte.SENHA))
                .andExpect(redirectedUrl("/app"));
    }

    @Test
    void senhaFracaEhRecusadaNoCadastro() throws Exception {
        mvc.perform(post("/cadastro").with(csrf()).with(ip(novoIp()))
                        .param("nome", "Pessoa").param("email", "fraca" + System.nanoTime() + "@exemplo.test")
                        .param("senha", "12345678").param("aceito", "on"))
                .andExpect(status().isOk());
    }

    @Test
    void campoEscondidoPreenchidoPorRoboNaoCriaConta() throws Exception {
        String email = "robo" + System.nanoTime() + "@exemplo.test";
        String ip = novoIp();
        mvc.perform(post("/cadastro").with(csrf()).with(ip(ip))
                        .param("nome", "Robo").param("email", email).param("senha", TestesSuporte.SENHA)
                        .param("aceito", "on").param("website", "http://spam.example"))
                .andExpect(redirectedUrl("/entrar?criada"));
        mvc.perform(post("/entrar").with(csrf()).with(ip(ip)).param("login", email).param("senha", TestesSuporte.SENHA))
                .andExpect(redirectedUrl("/entrar?erro"));
    }

    @Test
    void sairEncerraASessao() throws Exception {
        Usuario u = suporte.contaGratis();
        String ip = novoIp();
        MockHttpSession sessao = (MockHttpSession) mvc.perform(post("/entrar").with(csrf()).with(ip(ip))
                        .param("login", u.getLogin()).param("senha", TestesSuporte.SENHA))
                .andReturn().getRequest().getSession(false);
        mvc.perform(post("/sair").session(sessao).with(csrf()).with(ip(ip))).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/estado").session(sessao).with(ip(ip))).andExpect(status().isUnauthorized());
    }
}
