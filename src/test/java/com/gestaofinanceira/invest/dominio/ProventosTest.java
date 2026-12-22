package com.gestaofinanceira.invest.dominio;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProventosTest {

    private static final LocalDate HOJE = LocalDate.parse("2026-12-17");

    @Test
    void projetaPeloHistoricoDeDozeMesesAtras() {
        var hist = List.of(new Proventos.Registro("HGLG11", "rendimento", LocalDate.parse("2026-01-15"), 0.8, 80, 64, "pago"));
        var pos = List.of(new Proventos.PosicaoAtual("HGLG11", "fiis", 100, 0));
        var cal = Proventos.projetar(List.of(), hist, pos, HOJE, 12);
        assertEquals(1, cal.itens().size());
        assertEquals("2027-01-15", cal.itens().get(0).dataPagamento());
        assertEquals(80, cal.itens().get(0).total(), 1e-9);
        assertEquals(80, cal.totalPorMes().get("2027-01"), 1e-9);
    }

    @Test
    void estimaFiiMensalEAcaoTrimestralPeloDividendoInformado() {
        var pos = List.of(new Proventos.PosicaoAtual("XPLG11", "fiis", 100, 1.2),
                new Proventos.PosicaoAtual("ITSA4", "acoes", 100, 0.4));
        var cal = Proventos.projetar(List.of(), List.of(), pos, HOJE, 12);
        long fii = cal.itens().stream().filter(p -> p.ticker().equals("XPLG11")).count();
        long acao = cal.itens().stream().filter(p -> p.ticker().equals("ITSA4")).count();
        assertEquals(12, fii);
        assertEquals(4, acao);
        assertEquals(120 + 40, cal.total(), 1e-9);
    }

    @Test
    void proventoCadastradoTemPrioridadeSobreAProjecao() {
        var cad = List.of(new Proventos.Registro("XPLG11", "rendimento", LocalDate.parse("2027-01-15"), 0.2, 100, 20, "previsto"));
        var pos = List.of(new Proventos.PosicaoAtual("XPLG11", "fiis", 100, 1.2));
        var cal = Proventos.projetar(cad, List.of(), pos, HOJE, 12);
        var jan = cal.itens().stream().filter(p -> p.dataPagamento().startsWith("2027-01")).toList();
        assertEquals(1, jan.size());
        assertEquals("cadastrado", jan.get(0).origem());
        assertTrue(cal.total() > 20);
    }
}
