package com.gestaofinanceira.invest.dominio;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

/**
 * Compara a rentabilidade da carteira com o CDI e o Ibovespa no mesmo período.
 *
 * <p>A carteira é medida por retorno ponderado pelo tempo (Dietz modificado entre fotos consecutivas do patrimônio),
 * descontando os aportes e retiradas do período; assim aportar mais dinheiro não parece "rentabilidade".
 * O CDI acumula as taxas diárias (% ao dia) e o Ibovespa usa a variação do fechamento.
 */
public final class Benchmark {

    private Benchmark() { }

    public record Foto(LocalDate data, double total) { }

    /** Entrada (+) ou saída (−) de dinheiro na carteira. */
    public record Fluxo(LocalDate data, double valor) { }

    public record Ponto(String data, double carteiraPct, double cdiPct, Double ibovPct) { }

    public record Resultado(List<Ponto> pontos, double carteiraPct, double cdiPct, Double ibovPct,
                            double carteiraVsCdi, boolean temIbov, boolean temCdi, String aviso) { }

    private static double r2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public static Resultado comparar(List<Foto> fotos, List<Fluxo> fluxos, NavigableMap<LocalDate, Double> cdiDiarioPct,
                                     NavigableMap<LocalDate, Double> ibovFechamento) {
        List<Foto> f = new ArrayList<>(fotos);
        f.sort(java.util.Comparator.comparing(Foto::data));
        if (f.size() < 2) {
            return new Resultado(List.of(), 0, 0, null, 0, false, false,
                    "Registre ao menos duas fotos do patrimônio (botão “Registrar hoje”) em datas diferentes para comparar.");
        }
        boolean temCdi = cdiDiarioPct != null && !cdiDiarioPct.isEmpty();
        boolean temIbov = ibovFechamento != null && !ibovFechamento.isEmpty();
        List<Ponto> pontos = new ArrayList<>();
        double acCarteira = 1, acCdi = 1;
        Double ibovBase = temIbov ? valorAte(ibovFechamento, f.get(0).data()) : null;
        Double ibovAtual = null;
        pontos.add(new Ponto(f.get(0).data().toString(), 0, 0, ibovBase == null ? null : 0.0));
        for (int i = 1; i < f.size(); i++) {
            Foto a = f.get(i - 1);
            Foto b = f.get(i);
            double dias = Math.max(1, ChronoUnit.DAYS.between(a.data(), b.data()));
            double cf = 0, cfPonderado = 0;
            for (Fluxo x : fluxos) {
                if (x.data().isAfter(a.data()) && !x.data().isAfter(b.data())) {
                    cf += x.valor();
                    double peso = (dias - ChronoUnit.DAYS.between(a.data(), x.data())) / dias;
                    cfPonderado += x.valor() * peso;
                }
            }
            double denom = a.total() + cfPonderado;
            double r = denom > 1e-9 ? (b.total() - a.total() - cf) / denom : 0;
            acCarteira *= 1 + r;
            if (temCdi) {
                for (Map.Entry<LocalDate, Double> d : cdiDiarioPct.subMap(a.data(), false, b.data(), true).entrySet()) {
                    acCdi *= 1 + d.getValue() / 100.0;
                }
            }
            Double ibovPct = null;
            if (ibovBase != null && ibovBase > 0) {
                ibovAtual = valorAte(ibovFechamento, b.data());
                if (ibovAtual != null) {
                    ibovPct = r2((ibovAtual / ibovBase - 1) * 100);
                }
            }
            pontos.add(new Ponto(b.data().toString(), r2((acCarteira - 1) * 100), r2((acCdi - 1) * 100), ibovPct));
        }
        Ponto ult = pontos.get(pontos.size() - 1);
        String aviso = "";
        if (!temCdi) {
            aviso = "Sem dados de CDI: atualize os índices (plano com cotações automáticas) ou aguarde a próxima atualização. ";
        }
        if (!temIbov) {
            aviso += "Sem dados do Ibovespa para o período.";
        }
        return new Resultado(pontos, ult.carteiraPct(), ult.cdiPct(), ult.ibovPct(),
                r2(ult.carteiraPct() - ult.cdiPct()), temIbov && ult.ibovPct() != null, temCdi, aviso.trim());
    }

    private static Double valorAte(NavigableMap<LocalDate, Double> serie, LocalDate d) {
        Map.Entry<LocalDate, Double> e = serie.floorEntry(d);
        return e == null ? null : e.getValue();
    }
}
