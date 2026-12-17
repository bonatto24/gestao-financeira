package com.gestaofinanceira.invest.cotacao;

import java.io.IOException;
import java.util.Map;

/** Cliente HTTP mínimo (GET), isolado numa interface para que os testes usem respostas simuladas e não a internet. */
public interface Http {

    String get(String url, Map<String, String> cabecalhos) throws IOException;
}
