package com.gestaofinanceira.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.fin.Db;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Botão "Importar backup" (Configurações): só o administrador, só numa conta sem dados, e a conta que acabou de nascer
 * (com a pessoa em branco e as categorias padrão criadas automaticamente) não atrapalha. Dados sintéticos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class ImportarBackupApiTest {

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired Db db;
    @Autowired ObjectMapper json;

    private static final String BACKUP = """
            {"formato":"gestao-financeira-backup","versao":2,"tabelas":{
              "pessoas":[{"id":1,"nome":"Ana","cor":"#2744d8"},{"id":2,"nome":"Bia","cor":"#c2417c"}],
              "config":[{"pessoa_id":1,"pct_necessidades":50,"pct_desejos":20,"pct_poupanca":30,"renda_planejada":5000,"limite_verde":80}],
              "categorias":[{"id":10,"pessoa_id":1,"emoji":"🛒","nome":"Mercado","descricao":"","ordem":1,"ativa":1,"itens":1}],
              "lancamentos":[
                {"id":50,"pessoa_id":1,"ano":2026,"mes":12,"dia":2,"descricao":"Mercado Alfa","tipo":"Necessidades","valor":150.5,"categoria_id":10,"forma":"pix","cartao_id":null,"pago":1,"observacao":"","fixa_id":null,"editado":0,"meta_id":null},
                {"id":51,"pessoa_id":2,"ano":2026,"mes":12,"dia":3,"descricao":"Mercado Beta","tipo":"Necessidades","valor":80,"categoria_id":null,"forma":"pix","cartao_id":null,"pago":1,"observacao":"","fixa_id":null,"editado":0,"meta_id":null}],
              "mercado_config":[{"pessoa_id":1,"orcamento":900}],
              "mercado_categorias":[{"id":80,"pessoa_id":1,"nome":"Mercearia","emoji":"🥫","ordem":1,"categoria_id":10}],
              "mercado_produtos":[{"id":90,"pessoa_id":1,"nome":"Leite integral","categoria":"Mercearia","unidade":"L"}],
              "mercado_itens":[
                {"id":110,"pessoa_id":1,"produto_id":90,"lancamento_id":50,"data":"2026-12-02","loja":"Alfa","nome_original":"LEITE INT 1L","qtd":6,"unidade":"L","valor":30,"marca":"","tamanho":"","obs":"","origem":"app"},
                {"id":111,"pessoa_id":2,"produto_id":90,"lancamento_id":51,"data":"2026-12-03","loja":"Beta","nome_original":"Leite integral","qtd":2,"unidade":"L","valor":12,"marca":"","tamanho":"","obs":"","origem":"app"}]
            }}
            """;

    private Usuario admin() {
        Usuario u = suporte.contaGratis();
        db.exec("UPDATE usuarios SET papel='ADMIN' WHERE id=?", u.getId());
        return suporte.recarregar(u);
    }

    private ResultActions importar(Usuario u, String url, String corpo) throws Exception {
        return mvc.perform(post(url).with(user(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    @Test
    void administradorImportaNumaContaRecemCriadaEDefineOCicloDoMercado() throws Exception {
        Usuario u = admin();
        // a conta já nasceu com uma pessoa em branco, categorias padrão e a configuração dela
        assertEquals(1, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
        JsonNode r = json.readTree(importar(u, "/api/conta/importar-backup?ciclo_dia=20", BACKUP)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2, r.path("pessoas").asInt());
        assertEquals(2, r.path("lancamentos").asInt());
        assertEquals(2, r.path("mercado").asInt());
        assertEquals(20, r.path("ciclo_do_mercado_dia").asInt());
        // só as pessoas do arquivo (a em branco foi substituída), cada uma com a sua configuração
        assertEquals(2, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
        assertEquals(0, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=? AND nome NOT IN ('Ana','Bia')", u.getId()));
        assertEquals(2, db.count("SELECT COUNT(*) FROM config WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?)", u.getId()));
        assertEquals(2, db.count("SELECT COUNT(*) FROM lancamentos WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?)", u.getId()));
        assertEquals(2, db.count("SELECT COUNT(*) FROM mercado_itens WHERE conta_id=?", u.getId()));
        assertEquals(1, db.count("SELECT COUNT(*) FROM mercado_config WHERE conta_id=?", u.getId()));
        assertEquals(20L, ((Number) db.val("SELECT ciclo_dia_inicio FROM mercado_config WHERE conta_id=?", u.getId())).longValue());
        assertEquals(900.0, ((Number) db.val("SELECT orcamento FROM mercado_config WHERE conta_id=?", u.getId())).doubleValue(), 0.001);
    }

    @Test
    void usaOCicloPadraoQuandoODiaNaoVem() throws Exception {
        Usuario u = admin();
        importar(u, "/api/conta/importar-backup", BACKUP).andExpect(status().isOk());
        assertEquals(20L, ((Number) db.val("SELECT ciclo_dia_inicio FROM mercado_config WHERE conta_id=?", u.getId())).longValue());
    }

    @Test
    void segundaImportacaoEContaComDadosSaoRecusadasSemApagarNada() throws Exception {
        Usuario u = admin();
        importar(u, "/api/conta/importar-backup", BACKUP).andExpect(status().isOk());
        importar(u, "/api/conta/importar-backup", BACKUP).andExpect(status().isConflict());
        assertEquals(2, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
        assertEquals(2, db.count("SELECT COUNT(*) FROM lancamentos WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?)", u.getId()));

        // conta em que a pessoa já lançou algo
        Usuario v = admin();
        long pid = suporte.primeiraPessoa(v);
        db.insert("lancamentos", Map.of("pessoa_id", pid, "ano", 2026, "mes", 12, "descricao", "Café", "valor", 10.0));
        importar(v, "/api/conta/importar-backup", BACKUP).andExpect(status().isConflict());
        assertEquals(1, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", v.getId()));
        assertEquals(1, db.count("SELECT COUNT(*) FROM lancamentos WHERE pessoa_id=?", pid));
    }

    @Test
    void usuarioComumNaoImporta() throws Exception {
        Usuario u = suporte.contaGratis();
        importar(u, "/api/conta/importar-backup", BACKUP).andExpect(status().isForbidden());
        assertEquals(1, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
    }

    @Test
    void recusaArquivoInvalidoEDiaForaDoIntervaloSemMexerNaConta() throws Exception {
        Usuario u = admin();
        importar(u, "/api/conta/importar-backup", "{\"formato\":\"outra-coisa\",\"tabelas\":{}}").andExpect(status().isBadRequest());
        importar(u, "/api/conta/importar-backup", "isto nao e json {").andExpect(status().isBadRequest());
        importar(u, "/api/conta/importar-backup?ciclo_dia=31", BACKUP).andExpect(status().isBadRequest());
        importar(u, "/api/conta/importar-backup?ciclo_dia=abc", BACKUP).andExpect(status().isBadRequest());
        // nada mudou: continua a pessoa inicial em branco
        assertEquals(1, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
        assertEquals(0, db.count("SELECT COUNT(*) FROM lancamentos WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?)", u.getId()));
    }
}
