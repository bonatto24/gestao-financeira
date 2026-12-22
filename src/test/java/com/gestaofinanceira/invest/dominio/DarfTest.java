package com.gestaofinanceira.invest.dominio;

import com.gestaofinanceira.invest.dominio.PrecoMedio.Venda;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DarfTest {

    private static final Darf.Regras R = Darf.Regras.padrao(20000, 35000);

    private static Venda v(String data, String classe, double bruto, double resultado, boolean dt) {
        return new Venda(1, LocalDate.parse(data), "XXXX3", classe, 10, bruto, resultado, dt, true);
    }

    private static Darf.Mes mes(List<Darf.Mes> l, String comp) {
        return l.stream().filter(m -> m.competencia().equals(comp)).findFirst().orElseThrow();
    }

    @Test
    void acoesAteVinteMilNaoPagamImposto() {
        var meses = Darf.apurar(List.of(v("2026-03-10", "acoes", 15000, 2000, false)), Map.of(), R);
        assertEquals(0, mes(meses, "2026-03").darfAPagar(), 1e-9);
        assertEquals(2000, mes(meses, "2026-03").linhas().get(0).ganhoIsento(), 1e-9);
    }

    @Test
    void observacaoDaIsencaoSaiEmPortugues() {
        var meses = Darf.apurar(List.of(v("2026-03-10", "acoes", 15000.5, 2000, false)), Map.of(), R);
        String obs = mes(meses, "2026-03").linhas().get(0).observacao();
        assertTrue(obs.contains("R$ 15.000,50") && obs.contains("R$ 20.000,00"), obs);
    }

    @Test
    void acoesAcimaDeVinteMilPagamQuinzePorCentoDoGanhoTodo() {
        var meses = Darf.apurar(List.of(v("2026-03-10", "acoes", 25000, 3000, false)), Map.of(), R);
        var m = mes(meses, "2026-03");
        assertEquals(450, m.impostoBruto(), 1e-9);
        assertEquals(1.25, m.irrf(), 1e-9);
        assertEquals(448.75, m.darfAPagar(), 1e-9);
        assertEquals("6015", m.codigo());
        assertEquals("2026-04-30", m.vencimento());
    }

    @Test
    void prejuizoDoMesEhCompensadoNosMesesSeguintes() {
        var meses = Darf.apurar(List.of(
                v("2026-01-10", "acoes", 30000, -1000, false),
                v("2026-02-10", "acoes", 30000, 3000, false)), Map.of(), R);
        assertEquals(0, mes(meses, "2026-01").darfAPagar(), 1e-9);
        assertEquals(1000, mes(meses, "2026-01").linhas().get(0).prejuizoAcumulado(), 1e-9);
        var fev = mes(meses, "2026-02");
        assertEquals(1000, fev.linhas().get(0).prejuizoUsado(), 1e-9);
        assertEquals(2000, fev.linhas().get(0).baseCalculo(), 1e-9);
        assertEquals(300, fev.impostoBruto(), 1e-9);
        assertEquals(298.5, fev.darfAPagar(), 1e-9);
    }

    @Test
    void dayTradePagaVintePorCentoSemIsencaoENaoCompensaComSwing() {
        var meses = Darf.apurar(List.of(
                v("2026-05-04", "acoes", 5000, -500, false),
                v("2026-05-05", "acoes", 1000, 1000, true)), Map.of(), R);
        var m = mes(meses, "2026-05");
        assertEquals(200, m.impostoBruto(), 1e-9);
        // IRRF: 1% do ganho do day trade (10,00) + 0,005% da venda comum de R$ 5.000 (0,25)
        assertEquals(10.25, m.irrf(), 1e-9);
        assertEquals(189.75, m.darfAPagar(), 1e-9);
    }

    @Test
    void fiiPagaVintePorCentoSemIsencao() {
        var meses = Darf.apurar(List.of(v("2026-06-10", "fiis", 5000, 500, false)), Map.of(), R);
        var m = mes(meses, "2026-06");
        assertEquals(100, m.impostoBruto(), 1e-9);
        assertEquals(99.75, m.darfAPagar(), 1e-9);
    }

    @Test
    void darfAbaixoDeDezReaisAcumulaParaOMesSeguinte() {
        var meses = Darf.apurar(List.of(
                v("2026-06-10", "fiis", 1000, 20, false),
                v("2026-07-10", "fiis", 1000, 30, false)), Map.of(), R);
        var jun = mes(meses, "2026-06");
        assertTrue(jun.acumulouParaDepois());
        assertEquals(0, jun.darfAPagar(), 1e-9);
        var jul = mes(meses, "2026-07");
        // 20*0.2-0.05 = 3.95 ; 30*0.2-0.05 = 5.95 ; total 9.90 < 10 -> continua acumulando
        assertTrue(jul.acumulouParaDepois());
        assertEquals(9.9, jul.darfCalculado() + jul.acumuladoDeMesesAnteriores(), 1e-9);
    }

    @Test
    void criptoIsentaAteTrintaECincoMilEProgressivaDepois() {
        var isento = Darf.apurar(List.of(v("2026-08-10", "cripto", 30000, 5000, false)), Map.of(), R);
        assertEquals(0, mes(isento, "2026-08").darfCripto(), 1e-9);
        var tributado = Darf.apurar(List.of(v("2026-08-10", "cripto", 40000, 5000, false)), Map.of(), R);
        assertEquals(750, mes(tributado, "2026-08").darfCripto(), 1e-9);
        assertEquals(925000, Darf.impostoCripto(6_000_000), 1e-6);
    }

    @Test
    void ativosNoExteriorFicamForaDoDarfMensal() {
        var meses = Darf.apurar(List.of(v("2026-09-10", "acoes_eua", 50000, 8000, false)), Map.of(), R);
        var m = mes(meses, "2026-09");
        assertEquals(0, m.darfAPagar(), 1e-9);
        assertEquals(8000, m.ganhoExterior(), 1e-9);
    }

    @Test
    void renderFixaEFundosNaoEntramNoCalculo() {
        var meses = Darf.apurar(List.of(v("2026-09-10", "renda_fixa", 50000, 8000, false)), Map.of(), R);
        assertTrue(meses.isEmpty());
    }

    @Test
    void vencimentoEhOUltimoDiaUtilDoMesSeguinte() {
        // fev/2026 termina num sábado (28) -> sexta 27
        var meses = Darf.apurar(List.of(v("2026-01-12", "fiis", 5000, 500, false)), Map.of(), R);
        assertEquals("2026-02-27", mes(meses, "2026-01").vencimento());
        var nov = Darf.apurar(List.of(v("2026-10-12", "fiis", 5000, 500, false)), Map.of(), R);
        assertEquals("2026-11-30", mes(nov, "2026-10").vencimento());
    }

    @Test
    void mapeamentoDeClassesPorChave() {
        assertEquals(Darf.Grupo.ACAO, Darf.grupoDaClasse("acoes"));
        assertEquals(Darf.Grupo.FII, Darf.grupoDaClasse("fiis"));
        assertEquals(Darf.Grupo.CRIPTO, Darf.grupoDaClasse("cripto"));
        assertEquals(Darf.Grupo.EXTERIOR, Darf.grupoDaClasse("fii_eua"));
        assertEquals(Darf.Grupo.ETF_BDR, Darf.grupoDaClasse("etf"));
        assertEquals(Darf.Grupo.FORA, Darf.grupoDaClasse("renda_fixa"));
        assertEquals(Darf.Grupo.FORA, Darf.grupoDaClasse(""));
    }

    @Test
    void feriadosMoveisDe2026() {
        assertEquals(LocalDate.parse("2026-04-05"), DiasUteis.pascoa(2026));
        assertEquals(LocalDate.parse("2025-04-20"), DiasUteis.pascoa(2025));
        assertEquals(LocalDate.parse("2024-03-31"), DiasUteis.pascoa(2024));
        assertFalse(DiasUteis.util(LocalDate.parse("2026-04-03")));   // Sexta-feira Santa
        assertFalse(DiasUteis.util(LocalDate.parse("2026-02-17")));   // Carnaval
        assertEquals(LocalDate.parse("2026-12-31"), DiasUteis.ultimoDiaUtil(YearMonth.of(2026, 12)));
    }
}
