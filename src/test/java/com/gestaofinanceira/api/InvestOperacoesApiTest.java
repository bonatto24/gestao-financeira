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

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Operações importadas por CSV (ativos que ainda não foram cadastrados): a classe é deduzida do código, o DARF enxerga
 * as vendas e "reconstruir posições" cadastra os ativos do diário respeitando o limite do plano. Dados sintéticos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class InvestOperacoesApiTest {

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired Db db;
    @Autowired ObjectMapper json;

    private static final String CSV = """
            data;ticker;tipo;quantidade;preco;taxas
            10/03/2026;PETR4;compra;100;30,00;5,00
            15/04/2026;PETR4;venda;60;40,00;3,00
            05/05/2026;VALE3;compra;1000;60,00;10,00
            10/06/2026;VALE3;venda;500;70,00;8,00
            22/06/2026;ITUB4;compra;100;30,00;0
            22/06/2026;ITUB4;venda;100;31,00;0
            12/07/2026;XPML11;compra;50;100,00;0
            20/07/2026;XPML11;venda;50;110,00;0
            """;

    private JsonNode enviar(Usuario u, String url, Object corpo) throws Exception {
        return json.readTree(mvc.perform(post(url).with(user(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(corpo)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode ler(Usuario u, String url) throws Exception {
        return json.readTree(mvc.perform(get(url).with(user(u))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void darfEnxergaVendasDeAtivosSemCadastro() throws Exception {
        Usuario u = suporte.contaEmTeste();
        long pid = suporte.primeiraPessoa(u);
        JsonNode imp = enviar(u, "/api/p/" + pid + "/invest/ops/importar", Map.of("texto", CSV));
        assertEquals(8, imp.path("importadas").asInt());
        assertTrue(imp.path("avisos").toString().contains("XPML11"), "final 11 sem cadastro: o usuário é avisado do palpite");

        JsonNode darf = ler(u, "/api/p/" + pid + "/invest/darf/2026");
        double total = darf.path("total_ano").asDouble();
        // swing VALE3 (15% de ~R$ 4,99 mil) + day trade ITUB4 (20% de R$ 100) + FII XPML11 (20% de R$ 500); PETR4 fica isenta (vendas < R$ 20 mil)
        assertTrue(total > 800 && total < 950, "DARF do ano esperado perto de R$ 866, veio " + total);
        assertTrue(darf.path("avisos").isEmpty(), "nada ficou fora do cálculo: " + darf.path("avisos"));

        // a tela lê "darf_a_pagar" em cada mês: a soma dos meses precisa bater com o total do ano
        double somaMeses = 0;
        for (JsonNode m : darf.path("meses")) {
            assertTrue(m.has("darf_a_pagar"), "cada mês traz darf_a_pagar (chave que a interface lê): " + m.fieldNames().next());
            somaMeses += m.path("darf_a_pagar").asDouble();
        }
        assertEquals(total, somaMeses, 0.011);
    }

    @Test
    void csvDoDarfTrazOsValoresDeCadaMes() throws Exception {
        Usuario u = suporte.contaEmTeste();
        long pid = suporte.primeiraPessoa(u);
        enviar(u, "/api/p/" + pid + "/invest/ops/importar", Map.of("texto", CSV));
        String csv = mvc.perform(get("/api/p/" + pid + "/invest/export/darf/2026").with(user(u)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String[] linhas = csv.trim().split("\\R");
        assertTrue(linhas.length >= 3, "cabeçalho + meses com venda: " + csv);
        for (int i = 1; i < linhas.length; i++) {
            String[] colunas = linhas[i].split(";", -1);
            assertTrue(!colunas[0].isBlank() && !colunas[3].isBlank() && !colunas[7].isBlank(),
                    "competência, imposto bruto e DARF a pagar preenchidos: " + linhas[i]);
        }
    }

    @Test
    void reconstruirPosicoesCadastraOsAtivosDoDiario() throws Exception {
        Usuario u = suporte.contaEmTeste();
        long pid = suporte.primeiraPessoa(u);
        enviar(u, "/api/p/" + pid + "/invest/ops/importar", Map.of("texto", CSV));
        assertEquals(0L, db.count("SELECT COUNT(*) FROM invest_ativos WHERE pessoa_id=?", pid));

        JsonNode r = enviar(u, "/api/p/" + pid + "/invest/posicoes/reconstruir", Map.of());
        // só PETR4 (40) e VALE3 (500) têm posição; ITUB4 e XPML11 foram zeradas no diário
        assertEquals(2, r.path("criados").asInt());
        assertEquals(2L, db.count("SELECT COUNT(*) FROM invest_ativos WHERE pessoa_id=?", pid));
        assertEquals(40.0, ((Number) db.val("SELECT quantidade FROM invest_ativos WHERE pessoa_id=? AND ticker='PETR4'", pid)).doubleValue(), 1e-9);
        assertEquals("acoes", db.val("SELECT c.chave FROM invest_ativos a JOIN invest_classes c ON c.id=a.classe_id WHERE a.pessoa_id=? AND a.ticker='VALE3'", pid));

        JsonNode depois = ler(u, "/api/p/" + pid + "/invest/posicoes");
        assertEquals(2, depois.path("posicoes").size());
        for (JsonNode p : depois.path("posicoes")) {
            assertTrue(!p.path("difere").asBoolean(), p.path("ticker").asText() + " deve conferir com o diário");
        }
        assertEquals(0, depois.path("sem_cadastro").size());
    }

    @Test
    void classeInformadaNoCsvManda() throws Exception {
        Usuario u = suporte.contaEmTeste();
        long pid = suporte.primeiraPessoa(u);
        String csv = "data;ticker;tipo;quantidade;preco;taxas;classe\n01/03/2026;ZZZZ11;compra;10;10,00;0;etf\n";
        JsonNode imp = enviar(u, "/api/p/" + pid + "/invest/ops/importar", Map.of("texto", csv));
        assertEquals(1, imp.path("importadas").asInt());
        assertEquals("etf", db.val("SELECT classe FROM invest_ops WHERE pessoa_id=? AND ticker='ZZZZ11'", pid));
        assertTrue(imp.path("avisos").isEmpty(), "classe informada: sem aviso de palpite");
        JsonNode r = enviar(u, "/api/p/" + pid + "/invest/posicoes/reconstruir", Map.of());
        assertEquals(1, r.path("criados").asInt());
        assertEquals("etf", db.val("SELECT c.chave FROM invest_ativos a JOIN invest_classes c ON c.id=a.classe_id WHERE a.pessoa_id=? AND a.ticker='ZZZZ11'", pid));
    }

    @Test
    void planoGratisLimitaOsAtivosCriados() throws Exception {
        Usuario u = suporte.contaGratis();
        long pid = suporte.primeiraPessoa(u);
        StringBuilder csv = new StringBuilder("data;ticker;tipo;quantidade;preco;taxas\n");
        for (char c = 'A'; c <= 'L'; c++) {
            csv.append("02/03/2026;TST").append(c).append("3;compra;10;10,00;0\n");
        }
        enviar(u, "/api/p/" + pid + "/invest/ops/importar", Map.of("texto", csv.toString()));
        JsonNode r = enviar(u, "/api/p/" + pid + "/invest/posicoes/reconstruir", Map.of());
        assertEquals(10, r.path("criados").asInt(), "plano Grátis: até 10 ativos");
        assertEquals(2, r.path("sem_cadastro").size(), "os 2 que não couberam seguem listados");
        assertTrue(r.path("avisos").toString().contains("limite"), "o usuário é avisado do limite: " + r.path("avisos"));
    }
}
