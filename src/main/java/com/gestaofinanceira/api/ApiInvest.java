package com.gestaofinanceira.api;

import com.gestaofinanceira.invest.CotacaoService;
import com.gestaofinanceira.invest.InvestExtras;
import com.gestaofinanceira.invest.InvestService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.gestaofinanceira.api.ApiFinanceiro.id;
import static com.gestaofinanceira.fin.M.*;

/** Rotas de Investimentos: resumo, rebalanceamento, projeções, operações, cotações, DARF, proventos, CDI/Ibovespa e CSV. */
@Component
public class ApiInvest implements Rotas.Modulo {

    private static final Map<String, double[]> LIMITES = new LinkedHashMap<>();

    static {
        LIMITES.put("aporte", new double[]{0, 1e12});
        LIMITES.put("aporte_mensal", new double[]{0, 1e12});
        LIMITES.put("reajuste_aporte", new double[]{-50, 100});
        LIMITES.put("inflacao", new double[]{-50, 100});
        LIMITES.put("cambio", new double[]{0.0001, 1000});
        LIMITES.put("banda_pp", new double[]{0, 100});
        LIMITES.put("limite_ativo", new double[]{0, 100});
        LIMITES.put("renda_meta", new double[]{0, 1e12});
        LIMITES.put("taxa_retirada", new double[]{0, 100});
        LIMITES.put("horizonte", new double[]{1, 50});
        LIMITES.put("delta_cenario", new double[]{0, 50});
        LIMITES.put("correlacao", new double[]{0, 0.99});
        LIMITES.put("dy_alvo", new double[]{0, 100});
        LIMITES.put("isencao_acoes", new double[]{0, 1e12});
        LIMITES.put("isencao_cripto", new double[]{0, 1e12});
    }

    private final InvestService invest;
    private final InvestExtras extras;
    private final CotacaoService cotacoes;

    public ApiInvest(InvestService invest, InvestExtras extras, CotacaoService cotacoes) {
        this.invest = invest;
        this.extras = extras;
        this.cotacoes = cotacoes;
    }

    private static Double queryDouble(Req q, String nome, Double padrao) {
        String v = q.q(nome);
        if (v.isEmpty()) {
            return padrao;
        }
        try {
            return Double.parseDouble(v.replace(",", "."));
        } catch (NumberFormatException e) {
            throw new ErroApi("Parâmetro inválido: " + nome);
        }
    }

    private long pessoa(Req q, String g) {
        long pid = id(g);
        q.checarPessoa(pid);
        return pid;
    }

