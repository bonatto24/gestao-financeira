package com.gestaofinanceira.api;

import com.gestaofinanceira.api.Coerce.Coercer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.gestaofinanceira.api.Coerce.*;

/** Descrição de um recurso do CRUD genérico: tabela, campos aceitos (com coerção), obrigatórios, ordem e chaves estrangeiras. */
public record Recurso(String tabela, Map<String, Coercer> campos, List<String> obrigatorios, String ordem,
                      Map<String, String> fks) {

    public static final List<String> STATUS_ATIVO = List.of("carteira", "sair", "observar", "descartada");

    private static Map<String, Coercer> cs(Object... kv) {
        Map<String, Coercer> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], (Coercer) kv[i + 1]);
        }
        return m;
    }

    private static Coercer t() { return Coerce::texto; }
    private static Coercer i() { return Coerce::inteiro; }
    private static Coercer f() { return Coerce::decimal; }
    private static Coercer pos() { return Coerce::positivo; }
    private static Coercer b() { return Coerce::flag; }
    private static Coercer k() { return Coerce::fk; }
    private static Coercer c() { return Coerce::cor; }

    public static final Map<String, Recurso> TODOS = montar();

    private static Map<String, Recurso> montar() {
        Map<String, Recurso> r = new LinkedHashMap<>();
        r.put("categorias", new Recurso("categorias",
                cs("emoji", t(), "nome", t(), "descricao", t(), "ordem", i(), "ativa", b(), "itens", b()),
                List.of("nome"), "ordem, id", Map.of()));
        r.put("cartoes", new Recurso("cartoes",
                cs("nome", t(), "banco", t(), "limite", f(), "dia_fechamento", i(), "cor", c(), "ordem", i(), "ativo", b()),
                List.of("nome"), "ordem, id", Map.of()));
        r.put("fixas", new Recurso("fixas",
                cs("descricao", t(), "dia", i(), "tipo", enumerado("Renda", "Necessidades", "Desejos", "Poupança"),
                        "valor", f(), "categoria_id", k(), "forma", enumerado("cartao", "pix", "dinheiro", "debito"),
                        "cartao_id", k(), "observacao", t(), "inicio", (Coercer) Coerce::ym, "fim", (Coercer) Coerce::ym, "ordem", i()),
                List.of("descricao"), "ordem, id", Map.of("categoria_id", "categorias", "cartao_id", "cartoes")));
        r.put("metas", new Recurso("metas",
                cs("nome", t(), "valor_total", f(), "valor_inicial", f(), "cor", c(), "ordem", i(), "ativa", b()),
                List.of("nome"), "ordem, id", Map.of()));
        r.put("parcelamentos", new Recurso("parcelamentos",
                cs("descricao", t(), "cartao_id", k(), "dia", i(), "valor_total", f(), "parcelas", i(), "valor_parcela", f(),
                        "inicio", (Coercer) Coerce::ymObrigatorio, "categoria_id", k(), "observacao", t()),
                List.of("descricao", "inicio"), "inicio DESC, id DESC", Map.of("categoria_id", "categorias", "cartao_id", "cartoes")));
        r.put("objetivos", new Recurso("objetivos_ano",
                cs("ano", i(), "texto", t(), "feito", b(), "ordem", i()),
                List.of("texto", "ano"), "ordem, id", Map.of()));
        r.put("patrimonio", new Recurso("patrimonio",
                cs("secao", enumerado("guardado", "investimento", "veiculo", "imovel", "bem"), "nome", t(), "valor", f(),
                        "atualizado_em", t(), "dados", (Coercer) Coerce::jsonObjeto, "ordem", i(), "duplica_carteira", b()),
                List.of("secao"), "ordem, id", Map.of()));
        r.put("invest_classes", new Recurso("invest_classes",
                cs("chave", t(), "nome", t(), "pct_ideal", pos(), "retorno", f(), "volatilidade", pos(),
                        "modo", enumerado("nota", "percentual"), "por_valor", b(), "fracionavel", b(), "cor", c(), "ordem", i()),
                List.of("nome"), "ordem, id", Map.of()));
        r.put("invest_ativos", new Recurso("invest_ativos",
                cs("classe_id", k(), "ticker", (Coercer) Coerce::ticker, "nome", t(), "setor", t(), "nota", pos(),
                        "pct_alvo", pos(), "quantidade", (Coercer) Coerce::qtd, "preco_medio", (Coercer) Coerce::preco,
                        "preco_atual", (Coercer) Coerce::preco, "moeda", enumerado("BRL", "USD"), "preco_em", t(),
                        "status", enumerado(STATUS_ATIVO.toArray(new String[0])), "dividendo_12m", (Coercer) Coerce::preco,
                        "lpa", (Coercer) Coerce::preco, "vpa", (Coercer) Coerce::preco, "obs", t(), "ordem", i()),
                List.of("classe_id", "ticker"), "ordem, id", Map.of("classe_id", "invest_classes")));
        r.put("invest_caixa", new Recurso("invest_caixa",
                cs("instituicao", t(), "valor", f(), "obs", t(), "ordem", i()),
                List.of("instituicao"), "ordem, id", Map.of()));
        r.put("invest_movs", new Recurso("invest_movs",
                cs("origem", t(), "destino", t(), "valor", pos(), "obs", t(), "feito", b(), "ordem", i()),
                List.of("destino"), "ordem, id", Map.of()));
        r.put("invest_notas", new Recurso("invest_notas",
                cs("texto", t(), "feito", b(), "ordem", i()),
                List.of("texto"), "feito, ordem, id", Map.of()));
        r.put("invest_proventos", new Recurso("invest_proventos",
                cs("ativo_id", k(), "ticker", (Coercer) Coerce::ticker,
                        "tipo", enumerado("dividendo", "jcp", "rendimento", "amortizacao"),
                        "data_com", (Coercer) Coerce::dataIso, "data_pagamento", (Coercer) Coerce::dataIsoObrigatoria,
                        "valor_por_cota", (Coercer) Coerce::preco, "quantidade", (Coercer) Coerce::qtd, "total", pos(),
                        "status", enumerado("previsto", "pago"), "obs", t()),
                List.of("ticker", "data_pagamento"), "data_pagamento, id", Map.of("ativo_id", "invest_ativos")));
        r.put("lancamentos", new Recurso("lancamentos",
                cs("ano", i(), "mes", i(), "dia", i(), "descricao", t(),
                        "tipo", enumerado("Renda", "Necessidades", "Desejos", "Poupança"), "valor", f(), "categoria_id", k(),
                        "forma", enumerado("cartao", "pix", "dinheiro", "debito"), "cartao_id", k(), "pago", b(),
                        "observacao", t(), "meta_id", k()),
                List.of(), "ano, mes, dia, id",
                Map.of("categoria_id", "categorias", "cartao_id", "cartoes", "meta_id", "metas")));
        return r;
    }
}
