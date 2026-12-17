package com.gestaofinanceira.api;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Coerções e validações dos campos de entrada (port de _texto/_int/_float/... do api.py). */
public final class Coerce {

    private Coerce() {
    }

    @FunctionalInterface
    public interface Coercer {
        Object apply(Object v);
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern YM = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");
    private static final Pattern COR = Pattern.compile("#[0-9a-fA-F]{6}");

    public static String texto(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    public static Object inteiro(Object v) {
        if (v == null || "".equals(v)) {
            return 0;
        }
        try {
            if (v instanceof Number n) {
                return (int) n.doubleValue();
            }
            if (v instanceof Boolean b) {
                return b ? 1 : 0;
            }
            return (int) Double.parseDouble(v.toString().trim());
        } catch (NumberFormatException e) {
            throw new ErroApi("Número inválido: " + v);
        }
    }

    /** Converte "1.234,56" / "R$ 10,50" / 12.3 em número com 2 casas. */
    public static double numeroBr(Object v, String erro) {
        if (v == null || "".equals(v)) {
            return 0.0;
        }
        try {
            if (v instanceof Number n) {
                return n.doubleValue();
            }
            String s = v.toString().replace("R$", "").trim();
            if (s.contains(",")) {
                s = s.replace(".", "").replace(",", ".");
            }
            double d = Double.parseDouble(s);
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new NumberFormatException();
            }
            return d;
        } catch (NumberFormatException e) {
            throw new ErroApi(erro + v);
        }
    }

    public static Object decimal(Object v) {
        return Math.round(numeroBr(v, "Valor inválido: ") * 100.0) / 100.0;
    }

    /** Quantidade com até 8 casas (cripto). Aceita vírgula decimal. */
    public static Object qtd(Object v) {
        double n = numeroBr(v == null ? null : v.toString().replace(" ", ""), "Quantidade inválida: ");
        n = Math.round(n * 1e8) / 1e8;
        if (n < 0) {
            throw new ErroApi("Quantidade não pode ser negativa.");
        }
        return n;
    }

    /** Preço unitário com até 6 casas, nunca negativo. */
    public static Object preco(Object v) {
        double n = (Double) qtd(v);
        return Math.round(n * 1e6) / 1e6;
    }

    public static Object positivo(Object v) {
        double n = (Double) decimal(v);
        if (n < 0) {
            throw new ErroApi("O valor não pode ser negativo.");
        }
        return n;
    }

    public static Object ticker(Object v) {
        String t = texto(v).replaceAll("\\s+", " ");
        if (t.isEmpty()) {
            throw new ErroApi("Informe o código do ativo.");
        }
        if (!t.contains(" ")) {   // códigos (PETR4, BTC) em maiúsculas; nomes como "Tesouro Selic" ficam como digitados
            t = t.toUpperCase();
        }
        return t.length() > 40 ? t.substring(0, 40) : t;
    }

    public static Object flag(Object v) {
        if (v instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (v instanceof Number n) {
            return n.doubleValue() == 1.0 ? 1 : 0;
        }
        String s = v == null ? "" : v.toString();
        return List.of("1", "true", "True", "sim", "Sim").contains(s) ? 1 : 0;
    }

    /** Chave estrangeira: vazio/0 → null. */
    public static Object fk(Object v) {
        if (v == null || "".equals(v) || "0".equals(v.toString()) || (v instanceof Number n && n.longValue() == 0)) {
            return null;
        }
        try {
            if (v instanceof Number n) {
                return n.longValue();
            }
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            throw new ErroApi("Referência inválida: informe o número do registro.");
        }
    }

    public static Coercer enumerado(String... opcoes) {
        List<String> ok = Arrays.asList(opcoes);
        return v -> {
            String s = v == null ? "" : v.toString();
            if (!ok.contains(s)) {
                throw new ErroApi("Valor inválido: " + v + ". Use um de: " + String.join(", ", opcoes));
            }
            return s;
        };
    }

    public static Object ym(Object v) {
        if (v == null || "".equals(v)) {
            return null;
        }
        if (!YM.matcher(v.toString()).matches()) {
            throw new ErroApi("Mês inválido: " + v + " (use AAAA-MM)");
        }
        return v.toString();
    }

    public static Object ymObrigatorio(Object v) {
        Object r = ym(v);
        if (r == null) {
            throw new ErroApi("Informe o mês inicial (AAAA-MM).");
        }
        return r;
    }

    public static Object cor(Object v) {
        String s = texto(v);
        if (!COR.matcher(s).matches()) {
            throw new ErroApi("Cor inválida (use #rrggbb).");
        }
        return s;
    }

    /** Data AAAA-MM-DD válida (ou vazia). */
    public static Object dataIso(Object v) {
        String s = texto(v);
        if (s.isEmpty()) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(s).toString();
        } catch (Exception e) {
            throw new ErroApi("Data inválida: " + v + " (use AAAA-MM-DD)");
        }
    }

    public static Object dataIsoObrigatoria(Object v) {
        Object r = dataIso(v);
        if (r == null) {
            throw new ErroApi("Informe a data (AAAA-MM-DD).");
        }
        return r;
    }

    @SuppressWarnings("unchecked")
    public static Object jsonObjeto(Object v) {
        try {
            Object o = v;
            if (v instanceof String s) {
                o = JSON.readValue(s.isBlank() ? "{}" : s, Map.class);
            }
            if (!(o instanceof Map)) {
                throw new ErroApi("Dados inválidos.");
            }
            String texto = JSON.writeValueAsString(o);
            if (texto.length() > 4000) {
                throw new ErroApi("Dados longos demais.");
            }
            return texto;
        } catch (ErroApi e) {
            throw e;
        } catch (Exception e) {
            throw new ErroApi("Dados inválidos.");
        }
    }
}
