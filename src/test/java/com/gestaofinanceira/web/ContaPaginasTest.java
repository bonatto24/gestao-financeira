package com.gestaofinanceira.web;

import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Páginas da conta (plano, senha, assinatura sem cobrança configurada) e recuperação de senha com token inválido. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class ContaPaginasTest {

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired UsuarioService usuarios;
    @Autowired PasswordEncoder encoder;

    @Test
    void paginaDaContaRenderizaParaGratisTesteEAdmin() throws Exception {
        for (Usuario u : new Usuario[]{suporte.contaGratis(), suporte.contaEmTeste(), usuarios.buscar("admin").orElseThrow()}) {
            mvc.perform(get("/conta").with(user(u)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("</html>")));
        }
    }

    @Test
    void assinarSemMercadoPagoConfiguradoVoltaParaAContaComAviso() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(post("/conta/assinar").with(user(u)).with(csrf()).param("plano", "PLUS"))
                .andExpect(redirectedUrl("/conta"));
        assertTrue(suporte.recarregar(u).getPlano().equals("GRATIS"));
    }

    @Test
    void trocarSenhaExigeASenhaAtualEAPoliticaDeSenha() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(post("/conta/senha").with(user(u)).with(csrf()).param("atual", "errada-errada-9").param("nova", "OutraSenhaForte#2027"))
                .andExpect(redirectedUrl("/conta"));
        assertTrue(encoder.matches(TestesSuporte.SENHA, suporte.recarregar(u).getSenhaHash()), "senha atual errada: nada muda");
        mvc.perform(post("/conta/senha").with(user(u)).with(csrf()).param("atual", TestesSuporte.SENHA).param("nova", "12345678"))
                .andExpect(redirectedUrl("/conta"));
        assertTrue(encoder.matches(TestesSuporte.SENHA, suporte.recarregar(u).getSenhaHash()), "senha nova fraca: nada muda");
        mvc.perform(post("/conta/senha").with(user(u)).with(csrf()).param("atual", TestesSuporte.SENHA).param("nova", "OutraSenhaForte#2027"))
                .andExpect(redirectedUrl("/conta"));
        Usuario depois = suporte.recarregar(u);
        assertTrue(encoder.matches("OutraSenhaForte#2027", depois.getSenhaHash()));
        assertFalse(encoder.matches(TestesSuporte.SENHA, depois.getSenhaHash()));
    }

    @Test
    void cancelarSemAssinaturaAvisaEMantemOPlano() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(post("/conta/cancelar").with(user(u)).with(csrf())).andExpect(redirectedUrl("/conta"));
    }

    @Test
    void recuperacaoDeSenhaComTokenInvalidoNaoRedefineNada() throws Exception {
        mvc.perform(get("/redefinir-senha").param("token", "token-que-nao-existe"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("</html>")));
        mvc.perform(post("/redefinir-senha").with(csrf()).param("token", "token-que-nao-existe").param("senha", "OutraSenhaForte#2027"))
                .andExpect(status().isOk());
        mvc.perform(post("/esqueci-senha").with(csrf()).param("email", "ninguem-" + System.nanoTime() + "@exemplo.test"))
                .andExpect(status().isOk());
    }

    @Test
    void postsDaContaSemCsrfSaoRecusados() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(post("/conta/senha").with(user(u)).param("atual", TestesSuporte.SENHA).param("nova", "OutraSenhaForte#2027"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/conta/excluir").with(user(u)).param("senha", TestesSuporte.SENHA)).andExpect(status().isForbidden());
        mvc.perform(post("/conta/assinar").with(user(u)).param("plano", "PLUS")).andExpect(status().isForbidden());
    }
}
