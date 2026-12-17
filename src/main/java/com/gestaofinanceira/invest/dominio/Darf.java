package com.gestaofinanceira.invest.dominio;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.gestaofinanceira.invest.dominio.PrecoMedio.Venda;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Apuração mensal do imposto sobre renda variável (DARF 6015) a partir das vendas já apuradas por preço médio.
 *
 * <p>Regras implementadas (conferidas em fontes públicas em dez/2026; os parâmetros são configuráveis em {@link Regras}):
 * <ul>
 *   <li>Operações comuns de ações, ETFs e BDRs: 15% sobre o ganho líquido do mês; ganho com ações é isento se o total
 *       vendido em ações no mês não passa de R$ 20 mil (a isenção olha o valor vendido, não o lucro; não vale para ETF/BDR).</li>
 *   <li>Day trade: 20%, sem isenção, compensação de prejuízo só com day trade.</li>
 *   <li>FIIs: 20% sobre o ganho, sem isenção.</li>
 *   <li>Criptoativos: ganho isento se o total vendido no mês não passa de R$ 35 mil; acima disso, alíquotas progressivas
 *       de 15% a 22,5%. Sem compensação de prejuízo.</li>
 *   <li>Ativos no exterior (ações/FIIs EUA) ficam fora do DARF mensal: são tributados uma vez por ano na declaração.</li>
 *   <li>Prejuízos do mês são compensados com ganhos futuros da mesma modalidade.</li>
 *   <li>IRRF "dedo-duro" (0,005% das vendas; 1% do ganho no day trade) é abatido do imposto, se configurado.</li>
 *   <li>DARF abaixo de R$ 10 é acumulado para o mês seguinte. Vencimento: último dia útil do mês seguinte à apuração.</li>
 * </ul>
 * É uma estimativa para planejamento, não substitui contador nem o programa da Receita.
 */
public final class Darf {

    private Darf() { }

    public enum Grupo { ACAO, ETF_BDR, FII, CRIPTO, EXTERIOR, FORA }

    /** Parâmetros fiscais. {@code isencaoAcoes}/{@code isencaoCripto} vêm da configuração de cada pessoa. */
    public record Regras(double aliquotaComum, double aliquotaDayTrade, double aliquotaFii, double isencaoAcoes,
                         double isencaoCripto, double darfMinimo, double irrfVenda, double irrfDayTrade,
                         boolean abaterIrrf, String codigoRendaVariavel, String codigoCripto) {

        public static Regras padrao(double isencaoAcoes, double isencaoCripto) {
            return new Regras(0.15, 0.20, 0.20, isencaoAcoes, isencaoCripto, 10.0, 0.00005, 0.01, true, "6015", "4600");
        }
    }

    public record Linha(String grupo, String rotulo, double vendas, double resultado, double ganhoIsento,
                        double prejuizoUsado, double baseCalculo, double aliquota, double imposto,
                        double prejuizoAcumulado, String observacao) { }

    public record Mes(String competencia, List<Linha> linhas, double impostoBruto, double irrf, double darfCalculado,
                      double acumuladoDeMesesAnteriores, @JsonProperty("darf_a_pagar") double darfAPagar, String vencimento, String codigo,
                      boolean acumulouParaDepois, double darfCripto, double ganhoExterior) { }

    /** 1234.5 vira "1.234,50" (a observação aparece na tela, em português), sem depender dos dados de idioma do JDK. */
    private static String brl(double v) {
        java.text.DecimalFormatSymbols sim = new java.text.DecimalFormatSymbols(Locale.ROOT);
        sim.setDecimalSeparator(',');
        sim.setGroupingSeparator('.');
        return new java.text.DecimalFormat("#,##0.00", sim).format(v);
    }

    public static Grupo grupoDaClasse(String chave) {
        String c = chave == null ? "" : chave.toLowerCase(Locale.ROOT).trim();
        if (c.equals("acoes") || c.equals("acao")) {
            return Grupo.ACAO;
        }
        if (c.equals("fiis") || c.equals("fii")) {
            return Grupo.FII;
        }
        if (c.equals("cripto") || c.equals("criptomoedas")) {
            return Grupo.CRIPTO;
        }
        if (c.contains("eua") || c.startsWith("exterior") || c.endsWith("_ext")) {
            return Grupo.EXTERIOR;
        }
        if (c.startsWith("etf") || c.startsWith("bdr")) {
            return Grupo.ETF_BDR;
        }
        return Grupo.FORA;
    }

    /** Imposto progressivo sobre ganho de capital em criptoativos (faixas mensais). */
    public static double impostoCripto(double ganho) {
        if (ganho <= 0) {
            return 0;
        }
        double[][] faixas = {{5_000_000, 0.15}, {10_000_000, 0.175}, {30_000_000, 0.20}, {Double.MAX_VALUE, 0.225}};
        double imposto = 0;
        double inicio = 0;
        for (double[] f : faixas) {
            if (ganho > inicio) {
                imposto += (Math.min(ganho, f[0]) - inicio) * f[1];
            }
            inicio = f[0];
        }
        return imposto;
    }

    private static final class Acum {
        double vendas;
        double resultado;      // resultado do mês da modalidade
        double resultadoAcoes; // parte do resultado que vem de ações (candidata à isenção)
        double vendasAcoes;
        double irrf;
    }