    @Override
    public void registrar(Rotas r) {
        r.add("GET", "/api/p/(\\d+)/invest/resumo", (q, g) -> invest.resumo(pessoa(q, g[0]), queryDouble(q, "aporte", null)));
        r.add("GET", "/api/p/(\\d+)/invest/config", (q, g) -> invest.config(pessoa(q, g[0])));
        r.add("PUT", "/api/p/(\\d+)/invest/config", (q, g) -> atualizarConfig(q, pessoa(q, g[0])));
        r.add("GET", "/api/p/(\\d+)/invest/projecao", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "As projeções de patrimônio");
            return invest.projetar(pid, queryDouble(q, "anos", 30.0).intValue(), queryDouble(q, "aporte_mensal", null));
        });
        r.add("GET", "/api/p/(\\d+)/invest/monte-carlo", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "A simulação de Monte Carlo");
            return invest.monteCarlo(pid, queryDouble(q, "anos", 30.0).intValue(), queryDouble(q, "caminhos", 400.0).intValue(), 42L,
                    queryDouble(q, "aporte_mensal", null));
        });

        // operações
        r.add("GET", "/api/p/(\\d+)/invest/ops", (q, g) -> invest.listarOps(pessoa(q, g[0]), q.query));
        r.add("POST", "/api/p/(\\d+)/invest/ops", (q, g) -> invest.registrarOp(pessoa(q, g[0]), q.corpoOuVazio()));
        r.add("PUT", "/api/p/(\\d+)/invest/ops/(\\d+)", (q, g) -> editarOp(q, pessoa(q, g[0]), id(g[1])));
        r.add("DELETE", "/api/p/(\\d+)/invest/ops/(\\d+)", (q, g) -> excluirOp(q, pessoa(q, g[0]), id(g[1])));
        r.add("POST", "/api/p/(\\d+)/invest/ops/importar", (q, g) -> {
            long pid = pessoa(q, g[0]);
            return extras.importarOperacoes(pid, q.corpoOuVazio().get("texto") == null ? "" : q.corpoOuVazio().get("texto").toString());
        });
        r.add("POST", "/api/p/(\\d+)/invest/importar", (q, g) -> {
            pessoa(q, g[0]);
            throw new ErroApi("Importação de planilha .xlsx não está disponível nesta versão. Use a importação de operações em CSV.", 501);
        });

        // cotações
        r.add("POST", "/api/p/(\\d+)/invest/precos", (q, g) -> invest.atualizarPrecos(pessoa(q, g[0]),
                q.corpoOuVazio().get("texto") == null ? "" : q.corpoOuVazio().get("texto").toString(), q.corpoOuVazio().get("precos")));
        r.add("POST", "/api/p/(\\d+)/invest/cotacoes/atualizar", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.cotacoesAutomaticas(), "A atualização automática de cotações");
            Map<String, Object> out = cotacoes.atualizarPessoa(pid);
            out.put("indices", cotacoes.atualizarIndices());
            return out;
        });
        r.add("POST", "/api/p/(\\d+)/invest/indices/atualizar", (q, g) -> {
            pessoa(q, g[0]);
            q.exigir(q.plano.cotacoesAutomaticas(), "A atualização automática de índices");
            return cotacoes.atualizarIndices();
        });

        // evolução e impostos
        r.add("GET", "/api/p/(\\d+)/invest/evolucao", (q, g) -> invest.evolucao(pessoa(q, g[0])));
        r.add("POST", "/api/p/(\\d+)/invest/snapshot", (q, g) -> invest.registrarSnapshot(pessoa(q, g[0])));
        r.add("GET", "/api/p/(\\d+)/invest/impostos/(\\d{4})", (q, g) -> invest.impostos(pessoa(q, g[0]), Integer.parseInt(g[1])));
        r.add("GET", "/api/p/(\\d+)/invest/darf/(\\d{4})", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "O cálculo do DARF");
            return extras.darf(pid, Integer.parseInt(g[1]));
        });
        r.add("PUT", "/api/p/(\\d+)/invest/darf/(\\d{4}-\\d{2})", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "O controle de DARF");
            return extras.marcarDarf(pid, g[1], q.corpoOuVazio());
        });
        r.add("GET", "/api/p/(\\d+)/invest/proventos/calendario", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "O calendário de proventos");
            return extras.calendarioProventos(pid, queryDouble(q, "meses", 12.0).intValue());
        });
        r.add("GET", "/api/p/(\\d+)/invest/benchmark", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.projecoesEFerramentas(), "A comparação com CDI e Ibovespa");
            return extras.benchmark(pid);
        });
        r.add("GET", "/api/p/(\\d+)/invest/posicoes", (q, g) -> extras.posicoes(pessoa(q, g[0]), false, List.of()));
        r.add("POST", "/api/p/(\\d+)/invest/posicoes/reconstruir", (q, g) -> {
            long pid = pessoa(q, g[0]);
            List<Long> ids = new ArrayList<>();
            if (q.corpoOuVazio().get("ativos") instanceof List<?> l) {
                for (Object o : l) {
                    ids.add(o instanceof Number n ? n.longValue() : id(String.valueOf(o)));
                }
            }
            // o que sobra do limite de ativos do plano (somando as pessoas da conta)
            int max = q.plano.maxAtivos();
            long usados = q.db.count("SELECT COUNT(*) FROM invest_ativos a JOIN pessoas p ON p.id=a.pessoa_id WHERE p.conta_id=?", q.contaId);
            int sobra = max == Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0, max - usados);
            boolean criar = !Boolean.FALSE.equals(q.corpoOuVazio().get("criar_ativos"));
            return extras.posicoes(pid, true, ids, criar, sobra);
        });

        // exportação CSV
        r.add("GET", "/api/p/(\\d+)/invest/export/(ops|ativos|proventos)", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.exportarCsv(), "A exportação em CSV");
            return switch (g[1]) {
                case "ops" -> extras.csvOperacoes(pid).arquivo("operacoes.csv");
                case "ativos" -> extras.csvAtivos(pid).arquivo("carteira.csv");
                default -> extras.csvProventos(pid).arquivo("proventos.csv");
            };
        });
        r.add("GET", "/api/p/(\\d+)/invest/export/darf/(\\d{4})", (q, g) -> {
            long pid = pessoa(q, g[0]);
            q.exigir(q.plano.exportarCsv(), "A exportação em CSV");
            return extras.csvDarf(pid, Integer.parseInt(g[1])).arquivo("darf-" + g[1] + ".csv");
        });

        r.add("GET", "/api/geral/invest", (q, g) -> geral(q));
    }

    private Object atualizarConfig(Req q, long pid) {
        invest.garantir(pid);
        Map<String, Object> body = q.corpoOuVazio();
        List<String> sets = new ArrayList<>();
        List<Object> vals = new ArrayList<>();
        for (Map.Entry<String, double[]> e : LIMITES.entrySet()) {
            if (!body.containsKey(e.getKey())) {
                continue;
            }
            double v;
            try {
                Object bruto = body.get(e.getKey());
                v = bruto instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(bruto).trim().replace(",", "."));
            } catch (NumberFormatException ex) {
                throw new ErroApi(e.getKey() + ": informe um número.");
            }
            double[] lim = e.getValue();
            if (Double.isNaN(v) || v < lim[0] || v > lim[1]) {
                throw new ErroApi(e.getKey() + ": use um valor entre " + fmt(lim[0]) + " e " + fmt(lim[1]) + ".");
            }
            sets.add(e.getKey() + "=?");
            vals.add("horizonte".equals(e.getKey()) ? (Object) (int) v : (Object) v);
        }
        if (!sets.isEmpty()) {
            vals.add(pid);
            q.db.exec("UPDATE invest_config SET " + String.join(", ", sets) + " WHERE pessoa_id=?", vals.toArray());
        }
        return invest.config(pid);
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private Object editarOp(Req q, long pid, long oid) {
        Map<String, Object> atual = q.db.row("SELECT * FROM invest_ops WHERE id=? AND pessoa_id=?", oid, pid);
        if (atual == null) {
            throw new ErroApi("Operação não encontrada.", 404);
        }
        Map<String, Object> body = q.corpoOuVazio();
        Map<String, Object> dados = new LinkedHashMap<>();
        if (body.containsKey("data")) {
            String data = String.valueOf(body.get("data"));
            data = data.length() > 10 ? data.substring(0, 10) : data;
            try {
                LocalDate.parse(data);
            } catch (java.time.format.DateTimeParseException e) {
                throw new ErroApi("Data inválida.");
            }
            dados.put("data", data);
        }
        for (String campo : List.of("quantidade", "preco", "total", "taxas")) {
            if (body.containsKey(campo)) {
                double v;
                try {
                    Object bruto = body.get(campo);
                    v = bruto == null || "".equals(bruto) ? 0 : bruto instanceof Number n ? n.doubleValue()
                            : Double.parseDouble(bruto.toString().trim().replace(",", "."));
                } catch (NumberFormatException e) {
                    throw new ErroApi(campo + ": informe um número.");
                }
                if (v < 0) {
                    throw new ErroApi(campo + " não pode ser negativo.");
                }
                dados.put(campo, v);
            }
        }
        if (body.containsKey("daytrade")) {
            dados.put("daytrade", Boolean.TRUE.equals(body.get("daytrade")) || "1".equals(String.valueOf(body.get("daytrade"))) ? 1 : 0);
        }
        if (body.containsKey("obs")) {
            String obs = body.get("obs") == null ? "" : body.get("obs").toString().trim();
            dados.put("obs", obs.length() > 500 ? obs.substring(0, 500) : obs);
        }
        if (!dados.isEmpty()) {
            List<String> sets = new ArrayList<>();
            for (String k : dados.keySet()) {
                sets.add(k + "=?");
            }
            List<Object> vals = new ArrayList<>(dados.values());
            vals.add(oid);
            q.db.exec("UPDATE invest_ops SET " + String.join(", ", sets) + " WHERE id=?", vals.toArray());
        }
        return q.db.row("SELECT * FROM invest_ops WHERE id=?", oid);
    }

    private Object excluirOp(Req q, long pid, long oid) {
        Map<String, Object> op = q.db.row("SELECT * FROM invest_ops WHERE id=? AND pessoa_id=?", oid, pid);
        if (op == null) {
            throw new ErroApi("Operação não encontrada.", 404);
        }
        q.db.exec("DELETE FROM invest_ops WHERE id=?", oid);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        if (b(op, "aplicado")) {
            out.put("aviso", "A quantidade e o preço médio do ativo não foram alterados. Ajuste-os no ativo ou use “Reconstruir posições”.");
        }
        return out;
    }

    /** Patrimônio investido de todas as pessoas da conta, somado por classe. */
    private Object geral(Req q) {
        q.exigir(q.plano.visaoGeral(), "A visão de todas as pessoas");
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        Map<String, Map<String, Object>> classes = new LinkedHashMap<>();
        double total = 0;
        for (Map<String, Object> p : q.db.rows("SELECT * FROM pessoas WHERE conta_id=? ORDER BY id", q.contaId)) {
            Map<String, Object> res = invest.resumo(l(p, "id"), null);
            @SuppressWarnings("unchecked")
            Map<String, Object> totais = (Map<String, Object>) res.get("totais");
            Map<String, Object> linha = new LinkedHashMap<>();
            linha.put("id", p.get("id"));
            linha.put("nome", p.get("nome"));
            linha.put("cor", p.get("cor"));
            linha.put("patrimonio", totais.get("patrimonio"));
            linha.put("resultado", totais.get("resultado"));
            porPessoa.add(linha);
            total += d(totais, "patrimonio");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> cls = (List<Map<String, Object>>) res.get("classes");
            for (Map<String, Object> c : cls) {
                String chave = s(c, "chave").isEmpty() ? s(c, "nome") : s(c, "chave");
                Map<String, Object> item = classes.computeIfAbsent(chave.toLowerCase(Locale.ROOT), k -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("nome", c.get("nome"));
                    m.put("cor", c.get("cor"));
                    m.put("valor", 0.0);
                    return m;
                });
                item.put("valor", d(item, "valor") + d(c, "valor"));
            }
        }
        for (Map<String, Object> item : classes.values()) {
            item.put("valor", r2(d(item, "valor")));
            item.put("pct", total != 0 ? r2(d(item, "valor") / total * 100) : 0.0);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", r2(total));
        out.put("por_pessoa", porPessoa);
        out.put("classes", new ArrayList<>(classes.values()));
        return out;
    }
}
