package com.gestaofinanceira.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FieldCipherTest {

    @BeforeEach
    void chave() {
        FieldCipher.configurarChave("uma-chave-de-teste-com-mais-de-32-caracteres");
    }

    @Test
    void cifraEDecifra() {
        String c = FieldCipher.encrypt("segredo 123 ção");
        assertTrue(c.startsWith(FieldCipher.PREFIX));
        assertNotEquals("segredo 123 ção", c);
        assertEquals("segredo 123 ção", FieldCipher.decrypt(c));
    }

    @Test
    void ivAleatorioGeraCifrasDiferentes() {
        assertNotEquals(FieldCipher.encrypt("igual"), FieldCipher.encrypt("igual"));
    }

    @Test
    void valorSemPrefixoELidoComoEsta() {
        assertEquals("legado", FieldCipher.decrypt("legado"));
        assertNull(FieldCipher.decrypt(null));
        assertEquals("", FieldCipher.encrypt(""));
    }

    @Test
    void chaveErradaNaoDecifra() {
        String c = FieldCipher.encrypt("x1");
        FieldCipher.configurarChave("outra-chave-totalmente-diferente-da-primeira");
        assertNull(FieldCipher.decrypt(c));
    }

    @Test
    void adulteracaoEDetectada() {
        String c = FieldCipher.encrypt("valor");
        String adulterada = c.substring(0, c.length() - 3) + (c.endsWith("AAA") ? "BBB" : "AAA");
        assertNull(FieldCipher.decrypt(adulterada));
    }
}
