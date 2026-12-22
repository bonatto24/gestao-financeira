package com.gestaofinanceira.billing;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Valida o cabeçalho x-signature das notificações (webhooks) do Mercado Pago.
 *
 * Cabeçalho: "ts=TIMESTAMP,v1=HMAC_SHA256_HEX".
 * Texto assinado: "id:DATA_ID;request-id:X_REQUEST_ID;ts:TS;" (partes ausentes são omitidas).
 *
 * Aceita o texto com e sem o ";" final: as duas variantes usam o mesmo segredo, então
 * aceitar ambas não enfraquece a validação, mas evita rejeitar notificações legítimas por
 * diferença de formato.
 *
 * Diferente da versão anterior, NUNCA aprova quando o segredo está vazio (fail-closed) e
 * compara o hash em tempo constante.
 */
public final class MpSignatureValidator {

    private MpSignatureValidator() {
    }

    public static boolean isValid(String secret, String xSignature, String xRequestId, String dataId) {
        if (secret == null || secret.isBlank() || xSignature == null || xSignature.isBlank()) {
            return false;
        }

        String ts = null;
        String v1 = null;
        for (String part : xSignature.split(",")) {
            String[] keyValue = part.trim().split("=", 2);
            if (keyValue.length == 2) {
                String key = keyValue[0].trim();
                if ("ts".equals(key)) {
                    ts = keyValue[1].trim();
                } else if ("v1".equals(key)) {
                    v1 = keyValue[1].trim();
                }
            }
        }
        if (ts == null || ts.isEmpty() || v1 == null || v1.isEmpty()) {
            return false;
        }

        StringBuilder manifest = new StringBuilder();
        if (dataId != null && !dataId.isBlank()) {
            manifest.append("id:").append(normalizeId(dataId.trim())).append(';');
        }
        if (xRequestId != null && !xRequestId.isBlank()) {
            manifest.append("request-id:").append(xRequestId.trim()).append(';');
        }
        manifest.append("ts:").append(ts).append(';');

        String withSemicolon = manifest.toString();
        String withoutSemicolon = withSemicolon.substring(0, withSemicolon.length() - 1);
        byte[] provided = v1.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);

        try {
            return matches(secret, withSemicolon, provided) | matches(secret, withoutSemicolon, provided);
        } catch (Exception e) {
            return false;
        }
    }

    /** Para IDs alfanuméricos o Mercado Pago assina em minúsculas. */
    private static String normalizeId(String id) {
        return id.matches("[A-Za-z0-9]+") ? id.toLowerCase(Locale.ROOT) : id;
    }

    private static boolean matches(String secret, String manifest, byte[] providedHexLower) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(String.format("%02x", b));
        }
        return MessageDigest.isEqual(hex.toString().getBytes(StandardCharsets.UTF_8), providedHexLower);
    }
}
