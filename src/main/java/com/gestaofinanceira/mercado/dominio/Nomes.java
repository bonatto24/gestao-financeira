package com.gestaofinanceira.mercado.dominio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reconhece que nomes escritos de formas diferentes são o mesmo produto ("MUCARELA FATIADA" = "mussarela fatiada").
 * Port de mercado_nomes.py (adaptado do projeto controle-mercado, do mesmo autor).
 */
public final class Nomes {

    private Nomes() { }

    private static final String[][] SINONIMOS = {
            {"\\bC/\\s*", "COM "}, {"\\bS/\\s*", "SEM "}, {"\\bSEM ACUCAR\\b", "ZERO"},
            {"\\b(PAO )?CACETINHOS?\\b", "PAO FRANCES"}, {"\\bPAOZINHOS?\\b", "PAO"}, {"\\bMUMU\\b", "DOCE DE LEITE"},
            {"\\b(FILE (DE )?)?PEITO (DE )?FRANGO\\b", "FILE FRANGO"}, {"\\bFILE (DE )?PEITO\\b(?! (DE )?PERU)", "FILE FRANGO"},
            {"\\bCENORA\\b", "CENOURA"}, {"\\bPARMESS?AO\\b", "PARMESAO"}, {"\\bCONDESADO\\b", "CONDENSADO"},
            {"\\bCHESSE\\b", "CHEESE"}, {"\\bNOSCADA\\b", "MOSCADA"}, {"\\bBORRUSIA\\b", "BORUSSIA"},
            {"\\bSALCHI?CH?AO\\b", "SALSICHAO"}, {"\\bPRADA\\b", "PRATA"}, {"\\bCATURA\\b", "CATURRA"},
            {"\\bRI[SZ]+OL[EI]S?\\b", "RISOLE"}, {"\\b(MUCARELA|MUSARELA|MOZARELA|MOZZARELLA)\\b", "MUSSARELA"},
            {"\\bCRYSTAL\\b", "CRISTAL"}, {"\\bREFRI\\b", "REFRIGERANTE"},
    };
    private static final List<Pattern> SIN_PADROES = new ArrayList<>();

    static {
        for (String[] s : SINONIMOS) {
            SIN_PADROES.add(Pattern.compile(s[0]));
        }
    }

    private static final Set<String> IGNORAR = Set.of("DE", "DO", "DA", "DOS", "DAS", "E", "EM", "PARA");
    private static final Set<String> DIFERENCIAM = Set.of("COM", "SEM", "ZERO", "INTEGRAL", "DESNATADO", "SEMIDESNATADO", "PRETO",
            "BRANCO", "CARRO", "RALADO", "TRITURADO", "CRISTAL", "REFINADO", "MACA", "ALCOOL", "PRATA", "CATURRA", "ITALIANO",
            "PAULISTA", "LONGA", "CONDENSADO", "FRANGO", "PERU", "BOVINA", "PO", "PAPEL", "TOMATE", "LEITE", "MORANGO");
    private static final Set<String> VARIACOES = Set.of("PEITO", "PEDACO", "CAIXA", "GRANDE", "MINI", "PAPEL", "BRANCO", "MORANGO",
            "RALADO", "MARACUJA", "LATA", "LONGA VIDA", "MUSSARELA", "FATIADO", "SALADETE");

    private static final Pattern PRECO_NO_NOME = Pattern.compile(
            "\\(\\s*\\d+(?:[.,]\\d+)?\\s*(?:CADA|O\\s*KG)\\s*\\)|\\(\\s*\\d{2,3}[.,]\\d{2}\\s*(?:KG)?\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAMANHO = Pattern.compile("(?<![\\w.,])(\\d+(?:[.,]\\d+)?)\\s*(KG|G|ML|L)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PALAVRAS = Pattern.compile("[A-Z0-9]+");

    public record Produto(long id, String nome) { }

    public record Apelido(String nome, long produtoId, String marca, String tamanho) { }

    public record Sugestao(long produtoId, double nota) { }

    public record Resposta(Long produtoId, String marca, String tamanho, List<Sugestao> sugestoes) { }

    public record Extraido(String nome, String tamanho) { }

    public static String semAcento(String texto) {
        String n = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFKD);
        return n.replaceAll("\\p{M}+", "");
    }

    private static String normalizarEspacos(String s) {
        return String.join(" ", s.trim().split("\\s+")).trim();
    }

    /** Chave fiel ao que foi digitado (só ignora acento, caixa e espaços extras). */
    public static String bruto(String nome) {
        return normalizarEspacos(semAcento(nome).toUpperCase(Locale.ROOT));
    }

