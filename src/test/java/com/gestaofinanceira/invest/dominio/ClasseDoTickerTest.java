package com.gestaofinanceira.invest.dominio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClasseDoTickerTest {

    @Test
    void acoesOnPnEBdr() {
        assertEquals("acoes", ClasseDoTicker.inferir("PETR4"));
        assertEquals("acoes", ClasseDoTicker.inferir("vale3"));
        assertEquals("acoes", ClasseDoTicker.inferir(" ITUB4 "));
        assertEquals("bdr", ClasseDoTicker.inferir("AAPL34"));
        assertEquals("bdr", ClasseDoTicker.inferir("NVDC34"));
    }

    @Test
    void finalOnzeEhFiiSalvoEtfEUnitConhecidos() {
        assertEquals("fiis", ClasseDoTicker.inferir("XPML11"));
        assertEquals("fiis", ClasseDoTicker.inferir("HGLG11"));
        assertEquals("etf", ClasseDoTicker.inferir("BOVA11"));
        assertEquals("acoes", ClasseDoTicker.inferir("TAEE11"));
        assertTrue(ClasseDoTicker.incerto("XPML11"), "FII por palpite: o usuário é avisado");
        assertFalse(ClasseDoTicker.incerto("BOVA11"));
        assertFalse(ClasseDoTicker.incerto("TAEE11"));
        assertFalse(ClasseDoTicker.incerto("PETR4"));
    }

    @Test
    void codigoDesconhecidoFicaSemClasse() {
        assertEquals("", ClasseDoTicker.inferir("BTC"));
        assertEquals("", ClasseDoTicker.inferir("TESOURO SELIC 2029"));
        assertEquals("", ClasseDoTicker.inferir(null));
        assertEquals("", ClasseDoTicker.inferir(""));
    }

    @Test
    void classeInformadaPeloUsuarioPrecisaSerChaveSimples() {
        assertTrue(ClasseDoTicker.valida("acoes"));
        assertTrue(ClasseDoTicker.valida("renda_fixa"));
        assertFalse(ClasseDoTicker.valida("Ações"));
        assertFalse(ClasseDoTicker.valida("a"));
        assertFalse(ClasseDoTicker.valida("x; DROP TABLE"));
        assertFalse(ClasseDoTicker.valida(null));
    }
}
