package com.gestaofinanceira.invest.dominio;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reconstrói a posição de cada ativo a partir do diário de operações pelo método do preço médio ponderado
 * (o mesmo que a Receita e as corretoras usam para swing trade):
 * <ul>
 *   <li>compra: o custo inclui as taxas e entra na média;</li>
 *   <li>venda: o resultado é (valor líquido de taxas) − (quantidade × preço médio); a média não muda;</li>
 *   <li>day trade: no mesmo dia, a parte comprada e vendida do mesmo ativo é apurada à parte (preço médio do dia)
 *       e não mexe na posição; só o saldo do dia (compras ou vendas que sobraram) entra na posição.</li>
 * </ul>
 * Tudo é puro (sem banco), então é fácil de testar.
 */
public final class PrecoMedio {

    private PrecoMedio() { }

    /** Uma venda já apurada: {@code resultado} em R$ (já descontadas taxas) e se foi day trade. */
    public record Venda(long opId, LocalDate data, String ticker, String classe, double quantidade,
                        double valorBruto, double resultado, boolean daytrade, boolean precoMedioConhecido) { }

    public record Posicao(String ticker, String classe, double quantidade, double precoMedio, double custoTotal,
                          double resultadoRealizado) { }

    public record Resultado(Map<String, Posicao> posicoes, List<Venda> vendas, List<String> avisos) { }

    private static final double EPS = 1e-9;

    private static final class Estado {
        double qtd;
        double custo;      // custo total da posição (preço médio × quantidade)
        double realizado;
        String classe = "";
    }

    public static Resultado calcular(List<Operacao> operacoes) {
        // agrupa por ativo e por dia, na ordem cronológica
        Map<String, TreeMap<LocalDate, List<Operacao>>> porAtivo = new LinkedHashMap<>();
        List<Operacao> ordenadas = new ArrayList<>(operacoes);
        ordenadas.sort(Comparator.comparing(Operacao::data).thenComparingLong(Operacao::id));
        for (Operacao o : ordenadas) {
            if (!o.compra() && !o.venda()) {
                continue;
            }
            porAtivo.computeIfAbsent(o.ticker().toUpperCase(java.util.Locale.ROOT), k -> new TreeMap<>())
                    .computeIfAbsent(o.data(), k -> new ArrayList<>()).add(o);
        }
        Map<String, Posicao> posicoes = new LinkedHashMap<>();
        List<Venda> vendas = new ArrayList<>();
        List<String> avisos = new ArrayList<>();

        for (Map.Entry<String, TreeMap<LocalDate, List<Operacao>>> e : porAtivo.entrySet()) {
            Estado st = new Estado();
            String ticker = e.getKey();
            for (Map.Entry<LocalDate, List<Operacao>> dia : e.getValue().entrySet()) {
                processarDia(ticker, dia.getKey(), dia.getValue(), st, vendas, avisos);
            }
            double pm = st.qtd > EPS ? st.custo / st.qtd : 0.0;
            posicoes.put(ticker, new Posicao(ticker, st.classe, Math.max(0, st.qtd), pm,
                    st.qtd > EPS ? st.custo : 0.0, st.realizado));
        }
        return new Resultado(posicoes, vendas, avisos);
    }

    private static void processarDia(String ticker, LocalDate data, List<Operacao> ops, Estado st,
                                     List<Venda> vendas, List<String> avisos) {
        double qCompra = 0, custoCompra = 0, qVenda = 0, liquidoVenda = 0, brutoVenda = 0;
        long ultimaVenda = 0;
        for (Operacao o : ops) {
            if (o.classe() != null && !o.classe().isEmpty()) {
                st.classe = o.classe();
            }
            if (o.compra()) {
                qCompra += o.quantidade();
                custoCompra += o.total() + o.taxas();
            } else {
                qVenda += o.quantidade();
                liquidoVenda += o.total() - o.taxas();
                brutoVenda += o.total();
                ultimaVenda = o.id();
            }
        }
        // parte day trade: o que foi comprado e vendido no mesmo dia
        double qDt = Math.min(qCompra, qVenda);
        double pmCompraDia = qCompra > EPS ? custoCompra / qCompra : 0;
        double pmVendaDia = qVenda > EPS ? liquidoVenda / qVenda : 0;
        if (qDt > EPS) {
            double resultadoDt = qDt * (pmVendaDia - pmCompraDia);
            st.realizado += resultadoDt;
            vendas.add(new Venda(ultimaVenda, data, ticker, st.classe, qDt, qDt * (brutoVenda / qVenda),
                    resultadoDt, true, true));
        }
        // saldo do dia entra na posição
        double qCompraSwing = qCompra - qDt;
        double qVendaSwing = qVenda - qDt;
        if (qCompraSwing > EPS) {
            st.qtd += qCompraSwing;
            st.custo += qCompraSwing * pmCompraDia;
        }
        if (qVendaSwing > EPS) {
            double pm = st.qtd > EPS ? st.custo / st.qtd : 0.0;
            boolean conhecido = st.qtd > EPS;
            if (qVendaSwing > st.qtd + 1e-7) {
                avisos.add(ticker + ": venda de " + fmt(qVendaSwing) + " em " + data + " maior que a posição ("
                        + fmt(st.qtd) + "). Faltam compras anteriores no diário.");
            }
            double qEfetiva = Math.min(qVendaSwing, Math.max(st.qtd, 0));
            double brutoSwing = qVendaSwing * (brutoVenda / qVenda);
            double liquidoSwing = qVendaSwing * pmVendaDia;
            // sem posição conhecida, o custo é desconhecido: considera custo zero e avisa
            double resultado = liquidoSwing - qEfetiva * pm;
            st.realizado += resultado;
            st.qtd = Math.max(0, st.qtd - qVendaSwing);
            st.custo = st.qtd > EPS ? st.qtd * pm : 0.0;
            vendas.add(new Venda(ultimaVenda, data, ticker, st.classe, qVendaSwing, brutoSwing, resultado, false, conhecido));
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.4f", v);
    }
}
