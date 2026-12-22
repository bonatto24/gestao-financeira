package com.gestaofinanceira.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fluxo financeiro por HTTP com dados sintéticos: lançar, editar, excluir, exportar, fazer backup e apagar a conta (LGPD). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class ApiFinanceiroFluxoTest {

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired UsuarioService usuarios;
    @Autowired Db db;
    @Autowired ObjectMapper json;

    private long lancar(Usuario u, long pid, String descricao, double valor) throws Exception {
        String corpo = json.writeValueAsString(java.util.Map.of("ano", 2026, "mes", 12, "dia", 5, "descricao", descricao,
                "tipo", "Necessidades", "valor", valor, "forma", "pix"));
        MvcResult r = mvc.perform(post("/api/p/" + pid + "/lancamentos").with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk()).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString());
        assertTrue(n.path("id").asLong() > 0, "a API devolve o registro criado com o id");
        return n.path("id").asLong();
    }

    @Test
    void lancarEditarEExcluirRefleteNoMes() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        long id = lancar(u, pid, "Aluguel sintetico", 1500.0);
        mvc.perform(get("/api/p/" + pid + "/mes/2026/12").with(user(u)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Aluguel sintetico")));
        mvc.perform(put("/api/p/" + pid + "/lancamentos/" + id).with(user(u)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"valor\": 1600.5}"))
                .andExpect(status().isOk());
        assertEquals(1600.5, ((Number) db.val("SELECT valor FROM lancamentos WHERE id=?", id)).doubleValue(), 0.001);
        mvc.perform(delete("/api/p/" + pid + "/lancamentos/" + id).with(user(u)).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/p/" + pid + "/mes/2026/12").with(user(u)))
                .andExpect(content().string(not(containsString("Aluguel sintetico"))));
    }

    @Test
    void outraContaNaoEditaNemExcluiOLancamento() throws Exception {
        Usuario a = suporte.contaGratis();
        Usuario b = suporte.contaGratis();
        long pidA = suporte.primeiraPessoa(a);
        long pidB = suporte.primeiraPessoa(b);
        long id = lancar(a, pidA, "Privado da conta A", 10.0);
        // B tenta mexer no registro de A pelo próprio caminho e pelo caminho de A
        mvc.perform(delete("/api/p/" + pidB + "/lancamentos/" + id).with(user(b)).with(csrf())).andExpect(status().is4xxClientError());
        mvc.perform(delete("/api/p/" + pidA + "/lancamentos/" + id).with(user(b)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put("/api/p/" + pidB + "/lancamentos/" + id).with(user(b)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"valor\": 1}"))
                .andExpect(status().is4xxClientError());
        assertEquals(1L, db.count("SELECT COUNT(*) FROM lancamentos WHERE id=? AND pessoa_id=?", id, pidA));
        assertEquals(10.0, ((Number) db.val("SELECT valor FROM lancamentos WHERE id=?", id)).doubleValue(), 0.001);
    }

    @Test
    void backupSoTrazOsDadosDaPropriaConta() throws Exception {
        Usuario a = suporte.contaGratis();
        Usuario b = suporte.contaGratis();
        lancar(a, suporte.primeiraPessoa(a), "Marca-exclusiva-da-conta-A", 20.0);
        lancar(b, suporte.primeiraPessoa(b), "Marca-exclusiva-da-conta-B", 30.0);
        mvc.perform(get("/api/backup").with(user(a)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Marca-exclusiva-da-conta-A")))
                .andExpect(content().string(not(containsString("Marca-exclusiva-da-conta-B"))))
                .andExpect(content().string(not(containsString("senha_hash"))));
    }

    @Test
    void csvExportadoNeutralizaFormulasDoExcel() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        lancar(u, pid, "=HYPERLINK(\"http://x\")", 5.0);
        usuarios.aplicarAssinatura(u.getId(), Plano.PLUS, "pre-csv-1", "authorized");
        Usuario plus = suporte.recarregar(u);
        mvc.perform(get("/api/p/" + pid + "/export/lancamentos").with(user(plus)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(containsString("'=HYPERLINK")))
                .andExpect(content().string(not(containsString(";=HYPERLINK"))));
    }

    @Test
    void excluirContaApagaTudoMasExigeASenha() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        lancar(u, pid, "Vai sumir", 1.0);
        mvc.perform(post("/conta/excluir").with(user(u)).with(csrf()).param("senha", "senha-errada-123"))
                .andExpect(redirectedUrl("/conta"));
        assertTrue(usuarios.buscar(u.getLogin()).isPresent(), "senha errada não apaga nada");
        mvc.perform(post("/conta/excluir").with(user(u)).with(csrf()).param("senha", TestesSuporte.SENHA))
                .andExpect(redirectedUrl("/?excluida"));
        assertTrue(usuarios.buscar(u.getLogin()).isEmpty());
        assertEquals(0L, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
        assertEquals(0L, db.count("SELECT COUNT(*) FROM lancamentos WHERE pessoa_id=?", pid));
    }

    @Test
    void contaDeAdministradorNaoPodeSerExcluida() throws Exception {
        Usuario admin = usuarios.buscar("pedro.bonatto").orElseThrow();
        mvc.perform(post("/conta/excluir").with(user(admin)).with(csrf()).param("senha", "SenhaForte2026Teste"))
                .andExpect(redirectedUrl("/conta"));
        assertTrue(usuarios.buscar("pedro.bonatto").isPresent());
    }
}
