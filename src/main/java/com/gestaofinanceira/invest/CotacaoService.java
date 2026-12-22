package com.gestaofinanceira.invest;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.invest.cotacao.FonteMercado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;

import static com.gestaofinanceira.fin.M.*;

/** Atualiza cotações (ativos, cripto, dólar) e índices (CDI, Ibovespa) a partir da {@link FonteMercado}. */
@Service
public class CotacaoService {

    private static final Logger LOG = LoggerFactory.getLogger(CotacaoService.class);

    private final Db db;
    private final FonteMercado fonte;
    private final Clock clock;

    public CotacaoService(Db db, FonteMercado fonte, Clock clock) {
        this.db = db;
        this.fonte = fonte;
        this.clock = clock;
    }

    /** Busca os preços de todos os ativos da pessoa e grava preço e data. Códigos que a fonte não conhece ficam como estão. */
    public Map<String, Object> atualizarPessoa(long pid) {
        List<Map<String, Object>> ativos = db.rows("SELECT a.id, a.ticker, a.moeda, c.chave AS classe, c.por_valor FROM invest_ativos a "
                + "JOIN invest_classes c ON c.id=a.classe_id WHERE a.pessoa_id=? AND a.status<>'descartada'", pid);
        List<String> bolsa = new ArrayList<>();
        List<String> cripto = new ArrayList<>();
        List<String> ignorados = new ArrayList<>();
        boolean temUsd = false;
        for (Map<String, Object> a : ativos) {
            String t = s(a, "ticker").toUpperCase(Locale.ROOT);
            if (b(a, "por_valor")) {
                continue;   // renda fixa/fundos: valor informado à mão
            }
            if ("USD".equals(s(a, "moeda"))) {
                temUsd = true;
                ignorados.add(t);
            } else if ("cripto".equals(s(a, "classe"))) {
                cripto.add(t);
            } else {
                bolsa.add(t);
            }
        }
        Map<String, Double> precos = new java.util.HashMap<>();
        try {
            if (!bolsa.isEmpty()) {
                precos.putAll(fonte.cotacoes(bolsa));
            }
            if (!cripto.isEmpty()) {
                precos.putAll(fonte.cripto(cripto));
            }
        } catch (IOException e) {
            LOG.warn("Fonte de cotações indisponível: {}", e.getMessage());
            throw new ErroApi("A fonte de cotações não respondeu agora. Tente de novo em alguns minutos ou cole os preços à mão.", 502);
        }
        String hoje = LocalDate.now(clock).toString();
        List<String> atualizados = new ArrayList<>();
        List<String> semPreco = new ArrayList<>();
        for (Map<String, Object> a : ativos) {
            String t = s(a, "ticker").toUpperCase(Locale.ROOT);
            Double p = precos.get(t);
            if (p != null && p > 0) {
                db.exec("UPDATE invest_ativos SET preco_atual=?, preco_em=? WHERE id=?", p, hoje, a.get("id"));
                atualizados.add(t);
            } else if ((bolsa.contains(t) || cripto.contains(t))) {
                semPreco.add(t);
            }
        }
        Double dolar = null;
        if (temUsd) {
            try {
                dolar = fonte.dolar().orElse(null);
                if (dolar != null) {
                    db.exec("UPDATE invest_config SET cambio=? WHERE pessoa_id=?", dolar, pid);
                }
            } catch (IOException e) {
                LOG.warn("Dólar indisponível: {}", e.getMessage());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("atualizados", atualizados.size());
        out.put("tickers", atualizados);
        out.put("nao_encontrados", semPreco);
        out.put("em_dolar_sem_fonte", ignorados);
        out.put("cambio", dolar);
        out.put("data", hoje);
        return out;
    }

    /** Completa o histórico de CDI (% ao dia) e do Ibovespa (fechamento) no cache {@code indices_mercado}. */
    public Map<String, Object> atualizarIndices() {
        LocalDate hoje = LocalDate.now(clock);
        int novos = 0;
        List<String> erros = new ArrayList<>();
        novos += completar("CDI", hoje, erros, true);
        novos += completar("IBOV", hoje, erros, false);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("novos_pontos", novos);
        out.put("erros", erros);
        return out;
    }

    private int completar(String indice, LocalDate hoje, List<String> erros, boolean cdi) {
        Object ultimo = db.val("SELECT MAX(data) FROM indices_mercado WHERE indice=?", indice);
        LocalDate desde = ultimo == null ? hoje.minusYears(2) : LocalDate.parse(ultimo.toString()).plusDays(1);
        if (desde.isAfter(hoje)) {
            return 0;
        }
        try {
            NavigableMap<LocalDate, Double> pontos = cdi ? fonte.cdiDiario(desde, hoje) : fonte.historico("^BVSP", desde);
            int n = 0;
            for (Map.Entry<LocalDate, Double> e : pontos.entrySet()) {
                if (!db.existe("SELECT 1 FROM indices_mercado WHERE indice=? AND data=?", indice, e.getKey().toString())) {
                    db.exec("INSERT INTO indices_mercado (indice, data, valor) VALUES (?,?,?)", indice, e.getKey().toString(), e.getValue());
                    n++;
                }
            }
            return n;
        } catch (IOException e) {
            LOG.warn("Índice {} indisponível: {}", indice, e.getMessage());
            erros.add(indice + ": a fonte não respondeu");
            return 0;
        }
    }
}
