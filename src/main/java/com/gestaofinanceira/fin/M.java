package com.gestaofinanceira.fin;

import java.util.Map;

/** Leitura tipada de mapas de linhas (equivalente a row["campo"] do Python). */
public final class M {

    private M() {
    }

    public static double d(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Number n ? n.doubleValue() : 0.0;
    }

    public static int i(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Number n ? n.intValue() : 0;
    }

    public static long l(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Number n ? n.longValue() : 0L;
    }

    /** Id que pode ser nulo (chave estrangeira). */
    public static Long idOuNull(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Number n ? Long.valueOf(n.longValue()) : null;
    }

    public static String s(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : v.toString();
    }

    public static boolean b(Map<String, ?> m, String k) {
        return i(m, k) != 0;
    }

    /** Arredonda a 2 casas (como o r2 do Python), sem -0.0. */
    public static double r2(double x) {
        double r = Math.round((x + 0.0) * 100.0) / 100.0;
        return r == 0 ? 0.0 : r;
    }

    public static double r(double x, int casas) {
        double f = Math.pow(10, casas);
        double r = Math.round(x * f) / f;
        return r == 0 ? 0.0 : r;
    }
}
