package com.gestaofinanceira.security;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Regras mínimas de senha (cadastro, troca de senha e administrador).
 * Devolve a mensagem de erro em português ou vazio se a senha é aceitável.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH_ADMIN = 12;
    public static final int MIN_LENGTH_USER = 8;
    /** BCrypt só considera os primeiros 72 bytes. */
    public static final int MAX_LENGTH = 72;

    private static final Set<String> COMMON = Set.of(
            "admin123", "admin1234", "administrador", "12345678", "123456789", "1234567890",
            "password", "password1", "senha123", "senha1234", "qwerty123", "abc12345",
            "gestao123", "gestaofinanceira", "gestaofinanceira1", "mudar123", "trocar123",
            "11111111", "00000000", "iloveyou", "brasil123", "123mudar", "pedro123");

    private PasswordPolicy() {
    }

    /**
     * @param raw       senha digitada
     * @param minLength tamanho mínimo exigido
     * @param hints     textos que não podem aparecer na senha (usuário, e-mail, nome)
     */
    public static Optional<String> validate(String raw, int minLength, String... hints) {
        if (raw == null || raw.isBlank()) {
            return Optional.of("Informe a senha.");
        }
        if (raw.length() < minLength) {
            return Optional.of("A senha deve ter no mínimo " + minLength + " caracteres.");
        }
        if (raw.length() > MAX_LENGTH) {
            return Optional.of("A senha deve ter no máximo " + MAX_LENGTH + " caracteres.");
        }
        boolean letter = false;
        boolean digit = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isLetter(c)) {
                letter = true;
            } else if (Character.isDigit(c)) {
                digit = true;
            }
        }
        if (!letter || !digit) {
            return Optional.of("A senha deve ter letras e números.");
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || raw.chars().distinct().count() <= 2) {
            return Optional.of("Essa senha é muito comum. Escolha outra.");
        }
        if (hints != null) {
            for (String hint : hints) {
                if (hint == null) {
                    continue;
                }
                String h = hint.trim().toLowerCase(Locale.ROOT);
                int at = h.indexOf('@');
                if (at > 0) {
                    h = h.substring(0, at);
                }
                if (h.length() >= 4 && lower.contains(h)) {
                    return Optional.of("A senha não pode conter seu nome de usuário ou e-mail.");
                }
            }
        }
        return Optional.empty();
    }
}
