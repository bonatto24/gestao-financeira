package com.gestaofinanceira.api;

import com.gestaofinanceira.mercado.MercadoService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.gestaofinanceira.api.ApiFinanceiro.id;
import static com.gestaofinanceira.fin.M.*;

/**
 * Rotas do Mercado da casa (nível da conta): produtos, compras com quem pagou, ciclo configurável, resumo por pessoa,
 * projeção e lista de compras compartilhadas. O pagamento é individual (vira lançamento de quem pagou).
 */
@Component
public class ApiMercado implements Rotas.Modulo {

    private final MercadoService mercado;

    public ApiMercado(MercadoService mercado) {
        this.mercado = mercado;
    }

    private static int inteiro(String v, String nome) {
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new ErroApi("Parâmetro inválido: " + nome);
        }
    }

    private static int ano(String v) {
        int a = inteiro(v, "ano");
        if (a < 2000 || a > 2100) {
            throw new ErroApi("Ano fora do intervalo permitido (2000 a 2100).");
        }
        return a;
    }

    private static int mes(String v) {
        int m = inteiro(v, "mês");
        if (m < 1 || m > 12) {
            throw new ErroApi("Mês inválido.");
        }
        return m;
    }

    @Override
    public void registrar(Rotas r) {
        r.add("GET", "/api/mercado/config", (q, g) -> mercado.config(q.contaId));
        r.add("PUT", "/api/mercado/config", (q, g) -> mercado.atualizarConfig(q.contaId, q.corpoOuVazio(), q.plano.mercadoCiclo()));
        r.add("GET", "/api/mercado/categorias", (q, g) -> mercado.listarCategorias(q.contaId));
        r.add("POST", "/api/mercado/categorias", (q, g) -> mercado.criarCategoria(q.contaId, q.corpoOuVazio()));
        r.add("PUT", "/api/mercado/categorias/(\\d+)", (q, g) -> mercado.editarCategoria(q.contaId, id(g[0]), q.corpoOuVazio()));
        r.add("DELETE", "/api/mercado/categorias/(\\d+)", (q, g) -> {
            mercado.excluirCategoria(q.contaId, id(g[0]));
            return Map.of("ok", true);
        });

        r.add("GET", "/api/mercado/resumo/(\\d{4})/(\\d{1,2})", (q, g) -> mercado.resumoCiclo(q.contaId, ano(g[0]), mes(g[1]), q.q("pessoa")));
        r.add("GET", "/api/mercado/ano/(\\d{4})", (q, g) -> mercado.resumoAno(q.contaId, ano(g[0]), q.q("pessoa")));
        r.add("GET", "/api/mercado/projecao/(\\d{4})/(\\d{1,2})", (q, g) -> mercado.projecao(q.contaId, ano(g[0]), mes(g[1]), q.q("pessoa")));
        r.add("GET", "/api/mercado/lojas", (q, g) -> mercado.lojas(q.contaId));

        r.add("GET", "/api/mercado/produtos", (q, g) -> mercado.listarProdutos(q.contaId, q.q("busca")));
        r.add("POST", "/api/mercado/produtos", (q, g) -> {
            Map<String, Object> d = q.corpoOuVazio();
            long novo = mercado.criarProduto(q.contaId, d.get("nome"), d.get("categoria"), d.get("unidade"));
            return q.db.row("SELECT * FROM mercado_produtos WHERE id=?", novo);
        });
        r.add("POST", "/api/mercado/produtos/unificar", (q, g) -> {
            Map<String, Object> d = q.corpoOuVazio();
            return mercado.unificar(q.contaId, idDoCorpo(d, "de"), idDoCorpo(d, "para"));
        });
        r.add("PUT", "/api/mercado/produtos/(\\d+)", (q, g) -> mercado.editarProduto(q.contaId, id(g[0]), q.corpoOuVazio()));
        r.add("DELETE", "/api/mercado/produtos/(\\d+)", (q, g) -> {
            mercado.excluirProduto(q.contaId, id(g[0]));
            return Map.of("ok", true);
        });
        r.add("GET", "/api/mercado/produtos/(\\d+)/historico", (q, g) -> mercado.historicoProduto(q.contaId, id(g[0])));
        r.add("POST", "/api/mercado/identificar", (q, g) -> mercado.identificar(q.contaId, String.valueOf(q.corpoOuVazio().getOrDefault("nome", ""))));

        r.add("POST", "/api/mercado/compras", (q, g) -> mercado.registrarCompra(q.contaId, q.corpoOuVazio()));
        r.add("POST", "/api/mercado/compras/lancamento", (q, g) -> mercado.lancamentoDaCompra(q.contaId, q.corpoOuVazio()));
        r.add("POST", "/api/mercado/itens", (q, g) -> mercado.adicionarItem(q.contaId, q.corpoOuVazio()));
        r.add("PUT", "/api/mercado/itens/(\\d+)", (q, g) -> mercado.editarItem(q.contaId, id(g[0]), q.corpoOuVazio()));
        r.add("DELETE", "/api/mercado/itens/(\\d+)", (q, g) -> {
            mercado.excluirItem(q.contaId, id(g[0]));
            return Map.of("ok", true);
        });
        r.add("GET", "/api/mercado/lancamentos/(\\d+)/itens", (q, g) -> mercado.itensDoLancamento(q.contaId, id(g[0])));

        // lista de compras da casa (compartilhada entre as pessoas)
        r.add("GET", "/api/mercado/lista/(\\d{4})/(\\d{1,2})", (q, g) -> mercado.listaCompras(q.contaId, ano(g[0]), mes(g[1])));
        r.add("GET", "/api/mercado/lista", (q, g) -> mercado.listaCompras(q.contaId, null, null));
        r.add("PUT", "/api/mercado/lista/(\\d+)", (q, g) -> mercado.gravarLista(q.contaId, id(g[0]), q.corpoOuVazio()));
        r.add("DELETE", "/api/mercado/lista", (q, g) -> {
            mercado.limparAjustesLista(q.contaId);
            return Map.of("ok", true);
        });

        // CSV
        r.add("GET", "/api/mercado/export/itens", (q, g) -> {
            q.exigir(q.plano.exportarCsv(), "A exportação em CSV");
            return csvItens(q);
        });
    }

    private static long idDoCorpo(Map<String, Object> d, String campo) {
        Object v = d.get(campo);
        try {
            return v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new ErroApi("Produto inválido: " + campo + ".");
        }
    }

    private Arquivo csvItens(Req q) {
        String ano = q.q("ano");
        String mesQ = q.q("mes");
        Map<String, Object> resumo;
        String nome;
        if (!ano.isEmpty() && !mesQ.isEmpty()) {
            resumo = mercado.resumoCiclo(q.contaId, ano(ano), mes(mesQ), q.q("pessoa"));
            nome = "mercado-" + ano + "-" + String.format("%02d", mes(mesQ)) + ".csv";
        } else {
            LocalDate h = LocalDate.now();
            resumo = mercado.resumoCiclo(q.contaId, h.getYear(), h.getMonthValue(), q.q("pessoa"));
            nome = "mercado-" + h.getYear() + "-" + String.format("%02d", h.getMonthValue()) + ".csv";
        }
        Csv csv = new Csv().linha("data", "loja", "pagou", "categoria", "produto", "nome na nota", "marca", "tamanho", "qtd", "unidade", "valor", "preco unitario");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> compras = (List<Map<String, Object>>) resumo.get("compras");
        for (Map<String, Object> c : compras) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> itens = (List<Map<String, Object>>) c.get("itens");
            for (Map<String, Object> i : itens) {
                csv.linha(i.get("data"), i.get("loja"), i.get("pessoa"), i.get("categoria"), i.get("produto"), i.get("nome_original"),
                        i.get("marca"), i.get("tamanho"), i.get("qtd"), i.get("unidade"), i.get("valor"), i.get("preco_unit"));
            }
        }
        return csv.arquivo(nome);
    }
}
