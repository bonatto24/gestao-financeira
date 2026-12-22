package com.gestaofinanceira.fin;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exportação completa dos dados da conta em JSON (um arquivo, fácil de guardar). Só leva os dados de quem pede. */
@Component
public class Backup {

    public static final String FORMATO = "gestao-financeira-backup";

    /** Tabelas ligadas a uma pessoa (filtradas pelas pessoas da conta). */
    static final List<String> POR_PESSOA = List.of("config", "categorias", "cartoes", "fixas", "meses", "metas", "lancamentos",
            "parcelamentos", "objetivos_ano", "patrimonio", "invest_config", "invest_classes", "invest_ativos", "invest_ops",
            "invest_caixa", "invest_movs", "invest_notas", "invest_snapshots", "invest_proventos", "invest_darf", "mercado_itens");
    /** Tabelas do mercado (por casa, ou seja, por conta). */
    static final List<String> POR_CONTA = List.of("mercado_config", "mercado_categorias", "mercado_produtos", "mercado_apelidos", "mercado_lista");

    private final Db db;
    private final java.time.Clock clock;

    public Backup(Db db, java.time.Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public Map<String, Object> exportar(long contaId) {
        Map<String, Object> tabelas = new LinkedHashMap<>();
        tabelas.put("pessoas", db.rows("SELECT * FROM pessoas WHERE conta_id=? ORDER BY id", contaId));
        for (String t : POR_PESSOA) {
            Db.validarIdentificador(t);
            tabelas.put(t, db.rows("SELECT * FROM " + t + " WHERE pessoa_id IN (SELECT id FROM pessoas WHERE conta_id=?) ORDER BY 1", contaId));
        }
        for (String t : POR_CONTA) {
            Db.validarIdentificador(t);
            tabelas.put(t, db.rows("SELECT * FROM " + t + " WHERE conta_id=?", contaId));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("formato", FORMATO);
        out.put("versao", 3);
        out.put("gerado_em", LocalDateTime.now(clock).withNano(0).toString());
        out.put("tabelas", tabelas);
        return out;
    }
}
