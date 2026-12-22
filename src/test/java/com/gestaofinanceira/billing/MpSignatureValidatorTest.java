package com.gestaofinanceira.billing;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class MpSignatureValidatorTest {

    private static String assinar(String segredo, String manifesto) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(manifesto.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aceitaAssinaturaCorreta() throws Exception {
        String v1 = assinar("segredo", "id:12345;request-id:req-1;ts:1700000000;");
        assertTrue(MpSignatureValidator.isValid("segredo", "ts=1700000000,v1=" + v1, "req-1", "12345"));
    }

    @Test
    void recusaSegredoErradoOuCabecalhoAdulterado() throws Exception {
        String v1 = assinar("segredo", "id:12345;request-id:req-1;ts:1700000000;");
        assertFalse(MpSignatureValidator.isValid("outro", "ts=1700000000,v1=" + v1, "req-1", "12345"));
        assertFalse(MpSignatureValidator.isValid("segredo", "ts=1700000001,v1=" + v1, "req-1", "12345"));
        assertFalse(MpSignatureValidator.isValid("segredo", "ts=1700000000,v1=" + v1, "req-2", "12345"));
        assertFalse(MpSignatureValidator.isValid("segredo", "ts=1700000000,v1=" + v1, "req-1", "99999"));
    }

    @Test
    void falhaFechadoSemSegredoOuSemCabecalho() {
        assertFalse(MpSignatureValidator.isValid("", "ts=1,v1=abc", "r", "1"));
        assertFalse(MpSignatureValidator.isValid(null, "ts=1,v1=abc", "r", "1"));
        assertFalse(MpSignatureValidator.isValid("segredo", null, "r", "1"));
        assertFalse(MpSignatureValidator.isValid("segredo", "lixo", "r", "1"));
    }
}
