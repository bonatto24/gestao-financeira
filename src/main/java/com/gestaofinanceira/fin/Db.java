package com.gestaofinanceira.fin;

import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Acesso a dados enxuto sobre o JdbcTemplate: linhas viram {@code Map<String,Object>} com chaves em
 * minúsculas (igual ao {@code dict(row)} da versão Python), seja no PostgreSQL ou no H2.
 * Toda chamada de API roda dentro de uma transação (ver ApiService).
 */
@Component
public class Db {

    private final JdbcTemplate jdbc;

    public Db(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final class Minusculas extends ColumnMapRowMapper {
        @Override
        protected String getColumnKey(String columnName) {
            return columnName.toLowerCase(java.util.Locale.ROOT);
        }
    }

    public List<Map<String, Object>> rows(String sql, Object... args) {
        return jdbc.query(sql, new Minusculas(), args);
    }

    /** Primeira linha ou null. */
    public Map<String, Object> row(String sql, Object... args) {
        List<Map<String, Object>> r = rows(sql, args);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Primeira coluna da primeira linha ou null. */
    public Object val(String sql, Object... args) {
        List<Map<String, Object>> r = rows(sql, args);
        if (r.isEmpty()) {
            return null;
        }
        return r.get(0).values().iterator().next();
    }

    public long count(String sql, Object... args) {
        Object v = val(sql, args);
        return v == null ? 0 : ((Number) v).longValue();
    }

    public boolean existe(String sql, Object... args) {
        return !rows(sql, args).isEmpty();
    }

    public int exec(String sql, Object... args) {
        return jdbc.update(sql, args);
    }

    /** INSERT com colunas nomeadas em tabela SEM coluna id (chave composta, como config e meses). Devolve as linhas inseridas. */
    public int inserirLinha(String tabela, Map<String, Object> colunas) {
        List<String> nomes = new ArrayList<>(colunas.keySet());
        for (String n : nomes) {
            validarIdentificador(n);
        }
        validarIdentificador(tabela);
        String sql = "INSERT INTO " + tabela + " (" + String.join(",", nomes) + ") VALUES ("
                + String.join(",", nomes.stream().map(n -> "?").toList()) + ")";
        return jdbc.update(sql, nomes.stream().map(colunas::get).toArray());
    }

    /** INSERT com colunas nomeadas; devolve o id gerado (a tabela precisa ter coluna id). */
    public long insert(String tabela, Map<String, Object> colunas) {
        List<String> nomes = new ArrayList<>(colunas.keySet());
        for (String n : nomes) {
            validarIdentificador(n);
        }
        validarIdentificador(tabela);
        String sql = "INSERT INTO " + tabela + " (" + String.join(",", nomes) + ") VALUES ("
                + String.join(",", nomes.stream().map(n -> "?").toList()) + ")";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[]{"id"});
            int i = 1;
            for (String n : nomes) {
                ps.setObject(i++, colunas.get(n));
            }
            return ps;
        }, kh);
        Number k = kh.getKey();
        return k == null ? 0 : k.longValue();
    }

    /** Atalho para montar mapas ordenados: {@code Db.mapa("a", 1, "b", 2)}. */
    public static Map<String, Object> mapa(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /** Nomes de tabela/coluna vêm do código, nunca do usuário; ainda assim validamos por segurança. */
    public static void validarIdentificador(String id) {
        if (id == null || !id.matches("[a-z_][a-z0-9_]*")) {
            throw new IllegalArgumentException("Identificador SQL inválido: " + id);
        }
    }

    public JdbcTemplate jdbc() {
        return jdbc;
    }
}