    private static double r2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public static List<Mes> apurar(List<Venda> vendas, Map<String, Grupo> grupoPorClasse, Regras regras) {
        // mês -> modalidade -> acumulado
        TreeMap<YearMonth, Map<String, Acum>> meses = new TreeMap<>();
        TreeMap<YearMonth, Double> exterior = new TreeMap<>();
        for (Venda v : vendas) {
            Grupo g = grupoPorClasse.getOrDefault(v.classe(), grupoDaClasse(v.classe()));
            if (g == Grupo.FORA) {
                continue;
            }
            YearMonth ym = YearMonth.from(v.data());
            if (g == Grupo.EXTERIOR) {
                exterior.merge(ym, v.resultado(), Double::sum);
                meses.computeIfAbsent(ym, k -> new java.util.HashMap<>());
                continue;
            }
            String bucket;
            if (g == Grupo.CRIPTO) {
                bucket = "CRIPTO";
            } else if (g == Grupo.FII) {
                bucket = "FII";
            } else if (v.daytrade()) {
                bucket = "DAYTRADE";
            } else {
                bucket = "COMUM";
            }
            Acum a = meses.computeIfAbsent(ym, k -> new java.util.HashMap<>()).computeIfAbsent(bucket, k -> new Acum());
            a.vendas += v.valorBruto();
            a.resultado += v.resultado();
            if (g == Grupo.ACAO && !v.daytrade()) {
                a.resultadoAcoes += v.resultado();
                a.vendasAcoes += v.valorBruto();
            }
            if (bucket.equals("DAYTRADE") && v.resultado() > 0) {
                a.irrf += v.resultado() * regras.irrfDayTrade();
            } else if (!v.daytrade() && g != Grupo.CRIPTO) {
                a.irrf += v.valorBruto() * regras.irrfVenda();
            }
        }

        Map<String, Double> prejuizo = new java.util.HashMap<>();   // modalidade -> prejuízo acumulado a compensar
        List<Mes> saida = new ArrayList<>();
        double pendente = 0;   // DARF abaixo do mínimo, acumulado
        for (Map.Entry<YearMonth, Map<String, Acum>> e : meses.entrySet()) {
            YearMonth ym = e.getKey();
            List<Linha> linhas = new ArrayList<>();
            double bruto = 0, irrf = 0, darfCripto = 0;
            for (String bucket : List.of("COMUM", "DAYTRADE", "FII", "CRIPTO")) {
                Acum a = e.getValue().get(bucket);
                if (a == null) {
                    continue;
                }
                if (bucket.equals("CRIPTO")) {
                    boolean isento = a.vendas <= regras.isencaoCripto();
                    double base = a.resultado > 0 && !isento ? a.resultado : 0;
                    double imp = impostoCripto(base);
                    darfCripto += imp;
                    linhas.add(new Linha(bucket, "Criptoativos", r2(a.vendas), r2(a.resultado),
                            isento && a.resultado > 0 ? r2(a.resultado) : 0, 0, r2(base),
                            base > 0 ? imp / base : 0, r2(imp), 0,
                            isento ? "Vendas do mês até R$ " + (long) regras.isencaoCripto() + ": ganho isento."
                                    : "Prejuízo em cripto não é compensável."));
                    continue;
                }
                double aliq = switch (bucket) {
                    case "DAYTRADE" -> regras.aliquotaDayTrade();
                    case "FII" -> regras.aliquotaFii();
                    default -> regras.aliquotaComum();
                };
                double ganhoIsento = 0;
                String obs = "";
                if (bucket.equals("COMUM") && a.resultadoAcoes > 0 && a.vendasAcoes <= regras.isencaoAcoes()) {
                    ganhoIsento = a.resultadoAcoes;
                    obs = "Vendas de ações no mês de R$ " + brl(a.vendasAcoes)
                            + " (até R$ " + brl(regras.isencaoAcoes()) + "): ganho com ações isento.";
                }
                double resultadoTributavel = a.resultado - ganhoIsento;
                double acumulado = prejuizo.getOrDefault(bucket, 0.0);
                double usado = 0, base = 0;
                if (resultadoTributavel < 0) {
                    acumulado += -resultadoTributavel;
                } else if (resultadoTributavel > 0) {
                    usado = Math.min(acumulado, resultadoTributavel);
                    acumulado -= usado;
                    base = resultadoTributavel - usado;
                }
                prejuizo.put(bucket, acumulado);
                double imp = base * aliq;
                bruto += imp;
                irrf += a.irrf;
                String rotulo = switch (bucket) {
                    case "DAYTRADE" -> "Day trade";
                    case "FII" -> "Fundos imobiliários";
                    default -> "Operações comuns (ações, ETFs, BDRs)";
                };
                linhas.add(new Linha(bucket, rotulo, r2(a.vendas), r2(a.resultado), r2(ganhoIsento), r2(usado),
                        r2(base), aliq, r2(imp), r2(acumulado), obs));
            }
            double abatido = regras.abaterIrrf() ? Math.min(irrf, bruto) : 0;
            double calculado = Math.max(0, bruto - abatido);
            double total = calculado + pendente;
            boolean acumula = total > 0 && total < regras.darfMinimo();
            double aPagar = acumula ? 0 : total;
            double anterior = pendente;
            pendente = acumula ? total : 0;
            LocalDate venc = DiasUteis.ultimoDiaUtil(ym.plusMonths(1));
            double ganhoExt = exterior.getOrDefault(ym, 0.0);
            saida.add(new Mes(ym.toString(), linhas, r2(bruto), r2(abatido), r2(calculado), r2(anterior), r2(aPagar),
                    venc.toString(), regras.codigoRendaVariavel(), acumula, r2(darfCripto), r2(ganhoExt)));
        }
        return saida;
    }
}