    /** Separa do nome o preço anotado e o tamanho da embalagem: "Nata (200g)" vira ("Nata", "200 g"). */
    public static Extraido extrairTamanho(String nome) {
        String limpo = PRECO_NO_NOME.matcher(nome == null ? "" : nome).replaceAll(" ");
        Matcher m = TAMANHO.matcher(limpo);
        String tamanho = "";
        if (m.find()) {
            String un = switch (m.group(2).toLowerCase(Locale.ROOT)) {
                case "kg" -> "kg";
                case "g" -> "g";
                case "ml" -> "ml";
                default -> "L";
            };
            tamanho = m.group(1).replace('.', ',') + " " + un;
            limpo = limpo.substring(0, m.start()) + " " + limpo.substring(m.end());
        }
        limpo = limpo.replaceAll("\\(\\s*\\)", " ");
        return new Extraido(normalizarEspacos(limpo), tamanho);
    }

    /** Forma canônica usada para comparar nomes. */
    public static String chave(String nome) {
        String limpo = extrairTamanho(nome).nome();
        String t = semAcento(limpo.replaceAll("\\([^)]*\\)", " ")).toUpperCase(Locale.ROOT);
        for (int i = 0; i < SIN_PADROES.size(); i++) {
            t = SIN_PADROES.get(i).matcher(t).replaceAll(Matcher.quoteReplacement(SINONIMOS[i][1]));
        }
        List<String> palavras = new ArrayList<>();
        Matcher m = PALAVRAS.matcher(t);
        while (m.find()) {
            String p = m.group();
            if (IGNORAR.contains(p)) {
                continue;
            }
            if (p.length() > 3 && p.endsWith("S")) {
                p = p.substring(0, p.length() - 1);   // plural simples
            }
            palavras.add(p);
        }
        return String.join(" ", palavras);
    }

    // ------------------------------------------------------------------ semelhança (difflib)
    /** Razão de semelhança de Ratcliff/Obershelp, igual ao SequenceMatcher.ratio() do Python (sem "autojunk"). */
    static double ratio(String a, String b) {
        int total = a.length() + b.length();
        if (total == 0) {
            return 1.0;
        }
        return 2.0 * casados(a, 0, a.length(), b, 0, b.length()) / total;
    }

    private static int casados(String a, int alo, int ahi, String b, int blo, int bhi) {
        if (alo >= ahi || blo >= bhi) {
            return 0;
        }
        int melhorI = alo, melhorJ = blo, melhorK = 0;
        int tam = bhi - blo + 1;
        int[] anterior = new int[tam];   // anterior[j - blo + 1] = trecho comum que termina em a[i-1], b[j]
        for (int i = alo; i < ahi; i++) {
            int[] atual = new int[tam];
            for (int j = blo; j < bhi; j++) {
                if (a.charAt(i) == b.charAt(j)) {
                    int k = anterior[j - blo] + 1;
                    atual[j - blo + 1] = k;
                    if (k > melhorK) {
                        melhorK = k;
                        melhorI = i - k + 1;
                        melhorJ = j - k + 1;
                    }
                }
            }
            anterior = atual;
        }
        if (melhorK == 0) {
            return 0;
        }
        return melhorK + casados(a, alo, melhorI, b, blo, melhorJ)
                + casados(a, melhorI + melhorK, ahi, b, melhorJ + melhorK, bhi);
    }

    private static String maisParecida(String palavra, Set<String> candidatas, double corte) {
        String melhor = null;
        double melhorNota = -1;
        for (String c : candidatas) {
            double r = ratio(c, palavra);
            if (r >= corte && (r > melhorNota || (r == melhorNota && c.compareTo(melhor) > 0))) {
                melhor = c;
                melhorNota = r;
            }
        }
        return melhor;
    }

    /** 0 a 1 entre duas chaves canônicas. */
    public static double semelhanca(String a, String b) {
        if (a.equals(b)) {
            return 1.0;
        }
        Set<String> ta = new TreeSet<>(List.of(a.isEmpty() ? new String[0] : a.split(" ")));
        Set<String> tb = new TreeSet<>(List.of(b.isEmpty() ? new String[0] : b.split(" ")));
        if (ta.isEmpty() || tb.isEmpty()) {
            return 0.0;
        }
        // palavras com pequeno erro de digitação contam como iguais
        Set<String> soB = new TreeSet<>(tb);
        soB.removeAll(ta);
        Set<String> soA = new TreeSet<>(ta);
        soA.removeAll(tb);
        for (String p : soB) {
            String perto = maisParecida(p, soA, 0.84);
            if (perto != null && p.length() >= 4) {
                tb.remove(p);
                tb.add(perto);
            }
        }
        Set<String> comuns = new HashSet<>(ta);
        comuns.retainAll(tb);
        Set<String> uniao = new HashSet<>(ta);
        uniao.addAll(tb);
        double letras = ratio(String.join(" ", ta), String.join(" ", tb));
        double palavras = ((double) comuns.size() / uniao.size() + (double) comuns.size() / Math.min(ta.size(), tb.size())) / 2;
        double nota = Math.max(letras, palavras);
        Set<String> difSim = new HashSet<>(ta);
        difSim.addAll(tb);
        Set<String> inter = new HashSet<>(ta);
        inter.retainAll(tb);
        difSim.removeAll(inter);
        for (String p : difSim) {
            if (DIFERENCIAM.contains(p)) {
                nota *= 0.75;
                break;
            }
        }
        // a primeira palavra costuma dizer o que é o produto
        String pa = a.split(" ")[0];
        String pb = b.split(" ")[0];
        if (!(tb.contains(pa) || ta.contains(pb))) {
            nota *= 0.7;
        }
        return nota;
    }

