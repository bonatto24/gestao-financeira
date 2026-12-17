package com.gestaofinanceira.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigValidatorTest {

    private static final String CHAVE = "k".repeat(40);

    private static List<String> validar(String chave, String url, String senha, String token, String segredo, boolean admin) {
        return new ProductionConfigValidator(null, chave, url, senha, token, segredo).validar(admin);
    }

    @Test
    void configuracaoSeguraPassa() {
        assertTrue(validar(CHAVE, "https://app.exemplo.com.br", "Cavalo7Azul9Mar", "APP_USR-1", "seg", false).isEmpty());
    }

    @Test
    void recusaChaveFracaOuPadrao() {
        assertFalse(validar("curta", "https://a.com", "Cavalo7Azul9Mar", "", "", true).isEmpty());
        assertFalse(validar("dev-only-" + "x".repeat(40), "https://a.com", "Cavalo7Azul9Mar", "", "", true).isEmpty());
        assertFalse(validar("", "https://a.com", "Cavalo7Azul9Mar", "", "", true).isEmpty());
    }

    @Test
    void recusaUrlSemHttpsComLocalhostOuBarraFinal() {
        assertFalse(validar(CHAVE, "http://app.com", "x", "", "", true).isEmpty());
        assertFalse(validar(CHAVE, "https://localhost:8080", "x", "", "", true).isEmpty());
        assertFalse(validar(CHAVE, "https://app.com/", "x", "", "", true).isEmpty());
    }

    @Test
    void senhaDoAdminSoImportaEnquantoNaoHaAdmin() {
        assertFalse(validar(CHAVE, "https://a.com", "fraca", "", "", false).isEmpty());
        assertTrue(validar(CHAVE, "https://a.com", "fraca", "", "", true).isEmpty());
    }

    @Test
    void mercadoPagoLigadoExigeSegredoDoWebhook() {
        assertFalse(validar(CHAVE, "https://a.com", "x", "APP_USR-123", "", true).isEmpty());
        assertTrue(validar(CHAVE, "https://a.com", "x", "", "", true).isEmpty());
    }
}
