package com.gestaofinanceira.mercado.dominio;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Ciclo do mercado: o "mês" da casa pode começar em qualquer dia (ex.: dia 20 a dia 19 do mês seguinte).
 * <ul>
 *   <li>{@code diaInicio = 1}: o ciclo é o mês de calendário;</li>
 *   <li>{@code peloFim = true}: o ciclo leva o nome do mês em que termina (20/nov a 19/dez = dezembro);</li>
 *   <li>{@code peloFim = false}: leva o nome do mês em que começa (20/nov a 19/dez = novembro).</li>
 * </ul>
 */
public final class Ciclo {

    private Ciclo() { }

    public record Intervalo(LocalDate inicio, LocalDate fim, int ano, int mes) {

        public int dias() {
            return (int) java.time.temporal.ChronoUnit.DAYS.between(inicio, fim) + 1;
        }

        public boolean contem(LocalDate d) {
            return !d.isBefore(inicio) && !d.isAfter(fim);
        }

        public YearMonth referencia() {
            return YearMonth.of(ano, mes);
        }
    }

    public static int diaValido(int dia) {
        return Math.max(1, Math.min(28, dia));
    }

    public static Intervalo de(int ano, int mes, int diaInicio, boolean peloFim) {
        int dia = diaValido(diaInicio);
        YearMonth ym = YearMonth.of(ano, mes);
        if (dia == 1) {
            return new Intervalo(ym.atDay(1), ym.atEndOfMonth(), ano, mes);
        }
        if (peloFim) {
            return new Intervalo(ym.minusMonths(1).atDay(dia), ym.atDay(dia - 1), ano, mes);
        }
        return new Intervalo(ym.atDay(dia), ym.plusMonths(1).atDay(dia - 1), ano, mes);
    }

    public static Intervalo de(YearMonth ym, int diaInicio, boolean peloFim) {
        return de(ym.getYear(), ym.getMonthValue(), diaInicio, peloFim);
    }

    /** Ciclo (identificado pelo seu mês-nome) a que uma data pertence. */
    public static YearMonth cicloDe(LocalDate d, int diaInicio, boolean peloFim) {
        int dia = diaValido(diaInicio);
        if (dia == 1) {
            return YearMonth.from(d);
        }
        YearMonth mesDoInicio = d.getDayOfMonth() >= dia ? YearMonth.from(d) : YearMonth.from(d).minusMonths(1);
        return peloFim ? mesDoInicio.plusMonths(1) : mesDoInicio;
    }

    /** Descrição curta para a tela: "20/11 a 19/12". */
    public static String rotulo(Intervalo i) {
        return String.format("%02d/%02d a %02d/%02d", i.inicio().getDayOfMonth(), i.inicio().getMonthValue(),
                i.fim().getDayOfMonth(), i.fim().getMonthValue());
    }
}
