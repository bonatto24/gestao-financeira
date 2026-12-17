package com.gestaofinanceira.mercado;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.fin.Seed;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mercado da casa com H2: ciclo 20→19, pagamentos por pessoa, lançamento de quem pagou, lista e isolamento entre contas. */
@SpringBootTest
@ActiveProfiles("test")
class MercadoServiceTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired MercadoService mercado;
    @Autowired UsuarioService usuarios;
    @Autowired Seed seed;
    @Autowired Db db;

    /** Conta nova com duas pessoas (Ana e a mãe dela, Bia). */
    private long[] casa() {
        Usuario u = usuarios.registrar("Ana Teste", "ana" + SEQ.incrementAndGet() + "@exemplo.test", "SenhaMuitoForte#2026", true, "127.0.0.1");
        long ana = ((Number) db.val("SELECT id FROM pessoas WHERE conta_id=?", u.getId())).longValue();
        long bia = seed.criarPessoa(u.getId(), "Bia", null);
        return new long[]{u.getId(), ana, bia};
    }

    private static Map<String, Object> item(String nome, String cat, double qtd, double valor) {
        return Map.of("nome", nome, "categoria", cat, "unidade", "un", "qtd", qtd, "valor", valor);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapa(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> lista(Object o) {
        return (List<Map<String, Object>>) o;
    }

    @Test
    void cicloDe20a19PertenceAoMesEmQueTermina() {
        long[] c = casa();
        mercado.atualizarConfig(c[0], Map.of("ciclo_dia_inicio", 20, "ciclo_nome_pelo_fim", true), true);
        var r = mercado.resumoCiclo(c[0], 2026, 12, null);
        assertEquals("2026-11-20", mapa(r.get("ciclo")).get("inicio"));
        assertEquals("2026-12-19", mapa(r.get("ciclo")).get("fim"));

        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-11-19", "loja", "Mercado A", "itens", List.of(item("Arroz", "Mercearia", 1, 30.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-11-20", "loja", "Mercado A", "itens", List.of(item("Feijão", "Mercearia", 1, 10.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[2], "data", "2026-12-19", "loja", "Mercado B", "itens", List.of(item("Leite", "Laticínios e frios", 2, 12.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[2], "data", "2026-12-20", "loja", "Mercado B", "itens", List.of(item("Café", "Mercearia", 1, 20.0))));

        var dez = mercado.resumoCiclo(c[0], 2026, 12, null);
        assertEquals(22.0, (Double) dez.get("total"), 1e-9);   // feijão (20/11) + leite (19/12)
        var jan = mercado.resumoCiclo(c[0], 2027, 1, null);
        assertEquals(20.0, (Double) jan.get("total"), 1e-9);   // café (20/12) abre o ciclo seguinte
        var nov = mercado.resumoCiclo(c[0], 2026, 11, null);
        assertEquals(30.0, (Double) nov.get("total"), 1e-9);   // arroz (19/11)
    }

    @Test
    void cadaPessoaPagaOQueComprouEOsTotaisFechamNaCasa() {
        long[] c = casa();
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-12-05", "loja", "X", "itens", List.of(item("Pão", "Padaria", 1, 8.0), item("Manteiga", "Laticínios e frios", 1, 12.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[2], "data", "2026-12-06", "loja", "Y", "itens", List.of(item("Sabão", "Limpeza", 1, 30.0))));

        var r = mercado.resumoCiclo(c[0], 2026, 12, null);
        assertEquals(50.0, (Double) r.get("total"), 1e-9);
        var por = lista(r.get("por_pessoa"));
        assertEquals(2, por.size());
        double soma = por.stream().mapToDouble(p -> (Double) p.get("total")).sum();
        assertEquals(50.0, soma, 1e-9);

        // filtrando por pessoa só aparecem as compras dela
        var soAna = mercado.resumoCiclo(c[0], 2026, 12, c[1]);
        assertEquals(20.0, (Double) soAna.get("total"), 1e-9);

        // o lançamento de cada compra foi parar na planilha financeira de quem pagou, com o valor da soma dos itens
        Double lancAna = ((Number) db.val("SELECT SUM(valor) FROM lancamentos WHERE pessoa_id=? AND descricao LIKE 'Mercado%'", c[1])).doubleValue();
        Double lancBia = ((Number) db.val("SELECT SUM(valor) FROM lancamentos WHERE pessoa_id=? AND descricao LIKE 'Mercado%'", c[2])).doubleValue();
        assertEquals(20.0, lancAna, 1e-9);
        assertEquals(30.0, lancBia, 1e-9);
    }

    @Test
    void comLancarNoCicloOLancamentoVaiParaOMesDoCiclo() {
        long[] c = casa();
        mercado.atualizarConfig(c[0], Map.of("ciclo_dia_inicio", 20, "ciclo_nome_pelo_fim", true, "lancar_no_ciclo", true), true);
        var compra = mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-11-25", "loja", "Z", "itens", List.of(item("Ovos", "Mercearia", 1, 15.0))));
        Map<String, Object> l = db.row("SELECT ano, mes FROM lancamentos WHERE id=?", compra.get("lancamento_id"));
        assertEquals(2026, ((Number) l.get("ano")).intValue());
        assertEquals(12, ((Number) l.get("mes")).intValue());   // 25/11 pertence ao ciclo "dezembro"
    }

    @Test
    void planoGratisNaoMudaOCicloMasMantemMesDeCalendario() {
        long[] c = casa();
        ErroApi e = assertThrows(ErroApi.class, () -> mercado.atualizarConfig(c[0], Map.of("ciclo_dia_inicio", 20), false));
        assertEquals(402, e.status());
        // dia 1 continua permitido e o orçamento pode ser definido em qualquer plano
        var cfg = mercado.atualizarConfig(c[0], Map.of("ciclo_dia_inicio", 1, "orcamento", "1.200,50"), false);
        assertEquals(1200.5, ((Number) cfg.get("orcamento")).doubleValue(), 1e-9);
    }

    @Test
    void comDuasPessoasEhPreciso_informarQuemPagou() {
        long[] c = casa();
        ErroApi e = assertThrows(ErroApi.class, () -> mercado.registrarCompra(c[0], Map.of("data", "2026-12-05", "loja", "X", "itens", List.of(item("Pão", "Padaria", 1, 8.0)))));
        assertTrue(e.getMessage().contains("quem pagou"));
    }

    @Test
    void nomesDiferentesDoMesmoProdutoViramUmSoProduto() {
        long[] c = casa();
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-12-05", "loja", "X", "itens", List.of(item("Mussarela fatiada", "Laticínios e frios", 1, 10.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[2], "data", "2026-12-07", "loja", "Y", "itens", List.of(Map.of("nome", "MUCARELA FATIADA", "qtd", 1, "valor", 9.0))));
        assertEquals(1, db.count("SELECT COUNT(*) FROM mercado_produtos WHERE conta_id=?", c[0]));
        assertEquals(2, db.count("SELECT COUNT(*) FROM mercado_itens WHERE conta_id=?", c[0]));
    }

    @Test
    void listaEProjecaoSaoDaCasaInteira() {
        long[] c = casa();
        mercado.atualizarConfig(c[0], Map.of("orcamento", 1000), false);
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-11-10", "loja", "X", "itens", List.of(item("Arroz", "Mercearia", 2, 20.0))));
        mercado.registrarCompra(c[0], Map.of("pessoa_id", c[2], "data", "2026-12-10", "loja", "Y", "itens", List.of(item("Feijão", "Mercearia", 1, 9.0))));

        var lista = mercado.listaCompras(c[0], 2026, 11);
        assertEquals(1, lista(lista.get("linhas")).size());                          // só o que foi comprado no ciclo de referência
        long arroz = ((Number) lista(lista.get("linhas")).get(0).get("produto_id")).longValue();
        mercado.gravarLista(c[0], arroz, Map.of("incluir", true, "qtd", 4, "estoque", 1));
        var depois = mercado.listaCompras(c[0], 2026, 11);
        assertEquals(3.0, ((Number) lista(depois.get("linhas")).get(0).get("comprar")).doubleValue(), 1e-9);
        assertEquals(30.0, ((Number) depois.get("estimado")).doubleValue(), 1e-9);   // 3 un x R$ 10

        var proj = mercado.projecao(c[0], 2026, 12, null);
        assertEquals(2, lista(proj.get("por_pessoa")).size());
        assertEquals(6, lista(proj.get("historico")).size());
        assertTrue(((Number) proj.get("fechamento_esperado")).doubleValue() >= 9.0);
        assertFalse(((String) proj.get("nota")).isEmpty());
    }

    @Test
    void umaCasaNaoEnxergaOsProdutosDeOutra() {
        long[] a = casa();
        long[] b = casa();
        long produto = mercado.criarProduto(a[0], "Café", "Mercearia", "un");
        assertThrows(ErroApi.class, () -> mercado.editarProduto(b[0], produto, Map.of("nome", "Roubado")));
        assertThrows(ErroApi.class, () -> mercado.excluirProduto(b[0], produto));
        assertTrue(mercado.listarProdutos(b[0], "").stream().noneMatch(p -> "Café".equals(p.get("nome"))));
        // e não dá para registrar compra em nome de uma pessoa de outra casa
        assertThrows(ErroApi.class, () -> mercado.registrarCompra(b[0], Map.of("pessoa_id", a[1], "data", "2026-12-05", "loja", "X",
                "itens", List.of(item("Pão", "Padaria", 1, 8.0)))));
    }

    @Test
    void valoresInvalidosSaoRecusados() {
        long[] c = casa();
        assertThrows(ErroApi.class, () -> mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-12-05", "itens", List.of(item("Pão", "Padaria", 1, -5.0)))));
        assertThrows(ErroApi.class, () -> mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "31/12/2026", "itens", List.of(item("Pão", "Padaria", 1, 5.0)))));
        assertThrows(ErroApi.class, () -> mercado.registrarCompra(c[0], Map.of("pessoa_id", c[1], "data", "2026-12-05", "itens", List.of())));
        assertThrows(ErroApi.class, () -> mercado.atualizarConfig(c[0], Map.of("ciclo_dia_inicio", 31), true));
    }
}
