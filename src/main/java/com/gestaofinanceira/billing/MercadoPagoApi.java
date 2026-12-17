package com.gestaofinanceira.billing;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;

/** As três chamadas de que o app precisa na API de assinaturas (preapproval) do Mercado Pago. */
public interface MercadoPagoApi {

    record Assinatura(String id, String status, String linkDePagamento, String referenciaExterna) { }

    boolean configurado();

    Assinatura criar(String titulo, String referenciaExterna, String emailDoPagador, BigDecimal valorMensal, String urlDeRetorno)
            throws IOException;

    /** O estado verdadeiro de uma assinatura, direto da API (nunca confiamos no corpo da notificação). */
    Assinatura consultar(String id) throws IOException;

    void cancelar(String id) throws IOException;

    static Assinatura deJson(JsonNode n) {
        return new Assinatura(n.path("id").asText(""), n.path("status").asText(""), n.path("init_point").asText(""),
                n.path("external_reference").asText(""));
    }
}
