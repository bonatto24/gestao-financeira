package com.gestaofinanceira.fin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.invest.InvestService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.gestaofinanceira.fin.M.*;

/**
 * Regras de negócio do financeiro: geração de meses, parcelas, resumos mensais e anuais.
 * Port fiel de calc.py (mesmas convenções da planilha original):
 *  - "Realizado" conta apenas lançamentos marcados como pagos/recebidos.
 *  - Total gasto = Necessidades + Desejos + Poupança + parcelas do cartão.
 *  - Saldo = receitas realizadas − total gasto.
 *  - Termômetro = total gasto ÷ receitas (verde ≤ limite, limite < 100%, vermelho ≥ 100%).
 */
@Service
public class Calc {

    public static final String[] MESES = {"Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"};
    public static final String[] MESES_ABREV = {"Jan", "Fev", "Mar", "Abr", "Mai", "Jun",
            "Jul", "Ago", "Set", "Out", "Nov", "Dez"};
    public static final List<String> TIPOS = List.of("Renda", "Necessidades", "Desejos", "Poupança");
    public static final List<String> FORMAS = List.of("cartao", "pix", "dinheiro", "debito");
    public static final List<String> SECOES_PATRIMONIO = List.of("guardado", "investimento", "veiculo", "imovel", "bem");

    private final Db db;
    private final Clock clock;
    private final InvestService invest;
    private final ObjectMapper json;

    public Calc(Db db, Clock clock, InvestService invest, ObjectMapper json) {
        this.db = db;
        this.clock = clock;
        this.invest = invest;
        this.json = json;
    }

    // ----------------------------------------------------------------- utilidades
    public LocalDate hoje() {
        return LocalDate.now(clock);
    }

    public static int indice(int ano, int mes) {
        return ano * 12 + (mes - 1);
    }

    public static int[] deIndice(int i) {
        return new int[]{Math.floorDiv(i, 12), Math.floorMod(i, 12) + 1};
    }

    public static int[] ym(String texto) {
        String[] p = texto.split("-");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
    }

    public static String fmtYm(int ano, int mes) {
        return String.format(Locale.ROOT, "%04d-%02d", ano, mes);
    }

    public static int diaValido(int ano, int mes, int dia) {
        int ultimo = YearMonth.of(ano, mes).lengthOfMonth();
        return Math.max(1, Math.min(dia <= 0 ? 1 : dia, ultimo));
    }

    static Map<String, Object> mp(Object... kv) {
        return Db.mapa(kv);
    }

    // ----------------------------------------------------------------- leitura de dados
    public Map<String, Object> obterConfig(long pid) {
        Map<String, Object> row = db.row("SELECT * FROM config WHERE pessoa_id=?", pid);
        if (row != null) {
            return new LinkedHashMap<>(row);
        }
        return mp("pessoa_id", pid, "pct_necessidades", 50.0, "pct_desejos", 20.0, "pct_poupanca", 30.0,
                "renda_planejada", 0.0, "limite_verde", 80.0, "carteira_no_patrimonio", 1);
    }

    public double rendaPlanejadaMes(long pid, int ano, int mes, Map<String, Object> cfg) {
        Map<String, Object> row = db.row("SELECT renda_planejada FROM meses WHERE pessoa_id=? AND ano=? AND mes=?", pid, ano, mes);
        if (row != null && row.get("renda_planejada") != null) {
            return d(row, "renda_planejada");
        }
        return d(cfg, "renda_planejada");
    }

    // ------------------------------------------------------- meses e entradas fixas
    public boolean mesGerado(long pid, int ano, int mes) {
        return db.existe("SELECT 1 FROM meses WHERE pessoa_id=? AND ano=? AND mes=?", pid, ano, mes);
    }

    public List<Map<String, Object>> fixasAtivasNoMes(long pid, int ano, int mes) {
        String ref = fmtYm(ano, mes);
        return db.rows("SELECT * FROM fixas WHERE pessoa_id=? "
                + "AND (inicio IS NULL OR inicio='' OR inicio <= ?) "
                + "AND (fim IS NULL OR fim='' OR fim >= ?) ORDER BY ordem, id", pid, ref, ref);
    }

    /** Um mês passado nasce 'pago'; o mês atual, só o que já venceu; o futuro, nada. */
    static int pagoPadrao(int ano, int mes, int dia, LocalDate ref) {
        int alvo = indice(ano, mes);
        int atual = indice(ref.getYear(), ref.getMonthValue());
        if (alvo < atual) {
            return 1;
        }
        if (alvo == atual) {
            return dia <= ref.getDayOfMonth() ? 1 : 0;
        }
        return 0;
    }

    private void inserirInstanciaFixa(Map<String, Object> f, int ano, int mes, LocalDate ref) {
        long pid = l(f, "pessoa_id");
        long fid = l(f, "id");
        if (db.existe("SELECT 1 FROM lancamentos WHERE pessoa_id=? AND ano=? AND mes=? AND fixa_id=?", pid, ano, mes, fid)) {
            return;   // equivale ao INSERT OR IGNORE
        }
        int dia = diaValido(ano, mes, i(f, "dia"));
        db.insert("lancamentos", mp("pessoa_id", pid, "ano", ano, "mes", mes, "dia", dia,
                "descricao", s(f, "descricao"), "tipo", s(f, "tipo"), "valor", d(f, "valor"),
                "categoria_id", f.get("categoria_id"), "forma", s(f, "forma"), "cartao_id", f.get("cartao_id"),
                "pago", pagoPadrao(ano, mes, dia, ref), "observacao", s(f, "observacao"), "fixa_id", fid));
    }

