package com.gestaofinanceira.api;

import org.junit.jupiter.api.Test;

import com.gestaofinanceira.api.Coerce.Coercer;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A entrada da API é validada antes de tocar no banco: números em formato brasileiro, datas, cores e enums. */
class CoerceTest {

    @Test
    void numerosEmFormatoBrasileiro() {
        assertEquals(1234.56, Coerce.numeroBr("1.234,56", "x"), 1e-9);
        assertEquals(10.5, Coerce.numeroBr("R$ 10,50", "x"), 1e-9);
        assertEquals(12.3, Coerce.numeroBr(12.3, "x"), 1e-9);
        assertEquals(0.0, Coerce.numeroBr("", "x"), 1e-9);
        assertEquals(1234.57, (Double) Coerce.decimal("1234.567"), 1e-9);   // arredonda para 2 casas
    }

    @Test
    void numeroInvalidoOuInfinitoEhRecusado() {
        assertThrows(ErroApi.class, () -> Coerce.decimal("abc"));
        assertThrows(ErroApi.class, () -> Coerce.decimal("Infinity"));
        assertThrows(ErroApi.class, () -> Coerce.decimal("NaN"));
    }

    @Test
    void valoresPositivosRecusamNegativos() {
        assertEquals(5.0, (Double) Coerce.positivo("5"), 1e-9);
        assertThrows(ErroApi.class, () -> Coerce.positivo("-1"));
        assertThrows(ErroApi.class, () -> Coerce.qtd("-0,5"));
    }

    @Test
    void quantidadeAceitaOitoCasasEPrecoSeis() {
        assertEquals(0.00012345, (Double) Coerce.qtd("0,00012345"), 1e-12);
        assertEquals(38.52, (Double) Coerce.preco("38,52"), 1e-9);
    }

    @Test
    void tickerEmMaiusculasMasNomesLivresFicamComoDigitados() {
        assertEquals("PETR4", Coerce.ticker(" petr4 "));
        assertEquals("Tesouro Selic 2029", Coerce.ticker("Tesouro Selic 2029"));
        assertThrows(ErroApi.class, () -> Coerce.ticker("  "));
        assertEquals(40, ((String) Coerce.ticker("A".repeat(80))).length());
    }

    @Test
    void flagEntendeVariasFormas() {
        assertEquals(1, Coerce.flag(true));
        assertEquals(0, Coerce.flag(false));
        assertEquals(1, Coerce.flag(1));
        assertEquals(0, Coerce.flag(0));
        assertEquals(1, Coerce.flag("sim"));
        assertEquals(0, Coerce.flag("talvez"));
        assertEquals(0, Coerce.flag(null));
    }

    @Test
    void chavesEstrangeirasVaziasViramNulo() {
        assertNull(Coerce.fk(null));
        assertNull(Coerce.fk(""));
        assertNull(Coerce.fk(0));
        assertEquals(7L, Coerce.fk("7"));
        assertThrows(ErroApi.class, () -> Coerce.fk("7; DROP TABLE x"));
    }

    @Test
    void datasMesesECores() {
        assertEquals("2026-12-19", Coerce.dataIso("2026-12-19"));
        assertNull(Coerce.dataIso(""));
        assertThrows(ErroApi.class, () -> Coerce.dataIso("2026-02-30"));
        assertThrows(ErroApi.class, () -> Coerce.dataIso("19/12/2026"));
        assertThrows(ErroApi.class, () -> Coerce.dataIsoObrigatoria(null));
        assertEquals("2026-12", Coerce.ym("2026-12"));
        assertThrows(ErroApi.class, () -> Coerce.ym("2026-13"));
        assertEquals("#2744d8", Coerce.cor("#2744d8"));
        assertThrows(ErroApi.class, () -> Coerce.cor("red"));
        assertThrows(ErroApi.class, () -> Coerce.cor("#2744d8; background:url(x)"));
    }

    @Test
    void enumeradoSoAceitaOsValoresDaLista() {
        Coercer c = Coerce.enumerado("pix", "cartao");
        assertEquals("pix", c.apply("pix"));
        assertThrows(ErroApi.class, () -> c.apply("boleto"));
        assertThrows(ErroApi.class, () -> c.apply(null));
    }

    @Test
    void jsonObjetoAceitaMapaOuTextoEMaisNada() {
        assertEquals("{\"a\":1}", Coerce.jsonObjeto("{\"a\":1}"));
        assertEquals("{\"a\":1}", Coerce.jsonObjeto(Map.of("a", 1)));
        assertEquals("{}", Coerce.jsonObjeto(""));
        assertThrows(ErroApi.class, () -> Coerce.jsonObjeto(List.of(1, 2)));
        assertThrows(ErroApi.class, () -> Coerce.jsonObjeto("não é json"));
    }
}
