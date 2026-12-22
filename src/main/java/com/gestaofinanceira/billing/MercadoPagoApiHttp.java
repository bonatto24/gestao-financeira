package com.gestaofinanceira.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Cliente da API REST do Mercado Pago (https://api.mercadopago.com). O token de acesso vem do ambiente
 * (MP_ACCESS_TOKEN) e nunca é registrado em log. Escrito direto sobre o HTTP do JDK, sem SDK: menos dependências.
 */
@Component
public class MercadoPagoApiHttp implements MercadoPagoApi {

    static final String BASE = "https://api.mercadopago.com";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final String token;
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public MercadoPagoApiHttp(@Value("${app.mercadopago.access-token:}") String token, ObjectMapper json) {
        this.token = token == null ? "" : token.trim();
        this.json = json;
    }

    @Override
    public boolean configurado() {
        return !token.isEmpty();
    }

    @Override
    public Assinatura criar(String titulo, String referenciaExterna, String emailDoPagador, BigDecimal valorMensal, String urlDeRetorno)
            throws IOException {
        ObjectNode corpo = json.createObjectNode();
        corpo.put("reason", titulo);
        corpo.put("external_reference", referenciaExterna);
        corpo.put("payer_email", emailDoPagador);
        corpo.put("back_url", urlDeRetorno);
        corpo.put("status", "pending");
        ObjectNode rec = corpo.putObject("auto_recurring");
        rec.put("frequency", 1);
        rec.put("frequency_type", "months");
        rec.put("transaction_amount", valorMensal);
        rec.put("currency_id", "BRL");
        HttpRequest.Builder b = base(BASE + "/preapproval").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corpo)))
                .header("X-Idempotency-Key", UUID.randomUUID().toString());
        return MercadoPagoApi.deJson(enviar(b));
    }

    @Override
    public Assinatura consultar(String id) throws IOException {
        return MercadoPagoApi.deJson(enviar(base(BASE + "/preapproval/" + seguro(id)).GET()));
    }

    @Override
    public void cancelar(String id) throws IOException {
        HttpRequest.Builder b = base(BASE + "/preapproval/" + seguro(id))
                .method("PUT", HttpRequest.BodyPublishers.ofString("{\"status\":\"cancelled\"}"));
        enviar(b);
    }

    private static String seguro(String id) throws IOException {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IOException("Identificador de assinatura inválido.");
        }
        return URLEncoder.encode(id, StandardCharsets.UTF_8);
    }

    private HttpRequest.Builder base(String url) {
        if (token.isEmpty()) {
            throw new IllegalStateException("MP_ACCESS_TOKEN não configurado.");
        }
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").header("Accept", "application/json");
    }

    private JsonNode enviar(HttpRequest.Builder b) throws IOException {
        try {
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) {
                throw new IOException("Mercado Pago respondeu HTTP " + r.statusCode() + ".");
            }
            return json.readTree(r.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Chamada interrompida.", e);
        }
    }
}
