package com.gestaofinanceira.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Criptografia de campos sensíveis em repouso (AES-256-GCM, IV aleatório de 12 bytes, tag de 128 bits).
 * Formato gravado: {@code ENC:} + base64(iv + texto cifrado). Valores sem o prefixo (legados) são lidos como estão.
 *
 * A chave vem de APP_ENCRYPTION_KEY ({@code openssl rand -base64 32}). Diferente da versão do impulsoshop,
 * a chave de 256 bits é derivada com SHA-256 do texto inteiro (não se trunca mais a 32 caracteres).
 *
 * Uso em entidades JPA: {@code @Convert(converter = FieldCipher.class)}.
 */
@Converter
@Component
public class FieldCipher implements AttributeConverter<String, String> {

    private static final Logger log = LoggerFactory.getLogger(FieldCipher.class);
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    public static final String PREFIX = "ENC:";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Guardada estaticamente porque o Hibernate instancia o conversor fora do contêiner do Spring. */
    private static volatile String staticKey;

    @Value("${app.encryption.key:}")
    public void setEncryptionKey(String key) {
        FieldCipher.staticKey = key;
    }

    public static void configurarChave(String key) {
        FieldCipher.staticKey = key;
    }

    @Override
    public String convertToDatabaseColumn(String plaintext) {
        return encrypt(plaintext);
    }

    @Override
    public String convertToEntityAttribute(String dbValue) {
        return decrypt(dbValue);
    }

    public static String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return plaintext;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(deriveKey(staticKey), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.error("Erro ao criptografar campo sensível: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Erro ao criptografar dado sensível", e);
        }
    }

    public static String decrypt(String dbValue) {
        if (dbValue == null || dbValue.isBlank() || !dbValue.startsWith(PREFIX)) {
            return dbValue;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(dbValue.substring(PREFIX.length()));
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(deriveKey(staticKey), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(combined, IV_LENGTH, combined.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            // chave trocada ou dado corrompido: não derruba a tela, mas o valor não pode ser usado
            log.error("Não foi possível descriptografar um campo (chave diferente?): {}", e.getClass().getSimpleName());
            return null;
        }
    }

    static byte[] deriveKey(String rawKey) throws Exception {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalStateException("APP_ENCRYPTION_KEY não configurada");
        }
        return MessageDigest.getInstance("SHA-256").digest(rawKey.getBytes(StandardCharsets.UTF_8));
    }
}
