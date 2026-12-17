package com.gestaofinanceira.invest.dominio;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecoMedioTest {

    private static Operacao compra(long id, String data, String t, double q, double preco, double taxas) {
        return new Operacao(id, LocalDate.parse(data), t, "acoes", "compra", q, q * preco, taxas, false);
    }

    private static Operacao venda(long id, String data, String t, double q, double preco, double taxas) {
        return new Operacao(id, LocalDate.parse(data), t, "acoes", "venda", q, q * preco, taxas, false);
    }

    @Test
    void precoMedioPonderadoDasCompras() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-01-05", "PETR4", 100, 10, 0),
                compra(2, "2026-02-05", "PETR4", 100, 20, 0)));
        var p = r.posicoes().get("PETR4");
        assertEquals(200, p.quantidade(), 1e-9);
        assertEquals(15, p.precoMedio(), 1e-9);
        assertEquals(3000, p.custoTotal(), 1e-9);
    }

    @Test
    void vendaGeraResultadoSemMudarOPrecoMedio() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-01-05", "PETR4", 100, 10, 0),
                compra(2, "2026-02-05", "PETR4", 100, 20, 0), venda(3, "2026-03-10", "PETR4", 50, 30, 0)));
        var p = r.posicoes().get("PETR4");
        assertEquals(150, p.quantidade(), 1e-9);
        assertEquals(15, p.precoMedio(), 1e-9);
        assertEquals(750, p.resultadoRealizado(), 1e-9);
        assertEquals(1, r.vendas().size());
        assertFalse(r.vendas().get(0).daytrade());
        assertEquals(1500, r.vendas().get(0).valorBruto(), 1e-9);
    }

    @Test
    void taxasEntramNoCustoDaCompraEAbatemDaVenda() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-01-05", "VALE3", 100, 10, 5),
                venda(2, "2026-01-20", "VALE3", 100, 12, 3)));
        var p = r.posicoes().get("VALE3");
        assertEquals(0, p.quantidade(), 1e-9);
        // custo 1005, líquido da venda 1197
        assertEquals(192, p.resultadoRealizado(), 1e-9);
    }

    @Test
    void compraEVendaNoMesmoDiaViraDayTradeEnaoMexeNaPosicao() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-04-10", "WEGE3", 100, 10, 0),
                venda(2, "2026-04-10", "WEGE3", 100, 11, 0)));
        assertEquals(1, r.vendas().size());
        assertTrue(r.vendas().get(0).daytrade());
        assertEquals(100, r.vendas().get(0).resultado(), 1e-9);
        assertEquals(0, r.posicoes().get("WEGE3").quantidade(), 1e-9);
    }

    @Test
    void saldoDoDiaDepoisDoDayTradeEntraNaPosicao() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-04-10", "WEGE3", 150, 10, 0),
                venda(2, "2026-04-10", "WEGE3", 100, 11, 0)));
        assertEquals(50, r.posicoes().get("WEGE3").quantidade(), 1e-9);
        assertEquals(10, r.posicoes().get("WEGE3").precoMedio(), 1e-9);
        assertTrue(r.vendas().get(0).daytrade());
    }

    @Test
    void vendaMaiorQueAPosicaoGeraAviso() {
        var r = PrecoMedio.calcular(List.of(compra(1, "2026-01-05", "ITSA4", 10, 10, 0),
                venda(2, "2026-02-05", "ITSA4", 30, 12, 0)));
        assertEquals(1, r.avisos().size());
        assertEquals(0, r.posicoes().get("ITSA4").quantidade(), 1e-9);
    }

    @Test
    void ignoraProventosEOrdenaPorData() {
        var prov = new Operacao(9, LocalDate.parse("2026-01-01"), "PETR4", "acoes", "provento", 0, 50, 0, false);
        var r = PrecoMedio.calcular(List.of(venda(3, "2026-03-10", "PETR4", 10, 30, 0), prov,
                compra(1, "2026-01-05", "PETR4", 10, 10, 0)));
        assertEquals(0, r.posicoes().get("PETR4").quantidade(), 1e-9);
        assertEquals(200, r.posicoes().get("PETR4").resultadoRealizado(), 1e-9);
    }
}
