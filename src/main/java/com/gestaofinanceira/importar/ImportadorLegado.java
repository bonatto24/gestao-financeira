package com.gestaofinanceira.importar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.fin.Db;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Importa o backup JSON da versão Python (gestao-financeira-backup) para uma conta.
 *
 * - Os ids antigos são trocados por ids novos (cada conta tem seus próprios registros).
 * - Os dados de INVESTIMENTO (tabelas invest_*) são ignorados de propósito.
 * - O mercado, que era por pessoa, vira o mercado da casa (conta): produtos e categorias iguais são unificados e
 *   cada item guarda quem pagou.
 * - Só colunas conhecidas são copiadas (lista fixa abaixo), então um arquivo adulterado não injeta nada.
 */
@Component
public class ImportadorLegado {

    public static final String FORMATO = "gestao-financeira-backup";

    private static final String[] PESSOAS = {"nome", "cor"};
    private static final String[] CONFIG = {"pct_necessidades", "pct_desejos", "pct_poupanca", "renda_planejada", "limite_verde"};
    private static final String[] CATEGORIAS = {"emoji", "nome", "descricao", "ordem", "ativa", "itens"};
    private static final String[] CARTOES = {"nome", "banco", "limite", "dia_fechamento", "cor", "ordem", "ativo"};
    private static final String[] FIXAS = {"descricao", "dia", "tipo", "valor", "forma", "observacao", "inicio", "fim", "ordem"};
    private static final String[] METAS = {"nome", "valor_total", "valor_inicial", "cor", "ordem", "ativa"};
    private static final String[] LANC = {"ano", "mes", "dia", "descricao", "tipo", "valor", "forma", "pago", "observacao", "editado"};
    private static final String[] PARCEL = {"descricao", "dia", "valor_total", "parcelas", "valor_parcela", "inicio", "observacao"};
    private static final String[] OBJ = {"ano", "texto", "feito", "ordem"};
    private static final String[] PATR = {"secao", "nome", "valor", "atualizado_em", "dados", "ordem"};

    private final Db db;
    private final ObjectMapper json;

