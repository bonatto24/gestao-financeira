package com.gestaofinanceira.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Montagem de CSV para o Excel brasileiro: separador ";", decimal com vírgula, BOM UTF-8.
 * Proteção contra "CSV injection": textos que começam com = + - @ (ou tab/CR) ganham uma aspa simples na frente,
 * para o Excel não executar o conteúdo como fórmula.
 */
public final class Csv {

    private final StringBuilder sb = new StringBuilder("\uFEFF");

    public Csv linha(Object... cels) {
        for (int i = 0; i < cels.length; i++) {
            if (i > 0) {
                sb.append(';');
            }
            sb.append(cel(cels[i]));
        }
        sb.append("\r\n");
        return this;
    }

    public Csv linhaDeMapa(Map<String, Object> m, List<String> colunas) {
        Object[] v = new Object[colunas.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = m.get(colunas.get(i));
        }
        return linha(v);
    }

    public static String cel(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
            return String.format(Locale.ROOT, "%.6f", d).replaceAll("0+$", "").replaceAll("\\.$", "").replace('.', ',');
        }
        String s = v.toString();
        if (!s.isEmpty()) {
            char c = s.charAt(0);
            if (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r') {
                s = "'" + s;
            }
        }
        if (s.contains(";") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public Arquivo arquivo(String nome) {
        return new Arquivo(nome, "text/csv; charset=UTF-8", sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String toString() {
        return sb.toString();
    }
}
