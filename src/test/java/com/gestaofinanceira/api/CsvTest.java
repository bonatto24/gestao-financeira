package com.gestaofinanceira.api;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CSV para o Excel brasileiro e proteção contra injeção de fórmulas. */
class CsvTest {

    @Test
    void numerosComVirgulaEInteirosSemDecimais() {
        assertEquals("12", Csv.cel(12.0));
        assertEquals("12,5", Csv.cel(12.5));
        assertEquals("0,333333", Csv.cel(1.0 / 3));
        assertEquals("", Csv.cel(null));
    }

    @Test
    void textoComSeparadorOuAspasFicaEntreAspas() {
        assertEquals("\"a;b\"", Csv.cel("a;b"));
        assertEquals("\"ele disse \"\"oi\"\"\"", Csv.cel("ele disse \"oi\""));
        assertEquals("\"linha1\nlinha2\"", Csv.cel("linha1\nlinha2"));
    }

    @Test
    void formulasSaoNeutralizadas() {
        for (String perigoso : List.of("=1+1", "+cmd", "-2+3", "@SUM(A1)", "\tx", "\rx")) {
            assertTrue(Csv.cel(perigoso).startsWith("'") || Csv.cel(perigoso).startsWith("\"'"), perigoso);
        }
        assertEquals("texto normal", Csv.cel("texto normal"));
    }

    @Test
    void arquivoTemBomUtf8EQuebraDeLinhaDoWindows() {
        Csv csv = new Csv().linha("Data", "Valor").linhaDeMapa(Map.of("a", "x", "b", 2.5), List.of("a", "b"));
        Arquivo a = csv.arquivo("teste.csv");
        assertEquals("text/csv; charset=UTF-8", a.tipo());
        String texto = new String(a.dados(), StandardCharsets.UTF_8);
        assertTrue(texto.startsWith("\uFEFF"));
        assertEquals("\uFEFFData;Valor\r\nx;2,5\r\n", texto);
    }
}
