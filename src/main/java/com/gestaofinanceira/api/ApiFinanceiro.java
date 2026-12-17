package com.gestaofinanceira.api;

import com.gestaofinanceira.api.Coerce.Coercer;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.fin.Backup;
import com.gestaofinanceira.fin.Calc;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.fin.Seed;
import com.gestaofinanceira.invest.InvestService;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.gestaofinanceira.fin.M.*;

/** Rotas do financeiro: estado, pessoas, configuração, mês, ano, metas, patrimônio, visão geral e CRUD genérico. */
@Component
public class ApiFinanceiro implements Rotas.Modulo {

    private final Calc calc;
    private final Seed seed;
    private final InvestService invest;
    private final Backup backup;
    private final java.time.Clock clock;

    public ApiFinanceiro(Calc calc, Seed seed, InvestService invest, Backup backup, java.time.Clock clock) {
        this.calc = calc;
        this.seed = seed;
        this.invest = invest;
        this.backup = backup;
        this.clock = clock;
    }

    static long id(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new ErroApi("Identificador inválido.", 404);
        }
    }

    // ------------------------------------------------------------------ registro das rotas
    @Override
    public void registrar(Rotas r) {
        r.add("GET", "/api/estado", (q, g) -> estado(q));
        r.add("POST", "/api/pessoas", (q, g) -> criarPessoa(q));
        r.add("PUT", "/api/pessoas/(\\d+)", (q, g) -> atualizarPessoa(q, id(g[0])));
        r.add("DELETE", "/api/pessoas/(\\d+)", (q, g) -> excluirPessoa(q, id(g[0])));

        r.add("GET", "/api/p/(\\d+)/config", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return configComSoma(calc.obterConfig(id(g[0])));
        });
        r.add("PUT", "/api/p/(\\d+)/config", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return atualizarConfig(q, id(g[0]), q.corpoOuVazio());
        });
        r.add("GET", "/api/p/(\\d+)/mes/(\\d{4})/(\\d{1,2})", (q, g) -> {
            q.checarPessoa(id(g[0]));
            mesValido(g[2]);
            return calc.resumoMes(id(g[0]), Integer.parseInt(g[1]), Integer.parseInt(g[2]));
        });
        r.add("PUT", "/api/p/(\\d+)/mes/(\\d{4})/(\\d{1,2})", (q, g) -> {
            q.checarPessoa(id(g[0]));
            mesValido(g[2]);
            return atualizarMes(q, id(g[0]), Integer.parseInt(g[1]), Integer.parseInt(g[2]), q.corpoOuVazio());
        });
        r.add("GET", "/api/p/(\\d+)/ano/(\\d{4})", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return calc.resumoAno(id(g[0]), Integer.parseInt(g[1]));
        });
        r.add("GET", "/api/p/(\\d+)/metas-resumo/(\\d{4})", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return calc.resumoMetas(id(g[0]), Integer.parseInt(g[1]));
        });
        r.add("GET", "/api/p/(\\d+)/patrimonio-resumo", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return calc.resumoPatrimonio(id(g[0]));
        });
        r.add("GET", "/api/geral/mes/(\\d{4})/(\\d{1,2})", (q, g) -> {
            q.exigir(q.plano.visaoGeral(), "A visão de todas as pessoas");
            mesValido(g[1]);
            return calc.resumoGeralMes(q.contaId, Integer.parseInt(g[0]), Integer.parseInt(g[1]));
        });
        r.add("GET", "/api/geral/ano/(\\d{4})", (q, g) -> {
            q.exigir(q.plano.visaoGeral(), "A visão de todas as pessoas");
            return calc.resumoGeralAno(q.contaId, Integer.parseInt(g[0]));
        });
        r.add("GET", "/api/geral/patrimonio", (q, g) -> {
            q.exigir(q.plano.visaoGeral(), "A visão de todas as pessoas");
            return calc.resumoGeralPatrimonio(q.contaId);
        });
        r.add("POST", "/api/p/(\\d+)/lancamentos/marcar", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return marcarPagos(q, id(g[0]), q.corpoOuVazio());
        });
        r.add("POST", "/api/p/(\\d+)/copiar-mes", (q, g) -> {
            q.checarPessoa(id(g[0]));
            return copiarMes(q, id(g[0]), q.corpoOuVazio());
        });

        // exportações
        r.add("GET", "/api/backup", (q, g) -> backup.exportar(q.contaId));
        r.add("GET", "/api/p/(\\d+)/export/lancamentos", (q, g) -> {
            q.checarPessoa(id(g[0]));
            q.exigir(q.plano.exportarCsv(), "A exportação em CSV");
            return exportarLancamentos(q, id(g[0]));
        });

        // CRUD genérico (por último: as rotas específicas acima têm prioridade)
        r.add("GET", "/api/p/(\\d+)/(\\w+)", (q, g) -> {
            Recurso rec = recurso(g[1]);
            q.checarPessoa(id(g[0]));
            return listar(q, g[1], rec, id(g[0]));
        });
        r.add("POST", "/api/p/(\\d+)/(\\w+)", (q, g) -> {
            Recurso rec = recurso(g[1]);
            q.checarPessoa(id(g[0]));
            return criar(q, g[1], rec, id(g[0]), q.corpoOuVazio());
        });
        r.add("PUT", "/api/p/(\\d+)/(\\w+)/(\\d+)", (q, g) -> {
            Recurso rec = recurso(g[1]);
            q.checarPessoa(id(g[0]));
            return atualizar(q, g[1], rec, id(g[0]), id(g[2]), q.corpoOuVazio());
        });
        r.add("DELETE", "/api/p/(\\d+)/(\\w+)/(\\d+)", (q, g) -> {
            Recurso rec = recurso(g[1]);
            q.checarPessoa(id(g[0]));
            return excluir(q, g[1], rec, id(g[0]), id(g[2]));
        });
    }

    private static Recurso recurso(String nome) {
        Recurso rec = Recurso.TODOS.get(nome);
        if (rec == null) {
            throw new ErroApi("Recurso desconhecido.", 404);
        }
        return rec;
    }

    private static void mesValido(String mes) {
        if (Integer.parseInt(mes) < 1 || Integer.parseInt(mes) > 12) {
            throw new ErroApi("Mês inválido.");
        }
    }

    // ------------------------------------------------------------------ estado e pessoas
    Map<String, Object> estado(Req q) {
        Map<String, Object> u = q.db.row("SELECT nome, login, email, papel, plano, assinatura_status, teste_ate FROM usuarios WHERE id=?", q.contaId);
        Plano p = q.plano;
        Map<String, Object> plano = new LinkedHashMap<>();
        plano.put("codigo", p.name());
        plano.put("rotulo", p.rotulo());
        plano.put("max_pessoas", p.maxPessoas());
        plano.put("max_ativos", p.maxAtivos() == Integer.MAX_VALUE ? null : p.maxAtivos());
        plano.put("cotacoes_automaticas", p.cotacoesAutomaticas());
        plano.put("ferramentas", p.projecoesEFerramentas());
        plano.put("exportar_csv", p.exportarCsv());
        plano.put("mercado_ciclo", p.mercadoCiclo());
        plano.put("visao_geral", p.visaoGeral());
        Map<String, Object> usuario = new LinkedHashMap<>();
        if (u != null) {
            usuario.put("nome", u.get("nome"));
            usuario.put("login", u.get("login"));
            usuario.put("email", u.get("email"));
            usuario.put("admin", "ADMIN".equals(s(u, "papel")));
            usuario.put("assinatura_status", u.get("assinatura_status"));
            usuario.put("teste_ate", u.get("teste_ate"));
            usuario.put("em_teste", u.get("teste_ate") != null && !"ADMIN".equals(s(u, "papel"))
                    && u.get("teste_ate") instanceof java.sql.Timestamp ts && ts.toLocalDateTime().isAfter(LocalDateTime.now(clock)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pessoas", q.db.rows("SELECT id, nome, cor, mercado, criado_em FROM pessoas WHERE conta_id=? ORDER BY id", q.contaId));
        out.put("hoje", calc.hoje().toString());
        out.put("meses", Calc.MESES);
        out.put("tipos", Calc.TIPOS);
        out.put("formas", Calc.FORMAS);
        out.put("usuario", usuario);
        out.put("plano", plano);
        return out;
    }

    Object criarPessoa(Req q) {
        long n = q.db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", q.contaId);
        if (n >= q.plano.maxPessoas()) {
            throw new ErroApi("O plano " + q.plano.rotulo() + " permite " + q.plano.maxPessoas()
                    + (q.plano.maxPessoas() == 1 ? " pessoa" : " pessoas")
                    + ". Faça upgrade em Conta → Assinatura para cadastrar mais.", 402);
        }
        Map<String, Object> b = q.corpoOuVazio();
        long pid;
        try {
            String cor = b.get("cor") == null || "".equals(b.get("cor")) ? null : (String) Coerce.cor(b.get("cor"));
            pid = seed.criarPessoa(q.contaId, Coerce.texto(b.get("nome")), cor);
        } catch (IllegalArgumentException e) {
            throw new ErroApi(e.getMessage());
        }
        return q.db.row("SELECT * FROM pessoas WHERE id=?", pid);
    }

    Object atualizarPessoa(Req q, long pid) {
        q.checarPessoa(pid);
        Map<String, Object> b = q.corpoOuVazio();
        if (b.containsKey("nome")) {
            String nome = Coerce.texto(b.get("nome"));
            if (nome.isEmpty() || nome.length() > 120) {
                throw new ErroApi("Informe o nome (até 120 caracteres).");
            }
            q.db.exec("UPDATE pessoas SET nome=? WHERE id=?", nome, pid);
        }
        if (b.containsKey("cor")) {
            q.db.exec("UPDATE pessoas SET cor=? WHERE id=?", Coerce.cor(b.get("cor")), pid);
        }
        if (b.containsKey("mercado")) {
            q.db.exec("UPDATE pessoas SET mercado=? WHERE id=?", Coerce.flag(b.get("mercado")), pid);
        }
        return q.db.row("SELECT * FROM pessoas WHERE id=?", pid);
    }

    Object excluirPessoa(Req q, long pid) {
        q.checarPessoa(pid);
        if (q.db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", q.contaId) <= 1) {
            throw new ErroApi("Mantenha ao menos uma pessoa na conta.");
        }
        q.db.exec("DELETE FROM pessoas WHERE id=?", pid);
        return Db.mapa("ok", true);
    }

    // ------------------------------------------------------------------ configuração do mês
    static Map<String, Object> configComSoma(Map<String, Object> cfg) {
        cfg.put("soma_pct", r2(d(cfg, "pct_necessidades") + d(cfg, "pct_desejos") + d(cfg, "pct_poupanca")));
        return cfg;
    }

    Object atualizarConfig(Req q, long pid, Map<String, Object> body) {
        Map<String, Coercer> campos = new LinkedHashMap<>();
        for (String k : List.of("pct_necessidades", "pct_desejos", "pct_poupanca", "renda_planejada", "limite_verde")) {
            campos.put(k, Coerce::decimal);
        }
        campos.put("carteira_no_patrimonio", Coerce::flag);
        List<String> sets = new ArrayList<>();
        List<Object> vals = new ArrayList<>();
        for (Map.Entry<String, Coercer> e : campos.entrySet()) {
            if (body.containsKey(e.getKey())) {
                Object v = e.getValue().apply(body.get(e.getKey()));
                if (v instanceof Number n && n.doubleValue() < 0) {
                    throw new ErroApi("Os valores não podem ser negativos.");
                }
                sets.add(e.getKey() + "=?");
                vals.add(v);
            }
        }
        if (!sets.isEmpty()) {
            if (!q.db.existe("SELECT 1 FROM config WHERE pessoa_id=?", pid)) {
                q.db.exec("INSERT INTO config (pessoa_id) VALUES (?)", pid);
            }
            vals.add(pid);
            q.db.exec("UPDATE config SET " + String.join(", ", sets) + " WHERE pessoa_id=?", vals.toArray());
        }
        return configComSoma(calc.obterConfig(pid));
    }

    Object atualizarMes(Req q, long pid, int ano, int mes, Map<String, Object> body) {
        calc.garantirMes(pid, ano, mes);
        Object v = body.get("renda_planejada");
        q.db.exec("UPDATE meses SET renda_planejada=? WHERE pessoa_id=? AND ano=? AND mes=?",
                v == null || "".equals(v) ? null : Coerce.decimal(v), pid, ano, mes);
        return calc.resumoMes(pid, ano, mes);
    }

    Object marcarPagos(Req q, long pid, Map<String, Object> body) {
        List<Long> ids = new ArrayList<>();
        Object lista = body.get("ids");
        if (lista instanceof List<?> l) {
            for (Object o : l) {
                ids.add(((Number) Coerce.fk(o == null ? 0 : o)).longValue());
            }
        }
        Object pago = Coerce.flag(body.containsKey("pago") ? body.get("pago") : Boolean.TRUE);
        if (!ids.isEmpty()) {
            String marcas = String.join(",", ids.stream().map(x -> "?").toList());
            List<Object> args = new ArrayList<>();
            args.add(pago);
            args.add(pid);
            args.addAll(ids);
            q.db.exec("UPDATE lancamentos SET pago=? WHERE pessoa_id=? AND id IN (" + marcas + ")", args.toArray());
        }
        return Db.mapa("ok", true, "alterados", ids.size());
    }

    @SuppressWarnings("unchecked")
    Object copiarMes(Req q, long pid, Map<String, Object> body) {
        Map<String, Object> de = body.get("de") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        Map<String, Object> para = body.get("para") instanceof Map<?, ?> m2 ? (Map<String, Object>) m2 : Map.of();
        int a1 = (Integer) Coerce.inteiro(de.get("ano"));
        int m1 = (Integer) Coerce.inteiro(de.get("mes"));
        int a2 = (Integer) Coerce.inteiro(para.get("ano"));
        int m2 = (Integer) Coerce.inteiro(para.get("mes"));
        if (m1 < 1 || m1 > 12 || m2 < 1 || m2 > 12) {
            throw new ErroApi("Mês inválido.");
        }
        calc.garantirMes(pid, a2, m2);
        int n = 0;
        for (Map<String, Object> l : q.db.rows("SELECT * FROM lancamentos WHERE pessoa_id=? AND ano=? AND mes=? AND fixa_id IS NULL", pid, a1, m1)) {
            q.db.insert("lancamentos", Db.mapa("pessoa_id", pid, "ano", a2, "mes", m2, "dia", Calc.diaValido(a2, m2, i(l, "dia")),
                    "descricao", s(l, "descricao"), "tipo", s(l, "tipo"), "valor", d(l, "valor"),
                    "categoria_id", l.get("categoria_id"), "forma", s(l, "forma"), "cartao_id", l.get("cartao_id"),
                    "pago", 0, "observacao", s(l, "observacao"), "meta_id", l.get("meta_id")));
            n++;
        }
        return Db.mapa("ok", true, "copiados", n);
    }

    // ------------------------------------------------------------------ CRUD genérico
    private static boolean investRecurso(String nome) {
        return nome.startsWith("invest_");
    }

    Object listar(Req q, String nome, Recurso rec, long pid) {
        if (investRecurso(nome)) {
            invest.garantir(pid);
        }
        if ("parcelamentos".equals(nome)) {
            return calc.listarParcelamentos(pid);
        }
        StringBuilder sql = new StringBuilder("SELECT * FROM " + rec.tabela() + " WHERE pessoa_id=?");
        List<Object> args = new ArrayList<>();
        args.add(pid);
        for (String filtro : List.of("ano", "mes", "secao")) {
            if (q.query.containsKey(filtro) && rec.campos().containsKey(filtro)) {
                sql.append(" AND ").append(filtro).append("=?");
                args.add("secao".equals(filtro) ? q.query.get(filtro) : (Object) Coerce.inteiro(q.query.get(filtro)));
            }
        }
        sql.append(" ORDER BY ").append(rec.ordem());
        List<Map<String, Object>> rows = q.db.rows(sql.toString(), args.toArray());
        return rows.stream().map(r -> serializar(nome, r)).toList();
    }

    private Map<String, Object> serializar(String nome, Map<String, Object> row) {
        Map<String, Object> d = new LinkedHashMap<>(row);
        if ("patrimonio".equals(nome)) {
            d.put("dados", calc.dadosJson(row));
        }
        return d;
    }

    private Map<String, Object> coagir(Recurso rec, Map<String, Object> body) {
        Map<String, Object> dados = new LinkedHashMap<>();
        for (Map.Entry<String, Coercer> e : rec.campos().entrySet()) {
            if (body.containsKey(e.getKey())) {
                dados.put(e.getKey(), e.getValue().apply(body.get(e.getKey())));
            }
        }
        return dados;
    }

    private void checarFks(Req q, Recurso rec, Map<String, Object> dados, long pid) {
        for (Map.Entry<String, String> fk : rec.fks().entrySet()) {
            Object v = dados.get(fk.getKey());
            if (v != null) {
                Db.validarIdentificador(fk.getValue());
                if (!q.db.existe("SELECT 1 FROM " + fk.getValue() + " WHERE id=? AND pessoa_id=?", v, pid)) {
                    throw new ErroApi(fk.getKey() + " não pertence a esta pessoa.");
                }
            }
        }
    }

    private Map<String, Object> linha(Req q, Recurso rec, long pid, long rid) {
        Map<String, Object> row = q.db.row("SELECT * FROM " + rec.tabela() + " WHERE id=? AND pessoa_id=?", rid, pid);
        if (row == null) {
            throw new ErroApi("Registro não encontrado.", 404);
        }
        return row;
    }

    Object criar(Req q, String nome, Recurso rec, long pid, Map<String, Object> body) {
        if (investRecurso(nome)) {
            invest.garantir(pid);
        }
        Map<String, Object> dados = coagir(rec, body);
        for (String o : rec.obrigatorios()) {
            Object v = dados.get(o);
            if (v == null || "".equals(v)) {
                throw new ErroApi("Campo obrigatório: " + o);
            }
        }
        checarFks(q, rec, dados, pid);
        ajustesAntes(nome, dados, null);
        validarExtra(q, nome, pid, dados, null);

        if ("lancamentos".equals(nome)) {
            int ano = dados.get("ano") == null ? 0 : (Integer) dados.get("ano");
            int mes = dados.get("mes") == null ? 0 : (Integer) dados.get("mes");
            if (mes < 1 || mes > 12 || ano < 1900) {
                throw new ErroApi("Informe ano e mês válidos.");
            }
            calc.garantirMes(pid, ano, mes);
            int dia = dados.get("dia") == null ? 1 : (Integer) dados.get("dia");
            dados.put("dia", Calc.diaValido(ano, mes, dia == 0 ? 1 : dia));
        }
        if ("fixas".equals(nome) && !dados.containsKey("ordem")) {
            dados.put("ordem", q.db.val("SELECT COALESCE(MAX(ordem),0)+1 FROM fixas WHERE pessoa_id=?", pid));
        }
        if ("invest_ativos".equals(nome)) {
            invest.checarLimiteAtivos(q, pid);
        }
        Map<String, Object> cols = new LinkedHashMap<>();
        cols.put("pessoa_id", pid);
        cols.putAll(dados);
        long rid = q.db.insert(rec.tabela(), cols);
        if ("fixas".equals(nome)) {
            calc.aplicarFixaNosMeses(rid);
        }
        return serializar(nome, linha(q, rec, pid, rid));
    }

    Object atualizar(Req q, String nome, Recurso rec, long pid, long rid, Map<String, Object> body) {
        Map<String, Object> atual = linha(q, rec, pid, rid);
        Map<String, Object> dados = coagir(rec, body);
        for (String o : rec.obrigatorios()) {
            if (dados.containsKey(o) && (dados.get(o) == null || "".equals(dados.get(o)))) {
                throw new ErroApi("Campo obrigatório: " + o);
            }
        }
        checarFks(q, rec, dados, pid);
        ajustesAntes(nome, dados, atual);
        validarExtra(q, nome, pid, dados, atual);

        if ("lancamentos".equals(nome)) {
            int ano = dados.containsKey("ano") ? (Integer) dados.get("ano") : i(atual, "ano");
            int mes = dados.containsKey("mes") ? (Integer) dados.get("mes") : i(atual, "mes");
            if (mes < 1 || mes > 12) {
                throw new ErroApi("Mês inválido.");
            }
            calc.garantirMes(pid, ano, mes);
            if (dados.containsKey("dia") || dados.containsKey("mes") || dados.containsKey("ano")) {
                int dia = dados.containsKey("dia") ? (Integer) dados.get("dia") : i(atual, "dia");
                dados.put("dia", Calc.diaValido(ano, mes, dia));
            }
            if (atual.get("fixa_id") != null && dados.keySet().stream().anyMatch(k -> !k.equals("pago") && !k.equals("meta_id"))) {
                dados.put("editado", 1);
            }
        }
        if (!dados.isEmpty()) {
            List<String> sets = new ArrayList<>();
            List<Object> args = new ArrayList<>();
            for (Map.Entry<String, Object> e : dados.entrySet()) {
                Db.validarIdentificador(e.getKey());
                sets.add(e.getKey() + "=?");
                args.add(e.getValue());
            }
            args.add(rid);
            args.add(pid);
            q.db.exec("UPDATE " + rec.tabela() + " SET " + String.join(", ", sets) + " WHERE id=? AND pessoa_id=?", args.toArray());
        }
        if ("fixas".equals(nome)) {
            calc.aplicarFixaNosMeses(rid);
        }
        return serializar(nome, linha(q, rec, pid, rid));
    }

    /** Regras que dependem de outras linhas do banco (duplicidade, vínculos). */
    private void validarExtra(Req q, String nome, long pid, Map<String, Object> dados, Map<String, Object> atual) {
        Long ident = atual == null ? null : l(atual, "id");
        if ("invest_ativos".equals(nome) && dados.containsKey("ticker")) {
            Map<String, Object> igual = ident == null
                    ? q.db.row("SELECT id FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=UPPER(?)", pid, dados.get("ticker"))
                    : q.db.row("SELECT id FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=UPPER(?) AND id<>?", pid, dados.get("ticker"), ident);
            if (igual != null) {
                throw new ErroApi("Já existe um ativo com o código " + dados.get("ticker") + ".");
            }
        }
        if ("invest_classes".equals(nome) && dados.get("pct_ideal") instanceof Number n && n.doubleValue() > 100) {
            throw new ErroApi("O percentual ideal não pode passar de 100%.");
        }
        if ("lancamentos".equals(nome) && atual != null && dados.containsKey("valor")
                && Math.abs(d(dados, "valor") - d(atual, "valor")) > 1e-9
                && q.db.existe("SELECT 1 FROM mercado_itens WHERE lancamento_id=?", ident)) {
            throw new ErroApi("Este lançamento tem itens de mercado: altere os itens para mudar o valor.");
        }
    }

    /** Regras de consistência que dependem do tipo de registro. */
    private static void ajustesAntes(String nome, Map<String, Object> dados, Map<String, Object> atual) {
        if ("lancamentos".equals(nome) || "fixas".equals(nome)) {
            Object forma = dados.containsKey("forma") ? dados.get("forma") : (atual == null ? null : atual.get("forma"));
            if (forma != null && !"cartao".equals(forma)) {
                dados.put("cartao_id", null);
            }
        }
        if ("lancamentos".equals(nome)) {
            Object tipo = dados.containsKey("tipo") ? dados.get("tipo") : (atual == null ? null : atual.get("tipo"));
            if (tipo != null && !"Poupança".equals(tipo)) {
                dados.put("meta_id", null);
            }
        }
        if ("parcelamentos".equals(nome)) {
            int n = dados.containsKey("parcelas") ? (Integer) dados.get("parcelas") : (atual == null ? 1 : i(atual, "parcelas"));
            if (n < 1) {
                throw new ErroApi("O número de parcelas deve ser pelo menos 1.");
            }
            double vt = dados.containsKey("valor_total") ? (Double) dados.get("valor_total") : (atual == null ? 0 : d(atual, "valor_total"));
            double vp = dados.containsKey("valor_parcela") ? (Double) dados.get("valor_parcela") : (atual == null ? 0 : d(atual, "valor_parcela"));
            if (vp == 0 && vt != 0) {
                dados.put("valor_parcela", Math.round(vt / n * 100.0) / 100.0);
            }
        }
        for (String k : List.of("dia", "dia_fechamento")) {
            if (dados.get(k) instanceof Integer v && (v < 0 || v > 31)) {
                throw new ErroApi("O dia deve estar entre 1 e 31.");
            }
        }
    }

    Object excluir(Req q, String nome, Recurso rec, long pid, long rid) {
        linha(q, rec, pid, rid);
        if ("fixas".equals(nome)) {
            // entradas fixas futuras ainda não pagas/editadas somem; o histórico permanece
            q.db.exec("DELETE FROM lancamentos WHERE fixa_id=? AND pago=0 AND editado=0", rid);
        }
        q.db.exec("DELETE FROM " + rec.tabela() + " WHERE id=? AND pessoa_id=?", rid, pid);
        return Db.mapa("ok", true);
    }

    // ------------------------------------------------------------------ exportação CSV
    Object exportarLancamentos(Req q, long pid) {
        int ano = q.query.containsKey("ano") ? (Integer) Coerce.inteiro(q.query.get("ano")) : calc.hoje().getYear();
        Csv csv = new Csv().linha("Ano", "Mês", "Dia", "Descrição", "Tipo", "Categoria", "Valor", "Forma", "Cartão", "Pago", "Observação");
        for (Map<String, Object> l : q.db.rows("SELECT l.*, c.nome AS categoria_nome, ct.nome AS cartao_nome FROM lancamentos l "
                + "LEFT JOIN categorias c ON c.id=l.categoria_id LEFT JOIN cartoes ct ON ct.id=l.cartao_id "
                + "WHERE l.pessoa_id=? AND l.ano=? ORDER BY l.mes, l.dia, l.id", pid, ano)) {
            csv.linha(l.get("ano"), l.get("mes"), l.get("dia"), s(l, "descricao"), s(l, "tipo"), s(l, "categoria_nome"),
                    l.get("valor"), s(l, "forma"), s(l, "cartao_nome"), b(l, "pago") ? "sim" : "não", s(l, "observacao"));
        }
        return csv.arquivo("lancamentos-" + ano + ".csv");
    }
}
