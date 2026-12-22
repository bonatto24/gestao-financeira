package com.gestaofinanceira.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {

    @Test
    void aceitaSenhaForte() {
        assertTrue(PasswordPolicy.validate("Cavalo7Azul9", 8, "ana@exemplo.com").isEmpty());
    }

    @Test
    void recusaVaziaCurtaLongaSemNumeroOuSemLetra() {
        assertTrue(PasswordPolicy.validate(null, 8).isPresent());
        assertTrue(PasswordPolicy.validate("   ", 8).isPresent());
        assertTrue(PasswordPolicy.validate("abc123", 8).isPresent());
        assertTrue(PasswordPolicy.validate("a1".repeat(40), 8).isPresent());
        assertTrue(PasswordPolicy.validate("somenteletras", 8).isPresent());
        assertTrue(PasswordPolicy.validate("123456789012", 8).isPresent());
    }

    @Test
    void recusaSenhasComunsERepetidas() {
        assertTrue(PasswordPolicy.validate("senha1234", 8).isPresent());
        assertTrue(PasswordPolicy.validate("aaaa1111aaaa", 8).isPresent());
    }

    @Test
    void recusaSenhaComUsuarioOuEmail() {
        assertTrue(PasswordPolicy.validate("pedro.bonatto2026", 8, "pedro.bonatto").isPresent());
        assertTrue(PasswordPolicy.validate("maria.silva99x", 8, "maria.silva@x.com").isPresent());
        assertTrue(PasswordPolicy.validate("Zebra8Lua7Mar", 8, "ab").isEmpty());
    }

    @Test
    void administradorExigeMais() {
        assertTrue(PasswordPolicy.validate("Cavalo7Azul", PasswordPolicy.MIN_LENGTH_ADMIN).isPresent());
        assertTrue(PasswordPolicy.validate("Cavalo7Azul9Mar", PasswordPolicy.MIN_LENGTH_ADMIN).isEmpty());
    }
}
