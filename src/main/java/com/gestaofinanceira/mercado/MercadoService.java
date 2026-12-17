package com.gestaofinanceira.mercado;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.fin.Calc;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.mercado.dominio.Ciclo;
import com.gestaofinanceira.mercado.dominio.Nomes;
import com.gestaofinanceira.mercado.dominio.ProjecaoMercado;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.gestaofinanceira.fin.M.*;

/**
 * Mercado da casa. Os produtos, a lista de compras, o orçamento e o ciclo são da conta inteira (compartilhados);
 * cada compra tem quem pagou (uma das pessoas da conta) e vira lançamento na planilha financeira dessa pessoa.
 * Ciclo: o "mês" do mercado pode ir, por exemplo, do dia 20 ao dia 19 (configurável).
 */
@Service
public class MercadoService {

    public static final List<String> UNIDADES = List.of("un", "kg", "g", "L", "ml");
    /** emoji, nome, categoria geral equivalente (pelo nome), para o relatório "fora do mercado". */
    static final String[][] CATEGORIAS_PADRAO = {
            {"🛒", "Mercearia", null}, {"🥬", "Hortifruti", null}, {"🥩", "Carnes", null}, {"🧀", "Laticínios e frios", null},
            {"🍞", "Padaria", null}, {"🥤", "Bebidas", null}, {"🍫", "Doces e snacks", null}, {"🧽", "Limpeza", null},
            {"🧴", "Higiene pessoal", null}, {"💅", "Beleza", "Beleza"}, {"💊", "Saúde", "Saúde"}, {"🐶", "Pet", "Pet"},
            {"🍳", "Casa e utensílios", "Casa/Mobília"}, {"🤷", "Outros", null},
    };
    static final Map<String, String> EQUIVALENCIAS = Map.of("Beleza", "Beleza", "Saúde", "Saúde", "Pet", "Pet", "Cachorra", "Pet");

    private final Db db;
    private final Clock clock;
    private final Calc calc;

