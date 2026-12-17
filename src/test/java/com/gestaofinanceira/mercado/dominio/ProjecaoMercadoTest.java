package com.gestaofinanceira.mercado.dominio;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjecaoMercadoTest {

    @Test
    void mediaIgnoraCiclosVazios() {
        assertEquals(600, ProjecaoMercado.mediaRecente(List.of(500.0, 0.0, 700.0), 3), 1e-9);
        assertEquals(0, ProjecaoMercado.mediaRecente(List.of(0.0, 0.0), 3), 1e-9);
    }

    @Test
    void tendenciaLinearProjetaOProximoPonto() {
        assertEquals(500, ProjecaoMercado.tendencia(List.of(100.0, 200.0, 300.0, 400.0)), 1e-6);
        assertEquals(300, ProjecaoMercado.tendencia(List.of(300.0)), 1e-9);
        assertTrue(ProjecaoMercado.tendencia(List.of(500.0, 300.0, 100.0, 50.0)) >= 0);
    }

    @Test
    void fechamentoDoCicloMisturaRitmoEMedia() {
        // 10 dias de 30, gastou 300: ritmo = 900; peso 1/3 -> 900/3 + 600*2/3 = 700
        assertEquals(700, ProjecaoMercado.fechamentoEsperado(300, 10, 30, 600), 1e-6);
        assertEquals(450, ProjecaoMercado.fechamentoEsperado(450, 30, 30, 600), 1e-9);
        assertEquals(600, ProjecaoMercado.fechamentoEsperado(0, 0, 30, 600), 1e-9);
        assertTrue(ProjecaoMercado.fechamentoEsperado(800, 5, 30, 600) >= 800);
    }
}
