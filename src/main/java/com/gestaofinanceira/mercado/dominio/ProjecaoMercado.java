package com.gestaofinanceira.mercado.dominio;

import java.util.List;

/** Contas simples de projeção do gasto com mercado (médias e tendência linear). */
public final class ProjecaoMercado {

    private ProjecaoMercado() { }

    /** Média dos últimos {@code n} valores maiores que zero (ciclos vazios não puxam a média para baixo). */
    public static double mediaRecente(List<Double> serie, int n) {
        double soma = 0;
        int c = 0;
        for (int i = serie.size() - 1; i >= 0 && c < n; i--) {
            if (serie.get(i) > 0) {
                soma += serie.get(i);
                c++;
            }
        }
        return c == 0 ? 0 : soma / c;
    }

    /** Valor do próximo ponto por mínimos quadrados, usando só os ciclos com gasto; sem pontos suficientes devolve a média. */
    public static double tendencia(List<Double> serie) {
        int n = 0;
        double sx = 0, sy = 0, sxy = 0, sxx = 0;
        for (int i = 0; i < serie.size(); i++) {
            double y = serie.get(i);
            if (y > 0) {
                n++;
                sx += i;
                sy += y;
                sxy += i * y;
                sxx += (double) i * i;
            }
        }
        if (n == 0) {
            return 0;
        }
        if (n < 3) {
            return sy / n;
        }
        double den = n * sxx - sx * sx;
        if (Math.abs(den) < 1e-9) {
            return sy / n;
        }
        double b = (n * sxy - sx * sy) / den;
        double a = (sy - b * sx) / n;
        return Math.max(0, a + b * serie.size());
    }

    /**
     * Fechamento esperado do ciclo atual: combina o ritmo até agora com a média dos ciclos anteriores
     * (compras de mercado são irregulares; nos primeiros dias o ritmo pesa pouco).
     */
    public static double fechamentoEsperado(double gastoAteAgora, int diasDecorridos, int diasDoCiclo, double mediaAnteriores) {
        if (diasDecorridos >= diasDoCiclo) {
            return gastoAteAgora;
        }
        if (diasDecorridos <= 0) {
            return Math.max(gastoAteAgora, mediaAnteriores);
        }
        double ritmo = gastoAteAgora / diasDecorridos * diasDoCiclo;
        double peso = Math.min(1.0, diasDecorridos / (double) diasDoCiclo);
        double misto = mediaAnteriores > 0 ? ritmo * peso + mediaAnteriores * (1 - peso) : ritmo;
        return Math.max(gastoAteAgora, misto);
    }
}