    /** Só devolve {@code produtoId} quando há certeza; caso contrário, devolve sugestões. */
    public static Resposta identificar(String nome, List<Produto> produtos, List<Apelido> apelidos) {
        Extraido ex = extrairTamanho(nome);
        String tamanho = ex.tamanho();
        String k = chave(nome);
        if (k.isEmpty()) {
            return new Resposta(null, "", tamanho, List.of());
        }
        Map<String, Apelido> porBruto = new HashMap<>();
        for (Apelido a : apelidos) {
            porBruto.put(bruto(a.nome()), a);
        }
        Map<String, Long> porChaveProduto = new HashMap<>();
        for (Produto p : produtos) {
            porChaveProduto.put(chave(p.nome()), p.id());
        }
        Map<String, List<Apelido>> porChaveApelido = new LinkedHashMap<>();
        for (Apelido a : apelidos) {
            porChaveApelido.computeIfAbsent(chave(a.nome()), x -> new ArrayList<>()).add(a);
        }

        Apelido direto = porBruto.get(bruto(nome));
        if (direto != null) {
            return achou(direto.produtoId(), direto, "", tamanho);
        }
        Object[] e = exato(k, porChaveProduto, porChaveApelido);
        if (e != null) {
            return achou((Long) e[0], (Apelido) e[1], "", tamanho);
        }

        // produto conhecido + marca conhecida ("leite condensado tirol")
        Set<String> chavesVariacao = new HashSet<>();
        for (String v : VARIACOES) {
            chavesVariacao.add(chave(v));
        }
        List<String> marcas = apelidos.stream().map(Apelido::marca).filter(m -> m != null && !m.isEmpty()).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
        for (String marca : marcas) {
            String km = chave(marca);
            if (km.isEmpty() || chavesVariacao.contains(km)) {
                continue;
            }
            String sem = normalizarEspacos(Pattern.compile("(?<!\\S)" + Pattern.quote(km) + "(?!\\S)").matcher(k).replaceAll(" "));
            if (!sem.equals(k) && !sem.isEmpty()) {
                Object[] e2 = exato(sem, porChaveProduto, porChaveApelido);
                if (e2 != null) {
                    return achou((Long) e2[0], null, marca, tamanho);
                }
            }
        }

        Map<Long, Double> notas = new LinkedHashMap<>();
        for (Produto p : produtos) {
            notas.put(p.id(), semelhanca(k, chave(p.nome())));
        }
        for (Apelido a : apelidos) {
            notas.merge(a.produtoId(), semelhanca(k, chave(a.nome())), Math::max);
        }
        List<Sugestao> sug = notas.entrySet().stream().filter(x -> x.getValue() >= 0.55)
                .sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(4)
                .map(x -> new Sugestao(x.getKey(), Math.round(x.getValue() * 100.0) / 100.0)).toList();
        return new Resposta(null, "", tamanho, sug);
    }

    private static Object[] exato(String k, Map<String, Long> porChaveProduto, Map<String, List<Apelido>> porChaveApelido) {
        if (porChaveProduto.containsKey(k)) {
            return new Object[]{porChaveProduto.get(k), null};
        }
        List<Apelido> lista = porChaveApelido.getOrDefault(k, List.of());
        if (!lista.isEmpty() && lista.stream().map(Apelido::produtoId).distinct().count() == 1) {
            return new Object[]{lista.get(0).produtoId(), lista.get(0)};
        }
        return null;
    }

    private static Resposta achou(long produtoId, Apelido apelido, String marca, String tamanho) {
        String m = !marca.isEmpty() ? marca : (apelido == null || apelido.marca() == null ? "" : apelido.marca());
        String t = !tamanho.isEmpty() ? tamanho : (apelido == null || apelido.tamanho() == null ? "" : apelido.tamanho());
        return new Resposta(produtoId, m, t, List.of());
    }
}
