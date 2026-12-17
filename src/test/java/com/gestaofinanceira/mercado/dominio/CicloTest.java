package com.gestaofinanceira.mercado.dominio;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CicloTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void diaUmEhOMesDeCalendario() {
        var c = Ciclo.de(2026, 2, 1, true);
        assertEquals(d("2026-02-01"), c.inicio());
        assertEquals(d("2026-02-28"), c.fim());
        assertEquals(28, c.dias());
        assertEquals(YearMonth.of(2026, 3), Ciclo.cicloDe(d("2026-03-31"), 1, true));
    }

    @Test
    void cicloDe20a19NomeadoPeloMesEmQueTermina() {
        var c = Ciclo.de(2026, 12, 20, true);
        assertEquals(d("2026-11-20"), c.inicio());
        assertEquals(d("2026-12-19"), c.fim());
        assertEquals("20/11 a 19/12", Ciclo.rotulo(c));
        assertEquals(YearMonth.of(2026, 12), Ciclo.cicloDe(d("2026-11-25"), 20, true));
        assertEquals(YearMonth.of(2026, 12), Ciclo.cicloDe(d("2026-12-19"), 20, true));
        assertEquals(YearMonth.of(2027, 1), Ciclo.cicloDe(d("2026-12-20"), 20, true));
    }

    @Test
    void cicloNomeadoPeloMesEmQueComeca() {
        var c = Ciclo.de(2026, 11, 20, false);
        assertEquals(d("2026-11-20"), c.inicio());
        assertEquals(d("2026-12-19"), c.fim());
        assertEquals(YearMonth.of(2026, 11), Ciclo.cicloDe(d("2026-12-05"), 20, false));
        assertEquals(YearMonth.of(2026, 12), Ciclo.cicloDe(d("2026-12-20"), 20, false));
    }

    @Test
    void cicloCruzaOAnoEContemAsDatasDoIntervalo() {
        var c = Ciclo.de(2027, 1, 20, true);
        assertEquals(d("2026-12-20"), c.inicio());
        assertEquals(d("2027-01-19"), c.fim());
        assertTrue(c.contem(d("2026-12-31")));
        assertFalse(c.contem(d("2027-01-20")));
        assertEquals(31, c.dias());
    }

    @Test
    void diaInicialInvalidoEhLimitadoA28() {
        assertEquals(28, Ciclo.diaValido(31));
        assertEquals(1, Ciclo.diaValido(0));
    }

    @Test
    void todaDataPertenceAoCicloCujoIntervaloAContem() {
        for (int dia : new int[]{1, 5, 20, 28}) {
            for (boolean pelo : new boolean[]{true, false}) {
                LocalDate x = d("2026-01-01");
                while (x.isBefore(d("2027-02-01"))) {
                    var ym = Ciclo.cicloDe(x, dia, pelo);
                    assertTrue(Ciclo.de(ym, dia, pelo).contem(x));
                    x = x.plusDays(1);
                }
            }
        }
    }
}
