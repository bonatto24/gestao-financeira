package com.gestaofinanceira.invest.dominio;

import java.time.LocalDate;

/**
 * Uma operação do diário (compra ou venda) já lida do banco. {@code classe} é a chave da classe do ativo
 * (acoes, fiis, cripto, ...); {@code daytrade} só vale se o usuário marcou manualmente: a detecção automática
 * (compra e venda do mesmo ativo no mesmo dia) acontece dentro de {@link PrecoMedio}.
 */
public record Operacao(long id, LocalDate data, String ticker, String classe, String tipo,
                       double quantidade, double total, double taxas, boolean daytradeManual) {

    public boolean compra() {
        return "compra".equals(tipo);
    }

    public boolean venda() {
        return "venda".equals(tipo);
    }
}