    public MercadoService(Db db, Clock clock, Calc calc) {
        this.db = db;
        this.clock = clock;
        this.calc = calc;
    }

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }

    // ------------------------------------------------------------------- utilidades
    private static String txt(Object v, int max) {
        String s = v == null ? "" : String.join(" ", v.toString().trim().split("\\s+")).trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static double numeroBr(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        String t = String.valueOf(v).replace("R$", "").replace(" ", "").trim();
        if (t.contains(",")) {
            t = t.replace(".", "").replace(",", ".");
        }
        return Double.parseDouble(t);
    }

    private static double decimal(Object v, String nome, boolean positivo) {
        double n;
        try {
            if (v == null || "".equals(v)) {
                throw new NumberFormatException();
            }
            n = numeroBr(v);
        } catch (NumberFormatException e) {
            throw new ErroApi(nome + ": informe um número.");
        }
        if (Double.isNaN(n) || Double.isInfinite(n) || n < 0 || (positivo && n == 0)) {
            throw new ErroApi(nome + ": informe um valor maior que zero.");
        }
        return n;
    }

    private static String validarData(Object v) {
        try {
            String s = String.valueOf(v);
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s).toString();
        } catch (java.time.format.DateTimeParseException e) {
            throw new ErroApi("Data inválida.");
        }
    }

    private static long idDe(Object v, String msg) {
        try {
            long n = v instanceof Number x ? x.longValue() : Long.parseLong(String.valueOf(v));
            if (n <= 0) {
                throw new ErroApi(msg);
            }
            return n;
        } catch (NumberFormatException e) {
            throw new ErroApi(msg);
        }
    }

    private static boolean vazio(Object v) {
        return v == null || "".equals(v) || (v instanceof Number n && n.longValue() == 0) || "0".equals(String.valueOf(v));
    }

    // -------------------------------------------------------------------- preparo
    public void garantir(long conta) {
        if (!db.existe("SELECT 1 FROM mercado_config WHERE conta_id=?", conta)) {
            db.exec("INSERT INTO mercado_config (conta_id) VALUES (?)", conta);
        }
        if (!db.existe("SELECT 1 FROM mercado_categorias WHERE conta_id=?", conta)) {
            int i = 0;
            for (String[] c : CATEGORIAS_PADRAO) {
                db.exec("INSERT INTO mercado_categorias (conta_id, nome, emoji, categoria_nome, ordem) VALUES (?,?,?,?,?)",
                        conta, c[1], c[0], c[2], i++);
            }
        }
    }

    private void garantirCategoria(long conta, String nome) {
        if (db.existe("SELECT 1 FROM mercado_categorias WHERE conta_id=? AND UPPER(nome)=UPPER(?)", conta, nome)) {
            return;
        }
        Object ordem = db.val("SELECT COALESCE(MAX(ordem),0)+1 FROM mercado_categorias WHERE conta_id=?", conta);
        db.exec("INSERT INTO mercado_categorias (conta_id, nome, categoria_nome, ordem) VALUES (?,?,?,?)", conta, nome,
                EQUIVALENCIAS.get(nome), ordem);
    }

    public Map<String, Object> config(long conta) {
        garantir(conta);
        Map<String, Object> c = new LinkedHashMap<>(db.row("SELECT * FROM mercado_config WHERE conta_id=?", conta));
        Ciclo.Intervalo atual = ciclo(conta, YearMonth.from(hoje()));
        c.put("ciclo_atual", cicloMapa(atual, c));
        return c;
    }

    private Map<String, Object> cicloMapa(Ciclo.Intervalo i, Map<String, Object> cfg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ano", i.ano());
        m.put("mes", i.mes());
        m.put("inicio", i.inicio().toString());
        m.put("fim", i.fim().toString());
        m.put("dias", i.dias());
        m.put("rotulo", Ciclo.rotulo(i));
        m.put("dia_inicio", cfg.get("ciclo_dia_inicio"));
        m.put("nome_pelo_fim", b(cfg, "ciclo_nome_pelo_fim"));
        return m;
    }

    public Ciclo.Intervalo ciclo(long conta, YearMonth ym) {
        garantir(conta);
        Map<String, Object> cfg = db.row("SELECT ciclo_dia_inicio, ciclo_nome_pelo_fim FROM mercado_config WHERE conta_id=?", conta);
        return Ciclo.de(ym, i(cfg, "ciclo_dia_inicio"), b(cfg, "ciclo_nome_pelo_fim"));
    }

    private YearMonth cicloDaData(long conta, LocalDate d) {
        garantir(conta);
        Map<String, Object> cfg = db.row("SELECT ciclo_dia_inicio, ciclo_nome_pelo_fim FROM mercado_config WHERE conta_id=?", conta);
        return Ciclo.cicloDe(d, i(cfg, "ciclo_dia_inicio"), b(cfg, "ciclo_nome_pelo_fim"));
    }

    public Map<String, Object> atualizarConfig(long conta, Map<String, Object> body, boolean cicloLiberado) {
        garantir(conta);
        if (body.containsKey("orcamento")) {
            double v;
            try {
                v = Math.round(numeroBr(body.get("orcamento")) * 100.0) / 100.0;
            } catch (NumberFormatException e) {
                throw new ErroApi("Orçamento: informe um número.");
            }
            if (v < 0) {
                throw new ErroApi("O orçamento não pode ser negativo.");
            }
            db.exec("UPDATE mercado_config SET orcamento=? WHERE conta_id=?", v, conta);
        }
        boolean mexeNoCiclo = body.containsKey("ciclo_dia_inicio") || body.containsKey("ciclo_nome_pelo_fim") || body.containsKey("lancar_no_ciclo");
        if (mexeNoCiclo) {
            Map<String, Object> atual = db.row("SELECT * FROM mercado_config WHERE conta_id=?", conta);
            int dia = body.containsKey("ciclo_dia_inicio") ? (int) numeroBr(body.get("ciclo_dia_inicio")) : i(atual, "ciclo_dia_inicio");
            if (dia < 1 || dia > 28) {
                throw new ErroApi("O ciclo pode começar do dia 1 ao dia 28.");
            }
            if (!cicloLiberado && (dia != 1 || flag(body.getOrDefault("lancar_no_ciclo", 0)) == 1)) {
                throw new ErroApi("O ciclo personalizado do mercado faz parte dos planos Plus e Família. Veja os planos em Conta → Assinatura.", 402);
            }
            Object pf = body.containsKey("ciclo_nome_pelo_fim") ? body.get("ciclo_nome_pelo_fim") : atual.get("ciclo_nome_pelo_fim");
            Object lc = body.containsKey("lancar_no_ciclo") ? body.get("lancar_no_ciclo") : atual.get("lancar_no_ciclo");
            db.exec("UPDATE mercado_config SET ciclo_dia_inicio=?, ciclo_nome_pelo_fim=?, lancar_no_ciclo=? WHERE conta_id=?",
                    dia, flag(pf), flag(lc), conta);
        }
        return config(conta);
    }

    private static int flag(Object v) {
        return v instanceof Boolean bo ? (bo ? 1 : 0) : v instanceof Number n ? (n.intValue() != 0 ? 1 : 0)
                : (v != null && List.of("1", "true", "sim").contains(v.toString().toLowerCase(Locale.ROOT)) ? 1 : 0);
    }

    // ------------------------------------------------------------------- produtos
    private List<Nomes.Produto> produtosDaConta(long conta) {
        List<Nomes.Produto> l = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT id, nome FROM mercado_produtos WHERE conta_id=?", conta)) {
            l.add(new Nomes.Produto(l(r, "id"), s(r, "nome")));
        }
        return l;
    }

    private List<Nomes.Apelido> apelidosDaConta(long conta) {
        List<Nomes.Apelido> l = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT nome, produto_id, marca, tamanho FROM mercado_apelidos WHERE conta_id=?", conta)) {
            l.add(new Nomes.Apelido(s(r, "nome"), l(r, "produto_id"), s(r, "marca"), s(r, "tamanho")));
        }
        return l;
    }

    public Map<String, Object> identificar(long conta, String nome) {
        garantir(conta);
        Nomes.Resposta res = Nomes.identificar(nome == null ? "" : nome, produtosDaConta(conta), apelidosDaConta(conta));
        Map<Long, Map<String, Object>> prods = new HashMap<>();
        for (Map<String, Object> p : db.rows("SELECT id, nome, categoria FROM mercado_produtos WHERE conta_id=?", conta)) {
            prods.put(l(p, "id"), p);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("produto_id", res.produtoId());
        out.put("marca", res.marca());
        out.put("tamanho", res.tamanho());
        Map<String, Object> p = res.produtoId() == null ? null : prods.get(res.produtoId());
        out.put("produto", p == null ? null : p.get("nome"));
        out.put("categoria", p == null ? null : p.get("categoria"));
        List<Map<String, Object>> sug = new ArrayList<>();
        for (Nomes.Sugestao x : res.sugestoes()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("produto_id", x.produtoId());
            m.put("nota", x.nota());
            Map<String, Object> pp = prods.get(x.produtoId());
            m.put("nome", pp == null ? null : pp.get("nome"));
            m.put("categoria", pp == null ? null : pp.get("categoria"));
            sug.add(m);
        }
        out.put("sugestoes", sug);
        return out;
    }

    private void lembrar(long conta, String nome, long produtoId, String marca, String tamanho) {
        String chave = Nomes.bruto(nome);
        if (chave.isEmpty() || chave.length() > 300) {
            return;
        }
        if (!db.existe("SELECT 1 FROM mercado_apelidos WHERE conta_id=? AND chave=?", conta, chave)) {
            db.exec("INSERT INTO mercado_apelidos (conta_id, chave, nome, produto_id, marca, tamanho) VALUES (?,?,?,?,?,?)",
                    conta, chave, nome.length() > 300 ? nome.substring(0, 300) : nome, produtoId,
                    marca == null ? "" : marca, tamanho == null ? "" : tamanho);
        }
    }

    private void nomeLivre(long conta, String nome, Long exceto) {
        String k = Nomes.chave(nome);
        if (k.isEmpty()) {
            throw new ErroApi("O nome do produto precisa ter letras ou números.");
        }
        for (Map<String, Object> p : db.rows("SELECT id, nome FROM mercado_produtos WHERE conta_id=?", conta)) {
            if ((exceto == null || l(p, "id") != exceto) && Nomes.chave(s(p, "nome")).equals(k)) {
                throw new ErroApi("Já existe o produto “" + s(p, "nome") + "”.");
            }
        }
    }

    public long criarProduto(long conta, Object nome, Object categoria, Object unidade) {
        garantir(conta);
        String limpo = Nomes.extrairTamanho(txt(nome, 120)).nome();
        if (limpo.isEmpty()) {
            throw new ErroApi("Informe o nome do produto.");
        }
        limpo = limpo.substring(0, 1).toUpperCase(Locale.ROOT) + limpo.substring(1);
        String cat = txt(categoria, 40);
        if (cat.isEmpty()) {
            throw new ErroApi("Produto novo: escolha a categoria.");
        }
        String un = unidade == null || "".equals(unidade) ? "un" : unidade.toString();
        if (!UNIDADES.contains(un)) {
            throw new ErroApi("Unidade inválida.");
        }
        nomeLivre(conta, limpo, null);
        garantirCategoria(conta, cat);
        long id = db.insert("mercado_produtos", Db.mapa("conta_id", conta, "nome", limpo, "categoria", cat, "unidade", un));
        lembrar(conta, limpo, id, "", "");
        return id;
    }

    private Map<String, Object> produto(long conta, long id) {
        Map<String, Object> r = db.row("SELECT * FROM mercado_produtos WHERE id=? AND conta_id=?", id, conta);
        if (r == null) {
            throw new ErroApi("Produto não encontrado.");
        }
        return r;
    }

    public Map<String, Object> editarProduto(long conta, long id, Map<String, Object> d) {
        Map<String, Object> p = produto(conta, id);
        String nome = txt(d.getOrDefault("nome", p.get("nome")), 120);
        String cat = txt(d.getOrDefault("categoria", p.get("categoria")), 40);
        String un = String.valueOf(d.getOrDefault("unidade", p.get("unidade")));
        if (nome.isEmpty() || cat.isEmpty()) {
            throw new ErroApi("Nome e categoria são obrigatórios.");
        }
        if (!UNIDADES.contains(un)) {
            throw new ErroApi("Unidade inválida.");
        }
        nomeLivre(conta, nome, id);
        garantirCategoria(conta, cat);
        db.exec("UPDATE mercado_produtos SET nome=?, categoria=?, unidade=? WHERE id=?", nome, cat, un, id);
        lembrar(conta, s(p, "nome"), id, "", "");
        lembrar(conta, nome, id, "", "");
        return produto(conta, id);
    }

    public void excluirProduto(long conta, long id) {
        produto(conta, id);
        if (db.existe("SELECT 1 FROM mercado_itens WHERE produto_id=?", id)) {
            throw new ErroApi("Este produto tem compras. Use “Unificar” em vez de excluir.");
        }
        db.exec("DELETE FROM mercado_produtos WHERE id=?", id);
    }

    public Map<String, Object> unificar(long conta, long de, long para) {
        Map<String, Object> a = produto(conta, de);
        Map<String, Object> b = produto(conta, para);
        if (l(a, "id") == l(b, "id")) {
            throw new ErroApi("Escolha dois produtos diferentes.");
        }
        db.exec("UPDATE mercado_itens SET produto_id=? WHERE produto_id=?", b.get("id"), a.get("id"));
        db.exec("UPDATE mercado_apelidos SET produto_id=? WHERE produto_id=?", b.get("id"), a.get("id"));
        Map<String, Object> la = db.row("SELECT * FROM mercado_lista WHERE conta_id=? AND produto_id=?", conta, a.get("id"));
        if (la != null) {
            Map<String, Object> lb = db.row("SELECT * FROM mercado_lista WHERE conta_id=? AND produto_id=?", conta, b.get("id"));
            double estoque = 0;
            boolean temEstoque = false;
            Integer incluir = null;
            for (Map<String, Object> x : java.util.Arrays.asList(la, lb)) {
                if (x == null) {
                    continue;
                }
                if (x.get("estoque") != null) {
                    estoque += d(x, "estoque");
                    temEstoque = true;
                }
                if (x.get("incluir") != null) {
                    incluir = incluir == null ? i(x, "incluir") : Math.max(incluir, i(x, "incluir"));
                }
            }
            Object qtd = lb != null && lb.get("qtd") != null ? lb.get("qtd") : la.get("qtd");
            db.exec("DELETE FROM mercado_lista WHERE conta_id=? AND produto_id IN (?,?)", conta, a.get("id"), b.get("id"));
            db.exec("INSERT INTO mercado_lista (conta_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)",
                    conta, b.get("id"), incluir, qtd, temEstoque ? estoque : null);
        }
        lembrar(conta, s(a, "nome"), l(b, "id"), "", "");
        db.exec("DELETE FROM mercado_produtos WHERE id=?", a.get("id"));
        return Db.mapa("ok", true, "para", b.get("id"));
    }

    // ---------------------------------------------------------------------- itens
    /** Lançamento de uma das pessoas da conta, cuja categoria aceita itens. */
    private Map<String, Object> lancamentoComItens(long conta, long lid) {
        Map<String, Object> r = db.row("SELECT l.*, c.itens AS cat_itens FROM lancamentos l JOIN pessoas p ON p.id=l.pessoa_id "
                + "LEFT JOIN categorias c ON c.id=l.categoria_id WHERE l.id=? AND p.conta_id=?", lid, conta);
        if (r == null) {
            throw new ErroApi("Lançamento não encontrado.");
        }
        if (!b(r, "cat_itens")) {
            throw new ErroApi("A categoria deste lançamento não aceita itens. Ative “Permite itens” na categoria.");
        }
        return r;
    }

    /** O valor do lançamento passa a ser a soma dos itens ligados a ele. */
    private void sincronizarLancamento(Long lid) {
        if (lid == null) {
            return;
        }
        Map<String, Object> r = db.row("SELECT COUNT(*) AS n, COALESCE(SUM(valor),0) AS t FROM mercado_itens WHERE lancamento_id=?", lid);
        if (l(r, "n") > 0) {
            db.exec("UPDATE lancamentos SET valor=?, editado = CASE WHEN fixa_id IS NULL THEN editado ELSE 1 END WHERE id=?",
                    r2(d(r, "t")), lid);
        }
    }

    private long pagadorValido(long conta, Object pessoaId) {
        if (vazio(pessoaId)) {
            List<Map<String, Object>> ps = db.rows("SELECT id FROM pessoas WHERE conta_id=? AND mercado=1 ORDER BY id", conta);
            if (ps.size() == 1) {
                return l(ps.get(0), "id");
            }
            if (ps.isEmpty()) {
                List<Map<String, Object>> todos = db.rows("SELECT id FROM pessoas WHERE conta_id=? ORDER BY id", conta);
                if (todos.size() == 1) {
                    return l(todos.get(0), "id");
                }
            }
            throw new ErroApi("Informe quem pagou a compra.");
        }
        long id = idDe(pessoaId, "Pessoa inválida.");
        if (!db.existe("SELECT 1 FROM pessoas WHERE id=? AND conta_id=?", id, conta)) {
            throw new ErroApi("Pessoa não encontrada.");
        }
        return id;
    }

    private static final class Resolvido {
        long produtoId;
        String marca;
        String tamanho;
        String original;
    }

    private Resolvido resolverProduto(long conta, Map<String, Object> d) {
        Resolvido r = new Resolvido();
        r.marca = txt(d.get("marca"), 60);
        r.tamanho = txt(d.get("tamanho"), 30);
        Object nomeBruto = d.get("nome") != null && !d.get("nome").toString().isBlank() ? d.get("nome") : d.get("nome_original");
        String original = txt(nomeBruto, 120);
        if (!vazio(d.get("produto_id"))) {
            Map<String, Object> p = produto(conta, idDe(d.get("produto_id"), "Produto não encontrado."));
            if (!original.isEmpty() && !Nomes.bruto(original).equals(Nomes.bruto(s(p, "nome")))) {
                lembrar(conta, original, l(p, "id"), r.marca, r.tamanho);   // aprende o nome que veio na nota
            }
            r.produtoId = l(p, "id");
            r.original = original.isEmpty() ? s(p, "nome") : original;
            return r;
        }
        if (original.isEmpty()) {
            throw new ErroApi("Informe o produto.");
        }
        Nomes.Resposta res = Nomes.identificar(original, produtosDaConta(conta), apelidosDaConta(conta));
        if (res.produtoId() != null) {
            r.produtoId = res.produtoId();
            r.marca = r.marca.isEmpty() ? res.marca() : r.marca;
            r.tamanho = r.tamanho.isEmpty() ? res.tamanho() : r.tamanho;
        } else {
            if (vazio(d.get("categoria"))) {
                throw new ErroApi("Produto novo: escolha a categoria.");
            }
            String tam = Nomes.extrairTamanho(original).tamanho();
            r.tamanho = r.tamanho.isEmpty() ? tam : r.tamanho;
            r.produtoId = criarProduto(conta, original, d.get("categoria"), d.get("unidade") == null ? "un" : d.get("unidade"));
        }
        lembrar(conta, original, r.produtoId, r.marca, r.tamanho);
        r.original = original;
        return r;
    }

    public Map<String, Object> adicionarItem(long conta, Map<String, Object> d) {
        garantir(conta);
        Long lid = vazio(d.get("lancamento_id")) ? null : idDe(d.get("lancamento_id"), "Lançamento não encontrado.");
        Map<String, Object> lanc = lid == null ? null : lancamentoComItens(conta, lid);
        long pagador = lanc != null ? l(lanc, "pessoa_id") : pagadorValido(conta, d.get("pessoa_id"));
        String data;
        if (!vazio(d.get("data"))) {
            data = validarData(d.get("data"));
        } else if (lanc != null) {
            data = LocalDate.of(i(lanc, "ano"), i(lanc, "mes"), Calc.diaValido(i(lanc, "ano"), i(lanc, "mes"), i(lanc, "dia"))).toString();
        } else {
            data = hoje().toString();
        }
        String unidade = d.get("unidade") == null || "".equals(d.get("unidade")) ? "un" : d.get("unidade").toString();
        if (!UNIDADES.contains(unidade)) {
            throw new ErroApi("Unidade inválida.");
        }
        double qtd = decimal(d.containsKey("qtd") ? d.get("qtd") : 1, "Quantidade", true);
        double valor = Math.round(decimal(d.get("valor"), "Valor", true) * 100.0) / 100.0;
        Resolvido r = resolverProduto(conta, d);
        Map<String, Object> cols = new LinkedHashMap<>();
        cols.put("conta_id", conta);
        cols.put("pessoa_id", pagador);
        cols.put("lancamento_id", lid);
        cols.put("data", data);
        cols.put("loja", txt(d.get("loja"), 60));
        cols.put("produto_id", r.produtoId);
        cols.put("nome_original", r.original);
        cols.put("qtd", qtd);
        cols.put("unidade", unidade);
        cols.put("valor", valor);
        cols.put("marca", r.marca);
        cols.put("tamanho", r.tamanho);
        cols.put("obs", txt(d.get("obs"), 300));
        cols.put("origem", txt(d.get("origem") == null ? "app" : d.get("origem"), 20));
        long id = db.insert("mercado_itens", cols);
        sincronizarLancamento(lid);
        return obterItem(conta, id);
    }

    public Map<String, Object> obterItem(long conta, long id) {
        Map<String, Object> r = db.row("SELECT i.*, p.nome AS produto, p.categoria, pe.nome AS pessoa, pe.cor AS pessoa_cor FROM mercado_itens i "
                + "JOIN mercado_produtos p ON p.id=i.produto_id JOIN pessoas pe ON pe.id=i.pessoa_id WHERE i.id=? AND i.conta_id=?", id, conta);
        if (r == null) {
            throw new ErroApi("Item não encontrado.");
        }
        Map<String, Object> m = new LinkedHashMap<>(r);
        m.put("preco_unit", d(r, "qtd") != 0 ? r(d(r, "valor") / d(r, "qtd"), 4) : null);
        return m;
    }

    public Map<String, Object> editarItem(long conta, long id, Map<String, Object> d) {
        Map<String, Object> atual = obterItem(conta, id);
        Map<String, Object> novo = new LinkedHashMap<>();
        if (d.containsKey("data")) {
            novo.put("data", validarData(d.get("data")));
        }
        if (d.containsKey("loja")) {
            novo.put("loja", txt(d.get("loja"), 60));
        }
        if (d.containsKey("qtd")) {
            novo.put("qtd", decimal(d.get("qtd"), "Quantidade", true));
        }
        if (d.containsKey("valor")) {
            novo.put("valor", Math.round(decimal(d.get("valor"), "Valor", true) * 100.0) / 100.0);
        }
        if (d.containsKey("unidade")) {
            if (!UNIDADES.contains(String.valueOf(d.get("unidade")))) {
                throw new ErroApi("Unidade inválida.");
            }
            novo.put("unidade", d.get("unidade"));
        }
        for (Object[] c : new Object[][]{{"marca", 60}, {"tamanho", 30}, {"obs", 300}}) {
            if (d.containsKey((String) c[0])) {
                novo.put((String) c[0], txt(d.get(c[0]), (Integer) c[1]));
            }
        }
        if (!vazio(d.get("produto_id"))) {
            novo.put("produto_id", l(produto(conta, idDe(d.get("produto_id"), "Produto não encontrado.")), "id"));
        }
        if (d.containsKey("pessoa_id") && !vazio(d.get("pessoa_id"))) {
            long novoPagador = pagadorValido(conta, d.get("pessoa_id"));
            if (idOuNull(atual, "lancamento_id") != null && !d.containsKey("lancamento_id") && novoPagador != l(atual, "pessoa_id")) {
                throw new ErroApi("Este item está ligado a um lançamento: quem pagou é quem fez o lançamento. Desligue-o antes de trocar a pessoa.");
            }
            novo.put("pessoa_id", novoPagador);
        }
        Long antigo = idOuNull(atual, "lancamento_id");
        if (d.containsKey("lancamento_id")) {
            Long lid = vazio(d.get("lancamento_id")) ? null : idDe(d.get("lancamento_id"), "Lançamento não encontrado.");
            if (lid != null) {
                Map<String, Object> lanc = lancamentoComItens(conta, lid);
                novo.put("pessoa_id", l(lanc, "pessoa_id"));   // o item acompanha quem pagou o lançamento
            }
            novo.put("lancamento_id", lid);
        }
        if (!novo.isEmpty()) {
            List<String> sets = new ArrayList<>();
            for (String k : novo.keySet()) {
                Db.validarIdentificador(k);
                sets.add(k + "=?");
            }
            List<Object> vals = new ArrayList<>(novo.values());
            vals.add(id);
            db.exec("UPDATE mercado_itens SET " + String.join(", ", sets) + " WHERE id=?", vals.toArray());
        }
        sincronizarLancamento(antigo);
        sincronizarLancamento(novo.containsKey("lancamento_id") ? (Long) novo.get("lancamento_id") : antigo);
        return obterItem(conta, id);
    }

    public void excluirItem(long conta, long id) {
        Map<String, Object> atual = obterItem(conta, id);
        db.exec("DELETE FROM mercado_itens WHERE id=?", id);
        sincronizarLancamento(idOuNull(atual, "lancamento_id"));
    }

    public Map<String, Object> itensDoLancamento(long conta, long lid) {
        Map<String, Object> l = db.row("SELECT l.*, c.itens AS cat_itens FROM lancamentos l JOIN pessoas p ON p.id=l.pessoa_id "
                + "LEFT JOIN categorias c ON c.id=l.categoria_id WHERE l.id=? AND p.conta_id=?", lid, conta);
        if (l == null) {
            throw new ErroApi("Lançamento não encontrado.");
        }
        List<Map<String, Object>> itens = new ArrayList<>();
        double total = 0;
        for (Map<String, Object> r : db.rows("SELECT i.*, p.nome AS produto, p.categoria FROM mercado_itens i "
                + "JOIN mercado_produtos p ON p.id=i.produto_id WHERE i.lancamento_id=? AND i.conta_id=? ORDER BY i.id", lid, conta)) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("preco_unit", d(r, "qtd") != 0 ? r(d(r, "valor") / d(r, "qtd"), 4) : null);
            itens.add(m);
            total += d(r, "valor");
        }
        Map<String, Object> lan = new LinkedHashMap<>();
        lan.put("id", l.get("id"));
        lan.put("pessoa_id", l.get("pessoa_id"));
        lan.put("descricao", l.get("descricao"));
        lan.put("valor", l.get("valor"));
        lan.put("ano", l.get("ano"));
        lan.put("mes", l.get("mes"));
        lan.put("dia", l.get("dia"));
        lan.put("aceita_itens", b(l, "cat_itens"));
        return Db.mapa("lancamento", lan, "itens", itens, "total", r2(total));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> registrarCompra(long conta, Map<String, Object> d) {
        garantir(conta);
        Object brutos = d.get("itens");
        if (!(brutos instanceof List<?> lista) || lista.isEmpty()) {
            throw new ErroApi("Inclua pelo menos um item.");
        }
        if (lista.size() > 300) {
            throw new ErroApi("Máximo de 300 itens por compra.");
        }
        String data = validarData(vazio(d.get("data")) ? hoje().toString() : d.get("data"));
        String loja = txt(d.get("loja"), 60);
        String modo = d.get("lancamento") == null ? "criar" : d.get("lancamento").toString();
        if (!List.of("criar", "vincular", "nenhum").contains(modo)) {
            throw new ErroApi("Modo de lançamento inválido.");
        }
        Long lid = null;
        long pagador;
        if ("vincular".equals(modo)) {
            Map<String, Object> lanc = lancamentoComItens(conta, idDe(d.get("lancamento_id"), "Lançamento não encontrado."));
            lid = l(lanc, "id");
            pagador = l(lanc, "pessoa_id");
        } else {
            pagador = pagadorValido(conta, d.get("pessoa_id"));
            if ("criar".equals(modo)) {
                lid = criarLancamentoDeCompra(conta, pagador, data, loja, d);
            }
        }
        List<Map<String, Object>> criados = new ArrayList<>();
        for (Object o : lista) {
            if (!(o instanceof Map<?, ?>)) {
                throw new ErroApi("Item inválido.");
            }
            Map<String, Object> it = new LinkedHashMap<>((Map<String, Object>) o);
            it.put("data", data);
            it.put("loja", loja);
            it.put("lancamento_id", lid);
            it.put("pessoa_id", pagador);
            criados.add(adicionarItem(conta, it));
        }
        double total = r2(criados.stream().mapToDouble(x -> d(x, "valor")).sum());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lancamento_id", lid);
        out.put("pessoa_id", pagador);
        out.put("itens", criados);
        out.put("total", total);
        out.put("data", data);
        out.put("loja", loja);
        return out;
    }

    private long criarLancamentoDeCompra(long conta, long pessoa, String data, String loja, Map<String, Object> d) {
        LocalDate dt = LocalDate.parse(data);
        Long cat;
        if (!vazio(d.get("categoria_id"))) {
            long c = idDe(d.get("categoria_id"), "Categoria não encontrada.");
            Map<String, Object> r = db.row("SELECT itens FROM categorias WHERE id=? AND pessoa_id=?", c, pessoa);
            if (r == null) {
                throw new ErroApi("Categoria não encontrada.");
            }
            if (!b(r, "itens")) {
                throw new ErroApi("Esta categoria não aceita itens.");
            }
            cat = c;
        } else {
            List<Map<String, Object>> cs = db.rows("SELECT id, nome FROM categorias WHERE pessoa_id=? AND itens=1 ORDER BY ordem, id", pessoa);
            if (cs.isEmpty()) {
                throw new ErroApi("Nenhuma categoria aceita itens. Ative “Permite itens” em Categorias.");
            }
            cat = cs.stream().filter(c -> "Mercado".equals(s(c, "nome"))).findFirst().map(c -> l(c, "id")).orElse(l(cs.get(0), "id"));
        }
        String forma = d.get("forma") == null || "".equals(d.get("forma")) ? "pix" : d.get("forma").toString();
        if (!Calc.FORMAS.contains(forma)) {
            throw new ErroApi("Forma de pagamento inválida.");
        }
        Object cartao = null;
        if ("cartao".equals(forma) && !vazio(d.get("cartao_id"))) {
            cartao = idDe(d.get("cartao_id"), "Cartão não encontrado.");
            if (!db.existe("SELECT 1 FROM cartoes WHERE id=? AND pessoa_id=?", cartao, pessoa)) {
                throw new ErroApi("Cartão não encontrado.");
            }
        }
        int ano = dt.getYear();
        int mes = dt.getMonthValue();
        int dia = dt.getDayOfMonth();
        Map<String, Object> cfg = db.row("SELECT lancar_no_ciclo FROM mercado_config WHERE conta_id=?", conta);
        if (b(cfg, "lancar_no_ciclo")) {
            YearMonth c = cicloDaData(conta, dt);
            ano = c.getYear();
            mes = c.getMonthValue();
            dia = Calc.diaValido(ano, mes, dia);
        }
        calc.garantirMes(pessoa, ano, mes);
        boolean pago = d.get("pago") == null ? !dt.isAfter(hoje()) : flag(d.get("pago")) == 1;
        Map<String, Object> cols = new LinkedHashMap<>();
        cols.put("pessoa_id", pessoa);
        cols.put("ano", ano);
        cols.put("mes", mes);
        cols.put("dia", dia);
        cols.put("descricao", ("Mercado " + loja).trim());
        cols.put("tipo", "Necessidades");
        cols.put("valor", 0.0);
        cols.put("categoria_id", cat);
        cols.put("forma", forma);
        cols.put("cartao_id", cartao);
        cols.put("pago", pago ? 1 : 0);
        cols.put("observacao", "");
        return db.insert("lancamentos", cols);
    }

    /** Liga os itens sem lançamento de um dia/loja (de quem pagou) a um lançamento, criando um novo se não informado. */
    public Map<String, Object> lancamentoDaCompra(long conta, Map<String, Object> d) {
        String data = validarData(d.get("data"));
        String loja = txt(d.get("loja"), 60);
        long pagador = pagadorValido(conta, d.get("pessoa_id"));
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT id FROM mercado_itens WHERE conta_id=? AND pessoa_id=? AND data=? AND loja=? AND lancamento_id IS NULL",
                conta, pagador, data, loja)) {
            ids.add(l(r, "id"));
        }
        if (ids.isEmpty()) {
            throw new ErroApi("Não há itens soltos nesta compra.");
        }
        long lid;
        if (!vazio(d.get("lancamento_id"))) {
            Map<String, Object> lanc = lancamentoComItens(conta, idDe(d.get("lancamento_id"), "Lançamento não encontrado."));
            if (l(lanc, "pessoa_id") != pagador) {
                throw new ErroApi("O lançamento é de outra pessoa; escolha quem pagou corretamente.");
            }
            lid = l(lanc, "id");
        } else {
            lid = criarLancamentoDeCompra(conta, pagador, data, loja, d);
        }
        String marcas = String.join(",", ids.stream().map(x -> "?").toList());
        List<Object> args = new ArrayList<>();
        args.add(lid);
        args.addAll(ids);
        db.exec("UPDATE mercado_itens SET lancamento_id=? WHERE id IN (" + marcas + ")", args.toArray());
        sincronizarLancamento(lid);
        return Db.mapa("lancamento_id", lid, "itens", ids.size());
    }

    // ------------------------------------------------------------------ relatórios
    private List<Map<String, Object>> itensDoPeriodo(long conta, LocalDate ini, LocalDate fim, Long pessoa) {
        String sql = "SELECT i.*, p.nome AS produto, p.categoria, pe.nome AS pessoa, pe.cor AS pessoa_cor FROM mercado_itens i "
                + "JOIN mercado_produtos p ON p.id=i.produto_id JOIN pessoas pe ON pe.id=i.pessoa_id "
                + "WHERE i.conta_id=? AND i.data>=? AND i.data<=?" + (pessoa != null ? " AND i.pessoa_id=?" : "")
                + " ORDER BY i.data DESC, i.loja, i.id";
        return pessoa != null ? db.rows(sql, conta, ini.toString(), fim.toString(), pessoa) : db.rows(sql, conta, ini.toString(), fim.toString());
    }

    private Long filtroPessoa(long conta, Object pessoa) {
        if (vazio(pessoa)) {
            return null;
        }
        long id = idDe(pessoa, "Pessoa inválida.");
        if (!db.existe("SELECT 1 FROM pessoas WHERE id=? AND conta_id=?", id, conta)) {
            throw new ErroApi("Pessoa não encontrada.", 404);
        }
        return id;
    }

    private static List<Map<String, Object>> agrupar(List<Map<String, Object>> itens, java.util.function.Function<Map<String, Object>, String> chave) {
        Map<String, Double> soma = new LinkedHashMap<>();
        Map<String, Integer> n = new HashMap<>();
        for (Map<String, Object> i : itens) {
            String k = chave.apply(i);
            soma.merge(k, d(i, "valor"), Double::sum);
            n.merge(k, 1, Integer::sum);
        }
        double total = soma.values().stream().mapToDouble(Double::doubleValue).sum();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : soma.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nome", e.getKey());
            m.put("valor", r2(e.getValue()));
            m.put("n", n.get(e.getKey()));
            m.put("pct", total != 0 ? r(e.getValue() / total * 100, 1) : 0.0);
            out.add(m);
        }
        out.sort((x, y) -> Double.compare(d(y, "valor"), d(x, "valor")));
        return out;
    }

    private List<Map<String, Object>> pessoasDoMercado(long conta) {
        return db.rows("SELECT id, nome, cor, mercado FROM pessoas WHERE conta_id=? ORDER BY id", conta);
    }

    /** Resumo do ciclo (mês do mercado), com a divisão por pessoa. {@code pessoa} filtra quem pagou (opcional). */
    public Map<String, Object> resumoCiclo(long conta, int ano, int mes, Object pessoa) {
        garantir(conta);
        Long filtro = filtroPessoa(conta, pessoa);
        Map<String, Object> cfg = db.row("SELECT * FROM mercado_config WHERE conta_id=?", conta);
        Ciclo.Intervalo ciclo = ciclo(conta, YearMonth.of(ano, mes));
        List<Map<String, Object>> itens = itensDoPeriodo(conta, ciclo.inicio(), ciclo.fim(), filtro);

        Map<String, Map<String, Object>> cats = new HashMap<>();
        for (Map<String, Object> c : db.rows("SELECT * FROM mercado_categorias WHERE conta_id=?", conta)) {
            cats.put(s(c, "nome"), c);
        }
        Set<String> semItens = new HashSet<>();
        for (Map<String, Object> c : db.rows("SELECT c.pessoa_id, c.nome FROM categorias c JOIN pessoas p ON p.id=c.pessoa_id WHERE p.conta_id=? AND c.itens=0", conta)) {
            semItens.add(l(c, "pessoa_id") + "|" + s(c, "nome"));
        }

        // viagens = uma ida ao mercado de uma pessoa (data + loja + lançamento)
        Map<String, Map<String, Object>> viagens = new LinkedHashMap<>();
        for (Map<String, Object> i : itens) {
            String k = s(i, "data") + "|" + s(i, "loja") + "|" + i.get("lancamento_id") + "|" + i.get("pessoa_id");
            Map<String, Object> v = viagens.computeIfAbsent(k, x -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("data", i.get("data"));
                m.put("loja", i.get("loja"));
                m.put("lancamento_id", i.get("lancamento_id"));
                m.put("pessoa_id", i.get("pessoa_id"));
                m.put("pessoa", i.get("pessoa"));
                m.put("pessoa_cor", i.get("pessoa_cor"));
                m.put("total", 0.0);
                m.put("n", 0);
                m.put("itens", new ArrayList<Map<String, Object>>());
                return m;
            });
            v.put("total", d(v, "total") + d(i, "valor"));
            v.put("n", i(v, "n") + 1);
            Map<String, Object> it = new LinkedHashMap<>(i);
            it.put("preco_unit", d(i, "qtd") != 0 ? r(d(i, "valor") / d(i, "qtd"), 4) : null);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> lista = (List<Map<String, Object>>) v.get("itens");
            lista.add(it);
        }
        Map<Long, Map<String, Object>> lancs = new HashMap<>();
        List<Map<String, Object>> listaViagens = new ArrayList<>(viagens.values());
        for (Map<String, Object> v : listaViagens) {
            v.put("total", r2(d(v, "total")));
            Long lid = idOuNull(v, "lancamento_id");
            if (lid != null) {
                v.put("lancamento", lancs.computeIfAbsent(lid, x -> db.row("SELECT id, descricao, valor, dia FROM lancamentos WHERE id=?", x)));
            } else {
                v.put("lancamento", null);
            }
        }
        listaViagens.sort((x, y) -> {
            int c = s(y, "data").compareTo(s(x, "data"));
            return c != 0 ? c : s(y, "loja").compareTo(s(x, "loja"));
        });

        double total = r2(itens.stream().mapToDouble(x -> d(x, "valor")).sum());
        // lançado no painel: lançamentos das pessoas, em categorias que aceitam itens, dentro do ciclo
        long ini = ciclo.inicio().getYear() * 10000L + ciclo.inicio().getMonthValue() * 100L + ciclo.inicio().getDayOfMonth();
        long fim = ciclo.fim().getYear() * 10000L + ciclo.fim().getMonthValue() * 100L + ciclo.fim().getDayOfMonth();
        String sqlL = "SELECT COALESCE(SUM(l.valor),0) FROM lancamentos l JOIN categorias c ON c.id=l.categoria_id JOIN pessoas p ON p.id=l.pessoa_id "
                + "WHERE p.conta_id=? AND c.itens=1 AND l.tipo<>'Renda' AND (l.ano*10000+l.mes*100+l.dia) BETWEEN ? AND ?";
        double lancado = filtro != null
                ? ((Number) db.val(sqlL + " AND l.pessoa_id=?", conta, ini, fim, filtro)).doubleValue()
                : ((Number) db.val(sqlL, conta, ini, fim)).doubleValue();
        double soltos = r2(itens.stream().filter(x -> x.get("lancamento_id") == null).mapToDouble(x -> d(x, "valor")).sum());

        Map<String, Double> fora = new TreeMap<>();
        for (Map<String, Object> i : itens) {
            Map<String, Object> c = cats.get(s(i, "categoria"));
            if (c != null && c.get("categoria_nome") != null && semItens.contains(l(i, "pessoa_id") + "|" + s(c, "categoria_nome"))) {
                fora.merge(s(c, "categoria_nome"), d(i, "valor"), Double::sum);
            }
        }
        List<Map<String, Object>> porCat = agrupar(itens, i -> s(i, "categoria"));
        for (Map<String, Object> c : porCat) {
            Map<String, Object> info = cats.get(s(c, "nome"));
            c.put("emoji", info == null ? "" : s(info, "emoji"));
            c.put("geral", info == null ? null : info.get("categoria_nome"));
        }
        // divisão por pessoa (todas as pessoas da casa, mesmo sem compras no ciclo)
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        for (Map<String, Object> p : pessoasDoMercado(conta)) {
            double t = 0;
            Set<String> idas = new HashSet<>();
            for (Map<String, Object> i : itens) {
                if (l(i, "pessoa_id") == l(p, "id")) {
                    t += d(i, "valor");
                    idas.add(s(i, "data") + "|" + s(i, "loja") + "|" + i.get("lancamento_id"));
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pessoa_id", p.get("id"));
            m.put("nome", p.get("nome"));
            m.put("cor", p.get("cor"));
            m.put("participa", b(p, "mercado"));
            m.put("total", r2(t));
            m.put("n_compras", idas.size());
            m.put("pct", total != 0 ? r(t / total * 100, 1) : 0.0);
            if (t > 0 || b(p, "mercado")) {
                porPessoa.add(m);
            }
        }
        YearMonth anterior = YearMonth.of(ano, mes).minusMonths(1);
        Ciclo.Intervalo cAnt = ciclo(conta, anterior);
        double totalAnt = itensDoPeriodo(conta, cAnt.inicio(), cAnt.fim(), filtro).stream().mapToDouble(x -> d(x, "valor")).sum();

        double orc = d(cfg, "orcamento");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ano", ano);
        out.put("mes", mes);
        out.put("ciclo", cicloMapa(ciclo, cfg));
        out.put("pessoa_id", filtro);
        out.put("total", total);
        out.put("n_itens", itens.size());
        out.put("n_compras", listaViagens.size());
        out.put("ticket_medio", listaViagens.isEmpty() ? 0.0 : r2(total / listaViagens.size()));
        out.put("lancado_no_painel", r2(lancado));
        out.put("itens_sem_lancamento", soltos);
        out.put("diferenca", r2(lancado - total));
        out.put("orcamento", orc);
        out.put("uso_orcamento", orc != 0 ? r(total / orc * 100, 1) : null);
        out.put("mes_anterior", r2(totalAnt));
        out.put("por_pessoa", porPessoa);
        out.put("por_categoria", porCat);
        out.put("por_loja", agrupar(itens, i -> s(i, "loja").isEmpty() ? "Sem loja" : s(i, "loja")));
        List<Map<String, Object>> foraL = new ArrayList<>();
        fora.forEach((k, v) -> foraL.add(Db.mapa("categoria", k, "valor", r2(v))));
        out.put("fora_do_mercado", foraL);
        out.put("compras", listaViagens);
        return out;
    }

    /** Resumo do ano: os 12 ciclos do ano, com divisão por pessoa. */
    public Map<String, Object> resumoAno(long conta, int ano, Object pessoa) {
        garantir(conta);
        Long filtro = filtroPessoa(conta, pessoa);
        Ciclo.Intervalo primeiro = ciclo(conta, YearMonth.of(ano, 1));
        Ciclo.Intervalo ultimo = ciclo(conta, YearMonth.of(ano, 12));
        List<Map<String, Object>> itens = itensDoPeriodo(conta, primeiro.inicio(), ultimo.fim(), filtro);
        Map<Integer, List<Map<String, Object>>> porMes = new HashMap<>();
        for (Map<String, Object> i : itens) {
            YearMonth c = cicloDaData(conta, LocalDate.parse(s(i, "data")));
            if (c.getYear() == ano) {
                porMes.computeIfAbsent(c.getMonthValue(), k -> new ArrayList<>()).add(i);
            }
        }
        List<Map<String, Object>> meses = new ArrayList<>();
        List<Map<String, Object>> doAno = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            List<Map<String, Object>> doMes = porMes.getOrDefault(m, List.of());
            doAno.addAll(doMes);
            Map<String, Object> linha = new LinkedHashMap<>();
            linha.put("mes", m);
            linha.put("total", r2(doMes.stream().mapToDouble(x -> d(x, "valor")).sum()));
            linha.put("n_compras", doMes.stream().map(x -> s(x, "data") + "|" + s(x, "loja") + "|" + x.get("pessoa_id")).distinct().count());
            Map<String, Object> pc = new LinkedHashMap<>();
            agrupar(doMes, x -> s(x, "categoria")).forEach(c -> pc.put(s(c, "nome"), c.get("valor")));
            linha.put("por_categoria", pc);
            Map<String, Object> pp = new LinkedHashMap<>();
            for (Map<String, Object> p : pessoasDoMercado(conta)) {
                pp.put(String.valueOf(p.get("id")), r2(doMes.stream().filter(x -> l(x, "pessoa_id") == l(p, "id")).mapToDouble(x -> d(x, "valor")).sum()));
            }
            linha.put("por_pessoa", pp);
            meses.add(linha);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ano", ano);
        out.put("pessoa_id", filtro);
        out.put("total", r2(doAno.stream().mapToDouble(x -> d(x, "valor")).sum()));
        out.put("meses", meses);
        out.put("por_categoria", agrupar(doAno, x -> s(x, "categoria")));
        out.put("por_loja", agrupar(doAno, x -> s(x, "loja").isEmpty() ? "Sem loja" : s(x, "loja")));
        out.put("por_pessoa", agrupar(doAno, x -> s(x, "pessoa")));
        List<Map<String, Object>> top = agrupar(doAno, x -> s(x, "produto"));
        out.put("top_produtos", top.size() > 10 ? new ArrayList<>(top.subList(0, 10)) : top);
        return out;
    }

    /**
     * Projeção compartilhada da casa: fechamento esperado do ciclo, previsão do próximo e divisão provável entre as pessoas,
     * a partir dos últimos ciclos. Inclui o custo estimado da lista de compras.
     */
    public Map<String, Object> projecao(long conta, int ano, int mes, Object pessoa) {
        garantir(conta);
        Long filtro = filtroPessoa(conta, pessoa);
        Map<String, Object> cfg = db.row("SELECT * FROM mercado_config WHERE conta_id=?", conta);
        YearMonth alvo = YearMonth.of(ano, mes);
        // últimos 6 ciclos terminando no escolhido
        List<YearMonth> ciclos = new ArrayList<>();
        for (int k = 5; k >= 0; k--) {
            ciclos.add(alvo.minusMonths(k));
        }
        Ciclo.Intervalo ini = ciclo(conta, ciclos.get(0));
        Ciclo.Intervalo fimIv = ciclo(conta, alvo);
        List<Map<String, Object>> itens = itensDoPeriodo(conta, ini.inicio(), fimIv.fim(), filtro);
        Map<YearMonth, Double> totais = new HashMap<>();
        Map<Long, Double> porPessoaHist = new HashMap<>();
        Map<Long, Double> porPessoaAtual = new HashMap<>();
        for (Map<String, Object> i : itens) {
            YearMonth c = cicloDaData(conta, LocalDate.parse(s(i, "data")));
            totais.merge(c, d(i, "valor"), Double::sum);
            if (!c.equals(alvo)) {
                porPessoaHist.merge(l(i, "pessoa_id"), d(i, "valor"), Double::sum);
            } else {
                porPessoaAtual.merge(l(i, "pessoa_id"), d(i, "valor"), Double::sum);
            }
        }
        List<Double> serie = new ArrayList<>();
        List<Map<String, Object>> historico = new ArrayList<>();
        for (YearMonth c : ciclos) {
            double t = r2(totais.getOrDefault(c, 0.0));
            serie.add(t);
            historico.add(Db.mapa("ano", c.getYear(), "mes", c.getMonthValue(), "total", t, "rotulo", Ciclo.rotulo(ciclo(conta, c))));
        }
        List<Double> anteriores = serie.subList(0, serie.size() - 1);
        double mediaAnt = ProjecaoMercado.mediaRecente(anteriores, 3);
        double gastoAtual = serie.get(serie.size() - 1);
        LocalDate hoje = hoje();
        int diasCiclo = fimIv.dias();
        int decorridos = hoje.isBefore(fimIv.inicio()) ? 0
                : hoje.isAfter(fimIv.fim()) ? diasCiclo
                : (int) java.time.temporal.ChronoUnit.DAYS.between(fimIv.inicio(), hoje) + 1;
        double fechamento = ProjecaoMercado.fechamentoEsperado(gastoAtual, decorridos, diasCiclo, mediaAnt);
        double proximo = ProjecaoMercado.tendencia(serie);
        double media3 = ProjecaoMercado.mediaRecente(serie, 3);
        double histTotal = porPessoaHist.values().stream().mapToDouble(Double::doubleValue).sum();
        List<Map<String, Object>> porPessoa = new ArrayList<>();
        for (Map<String, Object> p : pessoasDoMercado(conta)) {
            if (filtro != null && l(p, "id") != filtro) {
                continue;
            }
            double parte = histTotal > 0 ? porPessoaHist.getOrDefault(l(p, "id"), 0.0) / histTotal : 0.0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pessoa_id", p.get("id"));
            m.put("nome", p.get("nome"));
            m.put("cor", p.get("cor"));
            m.put("gasto_atual", r2(porPessoaAtual.getOrDefault(l(p, "id"), 0.0)));
            m.put("parte_historica_pct", r(parte * 100, 1));
            m.put("previsto_fechamento", r2(fechamento * parte));
            m.put("previsto_proximo", r2(proximo * parte));
            porPessoa.add(m);
        }
        Map<String, Object> lista = listaCompras(conta, ano, mes);
        double orc = d(cfg, "orcamento");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ciclo", cicloMapa(fimIv, cfg));
        out.put("historico", historico);
        out.put("gasto_atual", gastoAtual);
        out.put("dias_decorridos", decorridos);
        out.put("dias_do_ciclo", diasCiclo);
        out.put("media_ciclos_anteriores", r2(mediaAnt));
        out.put("fechamento_esperado", r2(fechamento));
        out.put("proximo_ciclo_tendencia", r2(proximo));
        out.put("proximo_ciclo_media_3", r2(media3));
        out.put("orcamento", orc);
        out.put("folga_orcamento", orc != 0 ? r2(orc - fechamento) : null);
        out.put("por_pessoa", porPessoa);
        out.put("lista_estimado", lista.get("estimado"));
        out.put("lista_itens", lista.get("n_comprar"));
        out.put("nota", "Projeção a partir dos últimos ciclos com compras registradas. Compras de mercado são irregulares: "
                + "use como referência, não como promessa.");
        return out;
    }

    private static String unidadeComum(List<Map<String, Object>> itens, String padrao) {
        Map<String, Integer> cont = new LinkedHashMap<>();
        for (Map<String, Object> i : itens) {
            cont.merge(s(i, "unidade"), 1, Integer::sum);
        }
        return cont.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(padrao);
    }

    public List<Map<String, Object>> listarProdutos(long conta, String busca) {
        garantir(conta);
        List<Map<String, Object>> produtos = db.rows("SELECT * FROM mercado_produtos WHERE conta_id=? ORDER BY LOWER(nome)", conta);
        Map<Long, List<Map<String, Object>>> itens = new HashMap<>();
        for (Map<String, Object> r : db.rows("SELECT * FROM mercado_itens WHERE conta_id=? ORDER BY data, id", conta)) {
            itens.computeIfAbsent(l(r, "produto_id"), k -> new ArrayList<>()).add(r);
        }
        String termo = Nomes.semAcento(busca == null ? "" : busca).toUpperCase(Locale.ROOT).trim();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> p : produtos) {
            if (!termo.isEmpty() && !Nomes.semAcento(s(p, "nome")).toUpperCase(Locale.ROOT).contains(termo)
                    && !Nomes.semAcento(s(p, "categoria")).toUpperCase(Locale.ROOT).contains(termo)) {
                continue;
            }
            List<Map<String, Object>> lista = itens.getOrDefault(l(p, "id"), List.of());
            String un = unidadeComum(lista, s(p, "unidade"));
            List<double[]> precos = new ArrayList<>();
            List<Map<String, Object>> doPreco = new ArrayList<>();
            for (Map<String, Object> i : lista) {
                if (un.equals(s(i, "unidade")) && d(i, "qtd") != 0) {
                    precos.add(new double[]{d(i, "valor") / d(i, "qtd")});
                    doPreco.add(i);
                }
            }
            Map<String, Map<String, Object>> lojas = new LinkedHashMap<>();
            for (int k = 0; k < precos.size(); k++) {
                double pu = precos.get(k)[0];
                Map<String, Object> i = doPreco.get(k);
                String nomeLoja = s(i, "loja").isEmpty() ? "Sem loja" : s(i, "loja");
                Map<String, Object> l = lojas.computeIfAbsent(nomeLoja, x -> Db.mapa("loja", nomeLoja, "menor", pu, "n", 0, "ultimo", pu, "ultima_data", i.get("data")));
                l.put("n", i(l, "n") + 1);
                l.put("menor", Math.min(d(l, "menor"), pu));
                l.put("ultimo", pu);
                l.put("ultima_data", i.get("data"));
            }
            int menorIdx = -1;
            for (int k = 0; k < precos.size(); k++) {
                if (menorIdx < 0 || precos.get(k)[0] < precos.get(menorIdx)[0]) {
                    menorIdx = k;
                }
            }
            Map<String, Object> m = new LinkedHashMap<>(p);
            m.put("unidade_preco", un);
            m.put("n", lista.size());
            m.put("gasto", r2(lista.stream().mapToDouble(x -> d(x, "valor")).sum()));
            m.put("ultima_data", lista.isEmpty() ? null : lista.get(lista.size() - 1).get("data"));
            m.put("ultimo_preco", precos.isEmpty() ? null : r(precos.get(precos.size() - 1)[0], 4));
            m.put("menor_preco", menorIdx < 0 ? null : r(precos.get(menorIdx)[0], 4));
            m.put("menor_loja", menorIdx < 0 ? null : doPreco.get(menorIdx).get("loja"));
            m.put("menor_data", menorIdx < 0 ? null : doPreco.get(menorIdx).get("data"));
            m.put("media_preco", precos.isEmpty() ? null : r(precos.stream().mapToDouble(x -> x[0]).sum() / precos.size(), 4));
            List<Map<String, Object>> ls = new ArrayList<>();
            for (Map<String, Object> l : lojas.values()) {
                Map<String, Object> c = new LinkedHashMap<>(l);
                c.put("menor", r(d(l, "menor"), 4));
                c.put("ultimo", r(d(l, "ultimo"), 4));
                ls.add(c);
            }
            ls.sort((x, y) -> Double.compare(d(x, "menor"), d(y, "menor")));
            m.put("lojas", ls);
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> historicoProduto(long conta, long id) {
        Map<String, Object> p = produto(conta, id);
        List<Map<String, Object>> itens = new ArrayList<>();
        Map<String, Integer> usados = new LinkedHashMap<>();
        for (Map<String, Object> r : db.rows("SELECT i.*, pe.nome AS pessoa FROM mercado_itens i JOIN pessoas pe ON pe.id=i.pessoa_id "
                + "WHERE i.produto_id=? AND i.conta_id=? ORDER BY i.data DESC, i.id DESC", id, conta)) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("preco_unit", d(r, "qtd") != 0 ? r(d(r, "valor") / d(r, "qtd"), 4) : null);
            itens.add(m);
            usados.merge(s(r, "nome_original"), 1, Integer::sum);
        }
        List<Map<String, Object>> nomes = new ArrayList<>();
        usados.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).forEach(e -> nomes.add(Db.mapa("nome", e.getKey(), "n", e.getValue())));
        return Db.mapa("produto", p, "itens", itens, "nomes_usados", nomes);
    }

    public List<String> lojas(long conta) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT loja, COUNT(*) AS n FROM mercado_itens WHERE conta_id=? AND loja<>'' GROUP BY loja ORDER BY n DESC", conta)) {
            out.add(s(r, "loja"));
        }
        return out;
    }

    // ----------------------------------------------------------- lista de compras (compartilhada)
    public Map<String, Object> listaCompras(long conta, Integer ano, Integer mes) {
        garantir(conta);
        List<Map<String, Object>> produtos = listarProdutos(conta, "");
        Map<Long, Map<String, Object>> prefs = new HashMap<>();
        for (Map<String, Object> r : db.rows("SELECT * FROM mercado_lista WHERE conta_id=?", conta)) {
            prefs.put(l(r, "produto_id"), r);
        }
        Map<Long, List<Map<String, Object>>> doMes = new HashMap<>();
        if (ano != null && mes != null) {
            Ciclo.Intervalo c = ciclo(conta, YearMonth.of(ano, mes));
            for (Map<String, Object> i : itensDoPeriodo(conta, c.inicio(), c.fim(), null)) {
                doMes.computeIfAbsent(l(i, "produto_id"), k -> new ArrayList<>()).add(i);
            }
        }
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (Map<String, Object> p : produtos) {
            List<Map<String, Object>> base = doMes.getOrDefault(l(p, "id"), List.of());
            Map<String, Object> pref = prefs.get(l(p, "id"));
            if (base.isEmpty() && !(pref != null && b(pref, "incluir"))) {
                continue;
            }
            String un = unidadeComum(base, p.get("unidade_preco") != null ? s(p, "unidade_preco") : s(p, "unidade"));
            double qtdBase = base.isEmpty() ? 1 : r(base.stream().filter(i -> un.equals(s(i, "unidade"))).mapToDouble(i -> d(i, "qtd")).sum(), 3);
            boolean incluir = pref != null && pref.get("incluir") != null ? b(pref, "incluir") : !base.isEmpty();
            double pedir = pref != null && pref.get("qtd") != null ? d(pref, "qtd") : qtdBase;
            Double estoque = pref != null && pref.get("estoque") != null ? d(pref, "estoque") : null;
            double comprar = incluir ? Math.max(r(pedir - (estoque == null ? 0 : estoque), 3), 0) : 0;
            Map<String, Object> melhor = melhorPreco(conta, l(p, "id"), un);
            Map<String, Object> linha = new LinkedHashMap<>();
            linha.put("produto_id", p.get("id"));
            linha.put("produto", p.get("nome"));
            linha.put("categoria", p.get("categoria"));
            linha.put("unidade", un);
            linha.put("qtd_base", qtdBase);
            linha.put("incluir", incluir);
            linha.put("qtd", pedir);
            linha.put("estoque", estoque);
            linha.put("comprar", comprar);
            linha.put("loja", melhor == null ? null : melhor.get("loja"));
            linha.put("preco_unit", melhor == null ? null : melhor.get("preco"));
            linha.put("estimado", melhor == null ? 0.0 : r2(comprar * d(melhor, "preco")));
            linhas.add(linha);
        }
        linhas.sort((x, y) -> {
            int c = s(x, "categoria").toLowerCase(Locale.ROOT).compareTo(s(y, "categoria").toLowerCase(Locale.ROOT));
            return c != 0 ? c : s(x, "produto").toLowerCase(Locale.ROOT).compareTo(s(y, "produto").toLowerCase(Locale.ROOT));
        });
        List<Map<String, Object>> marcados = linhas.stream().filter(x -> (boolean) x.get("incluir") && d(x, "comprar") > 0).toList();
        double total = r2(marcados.stream().mapToDouble(x -> d(x, "estimado")).sum());
        double orc = d(db.row("SELECT orcamento FROM mercado_config WHERE conta_id=?", conta), "orcamento");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("base", Db.mapa("ano", ano, "mes", mes));
        out.put("linhas", linhas);
        out.put("n_comprar", marcados.size());
        out.put("estimado", total);
        out.put("orcamento", orc);
        out.put("saldo", orc != 0 ? r2(orc - total) : null);
        return out;
    }

    private Map<String, Object> melhorPreco(long conta, long prodId, String unidade) {
        Map<String, Object> r = db.row("SELECT loja, valor/qtd AS pu FROM mercado_itens WHERE conta_id=? AND produto_id=? AND unidade=? AND qtd>0 "
                + "ORDER BY valor/qtd ASC, data DESC LIMIT 1", conta, prodId, unidade);
        if (r == null) {
            return null;
        }
        return Db.mapa("loja", s(r, "loja").isEmpty() ? "Sem loja" : s(r, "loja"), "preco", r(d(r, "pu"), 4));
    }

    public Map<String, Object> gravarLista(long conta, long prodId, Map<String, Object> d) {
        produto(conta, prodId);
        Map<String, Object> atual = db.row("SELECT * FROM mercado_lista WHERE conta_id=? AND produto_id=?", conta, prodId);
        Object incluir = atual == null ? null : atual.get("incluir");
        Object qtd = atual == null ? null : atual.get("qtd");
        Object estoque = atual == null ? null : atual.get("estoque");
        if (d.containsKey("incluir")) {
            incluir = d.get("incluir") == null ? null : (flag(d.get("incluir")));
        }
        if (d.containsKey("qtd")) {
            qtd = vazio(d.get("qtd")) && !"0".equals(String.valueOf(d.get("qtd"))) ? null : decimal(d.get("qtd"), "Quantidade", false);
        }
        if (d.containsKey("estoque")) {
            estoque = d.get("estoque") == null || "".equals(d.get("estoque")) ? null : decimal(d.get("estoque"), "Estoque", false);
        }
        if (atual == null) {
            db.exec("INSERT INTO mercado_lista (conta_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)", conta, prodId, incluir, qtd, estoque);
        } else {
            db.exec("UPDATE mercado_lista SET incluir=?, qtd=?, estoque=? WHERE conta_id=? AND produto_id=?", incluir, qtd, estoque, conta, prodId);
        }
        return Db.mapa("produto_id", prodId, "incluir", incluir, "qtd", qtd, "estoque", estoque);
    }

    public void limparAjustesLista(long conta) {
        db.exec("UPDATE mercado_lista SET qtd=NULL, estoque=NULL WHERE conta_id=?", conta);
    }

    // ------------------------------------------------------------ categorias de produtos
    public List<Map<String, Object>> listarCategorias(long conta) {
        garantir(conta);
        return db.rows("SELECT * FROM mercado_categorias WHERE conta_id=? ORDER BY ordem, id", conta);
    }

    private Map<String, Object> categoria(long conta, long id) {
        Map<String, Object> r = db.row("SELECT * FROM mercado_categorias WHERE id=? AND conta_id=?", id, conta);
        if (r == null) {
            throw new ErroApi("Categoria não encontrada.", 404);
        }
        return r;
    }

    public Map<String, Object> criarCategoria(long conta, Map<String, Object> d) {
        garantir(conta);
        String nome = txt(d.get("nome"), 40);
        if (nome.isEmpty()) {
            throw new ErroApi("Informe o nome da categoria.");
        }
        if (db.existe("SELECT 1 FROM mercado_categorias WHERE conta_id=? AND UPPER(nome)=UPPER(?)", conta, nome)) {
            throw new ErroApi("Já existe a categoria “" + nome + "”.");
        }
        Object ordem = db.val("SELECT COALESCE(MAX(ordem),0)+1 FROM mercado_categorias WHERE conta_id=?", conta);
        long id = db.insert("mercado_categorias", Db.mapa("conta_id", conta, "nome", nome, "emoji", txt(d.get("emoji"), 8),
                "categoria_nome", vazio(d.get("categoria_nome")) ? null : txt(d.get("categoria_nome"), 60), "ordem", ordem));
        return categoria(conta, id);
    }

    public Map<String, Object> editarCategoria(long conta, long id, Map<String, Object> d) {
        Map<String, Object> atual = categoria(conta, id);
        String nome = d.containsKey("nome") ? txt(d.get("nome"), 40) : s(atual, "nome");
        if (nome.isEmpty()) {
            throw new ErroApi("Informe o nome da categoria.");
        }
        if (db.existe("SELECT 1 FROM mercado_categorias WHERE conta_id=? AND UPPER(nome)=UPPER(?) AND id<>?", conta, nome, id)) {
            throw new ErroApi("Já existe a categoria “" + nome + "”.");
        }
        String emoji = d.containsKey("emoji") ? txt(d.get("emoji"), 8) : s(atual, "emoji");
        Object geral = d.containsKey("categoria_nome") ? (vazio(d.get("categoria_nome")) ? null : txt(d.get("categoria_nome"), 60)) : atual.get("categoria_nome");
        db.exec("UPDATE mercado_categorias SET nome=?, emoji=?, categoria_nome=? WHERE id=?", nome, emoji, geral, id);
        if (!nome.equals(s(atual, "nome"))) {
            db.exec("UPDATE mercado_produtos SET categoria=? WHERE conta_id=? AND categoria=?", nome, conta, s(atual, "nome"));
        }
        return categoria(conta, id);
    }

    public void excluirCategoria(long conta, long id) {
        Map<String, Object> c = categoria(conta, id);
        if (db.existe("SELECT 1 FROM mercado_produtos WHERE conta_id=? AND categoria=?", conta, s(c, "nome"))) {
            throw new ErroApi("Há produtos nesta categoria. Mova-os para outra antes de excluir.");
        }
        db.exec("DELETE FROM mercado_categorias WHERE id=?", id);
    }
}
