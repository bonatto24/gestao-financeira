package com.gestaofinanceira.invest.dominio;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchmarkTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void comparaCarteiraCdiEIbovespa() {
        var cdi = new TreeMap<LocalDate, Double>();
        cdi.put(d("2026-01-05"), 0.05);
        cdi.put(d("2026-01-06"), 0.05);
        cdi.put(d("2026-01-07"), 0.05);
        var ibov = new TreeMap<LocalDate, Double>();
        ibov.put(d("2026-01-02"), 100000.0);
        ibov.put(d("2026-02-02"), 102000.0);
        var r = Benchmark.comparar(List.of(new Benchmark.Foto(d("2026-01-02"), 10000), new Benchmark.Foto(d("2026-02-02"), 10500)),
                List.of(), cdi, ibov);
        assertEquals(5.0, r.carteiraPct(), 1e-9);
        assertEquals(0.15, r.cdiPct(), 1e-9);
        assertEquals(2.0, r.ibovPct(), 1e-9);
        assertEquals(4.85, r.carteiraVsCdi(), 1e-9);
        assertTrue(r.temCdi());
        assertTrue(r.temIbov());
    }

    @Test
    void aporteNaoContaComoRentabilidade() {
        var r = Benchmark.comparar(List.of(new Benchmark.Foto(d("2026-01-02"), 10000), new Benchmark.Foto(d("2026-02-02"), 11500)),
                List.of(new Benchmark.Fluxo(d("2026-02-02"), 1000)), new TreeMap<>(), new TreeMap<>());
        assertEquals(5.0, r.carteiraPct(), 1e-9);
        assertFalse(r.temCdi());
        assertFalse(r.temIbov());
        assertFalse(r.aviso().isEmpty());
    }

    @Test
    void semFotosSuficientesDevolveAviso() {
        var r = Benchmark.comparar(List.of(new Benchmark.Foto(d("2026-01-02"), 10000)), List.of(), null, null);
        assertTrue(r.pontos().isEmpty());
        assertFalse(r.aviso().isEmpty());
    }
}