    /** Cria o mês (e as entradas fixas dele) na primeira vez que é aberto. */
    public boolean garantirMes(long pid, int ano, int mes) {
        if (mesGerado(pid, ano, mes)) {
            return false;
        }
        LocalDate ref = hoje();
        db.exec("INSERT INTO meses (pessoa_id, ano, mes) VALUES (?,?,?)", pid, ano, mes);
        for (Map<String, Object> f : fixasAtivasNoMes(pid, ano, mes)) {
            inserirInstanciaFixa(f, ano, mes, ref);
        }
        return true;
    }

    /** Depois de criar/editar uma fixa: reflete nos meses que já existem. */
    public void aplicarFixaNosMeses(long fixaId) {
        LocalDate ref = hoje();
        Map<String, Object> f = db.row("SELECT * FROM fixas WHERE id=?", fixaId);
        if (f == null) {
            return;
        }
        long pid = l(f, "pessoa_id");
        String inicio = s(f, "inicio");
        String fim = s(f, "fim");
        for (Map<String, Object> m : db.rows("SELECT ano, mes FROM meses WHERE pessoa_id=?", pid)) {
            String refM = fmtYm(i(m, "ano"), i(m, "mes"));
            boolean dentro = (inicio.isEmpty() || inicio.compareTo(refM) <= 0) && (fim.isEmpty() || fim.compareTo(refM) >= 0);
            if (dentro) {
                inserirInstanciaFixa(f, i(m, "ano"), i(m, "mes"), ref);
            } else {   // saiu da vigência: remove só o que ainda não foi pago nem editado
                db.exec("DELETE FROM lancamentos WHERE fixa_id=? AND ano=? AND mes=? AND pago=0 AND editado=0",
                        fixaId, i(m, "ano"), i(m, "mes"));
            }
        }
        // propaga mudanças para instâncias de meses atuais/futuros ainda não mexidas
        int limite = indice(ref.getYear(), ref.getMonthValue());
        for (Map<String, Object> lan : db.rows("SELECT id, ano, mes FROM lancamentos WHERE fixa_id=? AND editado=0 AND pago=0 "
                + "AND (ano*12 + mes - 1) >= ?", fixaId, limite)) {
            db.exec("UPDATE lancamentos SET descricao=?, tipo=?, valor=?, categoria_id=?, forma=?, cartao_id=?, "
                            + "observacao=?, dia=? WHERE id=?",
                    s(f, "descricao"), s(f, "tipo"), d(f, "valor"), f.get("categoria_id"), s(f, "forma"),
                    f.get("cartao_id"), s(f, "observacao"), diaValido(i(lan, "ano"), i(lan, "mes"), i(f, "dia")), l(lan, "id"));
        }
    }

    // ------------------------------------------------------------------- parcelas
    public static double valorDaParcela(Map<String, Object> p) {
        double vp = d(p, "valor_parcela");
        if (vp > 0) {
            return r2(vp);
        }
        int n = Math.max(i(p, "parcelas"), 1);
        return r2(d(p, "valor_total") / n);
    }

    public List<Map<String, Object>> parcelasDoMes(long pid, int ano, int mes) {
        String ref = fmtYm(ano, mes);
        int alvo = indice(ano, mes);
        List<Map<String, Object>> saida = new ArrayList<>();
        for (Map<String, Object> p : db.rows("SELECT p.*, c.nome AS cartao_nome FROM parcelamentos p "
                + "LEFT JOIN cartoes c ON c.id = p.cartao_id WHERE p.pessoa_id=? AND p.inicio <= ? ORDER BY p.id", pid, ref)) {
            int[] ini = ym(s(p, "inicio"));
            int k = alvo - indice(ini[0], ini[1]) + 1;
            if (k >= 1 && k <= i(p, "parcelas")) {
                saida.add(mp("parcelamento_id", p.get("id"), "descricao", s(p, "descricao"),
                        "cartao_id", p.get("cartao_id"), "cartao_nome", p.get("cartao_nome"),
                        "dia", diaValido(ano, mes, i(p, "dia")), "valor_total", p.get("valor_total"),
                        "parcelas", p.get("parcelas"), "parcela_atual", k, "valor", valorDaParcela(p),
                        "categoria_id", p.get("categoria_id"), "observacao", s(p, "observacao")));
            }
        }
        return saida;
    }

