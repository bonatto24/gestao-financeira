package com.gestaofinanceira.invest.cotacao;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;

/** Fonte de preços e índices. A implementação padrão é {@link BrapiBcbFonte}; trocar de provedor é implementar esta interface. */
public interface FonteMercado {

    /** Preço em reais por código da B3 (códigos desconhecidos ficam de fora do resultado). */
    Map<String, Double> cotacoes(Collection<String> tickers) throws IOException;

    /** Preço em reais por moeda (BTC, ETH...). */
    Map<String, Double> cripto(Collection<String> moedas) throws IOException;

    Optional<Double> dolar() throws IOException;

    /** Fechamentos diários de um índice/ativo (ex.: ^BVSP) desde a data informada. */
    NavigableMap<LocalDate, Double> historico(String simbolo, LocalDate desde) throws IOException;

    /** Taxa do CDI em % ao dia (série 12 do Banco Central). */
    NavigableMap<LocalDate, Double> cdiDiario(LocalDate de, LocalDate ate) throws IOException;
}
