package com.gestaofinanceira.invest.dominio;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.Set;

/** Dias úteis bancários do Brasil: sem fins de semana, feriados nacionais fixos e os móveis (Carnaval, Sexta-feira Santa, Corpus Christi). */
public final class DiasUteis {

    private DiasUteis() { }

    /** Domingo de Páscoa (algoritmo de Meeus/Jones/Butcher). */
    public static LocalDate pascoa(int ano) {
        int a = ano % 19;
        int b = ano / 100;
        int c = ano % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int mes = (h + l - 7 * m + 114) / 31;
        int dia = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(ano, mes, dia);
    }

    public static Set<LocalDate> feriados(int ano) {
        Set<LocalDate> f = new HashSet<>();
        int[][] fixos = {{1, 1}, {4, 21}, {5, 1}, {9, 7}, {10, 12}, {11, 2}, {11, 15}, {11, 20}, {12, 25}};
        for (int[] x : fixos) {
            f.add(LocalDate.of(ano, x[0], x[1]));
        }
        LocalDate p = pascoa(ano);
        f.add(p.minusDays(48));   // segunda de Carnaval
        f.add(p.minusDays(47));   // terça de Carnaval
        f.add(p.minusDays(2));    // Sexta-feira Santa
        f.add(p.plusDays(60));    // Corpus Christi
        return f;
    }

    public static boolean util(LocalDate d) {
        DayOfWeek w = d.getDayOfWeek();
        return w != DayOfWeek.SATURDAY && w != DayOfWeek.SUNDAY && !feriados(d.getYear()).contains(d);
    }

    /** Último dia útil do mês informado. */
    public static LocalDate ultimoDiaUtil(YearMonth ym) {
        LocalDate d = ym.atEndOfMonth();
        while (!util(d)) {
            d = d.minusDays(1);
        }
        return d;
    }
}