    public List<Map<String, Object>> listarParcelamentos(long pid) {
        LocalDate ref = hoje();
        int agora = indice(ref.getYear(), ref.getMonthValue());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> p : db.rows("SELECT p.*, c.nome AS cartao_nome FROM parcelamentos p "
                + "LEFT JOIN cartoes c ON c.id=p.cartao_id WHERE p.pessoa_id=? ORDER BY p.inicio DESC, p.id DESC", pid)) {
            Map<String, Object> dd = new LinkedHashMap<>(p);
            int[] iniYm = ym(s(p, "inicio"));
            int ini = indice(iniYm[0], iniYm[1]);
            int n = i(p, "parcelas");
            double vp = valorDaParcela(p);
            dd.put("valor_parcela_efetivo", vp);
            int[] fimYm = deIndice(ini + n - 1);
            dd.put("fim", fmtYm(fimYm[0], fimYm[1]));
            int pagas = Math.max(0, Math.min(n, agora - ini + 1));
            dd.put("pagas", pagas);
            dd.put("restantes", n - pagas);
            dd.put("saldo_devedor", r2((n - pagas) * vp));
            dd.put("ativo", pagas < n);
            out.add(dd);
        }
        return out;
    }

    // ---------------------------------------------------------------- termômetro
    public static String nivelTermometro(double pct, double limiteVerde, boolean temBase) {
        if (!temBase) {
            return "neutro";
        }
        if (pct <= limiteVerde) {
            return "verde";
        }
        if (pct < 100) {
            return "limite";
        }
        return "vermelho";
    }

    /** {rótulo, mensagem} — textos próprios do app. */
    public static String[] mensagemTermometro(String nivel, double pct, String nomeMes, boolean anual) {
        String p = String.format(Locale.ROOT, "%.0f%%", pct);
        String periodo = anual ? "o ano" : (nomeMes != null ? nomeMes : "o mês");
        String sujeito = anual ? "O ano" : (nomeMes != null ? nomeMes : "O mês");
        return switch (nivel) {
            case "verde" -> new String[]{"No verde 🟢", sujeito + " está tranquilo: " + p + " da renda comprometida. "
                    + "Mantenha o ritmo e use a folga para suas metas."};
            case "limite" -> new String[]{"No limite 🟡", "Atenção: " + p + " da renda de " + periodo + " já foi usada. "
                    + "Segure os desejos para não passar de 100%."};
            case "vermelho" -> new String[]{"No vermelho 🔴", "Os gastos de " + periodo + " chegaram a " + p + " da renda. "
                    + "Revise desejos e parcelas para voltar ao azul."};
            default -> new String[]{"Sem receitas ainda", "Registre e marque as receitas como recebidas para ver o termômetro."};
        };
    }

    private static double pct1(double parte, double base) {
        return base > 0 ? r(parte / base * 100, 1) : 0.0;
    }

    // ------------------------------------------------------------- núcleo mensal
    List<Map<String, Object>> carregarLancamentos(long pid, int ano, int mes) {
        return db.rows("SELECT l.*, c.nome AS categoria_nome, c.emoji AS categoria_emoji, c.itens AS categoria_itens, "
                + "(SELECT COUNT(*) FROM mercado_itens mi WHERE mi.lancamento_id = l.id) AS n_itens, "
                + "f.ordem AS fixa_ordem, ct.nome AS cartao_nome FROM lancamentos l "
                + "LEFT JOIN categorias c ON c.id = l.categoria_id LEFT JOIN fixas f ON f.id = l.fixa_id "
                + "LEFT JOIN cartoes ct ON ct.id = l.cartao_id WHERE l.pessoa_id=? AND l.ano=? AND l.mes=? "
                + "ORDER BY CASE WHEN l.fixa_id IS NULL THEN 1 ELSE 0 END, COALESCE(f.ordem, 0), l.dia, l.id", pid, ano, mes);
    }

    private Map<String, Object> totais(List<Map<String, Object>> lancs, List<Map<String, Object>> parcelas) {
        Map<String, Double> real = new HashMap<>();
        Map<String, Double> prev = new HashMap<>();
        for (String t : TIPOS) {
            real.put(t, 0.0);
            prev.put(t, 0.0);
        }
        for (Map<String, Object> la : lancs) {
            String t = s(la, "tipo");
            prev.merge(t, d(la, "valor"), Double::sum);
            if (b(la, "pago")) {
                real.merge(t, d(la, "valor"), Double::sum);
            }
        }
        double par = parcelas.stream().mapToDouble(p -> d(p, "valor")).sum();
        double gasto = real.get("Necessidades") + real.get("Desejos") + real.get("Poupança") + par;
        double gastoPrev = prev.get("Necessidades") + prev.get("Desejos") + prev.get("Poupança") + par;
        Map<String, Object> previsto = mp("renda", r2(prev.get("Renda")), "necessidades", r2(prev.get("Necessidades")),
                "desejos", r2(prev.get("Desejos")), "poupanca", r2(prev.get("Poupança")), "parcelas", r2(par),
                "gasto_total", r2(gastoPrev), "saldo", r2(prev.get("Renda") - gastoPrev));
        return mp("renda", r2(real.get("Renda")), "necessidades", r2(real.get("Necessidades")),
                "desejos", r2(real.get("Desejos")), "poupanca", r2(real.get("Poupança")),
                "parcelas", r2(par), "gasto_total", r2(gasto), "saldo", r2(real.get("Renda") - gasto),
                "previsto", previsto);
    }

    private List<Map<String, Object>> usoCartoes(long pid, List<Map<String, Object>> lancs, List<Map<String, Object>> parcelas) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> c : db.rows("SELECT * FROM cartoes WHERE pessoa_id=? ORDER BY ordem, id", pid)) {
            long cid = l(c, "id");
            double compras = 0;
            for (Map<String, Object> la : lancs) {
                if (b(la, "pago") && la.get("cartao_id") != null && l(la, "cartao_id") == cid && !"Renda".equals(s(la, "tipo"))) {
                    compras += d(la, "valor");
                }
            }
            double par = 0;
            for (Map<String, Object> p : parcelas) {
                if (p.get("cartao_id") != null && l(p, "cartao_id") == cid) {
                    par += d(p, "valor");
                }
            }
            double usado = compras + par;
            double lim = d(c, "limite");
            out.add(mp("id", cid, "nome", s(c, "nome"), "banco", s(c, "banco"), "cor", s(c, "cor"),
                    "limite", r2(lim), "dia_fechamento", c.get("dia_fechamento"), "ativo", c.get("ativo"),
                    "compras", r2(compras), "parcelas", r2(par), "usado", r2(usado),
                    "disponivel", r2(lim - usado), "pct_usado", lim > 0 ? r(usado / lim * 100, 1) : 0.0));
        }
        return out;
    }

    private List<Map<String, Object>> porCategoria(long pid, List<Map<String, Object>> lancs, List<Map<String, Object>> parcelas) {
        Map<Long, Double> soma = new LinkedHashMap<>();   // chave -1 = sem categoria
        for (Map<String, Object> la : lancs) {
            if (b(la, "pago") && !"Renda".equals(s(la, "tipo"))) {
                Long cid = idOuNull(la, "categoria_id");
                soma.merge(cid == null ? -1L : cid, d(la, "valor"), Double::sum);
            }
        }
        for (Map<String, Object> p : parcelas) {
            Long cid = idOuNull(p, "categoria_id");
            soma.merge(cid == null ? -1L : cid, d(p, "valor"), Double::sum);
        }
        Map<Long, Map<String, Object>> cats = new HashMap<>();
        for (Map<String, Object> c : db.rows("SELECT id, emoji, nome FROM categorias WHERE pessoa_id=?", pid)) {
            cats.put(l(c, "id"), c);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<Long, Double> e : soma.entrySet()) {
            if (e.getValue() <= 0) {
                continue;
            }
            Map<String, Object> c = cats.get(e.getKey());
            out.add(mp("categoria_id", e.getKey() == -1L ? null : e.getKey(), "emoji", c != null ? s(c, "emoji") : "💳",
                    "nome", c != null ? s(c, "nome") : "Sem categoria", "total", r2(e.getValue())));
        }
        out.sort((a, bb) -> Double.compare(d(bb, "total"), d(a, "total")));
        return out;
    }

    public Map<String, Object> resumoMes(long pid, int ano, int mes) {
        Map<String, Object> cfg = obterConfig(pid);
        garantirMes(pid, ano, mes);
        List<Map<String, Object>> lancs = carregarLancamentos(pid, ano, mes);
        List<Map<String, Object>> parcelas = parcelasDoMes(pid, ano, mes);
        Map<String, Object> t = totais(lancs, parcelas);
        double planejada = rendaPlanejadaMes(pid, ano, mes, cfg);
        double renda = d(t, "renda");
        double gastoTotal = d(t, "gasto_total");
        double base = renda > 0 ? renda : planejada;
        double pct = pct1(gastoTotal, base);
        String nivel = nivelTermometro(pct, d(cfg, "limite_verde"), base > 0);
        if (base <= 0 && gastoTotal > 0) {
            nivel = "neutro";
        }
        String[] msg = mensagemTermometro(nivel, pct, MESES[mes - 1], false);

        Map<String, Object> baldes = new LinkedHashMap<>();
        String[][] campos = {{"necessidades", "pct_necessidades"}, {"desejos", "pct_desejos"}, {"poupanca", "pct_poupanca"}};
        for (String[] c : campos) {
            double metaPct = d(cfg, c[1]);
            double metaVal = base * metaPct / 100;
            double gasto = d(t, c[0]);
            baldes.put(c[0], mp("pct_meta", metaPct, "meta", r2(metaVal), "gasto", r2(gasto),
                    "restante", r2(metaVal - gasto), "pct_usado", metaVal > 0 ? r(gasto / metaVal * 100, 1) : 0.0));
        }

        int dias = YearMonth.of(ano, mes).lengthOfMonth();
        double[] porDia = new double[dias];
        for (Map<String, Object> la : lancs) {
            String tp = s(la, "tipo");
            if (b(la, "pago") && ("Necessidades".equals(tp) || "Desejos".equals(tp))) {
                porDia[diaValido(ano, mes, i(la, "dia")) - 1] += d(la, "valor");
            }
        }
        for (Map<String, Object> p : parcelas) {
            porDia[i(p, "dia") - 1] += d(p, "valor");
        }
        double acum = 0;
        List<Map<String, Object>> serieDia = new ArrayList<>();
        for (int k = 0; k < dias; k++) {
            acum += porDia[k];
            serieDia.add(mp("dia", k + 1, "total", r2(porDia[k]), "acumulado", r2(acum)));
        }
        double assin = 0;
        for (Map<String, Object> la : lancs) {
            if (b(la, "pago") && !"Renda".equals(s(la, "tipo")) && s(la, "categoria_nome").toLowerCase(Locale.ROOT).startsWith("assinatura")) {
                assin += d(la, "valor");
            }
        }
        Map<String, Object> termo = mp("pct", pct, "nivel", nivel, "rotulo", msg[0], "mensagem", msg[1],
                "limite_verde", cfg.get("limite_verde"));
        return mp("ano", ano, "mes", mes, "nome_mes", MESES[mes - 1], "config", cfg,
                "renda_planejada", r2(planejada), "base_renda", r2(base), "totais", t, "termometro", termo,
                "baldes", baldes, "cartoes", usoCartoes(pid, lancs, parcelas),
                "por_categoria", porCategoria(pid, lancs, parcelas), "por_dia", serieDia,
                "assinaturas", r2(assin), "lancamentos", lancs, "parcelas", parcelas);
    }

    // ----------------------------------------------------------------- balanço anual
    @SuppressWarnings("unchecked")
    public Map<String, Object> resumoAno(long pid, int ano) {
        Map<String, Object> cfg = obterConfig(pid);
        List<Map<String, Object>> meses = new ArrayList<>();
        Map<String, Double> tot = new HashMap<>();
        Map<Long, Double> porCat = new LinkedHashMap<>();
        List<Map<String, Object>> cartoes = db.rows("SELECT id, nome, cor FROM cartoes WHERE pessoa_id=? ORDER BY ordem, id", pid);
        Map<Long, Double> cartaoTot = new LinkedHashMap<>();
        for (Map<String, Object> c : cartoes) {
            cartaoTot.put(l(c, "id"), 0.0);
        }
        Map<Long, Map<String, Object>> cats = new HashMap<>();
        for (Map<String, Object> c : db.rows("SELECT id, emoji, nome FROM categorias WHERE pessoa_id=?", pid)) {
            cats.put(l(c, "id"), c);
        }
        String[] chaves = {"renda", "necessidades", "desejos", "poupanca", "parcelas", "gasto_total", "saldo"};
        for (int m = 1; m <= 12; m++) {
            boolean gerado = mesGerado(pid, ano, m);
            List<Map<String, Object>> lancs = gerado ? carregarLancamentos(pid, ano, m) : new ArrayList<>();
            List<Map<String, Object>> parcelas = parcelasDoMes(pid, ano, m);
            Map<String, Object> t = totais(lancs, parcelas);
            Map<String, Object> uso = new LinkedHashMap<>();
            for (Map<String, Object> u : usoCartoes(pid, lancs, parcelas)) {
                uso.put(String.valueOf(l(u, "id")), u.get("usado"));
                cartaoTot.merge(l(u, "id"), d(u, "usado"), Double::sum);
            }
            for (Map<String, Object> item : porCategoria(pid, lancs, parcelas)) {
                Long cid = idOuNull(item, "categoria_id");
                porCat.merge(cid == null ? -1L : cid, d(item, "total"), Double::sum);
            }
            double base = d(t, "renda");
            double pct = pct1(d(t, "gasto_total"), base);
            Map<String, Object> previsto = (Map<String, Object>) t.get("previsto");
            if (!gerado) {   // mês nunca aberto: mostra o previsto das entradas fixas
                double prevRenda = 0;
                double prevGasto = 0;
                for (Map<String, Object> f : fixasAtivasNoMes(pid, ano, m)) {
                    if ("Renda".equals(s(f, "tipo"))) {
                        prevRenda += d(f, "valor");
                    } else {
                        prevGasto += d(f, "valor");
                    }
                }
                previsto.put("renda", r2(prevRenda));
                previsto.put("gasto_total", r2(prevGasto + d(t, "parcelas")));
                previsto.put("saldo", r2(prevRenda - prevGasto - d(t, "parcelas")));
            }
            meses.add(mp("mes", m, "nome", MESES_ABREV[m - 1], "gerado", gerado, "entradas", t.get("renda"),
                    "saidas", r2(d(t, "necessidades") + d(t, "desejos")), "poupado", t.get("poupanca"),
                    "parcelas", t.get("parcelas"), "saldo", t.get("saldo"), "gasto_total", t.get("gasto_total"),
                    "pct", pct, "previsto", previsto, "cartoes", usoCartoesPorId(cartoes, lancs, parcelas, pid)));
            for (String k : chaves) {
                tot.merge(k, d(t, k), Double::sum);
            }
        }
        double renda = tot.getOrDefault("renda", 0.0);
        double gastoTotal = tot.getOrDefault("gasto_total", 0.0);
        double pctAno = pct1(gastoTotal, renda);
        String nivel = nivelTermometro(pctAno, d(cfg, "limite_verde"), renda > 0);
        String[] msg = mensagemTermometro(nivel, pctAno, null, true);
        List<Map<String, Object>> categorias = new ArrayList<>();
        for (Map.Entry<Long, Double> e : porCat.entrySet()) {
            Map<String, Object> c = cats.get(e.getKey());
            categorias.add(mp("categoria_id", e.getKey() == -1L ? null : e.getKey(), "emoji", c != null ? s(c, "emoji") : "💳",
                    "nome", c != null ? s(c, "nome") : "Sem categoria", "total", r2(e.getValue())));
        }
        categorias.sort((a, bb) -> Double.compare(d(bb, "total"), d(a, "total")));
        List<Map<String, Object>> objetivos = db.rows("SELECT * FROM objetivos_ano WHERE pessoa_id=? AND ano=? ORDER BY ordem, id", pid, ano);
        List<Map<String, Object>> cartoesOut = new ArrayList<>();
        double totalCartoes = 0;
        for (Map<String, Object> c : cartoes) {
            double v = cartaoTot.getOrDefault(l(c, "id"), 0.0);
            totalCartoes += v;
            cartoesOut.add(mp("id", c.get("id"), "nome", s(c, "nome"), "cor", s(c, "cor"), "total", r2(v)));
        }
        return mp("ano", ano, "meses", meses,
                "totais", mp("entradas", r2(renda), "saidas", r2(tot.getOrDefault("necessidades", 0.0) + tot.getOrDefault("desejos", 0.0)),
                        "poupado", r2(tot.getOrDefault("poupanca", 0.0)), "parcelas", r2(tot.getOrDefault("parcelas", 0.0)),
                        "gasto_total", r2(gastoTotal), "saldo", r2(tot.getOrDefault("saldo", 0.0))),
                "cartoes", cartoesOut, "total_cartoes", r2(totalCartoes),
                "termometro", mp("pct", pctAno, "nivel", nivel, "rotulo", msg[0], "mensagem", msg[1], "limite_verde", cfg.get("limite_verde")),
                "por_categoria", categorias, "objetivos", objetivos);
    }

    /** {id do cartão: usado no mês}, no formato que o front-end espera (chaves como texto). */
    private Map<String, Object> usoCartoesPorId(List<Map<String, Object>> cartoes, List<Map<String, Object>> lancs,
                                                List<Map<String, Object>> parcelas, long pid) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map<String, Object> u : usoCartoes(pid, lancs, parcelas)) {
            m.put(String.valueOf(l(u, "id")), u.get("usado"));
        }
        return m;
    }

    // --------------------------------------------------------------------- metas
    public Map<String, Object> resumoMetas(long pid, int ano) {
        List<Map<String, Object>> metas = new ArrayList<>();
        for (Map<String, Object> m : db.rows("SELECT * FROM metas WHERE pessoa_id=? ORDER BY ordem, id", pid)) {
            double acumulado = 0;
            double[] porMes = new double[12];
            for (Map<String, Object> r : db.rows("SELECT ano, mes, SUM(valor) AS total FROM lancamentos WHERE pessoa_id=? AND meta_id=? "
                    + "AND tipo='Poupança' AND pago=1 GROUP BY ano, mes", pid, l(m, "id"))) {
                acumulado += d(r, "total");
                if (i(r, "ano") == ano) {
                    porMes[i(r, "mes") - 1] = r2(d(r, "total"));
                }
            }
            double poupado = acumulado + d(m, "valor_inicial");
            double total = d(m, "valor_total");
            double somaMes = 0;
            List<Double> pm = new ArrayList<>();
            for (double v : porMes) {
                somaMes += v;
                pm.add(v);
            }
            Map<String, Object> linha = new LinkedHashMap<>(m);
            linha.put("poupado", r2(poupado));
            linha.put("poupado_ano", r2(somaMes));
            linha.put("restante", r2(Math.max(total - poupado, 0)));
            linha.put("pct", total > 0 ? r(poupado / total * 100, 1) : 0.0);
            linha.put("por_mes", pm);
            metas.add(linha);
        }
        double[] serie = new double[12];
        for (Map<String, Object> r : db.rows("SELECT mes, SUM(valor) AS total FROM lancamentos WHERE pessoa_id=? AND ano=? "
                + "AND tipo='Poupança' AND pago=1 GROUP BY mes", pid, ano)) {
            serie[i(r, "mes") - 1] = r2(d(r, "total"));
        }
        List<Double> serieL = new ArrayList<>();
        double soma = 0;
        for (double v : serie) {
            serieL.add(v);
            soma += v;
        }
        List<Map<String, Object>> aportes = db.rows("SELECT id, ano, mes, dia, descricao, valor, pago, meta_id FROM lancamentos "
                + "WHERE pessoa_id=? AND ano=? AND tipo='Poupança' ORDER BY mes, dia, id", pid, ano);
        return mp("ano", ano, "metas", metas, "poupanca_por_mes", serieL, "aportes", aportes, "total_ano", r2(soma));
    }

    // ----------------------------------------------------------------- patrimônio
    public Map<String, Object> dadosJson(Map<String, Object> row) {
        try {
            String txt = s(row, "dados");
            return txt.isBlank() ? new LinkedHashMap<>() : json.readValue(txt, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private static double num(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return v == null ? 0 : Double.parseDouble(v.toString().replace(",", "."));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Resumo do patrimônio. Com a opção "carteira no patrimônio" ligada (padrão), o valor da carteira de investimentos
     * entra automaticamente na seção "investimento", e os itens manuais marcados como "já está na carteira"
     * (duplica_carteira) deixam de ser somados, para não contar duas vezes.
     */
    public Map<String, Object> resumoPatrimonio(long pid) {
        boolean incluir = b(obterConfig(pid), "carteira_no_patrimonio");
        Map<String, List<Map<String, Object>>> secoes = new LinkedHashMap<>();
        Map<String, Double> totais = new LinkedHashMap<>();
        for (String sec : SECOES_PATRIMONIO) {
            secoes.put(sec, new ArrayList<>());
            totais.put(sec, 0.0);
        }
        double ignorado = 0;
        for (Map<String, Object> r : db.rows("SELECT * FROM patrimonio WHERE pessoa_id=? ORDER BY secao, ordem, id", pid)) {
            Map<String, Object> linha = new LinkedHashMap<>(r);
            Map<String, Object> dados = dadosJson(r);
            linha.put("dados", dados);
            String sec = s(r, "secao");
            if ("veiculo".equals(sec)) {
                linha.put("custo_anual", r2(num(dados.get("seguro")) + num(dados.get("ipva"))));
            } else if ("imovel".equals(sec)) {
                linha.put("custo_anual", r2(num(dados.get("condominio")) + num(dados.get("iptu"))));
            }
            boolean duplica = incluir && b(r, "duplica_carteira");
            linha.put("ignorado", duplica);
            if (secoes.containsKey(sec)) {
                secoes.get(sec).add(linha);
                if (duplica) {
                    ignorado += d(r, "valor");
                } else {
                    totais.merge(sec, d(r, "valor"), Double::sum);
                }
            }
        }
        Map<String, Object> carteira = new LinkedHashMap<>();
        Map<String, Object> val = invest.valorCarteira(pid);
        carteira.put("incluida", incluir);
        carteira.put("total", incluir ? val.get("total") : 0.0);
        carteira.put("ativos", val.get("ativos"));
        carteira.put("caixa", val.get("caixa"));
        carteira.put("valor_calculado", val.get("total"));
        carteira.put("itens_ignorados", r2(ignorado));
        if (incluir) {
            totais.merge("investimento", d(val, "total"), Double::sum);
        }
        Map<String, Object> totaisOut = new LinkedHashMap<>();
        double geral = 0;
        for (Map.Entry<String, Double> e : totais.entrySet()) {
            totaisOut.put(e.getKey(), r2(e.getValue()));
            geral += e.getValue();
        }
        return mp("secoes", secoes, "totais", totaisOut, "total_geral", r2(geral), "carteira", carteira);
    }

    // ------------------------------------------------------------ visão geral (todas as pessoas da conta)
    private List<Map<String, Object>> pessoas(long contaId) {
        return db.rows("SELECT id, nome, cor FROM pessoas WHERE conta_id=? ORDER BY id", contaId);
    }

    private static List<Map<String, Object>> somarPorCategoria(List<Map<String, Object>> itens) {
        Map<String, Map<String, Object>> acum = new LinkedHashMap<>();
        for (Map<String, Object> it : itens) {
            String chave = s(it, "nome").trim().toLowerCase(Locale.ROOT);
            Map<String, Object> a = acum.get(chave);
            if (a != null) {
                a.put("total", d(a, "total") + d(it, "total"));
            } else {
                acum.put(chave, mp("emoji", it.get("emoji"), "nome", it.get("nome"), "total", d(it, "total")));
            }
        }
        List<Map<String, Object>> saida = new ArrayList<>();
        for (Map<String, Object> a : acum.values()) {
            a.put("total", r2(d(a, "total")));
            saida.add(a);
        }
        saida.sort((x, y) -> Double.compare(d(y, "total"), d(x, "total")));
        return saida;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> resumoGeralMes(long contaId, int ano, int mes) {
        String[] chaves = {"renda", "necessidades", "desejos", "poupanca", "parcelas", "gasto_total", "saldo"};
        Map<String, Double> tot = new LinkedHashMap<>();
        Map<String, Double> prev = new LinkedHashMap<>();
        for (String k : chaves) {
            tot.put(k, 0.0);
            prev.put(k, 0.0);
        }
        double base = 0;
        double limite = 80;
        boolean primeiro = true;
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        List<Map<String, Object>> categorias = new ArrayList<>();
        for (Map<String, Object> p : pessoas(contaId)) {
            Map<String, Object> r = resumoMes(l(p, "id"), ano, mes);
            Map<String, Object> termo = (Map<String, Object>) r.get("termometro");
            if (primeiro) {
                limite = d(termo, "limite_verde");
                primeiro = false;
            }
            Map<String, Object> t = (Map<String, Object>) r.get("totais");
            Map<String, Object> tp = (Map<String, Object>) t.get("previsto");
            Map<String, Object> totaisPessoa = new LinkedHashMap<>();
            for (String k : chaves) {
                tot.merge(k, d(t, k), Double::sum);
                prev.merge(k, d(tp, k), Double::sum);
                totaisPessoa.put(k, t.get(k));
            }
            base += d(r, "base_renda");
            categorias.addAll((List<Map<String, Object>>) r.get("por_categoria"));
            porPessoa.add(mp("id", p.get("id"), "nome", s(p, "nome"), "cor", s(p, "cor"), "totais", totaisPessoa,
                    "pct", termo.get("pct"), "nivel", termo.get("nivel")));
        }
        double pct = pct1(tot.get("gasto_total"), base);
        String nivel = nivelTermometro(pct, limite, base > 0);
        if (base <= 0 && tot.get("gasto_total") > 0) {
            nivel = "neutro";
        }
        String[] msg = mensagemTermometro(nivel, pct, MESES[mes - 1], false);
        Map<String, Object> totais = new LinkedHashMap<>();
        Map<String, Object> previsto = new LinkedHashMap<>();
        for (String k : chaves) {
            totais.put(k, r2(tot.get(k)));
            previsto.put(k, r2(prev.get(k)));
        }
        totais.put("previsto", previsto);
        return mp("ano", ano, "mes", mes, "nome_mes", MESES[mes - 1], "totais", totais, "base_renda", r2(base),
                "termometro", mp("pct", pct, "nivel", nivel, "rotulo", msg[0], "mensagem", msg[1], "limite_verde", limite),
                "por_pessoa", porPessoa, "por_categoria", somarPorCategoria(categorias));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> resumoGeralAno(long contaId, int ano) {
        String[] campos = {"entradas", "saidas", "poupado", "parcelas", "saldo", "gasto_total"};
        List<Map<String, Object>> meses = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            Map<String, Object> mm = mp("mes", m, "nome", MESES_ABREV[m - 1]);
            for (String k : campos) {
                mm.put(k, 0.0);
            }
            meses.add(mm);
        }
        Map<String, Double> tot = new LinkedHashMap<>();
        for (String k : campos) {
            tot.put(k, 0.0);
        }
        double limite = 80;
        boolean primeiro = true;
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        List<Map<String, Object>> categorias = new ArrayList<>();
        for (Map<String, Object> p : pessoas(contaId)) {
            Map<String, Object> r = resumoAno(l(p, "id"), ano);
            Map<String, Object> termo = (Map<String, Object>) r.get("termometro");
            if (primeiro) {
                limite = d(termo, "limite_verde");
                primeiro = false;
            }
            List<Map<String, Object>> mesesP = (List<Map<String, Object>>) r.get("meses");
            List<Map<String, Object>> mesesPessoa = new ArrayList<>();
            for (int k = 0; k < 12; k++) {
                Map<String, Object> acum = meses.get(k);
                Map<String, Object> m = mesesP.get(k);
                Map<String, Object> so = new LinkedHashMap<>();
                so.put("mes", m.get("mes"));
                for (String c : campos) {
                    acum.put(c, d(acum, c) + d(m, c));
                    so.put(c, m.get(c));
                }
                mesesPessoa.add(so);
            }
            Map<String, Object> totaisP = (Map<String, Object>) r.get("totais");
            for (String c : campos) {
                tot.merge(c, d(totaisP, c), Double::sum);
            }
            categorias.addAll((List<Map<String, Object>>) r.get("por_categoria"));
            porPessoa.add(mp("id", p.get("id"), "nome", s(p, "nome"), "cor", s(p, "cor"), "totais", totaisP, "meses", mesesPessoa));
        }
        for (Map<String, Object> m : meses) {
            for (String c : campos) {
                m.put(c, r2(d(m, c)));
            }
        }
        double pct = pct1(tot.get("gasto_total"), tot.get("entradas"));
        String nivel = nivelTermometro(pct, limite, tot.get("entradas") > 0);
        String[] msg = mensagemTermometro(nivel, pct, null, true);
        Map<String, Object> totais = new LinkedHashMap<>();
        for (String c : campos) {
            totais.put(c, r2(tot.get(c)));
        }
        return mp("ano", ano, "meses", meses, "totais", totais,
                "termometro", mp("pct", pct, "nivel", nivel, "rotulo", msg[0], "mensagem", msg[1], "limite_verde", limite),
                "por_pessoa", porPessoa, "por_categoria", somarPorCategoria(categorias));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> resumoGeralPatrimonio(long contaId) {
        Map<String, Double> totais = new LinkedHashMap<>();
        for (String s : SECOES_PATRIMONIO) {
            totais.put(s, 0.0);
        }
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        for (Map<String, Object> p : pessoas(contaId)) {
            Map<String, Object> r = resumoPatrimonio(l(p, "id"));
            Map<String, Object> t = (Map<String, Object>) r.get("totais");
            for (String s : SECOES_PATRIMONIO) {
                totais.merge(s, d(t, s), Double::sum);
            }
            porPessoa.add(mp("id", p.get("id"), "nome", s(p, "nome"), "cor", s(p, "cor"), "totais", t,
                    "total_geral", r.get("total_geral")));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        double geral = 0;
        for (Map.Entry<String, Double> e : totais.entrySet()) {
            out.put(e.getKey(), r2(e.getValue()));
            geral += e.getValue();
        }
        return mp("totais", out, "total_geral", r2(geral), "por_pessoa", porPessoa);
    }
}
