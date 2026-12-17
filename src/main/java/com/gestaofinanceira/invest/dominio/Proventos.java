package com.gestaofinanceira.invest.dominio;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Calendário de proventos: o que já foi cadastrado e o que dá para projetar a partir do histórico e dos dividendos informados. */
public final class Proventos {

    private Proventos() { }

    /** Um provento cadastrado (previsto ou pago). */
    public record Registro(String ticker, String tipo, LocalDate dataPagamento, double valorPorCota,
                           double quantidade, double total, String status) { }

    /** Posição atual usada para estimar quanto cada cota vai render. */
    public record PosicaoAtual(String ticker, String classe, double quantidade, double dividendo12m) { }

    public record Previsao(String ticker, String tipo, String dataPagamento, double total, String origem) { }

    public record Calendario(List<Previsao> itens, Map<String, Double> totalPorMes, double total) { }

    private static double r2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static boolean mensal(String classe) {
        String c = classe == null ? "" : classe.toLowerCase(Locale.ROOT);
        return c.equals("fiis") || c.equals("fii") || c.equals("fii_eua");
    }

    /**
     * @param cadastrados proventos já lançados (qualquer status) com data a partir de hoje
     * @param historico   proventos pagos nos últimos 12 meses (base da projeção)
     * @param meses       quantos meses à frente projetar (a partir do mês atual)
     */
    public static Calendario projetar(List<Registro> cadastrados, List<Registro> historico, List<PosicaoAtual> posicoes,
                                      LocalDate hoje, int meses) {
        LocalDate fim = hoje.plusMonths(Math.max(1, meses));
        List<Previsao> itens = new ArrayList<>();
        Map<String, Boolean> comCadastro = new LinkedHashMap<>();

        for (Registro r : cadastrados) {
            if (r.dataPagamento().isBefore(hoje.withDayOfMonth(1)) || r.dataPagamento().isAfter(fim)) {
                continue;
            }
            itens.add(new Previsao(r.ticker(), r.tipo(), r.dataPagamento().toString(), r2(r.total()), "cadastrado"));
            comCadastro.put(r.ticker().toUpperCase(Locale.ROOT) + "|" + YearMonth.from(r.dataPagamento()), true);
        }

        for (PosicaoAtual p : posicoes) {
            if (p.quantidade() <= 0) {
                continue;
            }
            String tk = p.ticker().toUpperCase(Locale.ROOT);
            List<Registro> hist = historico.stream().filter(h -> h.ticker().equalsIgnoreCase(tk)).toList();
            if (!hist.isEmpty()) {
                for (Registro h : hist) {
                    LocalDate alvo = h.dataPagamento().plusYears(1);
                    if (alvo.isBefore(hoje) || alvo.isAfter(fim)
                            || comCadastro.containsKey(tk + "|" + YearMonth.from(alvo))) {
                        continue;
                    }
                    double porCota = h.valorPorCota() > 0 ? h.valorPorCota()
                            : (h.quantidade() > 0 ? h.total() / h.quantidade() : 0);
                    double total = porCota > 0 ? porCota * p.quantidade() : h.total();
                    itens.add(new Previsao(tk, h.tipo(), alvo.toString(), r2(total), "histórico (12 meses atrás)"));
                }
            } else if (p.dividendo12m() > 0) {
                double anual = p.dividendo12m() * p.quantidade();
                YearMonth ym = YearMonth.from(hoje);
                for (int i = 0; i <= meses; i++) {
                    YearMonth m = ym.plusMonths(i);
                    LocalDate data = m.atDay(Math.min(15, m.lengthOfMonth()));
                    if (data.isBefore(hoje) || data.isAfter(fim) || comCadastro.containsKey(tk + "|" + m)) {
                        continue;
                    }
                    if (mensal(p.classe())) {
                        itens.add(new Previsao(tk, "rendimento", data.toString(), r2(anual / 12), "estimado (dividendo 12m ÷ 12)"));
                    } else if (m.getMonthValue() % 3 == 0) {
                        itens.add(new Previsao(tk, "dividendo", data.toString(), r2(anual / 4), "estimado (dividendo 12m ÷ 4)"));
                    }
                }
            }
        }
        itens.sort(Comparator.comparing(Previsao::dataPagamento).thenComparing(Previsao::ticker));
        Map<String, Double> porMes = new TreeMap<>();
        double total = 0;
        for (Previsao p : itens) {
            porMes.merge(p.dataPagamento().substring(0, 7), p.total(), Double::sum);
            total += p.total();
        }
        porMes.replaceAll((k, v) -> r2(v));
        return new Calendario(itens, porMes, r2(total));
    }
}