    public ImportadorLegado(Db db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    /** Tabelas com dados que a pessoa digitou (ligadas a uma pessoa da conta). Configurações e categorias padrão não contam. */
    private static final String[] DADOS_POR_PESSOA = {"lancamentos", "fixas", "cartoes", "metas", "parcelamentos", "patrimonio",
            "objetivos_ano", "invest_ativos", "invest_ops", "invest_caixa", "invest_movs", "invest_notas", "invest_snapshots",
            "invest_proventos", "invest_darf"};
    /** Dados do mercado da casa (ligados à conta). */
    private static final String[] DADOS_POR_CONTA = {"mercado_itens", "mercado_produtos", "mercado_lista"};

    /**
     * A conta ainda está "de fábrica"? Vale quando não há nenhum lançamento, cartão, meta, item de mercado etc. A pessoa inicial
     * em branco, as categorias padrão e as configurações criadas automaticamente não contam como dados.
     */
    public boolean contaSemDados(long contaId) {
        for (String t : DADOS_POR_PESSOA) {
            Db.validarIdentificador(t);
            if (db.count("SELECT COUNT(*) FROM " + t + " WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?)", contaId) > 0) {
                return false;
            }
        }
        for (String t : DADOS_POR_CONTA) {
            Db.validarIdentificador(t);
            if (db.count("SELECT COUNT(*) FROM " + t + " WHERE conta_id=?", contaId) > 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Importa o backup numa conta que ainda não tem dados: primeiro remove o que foi criado automaticamente (pessoa inicial,
     * categorias e configurações padrão, mercado) e depois importa. Recusa se a conta já tiver dados, para nunca duplicar nem apagar
     * nada do usuário. Deve rodar dentro de uma transação (erro = nada muda). {@code cicloDia} é o dia em que o ciclo do mercado começa.
     */
    public Map<String, Object> importarEmContaSemDados(long contaId, JsonNode raiz, int cicloDia) {
        validar(raiz);
        if (!contaSemDados(contaId)) {
            throw new ErroApi("Esta conta já tem dados. A importação só funciona numa conta vazia, para não duplicar nem apagar nada. "
                    + "Se quiser mesmo importar, apague os dados da conta primeiro ou use outra conta.", 409);
        }
        for (String t : new String[]{"mercado_itens", "mercado_lista", "mercado_apelidos", "mercado_produtos", "mercado_categorias", "mercado_config"}) {
            Db.validarIdentificador(t);
            db.exec("DELETE FROM " + t + " WHERE conta_id=?", contaId);
        }
        db.exec("DELETE FROM pessoas WHERE conta_id=?", contaId);
        Map<String, Object> resumo = importar(contaId, raiz);
        int dia = Math.min(Math.max(cicloDia, 1), 28);
        db.exec("UPDATE mercado_config SET ciclo_dia_inicio=? WHERE conta_id=?", dia, contaId);
        resumo.put("ciclo_do_mercado_dia", dia);
        return resumo;
    }

    /** O mesmo, lendo o backup de um arquivo (usado na subida do servidor com APP_LEGACY_IMPORT_FILE). */
    public Map<String, Object> importarEmContaSemDados(long contaId, Path arquivo, int cicloDia) {
        JsonNode raiz;
        try (InputStream in = Files.newInputStream(arquivo)) {
            raiz = json.readTree(in);
        } catch (IOException e) {
            throw new ErroApi("Não foi possível ler o arquivo de backup.");
        }
        return importarEmContaSemDados(contaId, raiz, cicloDia);
    }

    private static void validar(JsonNode raiz) {
        if (raiz == null || !FORMATO.equals(raiz.path("formato").asText()) || !raiz.path("tabelas").isObject()) {
            throw new ErroApi("Arquivo de backup inválido. Use o arquivo .json gerado por “Baixar cópia dos dados”.");
        }
    }

    public Map<String, Object> importar(long contaId, Path arquivo) {
        try (InputStream in = Files.newInputStream(arquivo)) {
            return importar(contaId, json.readTree(in));
        } catch (IOException e) {
            throw new ErroApi("Não foi possível ler o arquivo de backup.");
        }
    }

    public Map<String, Object> importar(long contaId, JsonNode raiz) {
        validar(raiz);
        JsonNode t = raiz.get("tabelas");
        Map<String, Object> resumo = new LinkedHashMap<>();

        Map<Long, Long> pessoas = new HashMap<>();
        for (JsonNode r : lista(t, "pessoas")) {
            Map<String, Object> c = copiar(r, PESSOAS);
            c.put("conta_id", contaId);
            c.put("mercado", 1);
            pessoas.put(r.path("id").asLong(), db.insert("pessoas", c));
        }
        resumo.put("pessoas", pessoas.size());

        for (JsonNode r : lista(t, "config")) {
            Long pid = pessoas.get(r.path("pessoa_id").asLong());
            if (pid != null) {
                Map<String, Object> c = copiar(r, CONFIG);
                c.put("pessoa_id", pid);
                db.inserirLinha("config", c);
            }
        }
        // pessoas sem linha de configuração (backup incompleto) recebem a padrão
        for (Long novo : pessoas.values()) {
            if (!db.existe("SELECT 1 FROM config WHERE pessoa_id=?", novo)) {
                db.exec("INSERT INTO config (pessoa_id) VALUES (?)", novo);
            }
        }

        Map<Long, Long> cats = filhos(t, "categorias", "categorias", CATEGORIAS, pessoas, null);
        Map<Long, Long> cartoes = filhos(t, "cartoes", "cartoes", CARTOES, pessoas, null);
        Map<Long, Long> metas = filhos(t, "metas", "metas", METAS, pessoas, null);
        Map<String, Map<Long, Long>> refs = new HashMap<>();
        refs.put("categoria_id", cats);
        refs.put("cartao_id", cartoes);
        Map<Long, Long> fixas = filhos(t, "fixas", "fixas", FIXAS, pessoas, refs);
        refs.put("fixa_id", fixas);
        refs.put("meta_id", metas);
        Map<Long, Long> lancs = filhos(t, "lancamentos", "lancamentos", LANC, pessoas, refs);
        filhos(t, "parcelamentos", "parcelamentos", PARCEL, pessoas, refs);
        filhos(t, "objetivos_ano", "objetivos_ano", OBJ, pessoas, null);
        filhos(t, "patrimonio", "patrimonio", PATR, pessoas, null);

        for (JsonNode r : lista(t, "meses")) {
            Long pid = pessoas.get(r.path("pessoa_id").asLong());
            if (pid != null) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("pessoa_id", pid);
                c.put("ano", r.path("ano").asInt());
                c.put("mes", r.path("mes").asInt());
                c.put("renda_planejada", r.path("renda_planejada").isNumber() ? r.path("renda_planejada").asDouble() : null);
                db.inserirLinha("meses", c);
            }
        }
        resumo.put("lancamentos", lancs.size());
        resumo.put("mercado", importarMercado(contaId, t, pessoas, lancs));
        resumo.put("investimentos", "ignorados (a pedido)");
        return resumo;
    }

    // ------------------------------------------------------------------ mercado
    private int importarMercado(long contaId, JsonNode t, Map<Long, Long> pessoas, Map<Long, Long> lancs) {
        double orcamento = 0;
        for (JsonNode r : lista(t, "mercado_config")) {
            orcamento = Math.max(orcamento, r.path("orcamento").asDouble(0));
        }
        db.exec("INSERT INTO mercado_config (conta_id, orcamento) VALUES (?,?)", contaId, orcamento);

        // categorias de produto: a equivalência com a categoria geral passa a ser pelo NOME
        Map<Long, String> nomeCatGeral = new HashMap<>();
        for (JsonNode r : lista(t, "categorias")) {
            nomeCatGeral.put(r.path("id").asLong(), r.path("nome").asText());
        }
        Map<String, Long> porNomeCat = new HashMap<>();
        for (JsonNode r : lista(t, "mercado_categorias")) {
            String chave = r.path("nome").asText().trim().toUpperCase();
            if (chave.isEmpty() || porNomeCat.containsKey(chave)) {
                continue;
            }
            Map<String, Object> c = copiar(r, new String[]{"nome", "emoji", "ordem"});
            c.put("conta_id", contaId);
            c.put("categoria_nome", nomeCatGeral.get(r.path("categoria_id").asLong()));
            porNomeCat.put(chave, db.insert("mercado_categorias", c));
        }

        Map<Long, Long> produtos = new HashMap<>();
        Map<String, Long> porNomeProd = new HashMap<>();
        for (JsonNode r : lista(t, "mercado_produtos")) {
            String chave = r.path("nome").asText().trim().toUpperCase();
            Long existente = porNomeProd.get(chave);
            if (existente == null) {
                Map<String, Object> c = copiar(r, new String[]{"nome", "categoria", "unidade"});
                c.put("conta_id", contaId);
                existente = db.insert("mercado_produtos", c);
                porNomeProd.put(chave, existente);
            }
            produtos.put(r.path("id").asLong(), existente);
        }
        for (JsonNode r : lista(t, "mercado_apelidos")) {
            Long prod = produtos.get(r.path("produto_id").asLong());
            String chave = r.path("chave").asText();
            if (prod != null && !chave.isEmpty()
                    && !db.existe("SELECT 1 FROM mercado_apelidos WHERE conta_id=? AND chave=?", contaId, chave)) {
                Map<String, Object> c = copiar(r, new String[]{"chave", "nome", "marca", "tamanho"});
                c.put("conta_id", contaId);
                c.put("produto_id", prod);
                db.insert("mercado_apelidos", c);
            }
        }
        int itens = 0;
        for (JsonNode r : lista(t, "mercado_itens")) {
            Long prod = produtos.get(r.path("produto_id").asLong());
            Long pessoa = pessoas.get(r.path("pessoa_id").asLong());
            if (prod == null || pessoa == null) {
                continue;
            }
            Map<String, Object> c = copiar(r, new String[]{"data", "loja", "nome_original", "qtd", "unidade", "valor",
                    "marca", "tamanho", "obs", "origem"});
            c.put("conta_id", contaId);
            c.put("pessoa_id", pessoa);
            c.put("produto_id", prod);
            c.put("lancamento_id", lancs.get(r.path("lancamento_id").asLong()));
            db.insert("mercado_itens", c);
            itens++;
        }
        for (JsonNode r : lista(t, "mercado_lista")) {
            Long prod = produtos.get(r.path("produto_id").asLong());
            if (prod != null && !db.existe("SELECT 1 FROM mercado_lista WHERE conta_id=? AND produto_id=?", contaId, prod)) {
                db.exec("INSERT INTO mercado_lista (conta_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)",
                        contaId, prod,
                        r.path("incluir").isNumber() ? r.path("incluir").asInt() : null,
                        r.path("qtd").isNumber() ? r.path("qtd").asDouble() : null,
                        r.path("estoque").isNumber() ? r.path("estoque").asDouble() : null);
            }
        }
        return itens;
    }

    // ------------------------------------------------------------------ utilitários
    private Map<Long, Long> filhos(JsonNode t, String tabelaJson, String tabela, String[] colunas,
                                   Map<Long, Long> pessoas, Map<String, Map<Long, Long>> refs) {
        Map<Long, Long> ids = new HashMap<>();
        for (JsonNode r : lista(t, tabelaJson)) {
            Long pid = pessoas.get(r.path("pessoa_id").asLong());
            if (pid == null) {
                continue;
            }
            Map<String, Object> c = copiar(r, colunas);
            c.put("pessoa_id", pid);
            if (refs != null) {
                for (Map.Entry<String, Map<Long, Long>> e : refs.entrySet()) {
                    if (r.has(e.getKey())) {
                        JsonNode v = r.get(e.getKey());
                        c.put(e.getKey(), v.isNumber() ? e.getValue().get(v.asLong()) : null);
                    }
                }
            }
            ids.put(r.path("id").asLong(), db.insert(tabela, c));
        }
        return ids;
    }

    private static Iterable<JsonNode> lista(JsonNode t, String nome) {
        JsonNode n = t.path(nome);
        if (n.isArray()) {
            return n;
        }
        return List.of();
    }

    /** Copia só as colunas da lista, convertendo para tipos simples. */
    private static Map<String, Object> copiar(JsonNode r, String[] colunas) {
        Map<String, Object> c = new LinkedHashMap<>();
        for (String col : colunas) {
            if (!r.has(col)) {
                continue;
            }
            JsonNode v = r.get(col);
            if (v.isNull()) {
                c.put(col, null);
            } else if (v.isIntegralNumber()) {
                c.put(col, v.asLong());
            } else if (v.isNumber()) {
                c.put(col, v.asDouble());
            } else {
                c.put(col, v.asText());
            }
        }
        return c;
    }
}
