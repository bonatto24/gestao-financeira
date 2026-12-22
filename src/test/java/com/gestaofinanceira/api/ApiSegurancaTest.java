package com.gestaofinanceira.api;

import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A API inteira por HTTP: isolamento entre contas, CSRF, limites de plano (402), erros em JSON e área do administrador. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class ApiSegurancaTest {

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired UsuarioService usuarios;

    @Test
    void estadoTrazUsuarioEPlanoDaConta() throws Exception {
        Usuario u = suporte.contaGratis();
        mvc.perform(get("/api/estado").with(user(u)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.login").value(u.getLogin()))
                .andExpect(jsonPath("$.usuario.admin").value(false))
                .andExpect(jsonPath("$.plano.codigo").value("GRATIS"))
                .andExpect(jsonPath("$.plano.max_pessoas").value(1))
                .andExpect(jsonPath("$.plano.exportar_csv").value(false))
                .andExpect(jsonPath("$.pessoas.length()").value(1));
    }

    @Test
    void contaNaoEnxergaDadosDeOutraConta() throws Exception {
        Usuario a = suporte.contaGratis();
        Usuario b = suporte.contaGratis();
        long pessoaDeA = suporte.primeiraPessoa(a);
        mvc.perform(get("/api/p/" + pessoaDeA + "/config").with(user(a))).andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pessoaDeA + "/config").with(user(b)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.erro").exists());
        mvc.perform(get("/api/p/" + pessoaDeA + "/mes/2026/12").with(user(b))).andExpect(status().isNotFound());
        mvc.perform(get("/api/p/" + pessoaDeA + "/invest/resumo").with(user(b))).andExpect(status().isNotFound());
        mvc.perform(put("/api/p/" + pessoaDeA + "/config").with(user(b)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"renda_planejada\": 1}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void escritaSemTokenCsrfEhRecusada() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        mvc.perform(put("/api/p/" + pid + "/config").with(user(u))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"renda_planejada\": 100}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/p/" + pid + "/config").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"renda_planejada\": 100}"))
                .andExpect(status().isOk());
    }

    @Test
    void erroDaApiVemEmJsonSemDetalhesInternos() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        mvc.perform(get("/api/p/" + pid + "/nao-existe").with(user(u)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.erro").value(containsString("não encontrada")));
        mvc.perform(post("/api/pessoas").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{isso não é json"))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.erro").exists());
    }

    @Test
    void planoGratisBloqueiaRecursosPagosComStatus402() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        // segunda pessoa
        mvc.perform(post("/api/pessoas").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Outra\"}"))
                .andExpect(status().isPaymentRequired());
        // projeções, DARF, proventos, benchmark
        mvc.perform(get("/api/p/" + pid + "/invest/darf/2026").with(user(u))).andExpect(status().isPaymentRequired());
        mvc.perform(get("/api/p/" + pid + "/invest/proventos/calendario").with(user(u))).andExpect(status().isPaymentRequired());
        mvc.perform(get("/api/p/" + pid + "/invest/benchmark").with(user(u))).andExpect(status().isPaymentRequired());
        // cotações automáticas e CSV
        mvc.perform(post("/api/p/" + pid + "/invest/cotacoes/atualizar").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isPaymentRequired());
        mvc.perform(get("/api/p/" + pid + "/invest/export/ops").with(user(u))).andExpect(status().isPaymentRequired());
        mvc.perform(get("/api/mercado/export/itens?ano=2026&mes=12").with(user(u))).andExpect(status().isPaymentRequired());
        // ciclo do mercado diferente do mês de calendário
        mvc.perform(put("/api/mercado/config").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ciclo_dia_inicio\": 20}"))
                .andExpect(status().isPaymentRequired());
        // mas o essencial continua liberado
        mvc.perform(put("/api/mercado/config").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orcamento\": 800}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pid + "/mes/2026/12").with(user(u))).andExpect(status().isOk());
    }

    @Test
    void planoPlusLiberaOsRecursosPagos() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        usuarios.aplicarAssinatura(u.getId(), Plano.PLUS, "pre-teste-1", "authorized");
        Usuario plus = suporte.recarregar(u);
        mvc.perform(get("/api/p/" + pid + "/invest/darf/2026").with(user(plus))).andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pid + "/invest/proventos/calendario").with(user(plus))).andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pid + "/invest/benchmark").with(user(plus))).andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pid + "/invest/posicoes").with(user(plus))).andExpect(status().isOk());
        mvc.perform(put("/api/mercado/config").with(user(plus)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ciclo_dia_inicio\": 20, \"ciclo_nome_pelo_fim\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ciclo_dia_inicio").value(20));
        mvc.perform(post("/api/pessoas").with(user(plus)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Segunda pessoa\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void importacaoDeXlsxFoiSubstituidaPorCsv() throws Exception {
        Usuario u = suporte.contaEmTeste();
        long pid = suporte.primeiraPessoa(u);
        mvc.perform(post("/api/p/" + pid + "/invest/importar").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.erro").value(containsString("CSV")));
    }

    @Test
    void areaDoAdministradorSoParaAdmin() throws Exception {
        Usuario comum = suporte.contaGratis();
        mvc.perform(get("/admin").with(user(comum))).andExpect(status().isForbidden());
        Usuario admin = usuarios.buscar("pedro.bonatto").orElseThrow();
        mvc.perform(get("/admin").with(user(admin))).andExpect(status().isOk());
    }

    @Test
    void contaDeAdministradorTemTodosOsRecursos() throws Exception {
        Usuario admin = usuarios.buscar("admin").orElseThrow();
        mvc.perform(get("/api/estado").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.admin").value(true))
                .andExpect(jsonPath("$.plano.exportar_csv").value(true))
                .andExpect(jsonPath("$.plano.mercado_ciclo").value(true));
    }
}
