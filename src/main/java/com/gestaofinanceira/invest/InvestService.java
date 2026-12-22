package com.gestaofinanceira.invest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.api.Req;
import com.gestaofinanceira.fin.Db;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

import static com.gestaofinanceira.fin.M.*;

/**
 * Investimentos: carteira por classe, rebalanceamento por aporte, indicadores, projeções e operações.
 * Port fiel de invest.py. Os números são ferramentas de planejamento, não recomendação de investimento.
 */
@Service
public class InvestService {

    /** chave, nome, % ideal, retorno a.a., volatilidade a.a., modo, por_valor, fracionável, cor */
    static final Object[][] CLASSES_PADRAO = {
            {"renda_fixa", "Renda fixa", 40.0, 10.5, 3.0, "percentual", 1, 0, "#0b8f8f"},
            {"acoes", "Ações", 20.0, 12.5, 24.0, "nota", 0, 0, "#2b3fd0"},
            {"fiis", "Fundos imobiliários", 15.0, 11.5, 14.0, "nota", 0, 0, "#d9822b"},
            {"acoes_eua", "Ações EUA", 15.0, 12.0, 20.0, "nota", 0, 0, "#6a4fd1"},
            {"fii_eua", "FIIs EUA", 0.0, 10.0, 20.0, "nota", 0, 0, "#c2417c"},
            {"cripto", "Criptomoedas", 5.0, 10.0, 70.0, "nota", 0, 1, "#d4a017"},
            {"fundos", "Fundos", 5.0, 10.0, 5.0, "percentual", 1, 0, "#1f9d63"},
    };
    static final int[] HORIZONTES = {1, 3, 5, 10, 15, 20, 30};
    static final String[] CEN_NOMES = {"pessimista", "base", "otimista"};
    static final int[] CEN_K = {-1, 0, 1};
    static final int DIAS_PRECO_VELHO = 30;
    private static final Pattern TICKER_SEP = Pattern.compile("[;\\t ]+");

    private final Db db;
    private final Clock clock;
    private final ObjectMapper json;

    public InvestService(Db db, Clock clock, ObjectMapper json) {
        this.db = db;
        this.clock = clock;
        this.json = json;
    }

    public LocalDate hoje() {
        return LocalDate.now(clock);
    }

