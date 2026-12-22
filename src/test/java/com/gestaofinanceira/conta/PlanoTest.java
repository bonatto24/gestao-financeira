package com.gestaofinanceira.conta;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PlanoTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 17, 12, 0);

    @Test
    void limitesDosPlanos() {
        assertEquals(1, Plano.GRATIS.maxPessoas());
        assertEquals(3, Plano.PLUS.maxPessoas());
        assertEquals(6, Plano.FAMILIA.maxPessoas());
        assertFalse(Plano.GRATIS.cotacoesAutomaticas());
        assertTrue(Plano.PLUS.exportarCsv());
        assertFalse(Plano.GRATIS.pago());
        assertEquals(Plano.GRATIS, Plano.de("qualquer coisa"));
        assertEquals(Plano.PLUS, Plano.de(" plus "));
    }

    @Test
    void contaNovaSemTesteEGratis() {
        assertEquals(Plano.GRATIS, new Usuario().planoEfetivo(AGORA));
    }

    @Test
    void testeValeAteAcabar() {
        Usuario u = new Usuario();
        u.setTesteAte(AGORA.plusDays(3));
        assertEquals(Plano.PLUS, u.planoEfetivo(AGORA));
        assertEquals(Plano.GRATIS, u.planoEfetivo(AGORA.plusDays(4)));
    }

    @Test
    void assinaturaAtivaOuEmAtrasoMantemOPlano() {
        Usuario u = new Usuario();
        u.setPlano("FAMILIA");
        u.setAssinaturaStatus("ACTIVE");
        assertEquals(Plano.FAMILIA, u.planoEfetivo(AGORA));
        u.setAssinaturaStatus("PAST_DUE");
        assertEquals(Plano.FAMILIA, u.planoEfetivo(AGORA));
        u.setAssinaturaStatus("SUSPENDED");
        assertEquals(Plano.GRATIS, u.planoEfetivo(AGORA));
        u.setAssinaturaStatus("CANCELED");
        assertEquals(Plano.GRATIS, u.planoEfetivo(AGORA));
    }

    @Test
    void administradorTemTudo() {
        Usuario u = new Usuario();
        u.setPapel("ADMIN");
        assertEquals(Plano.FAMILIA, u.planoEfetivo(AGORA));
    }

    @Test
    void statusDoMercadoPago() {
        assertEquals(AssinaturaStatus.ACTIVE, AssinaturaStatus.doMercadoPago("authorized", AssinaturaStatus.NONE));
        assertEquals(AssinaturaStatus.SUSPENDED, AssinaturaStatus.doMercadoPago("paused", AssinaturaStatus.ACTIVE));
        assertEquals(AssinaturaStatus.CANCELED, AssinaturaStatus.doMercadoPago("cancelled", AssinaturaStatus.ACTIVE));
        assertEquals(AssinaturaStatus.CANCELED, AssinaturaStatus.doMercadoPago("canceled", AssinaturaStatus.ACTIVE));
        assertEquals(AssinaturaStatus.ACTIVE, AssinaturaStatus.doMercadoPago("pending", AssinaturaStatus.ACTIVE));
        assertEquals(AssinaturaStatus.NONE, AssinaturaStatus.doMercadoPago(null, AssinaturaStatus.NONE));
    }
}
