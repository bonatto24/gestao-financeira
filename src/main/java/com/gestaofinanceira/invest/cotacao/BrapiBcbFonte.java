package com.gestaofinanceira.invest.cotacao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Cotações e índices via brapi.dev (ações, FIIs, criptomoedas, dólar e histórico do Ibovespa) e API de dados
 * abertos do Banco Central (CDI diário). Funciona sem chave, mas o plano gratuito da brapi limita o número de
 * ativos por consulta e o histórico; com {@code BRAPI_TOKEN} os limites são maiores.
 * As respostas são lidas de forma defensiva: um campo faltando vira "sem dado", nunca um erro 500.
 */
@Component
public class BrapiBcbFonte implements FonteMercado {

    private static final Pattern SIMBOLO = Pattern.compile("[A-Z0-9.^-]{1,20}");
    private static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final Http http;
    private final ObjectMapper json;
    private final String brapi;
    private final String bcb;
    private final String token;
    private final int lote;

    public BrapiBcbFonte(Http http, ObjectMapper json,
                         @Value("${app.cotacoes.brapi-url:https://brapi.dev}") String brapi,
                         @Value("${app.cotacoes.bcb-url:https://api.bcb.gov.br}") String bcb,
                         @Value("${app.cotacoes.brapi-token:}") String token,
                         @Value("${app.cotacoes.lote:10}") int lote) {
        this.http = http;
        this.json = json;
        this.brapi = brapi.replaceAll("/+$", "");
        this.bcb = bcb.replaceAll("/+$", "");
        this.token = token == null ? "" : token.trim();
        this.lote = Math.max(1, lote);
    }

    private Map<String, String> cabecalhos() {
        return token.isEmpty() ? Map.of() : Map.of("Authorization", "Bearer " + token);
    }

    private static List<String> limpar(Collection<String> itens) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String t : itens) {
            String u = t == null ? "" : t.trim().toUpperCase(java.util.Locale.ROOT);
            if (SIMBOLO.matcher(u).matches()) {
                out.add(u);
            }
        }
        return new ArrayList<>(out);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static Double numero(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        try {
            return Double.parseDouble(n.asText().trim().replace(",", "."));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public Map<String, Double> cotacoes(Collection<String> tickers) throws IOException {
        Map<String, Double> out = new HashMap<>();
        List<String> lista = limpar(tickers);
        for (int i = 0; i < lista.size(); i += lote) {
            List<String> parte = lista.subList(i, Math.min(lista.size(), i + lote));
            String url = brapi + "/api/quote/" + String.join(",", parte.stream().map(BrapiBcbFonte::enc).toList());
            JsonNode raiz = json.readTree(http.get(url, cabecalhos()));
            for (JsonNode r : raiz.path("results")) {
                Double preco = numero(r.get("regularMarketPrice"));
                String simbolo = r.path("symbol").asText("").toUpperCase(java.util.Locale.ROOT);
                if (preco != null && preco > 0 && !simbolo.isEmpty()) {
                    out.put(simbolo, preco);
                }
            }
        }
        return out;
    }

    @Override
    public Map<String, Double> cripto(Collection<String> moedas) throws IOException {
        Map<String, Double> out = new HashMap<>();
        List<String> lista = limpar(moedas);
        if (lista.isEmpty()) {
            return out;
        }
        String url = brapi + "/api/v2/crypto?coin=" + enc(String.join(",", lista)) + "&currency=BRL";
        JsonNode raiz = json.readTree(http.get(url, cabecalhos()));
        for (JsonNode c : raiz.path("coins")) {
            Double preco = numero(c.get("regularMarketPrice"));
            String moeda = c.path("coin").asText("").toUpperCase(java.util.Locale.ROOT);
            if (preco != null && preco > 0 && !moeda.isEmpty()) {
                out.put(moeda, preco);
            }
        }
        return out;
    }

    @Override
    public Optional<Double> dolar() throws IOException {
        JsonNode raiz = json.readTree(http.get(brapi + "/api/v2/currency?currency=USD-BRL", cabecalhos()));
        for (JsonNode c : raiz.path("currency")) {
            Double bid = numero(c.get("bidPrice"));
            if (bid != null && bid > 0) {
                return Optional.of(bid);
            }
        }
        return Optional.empty();
    }

    @Override
    public NavigableMap<LocalDate, Double> historico(String simbolo, LocalDate desde) throws IOException {
        NavigableMap<LocalDate, Double> out = new TreeMap<>();
        List<String> s = limpar(List.of(simbolo));
        if (s.isEmpty()) {
            return out;
        }
        long dias = java.time.temporal.ChronoUnit.DAYS.between(desde, LocalDate.now());
        String range = dias <= 30 ? "1mo" : dias <= 90 ? "3mo" : dias <= 180 ? "6mo" : dias <= 365 ? "1y" : dias <= 730 ? "2y" : "5y";
        String url = brapi + "/api/quote/" + enc(s.get(0)) + "?range=" + range + "&interval=1d";
        JsonNode raiz = json.readTree(http.get(url, cabecalhos()));
        for (JsonNode r : raiz.path("results")) {
            for (JsonNode h : r.path("historicalDataPrice")) {
                Double fechamento = numero(h.get("close"));
                long epoch = h.path("date").asLong(0);
                if (fechamento != null && fechamento > 0 && epoch > 0) {
                    LocalDate d = Instant.ofEpochSecond(epoch).atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate();
                    if (!d.isBefore(desde)) {
                        out.put(d, fechamento);
                    }
                }
            }
        }
        return out;
    }

    @Override
    public NavigableMap<LocalDate, Double> cdiDiario(LocalDate de, LocalDate ate) throws IOException {
        NavigableMap<LocalDate, Double> out = new TreeMap<>();
        String url = bcb + "/dados/serie/bcdata.sgs.12/dados?formato=json&dataInicial=" + enc(de.format(BR))
                + "&dataFinal=" + enc(ate.format(BR));
        JsonNode raiz = json.readTree(http.get(url, Map.of()));
        if (!raiz.isArray()) {
            return out;
        }
        for (JsonNode p : raiz) {
            Double valor = numero(p.get("valor"));
            try {
                LocalDate d = LocalDate.parse(p.path("data").asText(""), BR);
                if (valor != null && valor >= 0) {
                    out.put(d, valor);
                }
            } catch (java.time.format.DateTimeParseException e) {
                // ignora pontos inválidos
            }
        }
        return out;
    }
}