    // ------------------------------------------------------------------- preparo
    /** Cria a configuração e as classes padrão na primeira vez que a pessoa usa Investimentos. */
    public void garantir(long pid) {
        if (!db.existe("SELECT 1 FROM invest_config WHERE pessoa_id=?", pid)) {
            db.exec("INSERT INTO invest_config (pessoa_id) VALUES (?)", pid);
        }
        if (!db.existe("SELECT 1 FROM invest_classes WHERE pessoa_id=?", pid)) {
            int ordem = 0;
            for (Object[] c : CLASSES_PADRAO) {
                db.exec("INSERT INTO invest_classes (pessoa_id, chave, nome, pct_ideal, retorno, volatilidade, modo, por_valor, fracionavel, cor, ordem) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?)", pid, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], ordem++);
            }
        }
    }

    public Map<String, Object> config(long pid) {
        garantir(pid);
        return db.row("SELECT * FROM invest_config WHERE pessoa_id=?", pid);
    }

    /** Limite de ativos do plano (somando todas as pessoas da conta). */
    public void checarLimiteAtivos(Req q, long pid) {
        int max = q.plano.maxAtivos();
        if (max == Integer.MAX_VALUE) {
            return;
        }
        long n = db.count("SELECT COUNT(*) FROM invest_ativos a JOIN pessoas p ON p.id=a.pessoa_id WHERE p.conta_id=?", q.contaId);
        if (n >= max) {
            throw new ErroApi("O plano " + q.plano.rotulo() + " permite até " + max
                    + " ativos na carteira. Faça upgrade em Conta → Assinatura para cadastrar mais.", 402);
        }
    }

    private static double fx(Map<String, Object> cfg, Map<String, Object> ativo) {
        return "USD".equals(s(ativo, "moeda")) ? d(cfg, "cambio") : 1.0;
    }

    private static Double rr(Double v, int n) {
        return v == null ? null : r(v, n);
    }

    private static Double rr(Double v) {
        return rr(v, 2);
    }

    static String br(double v, int casas) {
        String s = String.format(Locale.US, "%,." + casas + "f", v);
        return s.replace(",", "§").replace(".", ",").replace("§", ".");
    }

    /** Valor da carteira para o Patrimônio: ativos (a mercado) + caixa aguardando alocação. */
    public Map<String, Object> valorCarteira(long pid) {
        Map<String, Object> cfg = db.row("SELECT cambio FROM invest_config WHERE pessoa_id=?", pid);
        double cambio = cfg == null ? 5.5 : d(cfg, "cambio");
        double ativos = 0;
        for (Map<String, Object> a : db.rows("SELECT quantidade, preco_atual, moeda FROM invest_ativos WHERE pessoa_id=?", pid)) {
            ativos += d(a, "quantidade") * d(a, "preco_atual") * ("USD".equals(s(a, "moeda")) ? cambio : 1.0);
        }
        double caixa = 0;
        for (Map<String, Object> c : db.rows("SELECT valor FROM invest_caixa WHERE pessoa_id=?", pid)) {
            caixa += d(c, "valor");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ativos", r2(ativos));
        out.put("caixa", r2(caixa));
        out.put("total", r2(ativos + caixa));
        return out;
    }

    // --------------------------------------------------------------- leitura geral
    private static Integer dias(String dataIso, LocalDate hoje) {
        if (dataIso == null || dataIso.length() < 10) {
            return null;
        }
        try {
            return (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(dataIso.substring(0, 10)), hoje);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** Peso-alvo de cada ativo dentro da classe (somam 1). Só ativos na carteira têm peso. */
    static Map<Long, Double> pesosDaClasse(Map<String, Object> cl, List<Map<String, Object>> ativos) {
        String campo = "percentual".equals(s(cl, "modo")) ? "pct_alvo" : "nota";
        double soma = 0;
        for (Map<String, Object> a : ativos) {
            if ("carteira".equals(s(a, "status"))) {
                soma += Math.max(0.0, d(a, campo));
            }
        }
        Map<Long, Double> out = new LinkedHashMap<>();
        if (soma <= 0) {
            return out;
        }
        for (Map<String, Object> a : ativos) {
            if ("carteira".equals(s(a, "status")) && d(a, campo) > 0) {
                out.put(l(a, "id"), Math.max(0.0, d(a, campo)) / soma);
            }
        }
        return out;
    }

    /** Divide o aporte só entre as classes abaixo do alvo (sem vender nada). */
    static void alocarAporte(List<Map<String, Object>> classes, double aporte) {
        for (Map<String, Object> c : classes) {
            c.put("aporte_sugerido", 0.0);
        }
        if (aporte <= 0 || classes.isEmpty()) {
            return;
        }
        double[] deficits = classes.stream().mapToDouble(c -> Math.max(0.0, d(c, "falta"))).toArray();
        double soma = java.util.Arrays.stream(deficits).sum();
        if (soma <= 0) {   // tudo acima do alvo: segue as proporções ideais
            deficits = classes.stream().mapToDouble(c -> d(c, "pct_ideal")).toArray();
            soma = java.util.Arrays.stream(deficits).sum();
            if (soma <= 0) {
                return;
            }
        }
        for (int i = 0; i < classes.size(); i++) {
            classes.get(i).put("aporte_sugerido", aporte * deficits[i] / soma);
        }
    }

    /** Distribui a verba da classe entre os ativos. Devolve a sobra (arredondamento de lote). */
    static double comprarNaClasse(Map<String, Object> cl, List<Map<String, Object>> ativosCalc, Map<Long, Double> pesos,
                                  double valorClasse, double verba) {
        for (Map<String, Object> a : ativosCalc) {
            double w = pesos.getOrDefault(l(a, "id"), 0.0);
            a.put("peso_alvo", r(w * 100, 2));
            a.put("valor_alvo", w * (valorClasse + verba));
            a.put("falta", d(a, "valor_alvo") - d(a, "valor"));
            a.put("comprar_valor", 0.0);
            a.put("comprar_qtd", 0.0);
        }
        if (verba <= 0) {
            return 0.0;
        }
        List<Map<String, Object>> cand = new ArrayList<>();
        for (Map<String, Object> a : ativosCalc) {
            if (pesos.containsKey(l(a, "id")) && d(a, "falta") > 0) {
                cand.add(a);
            }
        }
        double soma = cand.stream().mapToDouble(a -> d(a, "falta")).sum();
        if (soma <= 0) {
            return verba;
        }
        boolean porValor = b(cl, "por_valor");
        boolean fracionavel = b(cl, "fracionavel");
        double gasto = 0;
        for (Map<String, Object> a : cand) {
            double alvoCompra = verba * d(a, "falta") / soma;
            if (porValor) {
                a.put("comprar_valor", alvoCompra);
                gasto += alvoCompra;
                continue;
            }
            double p = d(a, "preco_brl");
            if (p <= 0) {
                continue;   // sem cotação não dá para sugerir quantidade
            }
            double q = fracionavel ? Math.floor(alvoCompra / p * 1e8) / 1e8 : Math.floor(alvoCompra / p + 1e-9);
            a.put("comprar_qtd", q);
            a.put("comprar_valor", q * p);
            gasto += q * p;
        }
        double sobra = verba - gasto;
        if (!porValor && !fracionavel) {
            // usa a sobra comprando mais uma unidade do ativo mais defasado que ainda cabe
            for (int n = 0; n < 2000; n++) {
                final double s = sobra;
                Map<String, Object> melhor = null;
                for (Map<String, Object> a : cand) {
                    double p = d(a, "preco_brl");
                    if (p > 0 && p <= s + 1e-9 && d(a, "falta") - d(a, "comprar_valor") > 0
                            && (melhor == null || d(a, "falta") - d(a, "comprar_valor") > d(melhor, "falta") - d(melhor, "comprar_valor"))) {
                        melhor = a;
                    }
                }
                if (melhor == null) {
                    break;
                }
                melhor.put("comprar_qtd", d(melhor, "comprar_qtd") + 1);
                melhor.put("comprar_valor", d(melhor, "comprar_valor") + d(melhor, "preco_brl"));
                sobra -= d(melhor, "preco_brl");
            }
        }
        return Math.max(0.0, sobra);
    }

    private Map<String, Map<?, Double>> proventos12m(long pid, LocalDate hoje) {
        String desde = hoje.minusDays(365).toString();
        Map<Long, Double> porAtivo = new HashMap<>();
        Map<String, Double> porTicker = new HashMap<>();
        List<Map<String, Object>> linhas = new ArrayList<>(db.rows(
                "SELECT ativo_id, ticker, SUM(total) AS t FROM invest_ops WHERE pessoa_id=? AND tipo='provento' AND data>=? GROUP BY ativo_id, ticker",
                pid, desde));
        linhas.addAll(db.rows("SELECT ativo_id, ticker, SUM(total) AS t FROM invest_proventos WHERE pessoa_id=? AND status='pago' "
                + "AND data_pagamento>=? AND data_pagamento<=? GROUP BY ativo_id, ticker", pid, desde, hoje.toString()));
        for (Map<String, Object> r : linhas) {
            Long ativo = idOuNull(r, "ativo_id");
            if (ativo != null) {
                porAtivo.merge(ativo, d(r, "t"), Double::sum);
            } else {
                porTicker.merge(s(r, "ticker").toUpperCase(Locale.ROOT), d(r, "t"), Double::sum);
            }
        }
        Map<String, Map<?, Double>> out = new HashMap<>();
        out.put("ativo", porAtivo);
        out.put("ticker", porTicker);
        return out;
    }

    public Map<String, Object> resumo(long pid, Double aporteParam) {
        LocalDate hoje = hoje();
        Map<String, Object> cfg = config(pid);
        double aporte = aporteParam == null ? d(cfg, "aporte") : aporteParam;
        List<Map<String, Object>> classesDb = db.rows("SELECT * FROM invest_classes WHERE pessoa_id=? ORDER BY ordem, id", pid);
        List<Map<String, Object>> ativosDb = db.rows("SELECT * FROM invest_ativos WHERE pessoa_id=? ORDER BY ordem, id", pid);
        Map<String, Map<?, Double>> prov = proventos12m(pid, hoje);

        Map<Long, List<Map<String, Object>>> porClasse = new LinkedHashMap<>();
        for (Map<String, Object> c : classesDb) {
            porClasse.put(l(c, "id"), new ArrayList<>());
        }
        for (Map<String, Object> a : ativosDb) {
            porClasse.computeIfAbsent(l(a, "classe_id"), k -> new ArrayList<>()).add(a);
        }

        // 1) valores
        List<Map<String, Object>> classes = new ArrayList<>();
        Map<Long, List<Map<String, Object>>> calcPorClasse = new LinkedHashMap<>();
        for (Map<String, Object> cl : classesDb) {
            List<Map<String, Object>> lista = new ArrayList<>();
            for (Map<String, Object> a : porClasse.get(l(cl, "id"))) {
                double f = fx(cfg, a);
                double valor = d(a, "quantidade") * d(a, "preco_atual") * f;
                Double custo = d(a, "preco_medio") > 0 ? d(a, "quantidade") * d(a, "preco_medio") * f : null;
                Map<String, Object> x = new LinkedHashMap<>(a);
                x.put("valor", valor);
                x.put("preco_brl", d(a, "preco_atual") * f);
                x.put("custo", custo);
                x.put("resultado", custo != null ? valor - custo : null);
                x.put("resultado_pct", custo != null && custo != 0 ? (valor / custo - 1) * 100 : null);
                lista.add(x);
            }
            calcPorClasse.put(l(cl, "id"), lista);
            double valorCl = lista.stream().mapToDouble(x -> d(x, "valor")).sum();
            double custoSoma = 0, valorComCusto = 0;
            for (Map<String, Object> x : lista) {
                if (x.get("custo") != null && d(x, "quantidade") > 0) {
                    custoSoma += d(x, "custo");
                    valorComCusto += d(x, "valor");
                }
            }
            Map<String, Object> c = new LinkedHashMap<>(cl);
            c.put("valor", valorCl);
            c.put("custo", custoSoma);
            c.put("valor_com_custo", valorComCusto);
            classes.add(c);
        }

        double patrimonio = classes.stream().mapToDouble(c -> d(c, "valor")).sum();
        double somaIdeal = classes.stream().mapToDouble(c -> d(c, "pct_ideal")).sum();
        double base = patrimonio + Math.max(0.0, aporte);

        // 2) alvos por classe e divisão do aporte
        for (Map<String, Object> c : classes) {
            c.put("pct_atual", patrimonio > 0 ? d(c, "valor") / patrimonio * 100 : 0.0);
            c.put("valor_ideal", d(c, "pct_ideal") / 100 * base);
            c.put("falta", d(c, "valor_ideal") - d(c, "valor"));
            c.put("excesso", Math.max(0.0, d(c, "valor") - d(c, "valor_ideal")));
            c.put("desvio_pp", patrimonio > 0 ? d(c, "pct_atual") - d(c, "pct_ideal") : 0.0);
            c.put("fora_banda", patrimonio > 0 && Math.abs(d(c, "desvio_pp")) > d(cfg, "banda_pp"));
        }
        alocarAporte(classes, Math.max(0.0, aporte));

        // 3) dentro de cada classe
        List<Map<String, Object>> vender = new ArrayList<>();
        double sobraTotal = 0;
        for (Map<String, Object> c : classes) {
            long cid = l(c, "id");
            List<Map<String, Object>> lista = calcPorClasse.get(cid);
            Map<String, Object> cl = classesDb.stream().filter(x -> l(x, "id") == cid).findFirst().orElseThrow();
            Map<Long, Double> pesos = pesosDaClasse(cl, porClasse.get(cid));
            double sobra = comprarNaClasse(cl, lista, pesos, d(c, "valor"), d(c, "aporte_sugerido"));
            c.put("aporte_sobra", sobra);
            sobraTotal += sobra;
            c.put("sem_pesos", pesos.isEmpty() && lista.stream().anyMatch(a -> "carteira".equals(s(a, "status"))));
            for (Map<String, Object> a : lista) {
                boolean porValor = b(cl, "por_valor");
                a.put("por_valor", porValor);
                boolean temPosicao = porValor ? d(a, "valor") > 0 : d(a, "quantidade") > 0;
                a.put("tem_posicao", temPosicao);
                a.put("pct_classe", d(c, "valor") > 0 ? d(a, "valor") / d(c, "valor") * 100 : 0.0);
                a.put("pct_patrimonio", patrimonio > 0 ? d(a, "valor") / patrimonio * 100 : 0.0);
                boolean semAlvo = !pesos.containsKey(l(a, "id"));
                String st = s(a, "status");
                boolean sair = temPosicao && ("sair".equals(st) || "descartada".equals(st) || ("carteira".equals(st) && semAlvo));
                if (sair) {
                    String motivo = "sair".equals(st) ? "marcado para sair da carteira"
                            : "descartada".equals(st) ? "descartado" : "peso-alvo zero";
                    Map<String, Object> v = new LinkedHashMap<>();
                    v.put("ativo_id", a.get("id"));
                    v.put("ticker", a.get("ticker"));
                    v.put("classe", c.get("nome"));
                    v.put("quantidade", a.get("quantidade"));
                    v.put("valor", r2(d(a, "valor")));
                    v.put("motivo", motivo);
                    vender.add(v);
                }
                a.put("vender", sair);
                indicadores(a, cfg, prov, hoje);
            }
            c.put("ativos", lista);
        }

        // 4) totais e alertas
        double custoT = classes.stream().mapToDouble(c -> d(c, "custo")).sum();
        double valorC = classes.stream().mapToDouble(c -> d(c, "valor_com_custo")).sum();
        List<Map<String, Object>> todos = new ArrayList<>();
        for (Map<String, Object> c : classes) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> ats = (List<Map<String, Object>>) c.get("ativos");
            todos.addAll(ats);
        }
        double rendaAnual = todos.stream().mapToDouble(a -> a.get("renda_estimada") == null ? 0 : d(a, "renda_estimada")).sum();
        double prov12 = prov.get("ativo").values().stream().mapToDouble(Double::doubleValue).sum()
                + prov.get("ticker").values().stream().mapToDouble(Double::doubleValue).sum();
        List<Map<String, Object>> caixa = db.rows("SELECT * FROM invest_caixa WHERE pessoa_id=? ORDER BY ordem, id", pid);
        List<Map<String, Object>> notas = db.rows("SELECT * FROM invest_notas WHERE pessoa_id=? ORDER BY feito, ordem, id", pid);
        List<Map<String, Object>> movs = db.rows("SELECT * FROM invest_movs WHERE pessoa_id=? ORDER BY ordem, id", pid);
        double movsPend = movs.stream().filter(m -> !b(m, "feito")).mapToDouble(m -> d(m, "valor")).sum();
        Map<String, Object> conc = concentracao(todos, patrimonio);
        Map<String, Object> totais = new LinkedHashMap<>();
        totais.put("patrimonio", r2(patrimonio));
        totais.put("aporte", r2(aporte));
        totais.put("patrimonio_com_aporte", r2(base));
        totais.put("custo", r2(custoT));
        totais.put("resultado", custoT != 0 ? r2(valorC - custoT) : null);
        totais.put("resultado_pct", custoT != 0 ? r2((valorC / custoT - 1) * 100) : null);
        totais.put("cobertura_custo_pct", patrimonio != 0 ? r(valorC / patrimonio * 100, 1) : 0.0);
        totais.put("soma_pct_ideal", r2(somaIdeal));
        totais.put("proventos_12m", r2(prov12));
        totais.put("renda_estimada_anual", r2(rendaAnual));
        totais.put("renda_estimada_mensal", r2(rendaAnual / 12));
        totais.put("dy_carteira", patrimonio != 0 ? r2(rendaAnual / patrimonio * 100) : 0.0);
        totais.put("caixa_total", r2(caixa.stream().mapToDouble(x -> d(x, "valor")).sum()));
        totais.put("movimentos_pendentes", r2(movsPend));
        totais.put("aporte_nao_usado", r2(sobraTotal));
        totais.put("aporte_para_reequilibrar", r2(aporteParaReequilibrar(classes)));
        totais.put("liberado_vendas", r2(vender.stream().mapToDouble(v -> d(v, "valor")).sum()));
        totais.put("retorno_esperado", r2(retornoCarteira(classes, patrimonio)));
        totais.put("volatilidade", r2(volatilidadeCarteira(classes, patrimonio, d(cfg, "correlacao"))));
        List<Map<String, Object>> alertas = alertas(classes, todos, cfg, totais, hoje);
        for (Map<String, Object> c : classes) {
            for (String k : List.of("valor", "custo", "valor_com_custo", "valor_ideal", "falta", "aporte_sugerido", "aporte_sobra", "excesso")) {
                c.put(k, r2(d(c, k)));
            }
            c.put("pct_atual", r(d(c, "pct_atual"), 2));
            c.put("desvio_pp", r(d(c, "desvio_pp"), 2));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> ats = (List<Map<String, Object>>) c.get("ativos");
            for (Map<String, Object> a : ats) {
                a.put("comprar_qtd", r(d(a, "comprar_qtd"), 8));
                for (String k : List.of("valor", "valor_alvo", "falta", "comprar_valor", "custo", "resultado", "preco_brl",
                        "renda_estimada", "bazin", "graham", "proventos_12m")) {
                    if (a.containsKey(k) && a.get(k) != null) {
                        a.put(k, r2(d(a, k)));
                    }
                }
                for (String k : List.of("pct_classe", "pct_patrimonio", "resultado_pct", "dy", "yoc", "margem_bazin", "margem_graham")) {
                    if (a.containsKey(k) && a.get(k) != null) {
                        a.put(k, r(d(a, k), 2));
                    }
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("config", cfg);
        out.put("classes", classes);
        out.put("totais", totais);
        out.put("alertas", alertas);
        out.put("vender", vender);
        out.put("concentracao", conc);
        out.put("caixa", caixa);
        out.put("movimentos", movs);
        out.put("notas", notas);
        return out;
    }

    /** DY, yield on cost, preço teto de Bazin e preço justo de Graham. */
    @SuppressWarnings("unchecked")
    private void indicadores(Map<String, Object> a, Map<String, Object> cfg, Map<String, Map<?, Double>> prov, LocalDate hoje) {
        double f = fx(cfg, a);
        double preco = d(a, "preco_atual");
        double p12 = ((Map<Long, Double>) prov.get("ativo")).getOrDefault(l(a, "id"), 0.0)
                + ((Map<String, Double>) prov.get("ticker")).getOrDefault(s(a, "ticker").toUpperCase(Locale.ROOT), 0.0);
        a.put("proventos_12m", p12);
        double div = d(a, "dividendo_12m");
        String origem = "informado";
        if (div <= 0 && p12 > 0 && d(a, "quantidade") > 0) {
            div = p12 / d(a, "quantidade") / (f == 0 ? 1 : f);
            origem = "proventos";
        }
        a.put("dividendo_usado", div > 0 ? div : null);
        a.put("dividendo_origem", div > 0 ? origem : null);
        a.put("renda_estimada", div > 0 ? d(a, "quantidade") * div * f : null);
        a.put("dy", preco > 0 && div > 0 ? div / preco * 100 : null);
        a.put("yoc", d(a, "preco_medio") > 0 && div > 0 ? div / d(a, "preco_medio") * 100 : null);
        Double bazin = div > 0 && d(cfg, "dy_alvo") > 0 ? div / (d(cfg, "dy_alvo") / 100) : null;
        a.put("bazin", bazin);
        a.put("margem_bazin", bazin != null && preco > 0 ? (bazin / preco - 1) * 100 : null);
        Double graham = d(a, "lpa") > 0 && d(a, "vpa") > 0 ? Math.sqrt(22.5 * d(a, "lpa") * d(a, "vpa")) : null;
        a.put("graham", graham);
        a.put("margem_graham", graham != null && preco > 0 ? (graham / preco - 1) * 100 : null);
        Integer dd = dias(a.get("preco_em") == null ? null : a.get("preco_em").toString(), hoje);
        boolean tem = (boolean) a.get("tem_posicao");
        boolean porValor = (boolean) a.get("por_valor");
        a.put("sem_preco", tem && preco <= 0 && !porValor);
        a.put("preco_velho", tem && preco > 0 && !porValor && (dd == null || dd > DIAS_PRECO_VELHO));
        a.put("acima_limite", d(a, "pct_patrimonio") > d(cfg, "limite_ativo") && d(cfg, "limite_ativo") > 0);
    }

    static Map<String, Object> concentracao(List<Map<String, Object>> todos, double patrimonio) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (patrimonio <= 0) {
            out.put("hhi", 0);
            out.put("ativos_efetivos", 0);
            out.put("maior", null);
            out.put("top5_pct", 0);
            return out;
        }
        List<double[]> idx = new ArrayList<>();
        List<String> tickers = new ArrayList<>();
        for (Map<String, Object> a : todos) {
            if (d(a, "valor") > 0) {
                tickers.add(s(a, "ticker"));
                idx.add(new double[]{d(a, "valor") / patrimonio, tickers.size() - 1});
            }
        }
        idx.sort((x, y) -> Double.compare(y[0], x[0]));
        double hhi = idx.stream().mapToDouble(x -> x[0] * x[0]).sum();
        out.put("hhi", r(hhi, 4));
        out.put("ativos_efetivos", hhi != 0 ? r(1 / hhi, 1) : 0);
        if (idx.isEmpty()) {
            out.put("maior", null);
        } else {
            Map<String, Object> maior = new LinkedHashMap<>();
            maior.put("ticker", tickers.get((int) idx.get(0)[1]));
            maior.put("pct", r(idx.get(0)[0] * 100, 2));
            out.put("maior", maior);
        }
        out.put("top5_pct", r(idx.stream().limit(5).mapToDouble(x -> x[0]).sum() * 100, 2));
        return out;
    }

    /** Quanto aportar (sem vender nada) para que nenhuma classe fique acima do alvo. */
    static double aporteParaReequilibrar(List<Map<String, Object>> classes) {
        double max = 0;
        double patrimonio = classes.stream().mapToDouble(c -> d(c, "valor")).sum();
        boolean algum = false;
        for (Map<String, Object> c : classes) {
            if (d(c, "pct_ideal") > 0) {
                algum = true;
                max = Math.max(max, d(c, "valor") / (d(c, "pct_ideal") / 100));
            }
        }
        return algum ? Math.max(0.0, max - patrimonio) : 0.0;
    }

    static double retornoCarteira(List<Map<String, Object>> classes, double patrimonio) {
        if (patrimonio <= 0) {
            return 0.0;
        }
        return classes.stream().mapToDouble(c -> d(c, "retorno") * d(c, "valor")).sum() / patrimonio;
    }

    static double volatilidadeCarteira(List<Map<String, Object>> classes, double patrimonio, double rho) {
        if (patrimonio <= 0) {
            return 0.0;
        }
        int n = classes.size();
        double[] w = new double[n];
        double[] s = new double[n];
        for (int i = 0; i < n; i++) {
            w[i] = d(classes.get(i), "valor") / patrimonio;
            s[i] = d(classes.get(i), "volatilidade");
        }
        double var = 0;
        for (int i = 0; i < n; i++) {
            var += Math.pow(w[i] * s[i], 2);
            for (int j = 0; j < n; j++) {
                if (i != j) {
                    var += rho * w[i] * w[j] * s[i] * s[j];
                }
            }
        }
        return Math.sqrt(Math.max(0.0, var));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> alertas(List<Map<String, Object>> classes, List<Map<String, Object>> todos,
                                                      Map<String, Object> cfg, Map<String, Object> totais, LocalDate hoje) {
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.function.BiConsumer<String, String> add = (nivel, texto) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nivel", nivel);
            m.put("texto", texto);
            out.add(m);
        };
        double somaIdeal = d(totais, "soma_pct_ideal");
        if (Math.abs(somaIdeal - 100) > 0.01 && !classes.isEmpty()) {
            add.accept("aviso", "Os percentuais ideais somam " + br(somaIdeal, 2) + "%. Ajuste para 100%.");
        }
        List<String> sem = todos.stream().filter(a -> (boolean) a.get("sem_preco")).map(a -> s(a, "ticker")).toList();
        if (!sem.isEmpty()) {
            add.accept("aviso", sem.size() + " ativo(s) com quantidade e sem cotação (" + String.join(", ", sem.stream().limit(8).toList())
                    + (sem.size() > 8 ? "…" : "") + "). Eles valem R$ 0 nas contas até você informar o preço.");
        }
        long velhos = todos.stream().filter(a -> (boolean) a.get("preco_velho")).count();
        if (velhos > 0) {
            add.accept("info", velhos + " cotação(ões) sem data ou com mais de " + DIAS_PRECO_VELHO
                    + " dias. Use “Atualizar cotações” para buscar ou colar preços novos.");
        }
        for (Map<String, Object> c : classes) {
            if ((boolean) c.get("fora_banda")) {
                String lado = d(c, "desvio_pp") > 0 ? "acima" : "abaixo";
                String primeira = s(c, "nome").split(" ")[0].toLowerCase(Locale.ROOT);
                String verbo = primeira.endsWith("s") ? "estão" : "está";
                add.accept("aviso", s(c, "nome") + " " + verbo + " " + br(Math.abs(d(c, "desvio_pp")), 1) + " p.p. " + lado
                        + " do alvo (tolerância de " + String.format(Locale.ROOT, "%.0f", d(cfg, "banda_pp")) + " p.p.).");
            }
            List<Map<String, Object>> ats = (List<Map<String, Object>>) c.get("ativos");
            if (d(c, "pct_ideal") > 0 && ats.isEmpty()) {
                add.accept("info", s(c, "nome") + " tem meta de " + String.format(Locale.ROOT, "%.0f", d(c, "pct_ideal"))
                        + "% mas nenhum ativo cadastrado.");
            }
            if ((boolean) c.get("sem_pesos")) {
                String campo = "percentual".equals(s(c, "modo")) ? "percentuais-alvo" : "notas";
                add.accept("info", "Defina " + campo + " dos ativos de " + s(c, "nome") + " para receber sugestões de compra.");
            }
        }
        for (Map<String, Object> a : todos) {
            if ((boolean) a.get("acima_limite")) {
                add.accept("aviso", s(a, "ticker") + " representa " + br(d(a, "pct_patrimonio"), 1) + "% do patrimônio (limite configurado: "
                        + br(d(cfg, "limite_ativo"), 0) + "%).");
            }
        }
        double naoUsado = d(totais, "aporte_nao_usado");
        if (naoUsado > 0.5) {
            add.accept("info", "R$ " + br(naoUsado, 2) + " do aporte não têm onde entrar (lote inteiro, classe sem ativos com peso ou sem cotação) e ficam em caixa.");
        }
        return out;
    }

    // ----------------------------------------------------------------- operações
    private static double numero(Object v, String nome) {
        double n;
        try {
            if (v == null || "".equals(v)) {
                n = 0;
            } else if (v instanceof Number x) {
                n = x.doubleValue();
            } else {
                n = Double.parseDouble(v.toString().trim().replace(",", "."));
            }
        } catch (NumberFormatException e) {
            throw new ErroApi(nome + ": informe um número.");
        }
        if (n < 0 || Double.isNaN(n) || Double.isInfinite(n)) {
            throw new ErroApi(nome + " não pode ser negativo.");
        }
        return n;
    }

    private static boolean verdadeiro(Object v) {
        return v instanceof Boolean bo ? bo : v != null && List.of("1", "true", "sim").contains(v.toString().toLowerCase(Locale.ROOT));
    }

    /** Registra compra, venda ou provento. Com {@code aplicar}, atualiza quantidade e preço médio. */
    public Map<String, Object> registrarOp(long pid, Map<String, Object> d) {
        LocalDate hoje = hoje();
        String tipo = d.get("tipo") == null ? "compra" : d.get("tipo").toString();
        if (!List.of("compra", "venda", "provento").contains(tipo)) {
            throw new ErroApi("Tipo inválido: use compra, venda ou provento.");
        }
        String data = d.get("data") == null || "".equals(d.get("data")) ? hoje.toString() : d.get("data").toString();
        data = data.length() > 10 ? data.substring(0, 10) : data;
        try {
            LocalDate.parse(data);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ErroApi("Data inválida.");
        }
        Map<String, Object> ativo = null;
        Object aid = d.get("ativo_id");
        if (aid != null && !"".equals(aid) && !"0".equals(aid.toString()) && !(aid instanceof Number n && n.longValue() == 0)) {
            long idAtivo;
            try {
                idAtivo = Long.parseLong(aid.toString());
            } catch (NumberFormatException e) {
                throw new ErroApi("Ativo não encontrado.");
            }
            ativo = db.row("SELECT * FROM invest_ativos WHERE id=? AND pessoa_id=?", idAtivo, pid);
            if (ativo == null) {
                throw new ErroApi("Ativo não encontrado.");
            }
        } else if (d.get("ticker") != null && !d.get("ticker").toString().isBlank()) {
            ativo = db.row("SELECT * FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=UPPER(?)", pid, d.get("ticker").toString().trim());
        }
        String ticker = ativo != null ? s(ativo, "ticker") : (d.get("ticker") == null ? "" : d.get("ticker").toString().trim().toUpperCase(Locale.ROOT));
        if (ticker.isEmpty()) {
            throw new ErroApi("Informe o ativo.");
        }
        if (ticker.length() > 40) {
            throw new ErroApi("Código do ativo muito longo.");
        }
        double qtd = numero(d.get("quantidade"), "Quantidade");
        double preco = numero(d.get("preco"), "Preço");
        double taxas = numero(d.get("taxas"), "Taxas");
        double total = numero(d.get("total"), "Total");
        if (total == 0 && qtd != 0 && preco != 0) {
            total = qtd * preco;
        }
        if (total == 0) {
            throw new ErroApi("Informe o total (ou quantidade e preço).");
        }
        if (preco == 0 && qtd != 0) {
            preco = total / qtd;
        }
        String classe = "";
        if (ativo != null) {
            Map<String, Object> cl = db.row("SELECT chave FROM invest_classes WHERE id=?", l(ativo, "classe_id"));
            classe = cl == null ? "" : s(cl, "chave");
        } else {
            // sem ativo cadastrado: vale a classe informada; senão, um palpite pelo código (o cadastro, quando existir, manda)
            String informada = d.get("classe") == null ? "" : d.get("classe").toString().trim().toLowerCase(Locale.ROOT);
            classe = com.gestaofinanceira.invest.dominio.ClasseDoTicker.valida(informada)
                    ? informada : com.gestaofinanceira.invest.dominio.ClasseDoTicker.inferir(ticker);
        }
        Double resultado = null;
        String aviso = null;
        int aplicado = 0;
        if (verdadeiro(d.get("aplicar")) && !"provento".equals(tipo)) {
            if (ativo == null) {
                throw new ErroApi("Para atualizar a posição, escolha um ativo cadastrado.");
            }
            if (qtd <= 0 || preco <= 0) {
                throw new ErroApi("Para atualizar a posição, informe quantidade e preço.");
            }
            double q = d(ativo, "quantidade");
            double pm = d(ativo, "preco_medio");
            if ("compra".equals(tipo)) {
                double novoQ = q + qtd;
                if (q == 0 || pm > 0) {
                    pm = (q * pm + qtd * preco + taxas) / novoQ;
                } else {
                    aviso = "Preço médio desconhecido: informe o preço médio atual do ativo.";
                }
                db.exec("UPDATE invest_ativos SET quantidade=?, preco_medio=? WHERE id=?", novoQ, pm, ativo.get("id"));
            } else {
                if (qtd > q + 1e-9) {
                    throw new ErroApi("Você tem " + fmt(q) + " de " + s(ativo, "ticker") + " e tentou vender " + fmt(qtd) + ".");
                }
                if (pm > 0) {
                    resultado = total - qtd * pm - taxas;
                }
                db.exec("UPDATE invest_ativos SET quantidade=? WHERE id=?", Math.max(0.0, q - qtd), ativo.get("id"));
            }
            if (d(ativo, "preco_atual") <= 0) {
                db.exec("UPDATE invest_ativos SET preco_atual=?, preco_em=? WHERE id=?", preco, data, ativo.get("id"));
            }
            aplicado = 1;
        }
        Map<String, Object> cols = new LinkedHashMap<>();
        cols.put("pessoa_id", pid);
        cols.put("ativo_id", ativo == null ? null : ativo.get("id"));
        cols.put("ticker", ticker);
        cols.put("classe", classe);
        cols.put("data", data);
        cols.put("tipo", tipo);
        cols.put("quantidade", qtd);
        cols.put("preco", preco);
        cols.put("total", total);
        cols.put("taxas", taxas);
        cols.put("resultado", resultado);
        cols.put("aplicado", aplicado);
        cols.put("daytrade", verdadeiro(d.get("daytrade")) ? 1 : 0);
        String obs = d.get("obs") == null ? "" : d.get("obs").toString().trim();
        cols.put("obs", obs.length() > 500 ? obs.substring(0, 500) : obs);
        long id = db.insert("invest_ops", cols);
        Map<String, Object> op = new LinkedHashMap<>(db.row("SELECT * FROM invest_ops WHERE id=?", id));
        if (aviso != null) {
            op.put("aviso", aviso);
        }
        return op;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.8f", v).replaceAll("0+$", "");
    }

    public List<Map<String, Object>> listarOps(long pid, Map<String, String> query) {
        StringBuilder sql = new StringBuilder("SELECT * FROM invest_ops WHERE pessoa_id=?");
        List<Object> args = new ArrayList<>();
        args.add(pid);
        if (query.get("ano") != null && !query.get("ano").isEmpty()) {
            sql.append(" AND SUBSTR(data,1,4)=?");
            args.add(query.get("ano"));
        }
        if (query.get("tipo") != null && !query.get("tipo").isEmpty()) {
            sql.append(" AND tipo=?");
            args.add(query.get("tipo"));
        }
        if (query.get("ticker") != null && !query.get("ticker").isEmpty()) {
            sql.append(" AND UPPER(ticker)=UPPER(?)");
            args.add(query.get("ticker"));
        }
        sql.append(" ORDER BY data DESC, id DESC");
        return db.rows(sql.toString(), args.toArray());
    }

    /** Atualiza cotações em lote. Aceita linhas como {@code PETR4;38,50} ou {@code PETR4 38.50}. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> atualizarPrecos(long pid, String texto, Object lista) {
        List<Object[]> pares = new ArrayList<>();
        if (lista != null) {
            if (!(lista instanceof List<?> li) || !li.stream().allMatch(x -> x instanceof Map)) {
                throw new ErroApi("Lista de preços inválida: envie [{ticker, preco}, ...].");
            }
            for (Object o : (List<Object>) lista) {
                Map<String, Object> item = (Map<String, Object>) o;
                pares.add(new Object[]{String.valueOf(item.getOrDefault("ticker", "")).trim().toUpperCase(Locale.ROOT),
                        numero(item.get("preco"), "Preço")});
            }
        }
        for (String linha : (texto == null ? "" : texto).split("\\R")) {
            linha = linha.trim();
            if (linha.isEmpty() || linha.startsWith("#")) {
                continue;
            }
            String[] partes = TICKER_SEP.split(linha, 2);
            if (partes.length < 2) {
                continue;
            }
            String bruto = partes[1].replace("R$", "").replace(" ", "");
            if (bruto.contains(",")) {
                bruto = bruto.replace(".", "").replace(",", ".");
            }
            try {
                pares.add(new Object[]{partes[0].toUpperCase(Locale.ROOT), Double.parseDouble(bruto)});
            } catch (NumberFormatException e) {
                // linha ignorada
            }
        }
        List<String> atualizados = new ArrayList<>();
        List<String> nao = new ArrayList<>();
        String hoje = hoje().toString();
        for (Object[] p : pares) {
            String ticker = (String) p[0];
            double preco = (Double) p[1];
            if (preco <= 0) {
                nao.add(ticker);
                continue;
            }
            int n = db.exec("UPDATE invest_ativos SET preco_atual=?, preco_em=? WHERE pessoa_id=? AND UPPER(ticker)=?", preco, hoje, pid, ticker);
            (n > 0 ? atualizados : nao).add(ticker);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("atualizados", atualizados.size());
        out.put("tickers", atualizados);
        out.put("nao_encontrados", nao);
        return out;
    }

    // ----------------------------------------------------------- evolução e impostos
    public Map<String, Object> registrarSnapshot(long pid) {
        LocalDate hoje = hoje();
        Map<String, Object> r = resumo(pid, null);
        Map<String, Object> dados = new LinkedHashMap<>();
        Map<String, Object> porClasse = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> classes = (List<Map<String, Object>>) r.get("classes");
        for (Map<String, Object> c : classes) {
            String chave = s(c, "chave").isEmpty() ? s(c, "nome") : s(c, "chave");
            porClasse.put(chave, c.get("valor"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> totais = (Map<String, Object>) r.get("totais");
        dados.put("classes", porClasse);
        dados.put("custo", totais.get("custo"));
        String js;
        try {
            js = json.writeValueAsString(dados);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        Object total = totais.get("patrimonio");
        if (db.existe("SELECT 1 FROM invest_snapshots WHERE pessoa_id=? AND data=?", pid, hoje.toString())) {
            db.exec("UPDATE invest_snapshots SET total=?, dados=? WHERE pessoa_id=? AND data=?", total, js, pid, hoje.toString());
        } else {
            db.exec("INSERT INTO invest_snapshots (pessoa_id, data, total, dados) VALUES (?,?,?,?)", pid, hoje.toString(), total, js);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", hoje.toString());
        out.put("total", total);
        out.putAll(dados);
        return out;
    }

    public List<Map<String, Object>> evolucao(long pid) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT * FROM invest_snapshots WHERE pessoa_id=? ORDER BY data", pid)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("data", r.get("data"));
            m.put("total", r.get("total"));
            try {
                Map<String, Object> dados = json.readValue(s(r, "dados").isEmpty() ? "{}" : s(r, "dados"),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
                m.putAll(dados);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                // foto com dados ilegíveis: mantém só data e total
            }
            out.add(m);
        }
        return out;
    }

    /** Vendas e resultado por mês e classe, comparados às faixas de isenção configuradas (visão rápida; o DARF completo está em InvestExtras). */
    public Map<String, Object> impostos(long pid, int ano) {
        Map<String, Object> cfg = config(pid);
        List<Map<String, Object>> meses = new ArrayList<>();
        double resultadoAno = 0;
        for (int m = 1; m <= 12; m++) {
            String prefixo = String.format("%04d-%02d", ano, m);
            Map<String, Map<String, Object>> porClasse = new LinkedHashMap<>();
            for (Map<String, Object> r : db.rows("SELECT classe, SUM(total) AS vendas, SUM(COALESCE(resultado,0)) AS resultado, "
                    + "SUM(CASE WHEN resultado IS NULL THEN 1 ELSE 0 END) AS sem_resultado FROM invest_ops "
                    + "WHERE pessoa_id=? AND tipo='venda' AND SUBSTR(data,1,7)=? GROUP BY classe", pid, prefixo)) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("vendas", r2(d(r, "vendas")));
                v.put("resultado", r2(d(r, "resultado")));
                v.put("sem_resultado", i(r, "sem_resultado"));
                porClasse.put(s(r, "classe").isEmpty() ? "outros" : s(r, "classe"), v);
                resultadoAno += d(r, "resultado");
            }
            double acoes = porClasse.containsKey("acoes") ? d(porClasse.get("acoes"), "vendas") : 0;
            double cripto = porClasse.containsKey("cripto") ? d(porClasse.get("cripto"), "vendas") : 0;
            Map<String, Object> mes = new LinkedHashMap<>();
            mes.put("mes", m);
            mes.put("por_classe", porClasse);
            mes.put("vendas_total", r2(porClasse.values().stream().mapToDouble(v -> d(v, "vendas")).sum()));
            mes.put("acoes_vendas", r2(acoes));
            mes.put("acoes_acima_isencao", d(cfg, "isencao_acoes") > 0 && acoes > d(cfg, "isencao_acoes"));
            mes.put("cripto_vendas", r2(cripto));
            mes.put("cripto_acima_isencao", d(cfg, "isencao_cripto") > 0 && cripto > d(cfg, "isencao_cripto"));
            meses.add(mes);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ano", ano);
        out.put("meses", meses);
        out.put("resultado_ano", r2(resultadoAno));
        out.put("aviso", "Referência para planejamento. As faixas de isenção são configuráveis e mudam com a lei. "
                + "Para o cálculo do DARF (com day trade, compensação de prejuízo e FIIs), use a aba Imposto.");
        return out;
    }

    // ------------------------------------------------------------------ projeções
    private static final class Estado {
        Map<String, Object> resumo;
        List<Map<String, Object>> classes;
        double[] valores;
        double[] retornos;
        double[] vols;
        double[] pesos;
    }

    @SuppressWarnings("unchecked")
    private Estado estadoInicial(long pid) {
        Estado e = new Estado();
        e.resumo = resumo(pid, null);
        e.classes = (List<Map<String, Object>>) e.resumo.get("classes");
        int n = e.classes.size();
        e.valores = new double[n];
        e.retornos = new double[n];
        e.vols = new double[n];
        e.pesos = new double[n];
        double[] ideais = new double[n];
        for (int i = 0; i < n; i++) {
            Map<String, Object> c = e.classes.get(i);
            e.valores[i] = d(c, "valor");
            e.retornos[i] = d(c, "retorno");
            e.vols[i] = d(c, "volatilidade");
            ideais[i] = Math.max(0.0, d(c, "pct_ideal"));
        }
        double soma = java.util.Arrays.stream(ideais).sum();
        double somaV = java.util.Arrays.stream(e.valores).sum();
        for (int i = 0; i < n; i++) {
            e.pesos[i] = soma > 0 ? ideais[i] / soma : somaV > 0 ? e.valores[i] / somaV : 1.0 / n;
        }
        return e;
    }

    /** Simulação mensal determinística. Devolve {totais por mês, aportado por mês} e preenche os snapshots anuais. */
    static double[][] simular(double[] valores, double[] retornos, double[] pesos, double aporte0, double reajuste, int meses,
                              Map<Integer, double[]> snaps) {
        int n = valores.length;
        double[] v = valores.clone();
        double[] taxas = new double[n];
        for (int i = 0; i < n; i++) {
            taxas[i] = Math.pow(1 + Math.max(-0.99, retornos[i] / 100), 1.0 / 12) - 1;
        }
        double[] totais = new double[meses + 1];
        double[] aportado = new double[meses + 1];
        totais[0] = java.util.Arrays.stream(v).sum();
        aportado[0] = totais[0];
        double acum = totais[0];
        if (snaps != null) {
            snaps.put(0, v.clone());
        }
        for (int t = 1; t <= meses; t++) {
            double a = aporte0 * Math.pow(1 + reajuste / 100, (t - 1) / 12);
            for (int i = 0; i < n; i++) {
                v[i] = v[i] * (1 + taxas[i]) + a * pesos[i];
            }
            acum += a;
            totais[t] = java.util.Arrays.stream(v).sum();
            aportado[t] = acum;
            if (snaps != null && t % 12 == 0) {
                snaps.put(t, v.clone());
            }
        }
        return new double[][]{totais, aportado};
    }

    /** Patrimônio (em R$ de hoje) que sustenta a renda desejada com a taxa de retirada escolhida. */
    public static double metaPatrimonio(Map<String, Object> cfg) {
        if (d(cfg, "renda_meta") > 0 && d(cfg, "taxa_retirada") > 0) {
            return d(cfg, "renda_meta") * 12 / (d(cfg, "taxa_retirada") / 100);
        }
        return 0.0;
    }

    private static List<Integer> horizontes(int anos) {
        List<Integer> hs = new ArrayList<>();
        for (int h : HORIZONTES) {
            if (h <= anos) {
                hs.add(h);
            }
        }
        if (!hs.contains(anos)) {
            hs.add(anos);
        }
        java.util.Collections.sort(hs);
        return hs;
    }

    /** Projeção determinística em três cenários, em valores nominais e em R$ de hoje. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> projetar(long pid, int anosParam, Double aporteMensal) {
        int anos = Math.max(1, Math.min(anosParam, 50));
        Estado e = estadoInicial(pid);
        Map<String, Object> cfg = (Map<String, Object>) e.resumo.get("config");
        double aporte0 = aporteMensal == null ? d(cfg, "aporte_mensal") : aporteMensal;
        double infl = d(cfg, "inflacao");
        double alvoReal = metaPatrimonio(cfg);
        Map<String, Object> cenarios = new LinkedHashMap<>();
        Map<String, Object> series = new LinkedHashMap<>();
        for (int k = 0; k < CEN_NOMES.length; k++) {
            String nome = CEN_NOMES[k];
            double[] rets = new double[e.retornos.length];
            for (int i = 0; i < rets.length; i++) {
                rets[i] = e.retornos[i] + CEN_K[k] * d(cfg, "delta_cenario");
            }
            Map<Integer, double[]> snaps = new HashMap<>();
            double[][] sim = simular(e.valores, rets, e.pesos, aporte0, d(cfg, "reajuste_aporte"), anos * 12, snaps);
            double[] totais = sim[0];
            double[] aportado = sim[1];
            List<Map<String, Object>> linhas = new ArrayList<>();
            for (int h : horizontes(anos)) {
                int t = h * 12;
                double nominal = totais[t];
                double real = nominal / Math.pow(1 + infl / 100, h);
                Map<String, Object> linha = new LinkedHashMap<>();
                linha.put("anos", h);
                linha.put("nominal", r2(nominal));
                linha.put("real", r2(real));
                linha.put("aportado", r2(aportado[t]));
                linha.put("ganho", r2(nominal - aportado[t]));
                linha.put("renda_mensal_real", r2(real * d(cfg, "taxa_retirada") / 100 / 12));
                if ("base".equals(nome)) {
                    Map<String, Object> pc = new LinkedHashMap<>();
                    for (int i = 0; i < e.classes.size(); i++) {
                        pc.put(s(e.classes.get(i), "nome"), r2(snaps.get(t)[i]));
                    }
                    linha.put("por_classe", pc);
                }
                linhas.add(linha);
            }
            cenarios.put(nome, linhas);
            List<Double> nom = new ArrayList<>();
            List<Double> real = new ArrayList<>();
            List<Double> apo = new ArrayList<>();
            for (int y = 0; y <= anos; y++) {
                nom.add(r2(totais[y * 12]));
                real.add(r2(totais[y * 12] / Math.pow(1 + infl / 100, y)));
                apo.add(r2(aportado[y * 12]));
            }
            Map<String, Object> ser = new LinkedHashMap<>();
            ser.put("nominal", nom);
            ser.put("real", real);
            ser.put("aportado", apo);
            series.put(nome, ser);
        }
        Map<String, Object> meta = null;
        if (alvoReal > 0) {
            meta = new LinkedHashMap<>();
            meta.put("patrimonio_necessario", r2(alvoReal));
            Map<String, Object> cen = new LinkedHashMap<>();
            for (int k = 0; k < CEN_NOMES.length; k++) {
                double[] rets = new double[e.retornos.length];
                for (int i = 0; i < rets.length; i++) {
                    rets[i] = e.retornos[i] + CEN_K[k] * d(cfg, "delta_cenario");
                }
                double[] totais = simular(e.valores, rets, e.pesos, aporte0, d(cfg, "reajuste_aporte"), 50 * 12, null)[0];
                Integer achou = null;
                for (int t = 0; t < totais.length; t++) {
                    if (totais[t] / Math.pow(1 + infl / 100, t / 12.0) >= alvoReal) {
                        achou = t;
                        break;
                    }
                }
                Map<String, Object> anosMap = new LinkedHashMap<>();
                anosMap.put("anos", achou == null ? null : r(achou / 12.0, 1));
                cen.put(CEN_NOMES[k], anosMap);
            }
            meta.put("cenarios", cen);
            meta.put("aporte_necessario", rr(aporteNecessario(e, cfg, alvoReal, i(cfg, "horizonte"))));
            meta.put("horizonte", cfg.get("horizonte"));
        }
        Map<String, Object> premissas = new LinkedHashMap<>();
        premissas.put("inflacao", infl);
        premissas.put("delta_cenario", cfg.get("delta_cenario"));
        premissas.put("reajuste_aporte", cfg.get("reajuste_aporte"));
        premissas.put("taxa_retirada", cfg.get("taxa_retirada"));
        List<Map<String, Object>> cls = new ArrayList<>();
        for (int i = 0; i < e.classes.size(); i++) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("nome", e.classes.get(i).get("nome"));
            c.put("retorno", e.classes.get(i).get("retorno"));
            c.put("volatilidade", e.classes.get(i).get("volatilidade"));
            c.put("peso_aporte", r(e.pesos[i] * 100, 1));
            cls.add(c);
        }
        premissas.put("classes", cls);
        Map<String, Object> totaisResumo = (Map<String, Object>) e.resumo.get("totais");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("anos", anos);
        out.put("aporte_mensal", r2(aporte0));
        out.put("patrimonio_atual", totaisResumo.get("patrimonio"));
        out.put("retorno_esperado", totaisResumo.get("retorno_esperado"));
        out.put("volatilidade", totaisResumo.get("volatilidade"));
        out.put("cenarios", cenarios);
        out.put("series", series);
        out.put("meta", meta);
        out.put("premissas", premissas);
        return out;
    }

    /** Menor aporte mensal inicial que atinge a meta (em R$ de hoje) no horizonte, cenário base. */
    private static Double aporteNecessario(Estado e, Map<String, Object> cfg, double alvoReal, int anosParam) {
        int anos = Math.max(1, anosParam);
        double alvoNominal = alvoReal * Math.pow(1 + d(cfg, "inflacao") / 100, anos);
        java.util.function.DoubleUnaryOperator fin = a -> {
            double[] t = simular(e.valores, e.retornos, e.pesos, a, d(cfg, "reajuste_aporte"), anos * 12, null)[0];
            return t[t.length - 1];
        };
        if (fin.applyAsDouble(0.0) >= alvoNominal) {
            return 0.0;
        }
        double baixo = 0.0;
        double alto = Math.max(1000.0, alvoNominal / (anos * 12.0));
        boolean achou = false;
        for (int n = 0; n < 40; n++) {
            if (fin.applyAsDouble(alto) >= alvoNominal) {
                achou = true;
                break;
            }
            alto *= 2;
        }
        if (!achou) {
            return null;
        }
        for (int n = 0; n < 50; n++) {
            double meio = (baixo + alto) / 2;
            if (fin.applyAsDouble(meio) >= alvoNominal) {
                alto = meio;
            } else {
                baixo = meio;
            }
        }
        return alto;
    }

    private static double percentil(List<Double> ordenado, double p) {
        if (ordenado.isEmpty()) {
            return 0.0;
        }
        int k = (int) Math.min(ordenado.size() - 1, Math.max(0, Math.round(p / 100 * (ordenado.size() - 1))));
        return ordenado.get(k);
    }

    /** Simulação estocástica: retornos lognormais por classe, com correlação média entre elas. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> monteCarlo(long pid, int anosParam, int caminhosParam, long semente, Double aporteMensal) {
        int anos = Math.max(1, Math.min(anosParam, 50));
        int caminhos = Math.max(20, Math.min(caminhosParam, 3000));
        Estado e = estadoInicial(pid);
        Map<String, Object> cfg = (Map<String, Object>) e.resumo.get("config");
        double aporte0 = aporteMensal == null ? d(cfg, "aporte_mensal") : aporteMensal;
        double rho = Math.min(0.99, Math.max(0.0, d(cfg, "correlacao")));
        int n = e.classes.size();
        double[] mu = new double[n];
        double[] sg = new double[n];
        for (int i = 0; i < n; i++) {
            double s = e.vols[i] / 100;
            double m = Math.log(1 + Math.max(-0.99, e.retornos[i] / 100)) - s * s / 2;
            mu[i] = m / 12;
            sg[i] = s / Math.sqrt(12);
        }
        Random rng = new Random(semente);
        double af = Math.sqrt(rho);
        double ae = Math.sqrt(1 - rho);
        List<List<Double>> porAno = new ArrayList<>();
        for (int y = 0; y <= anos; y++) {
            porAno.add(new ArrayList<>());
        }
        for (int c = 0; c < caminhos; c++) {
            double[] v = e.valores.clone();
            porAno.get(0).add(java.util.Arrays.stream(v).sum());
            for (int t = 1; t <= anos * 12; t++) {
                double a = aporte0 * Math.pow(1 + d(cfg, "reajuste_aporte") / 100, (t - 1) / 12);
                double f = rng.nextGaussian();
                for (int i = 0; i < n; i++) {
                    double z = af * f + ae * rng.nextGaussian();
                    v[i] = v[i] * Math.exp(mu[i] + sg[i] * z) + a * e.pesos[i];
                }
                if (t % 12 == 0) {
                    porAno.get(t / 12).add(java.util.Arrays.stream(v).sum());
                }
            }
        }
        double infl = d(cfg, "inflacao");
        double alvoReal = metaPatrimonio(cfg);
        Map<String, List<Double>> serie = new LinkedHashMap<>();
        for (String k : List.of("p10", "p50", "p90", "p10_real", "p50_real", "p90_real")) {
            serie.put(k, new ArrayList<>());
        }
        for (int y = 0; y < porAno.size(); y++) {
            List<Double> lista = porAno.get(y);
            java.util.Collections.sort(lista);
            for (double p : new double[]{10, 50, 90}) {
                String rotulo = "p" + (int) p;
                double val = percentil(lista, p);
                serie.get(rotulo).add(r2(val));
                serie.get(rotulo + "_real").add(r2(val / Math.pow(1 + infl / 100, y)));
            }
        }
        List<Map<String, Object>> hs = new ArrayList<>();
        for (int h : horizontes(anos)) {
            Map<String, Object> linha = new LinkedHashMap<>();
            linha.put("anos", h);
            for (Map.Entry<String, List<Double>> s : serie.entrySet()) {
                linha.put(s.getKey(), s.getValue().get(h));
            }
            hs.add(linha);
        }
        Double prob = null;
        int horizonte = Math.min(Math.max(1, i(cfg, "horizonte")), anos);
        if (alvoReal > 0) {
            double alvoNominal = alvoReal * Math.pow(1 + infl / 100, horizonte);
            List<Double> fim = porAno.get(horizonte);
            prob = fim.stream().filter(x -> x >= alvoNominal).count() * 100.0 / fim.size();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("anos", anos);
        out.put("caminhos", caminhos);
        out.put("semente", semente);
        out.put("series", serie);
        out.put("horizontes", hs);
        out.put("prob_meta", rr(prob, 1));
        out.put("horizonte_meta", horizonte);
        return out;
    }
}
