package com.gestaofinanceira.invest.dominio;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Palpite da classe de um ativo da B3 a partir do código, usado só quando a operação não tem ativo cadastrado
 * nem classe informada (por exemplo, um CSV da corretora). O cadastro do ativo sempre vale mais que o palpite.
 *
 * <ul>
 *   <li>4 letras + 3, 4, 5 ou 6: ação (ON/PN);</li>
 *   <li>4 letras + 32, 33, 34, 35 ou 39: BDR;</li>
 *   <li>4 letras + 11: fundo imobiliário, exceto ETFs e Units conhecidos (lista abaixo, que não é exaustiva).</li>
 * </ul>
 * Como o final "11" também serve a ETFs e Units, o importador avisa quando assume FII.
 */
public final class ClasseDoTicker {

    private ClasseDoTicker() { }

    private static final Pattern ACAO = Pattern.compile("^[A-Z]{4}[3-6]$");
    private static final Pattern BDR = Pattern.compile("^[A-Z]{4}(32|33|34|35|39)$");
    private static final Pattern ONZE = Pattern.compile("^[A-Z]{4}11$");

    /** ETFs de renda variável mais comuns (tributação 15% sem a isenção mensal de R$ 20 mil). */
    private static final Set<String> ETFS = Set.of("BOVA11", "IVVB11", "SMAL11", "DIVO11", "FIND11", "MATB11", "ISUS11",
            "GOVE11", "XINA11", "SPXI11", "NASD11", "HASH11", "QBTC11", "ETHE11", "BOVV11", "BOVX11", "ECOO11", "GOLD11",
            "TECK11", "BBSD11", "NTNS11", "SMAC11");

    /** Units (ação e recibo juntos) que terminam em 11 e se tributam como ação. */
    private static final Set<String> UNITS = Set.of("TAEE11", "KLBN11", "SANB11", "ALUP11", "BPAC11", "SAPR11", "ENGI11",
            "IGTI11", "TIET11");

    /** Chave da classe (acoes, bdr, etf, fiis) ou texto vazio quando o código não é reconhecido. */
    public static String inferir(String ticker) {
        String t = ticker == null ? "" : ticker.trim().toUpperCase(Locale.ROOT);
        if (ACAO.matcher(t).matches() || UNITS.contains(t)) {
            return "acoes";
        }
        if (BDR.matcher(t).matches()) {
            return "bdr";
        }
        if (ETFS.contains(t)) {
            return "etf";
        }
        if (ONZE.matcher(t).matches()) {
            return "fiis";
        }
        return "";
    }

    /** True quando o palpite foi "fiis" só pelo final 11, ou seja, pode ser ETF ou Unit fora da lista. */
    public static boolean incerto(String ticker) {
        String t = ticker == null ? "" : ticker.trim().toUpperCase(Locale.ROOT);
        return ONZE.matcher(t).matches() && !ETFS.contains(t) && !UNITS.contains(t);
    }

    /** Classes que o usuário pode informar no CSV (sem acento, minúsculas). */
    public static boolean valida(String chave) {
        return chave != null && chave.matches("[a-z][a-z0-9_]{1,30}");
    }
}
