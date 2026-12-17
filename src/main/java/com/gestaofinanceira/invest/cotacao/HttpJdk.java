package com.gestaofinanceira.invest.cotacao;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Implementação com o cliente HTTP do JDK. Só chama hosts https configurados; nunca segue redirecionamento para outro host. */
@Component
public class HttpJdk implements Http {

    private final HttpClient client;
    private final Duration timeout;

    public HttpJdk(@Value("${app.cotacoes.timeout-segundos:10}") int timeoutSegundos) {
        this.timeout = Duration.ofSeconds(Math.max(2, timeoutSegundos));
        this.client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public String get(String url, Map<String, String> cabecalhos) throws IOException {
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme())) {
            throw new IOException("Somente https é permitido para fontes de cotação.");
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(timeout).GET()
                .header("Accept", "application/json").header("User-Agent", "gestao-financeira/2.0");
        cabecalhos.forEach(b::header);
        try {
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) {
                throw new IOException("A fonte respondeu HTTP " + r.statusCode() + ".");
            }
            return r.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Consulta interrompida.", e);
        }
    }
}
