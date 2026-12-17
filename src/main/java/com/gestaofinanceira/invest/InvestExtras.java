package com.gestaofinanceira.invest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.api.Csv;
import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.invest.dominio.Benchmark;
import com.gestaofinanceira.invest.dominio.ClasseDoTicker;
import com.gestaofinanceira.invest.dominio.Darf;
import com.gestaofinanceira.invest.dominio.Operacao;
import com.gestaofinanceira.invest.dominio.PrecoMedio;
import com.gestaofinanceira.invest.dominio.Proventos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static com.gestaofinanceira.fin.M.*;

/** Recursos de investimento além do básico: DARF, posições a partir das operações, calendário de proventos, CDI/Ibovespa, importação. */
@Service
public class InvestExtras {

    static final String AVISO_FISCAL = "Estimativa para planejamento, com base nas regras de renda variável vigentes em dezembro de 2026 "
            + "(15% nas operações comuns, 20% no day trade e em FIIs, isenção de R$ 20 mil/mês em vendas de ações). "
            + "Não substitui a apuração oficial: confira com a corretora, o programa da Receita ou um contador.";

    private final Db db;
    private final Clock clock;
    private final ObjectMapper json;
    /** Mesmo mapeador, com chaves em snake_case: o resto da API usa nomes assim (darf_a_pagar, carteira_pct...). */
    private final ObjectMapper snake;
    private final InvestService invest;
    private final double aliqComum;
    private final double aliqDayTrade;
    private final double aliqFii;
    private final double minimo;
    private final boolean abaterIrrf;

    public InvestExtras(Db db, Clock clock, ObjectMapper json, InvestService invest,
                        @Value("${app.darf.aliquota-comum:0.15}") double aliqComum,
                        @Value("${app.darf.aliquota-daytrade:0.20}") double aliqDayTrade,
                        @Value("${app.darf.aliquota-fii:0.20}") double aliqFii,
                        @Value("${app.darf.minimo:10}") double minimo,
                        @Value("${app.darf.abater-irrf:true}") boolean abaterIrrf) {
        this.db = db;
        this.clock = clock;
        this.json = json;
        this.snake = json.copy().setPropertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.SNAKE_CASE);
        this.invest = invest;
        this.aliqComum = aliqComum;
        this.aliqDayTrade = aliqDayTrade;
        this.aliqFii = aliqFii;
        this.minimo = minimo;
        this.abaterIrrf = abaterIrrf;
    }

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }

    // --------------------------------------------------------------- operações -> posições
    List<Operacao> carregarOperacoes(long pid) {
        List<Operacao> ops = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT o.id, o.data, o.ticker, COALESCE(c.chave, o.classe) AS classe, o.tipo, o.quantidade, o.total, o.taxas, o.daytrade "
                + "FROM invest_ops o LEFT JOIN invest_ativos a ON a.id=o.ativo_id LEFT JOIN invest_classes c ON c.id=a.classe_id "
                + "WHERE o.pessoa_id=? AND o.tipo IN ('compra','venda') ORDER BY o.data, o.id", pid)) {
            try {
                String classe = s(r, "classe");
                if (classe.isBlank()) {
                    classe = ClasseDoTicker.inferir(s(r, "ticker"));
                }
                ops.add(new Operacao(l(r, "id"), LocalDate.parse(s(r, "data")), s(r, "ticker"), classe, s(r, "tipo"),
                        d(r, "quantidade"), d(r, "total"), d(r, "taxas"), b(r, "daytrade")));
            } catch (DateTimeParseException e) {
                // operação com data ilegível não entra no cálculo
            }
        }
        return ops;
    }

    /** Compara as posições cadastradas com as reconstruídas pelo diário; com {@code aplicar}, grava quantidade e preço médio. */
    public Map<String, Object> posicoes(long pid, boolean aplicar, List<Long> somenteAtivos) {
        return posicoes(pid, aplicar, somenteAtivos, false, 0);
    }

    /**
     * Como {@link #posicoes(long, boolean, List)}; com {@code criarAtivos}, os códigos do diário que ainda não têm ativo e
     * cuja posição é maior que zero passam a existir (até {@code limiteNovos}, o que sobra do plano).
     */
    public Map<String, Object> posicoes(long pid, boolean aplicar, List<Long> somenteAtivos, boolean criarAtivos, int limiteNovos) {
        invest.config(pid);   // garante as classes padrão da pessoa
        PrecoMedio.Resultado res = PrecoMedio.calcular(carregarOperacoes(pid));
        List<Map<String, Object>> linhas = new ArrayList<>();
        List<String> cadastrados = new ArrayList<>();
        int alterados = 0;
        for (Map<String, Object> a : db.rows("SELECT id, ticker, quantidade, preco_medio FROM invest_ativos WHERE pessoa_id=? ORDER BY ordem, id", pid)) {
            String t = s(a, "ticker").toUpperCase(Locale.ROOT);
            cadastrados.add(t);
            PrecoMedio.Posicao p = res.posicoes().get(t);
            if (p == null) {
                continue;
            }
            boolean difere = Math.abs(p.quantidade() - d(a, "quantidade")) > 1e-6 || Math.abs(p.precoMedio() - d(a, "preco_medio")) > 0.005;
            boolean aplicarEste = aplicar && (somenteAtivos == null || somenteAtivos.isEmpty() || somenteAtivos.contains(l(a, "id")));
            if (aplicarEste && difere) {
                db.exec("UPDATE invest_ativos SET quantidade=?, preco_medio=? WHERE id=? AND pessoa_id=?",
                        p.quantidade(), p.quantidade() > 0 ? p.precoMedio() : 0.0, a.get("id"), pid);
                alterados++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ativo_id", a.get("id"));
            m.put("ticker", t);
            m.put("cadastrado_quantidade", d(a, "quantidade"));
            m.put("cadastrado_preco_medio", r(d(a, "preco_medio"), 4));
            m.put("calculado_quantidade", r(p.quantidade(), 8));
            m.put("calculado_preco_medio", r(p.precoMedio(), 4));
            m.put("resultado_realizado", r2(p.resultadoRealizado()));
            m.put("difere", difere);
            m.put("aplicado", aplicarEste && difere);
            linhas.add(m);
        }
        List<Map<String, Object>> semCadastro = new ArrayList<>();
        List<String> avisosPosicoes = new ArrayList<>(res.avisos());
        int criados = 0;
        for (PrecoMedio.Posicao p : res.posicoes().values()) {
            // códigos já zerados no diário não precisam de cadastro (as vendas deles continuam valendo no DARF)
            if (!cadastrados.contains(p.ticker()) && p.quantidade() > 1e-9) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("ticker", p.ticker());
                m.put("classe", p.classe());
                m.put("calculado_quantidade", r(p.quantidade(), 8));
                m.put("calculado_preco_medio", r(p.precoMedio(), 4));
                if (aplicar && criarAtivos) {
                    if (criados >= limiteNovos) {
                        avisosPosicoes.add(p.ticker() + ": não foi cadastrado porque o limite de ativos do plano foi atingido.");
                    } else if (p.classe() == null || p.classe().isBlank()) {
                        avisosPosicoes.add(p.ticker() + ": classe não reconhecida; cadastre o ativo manualmente na classe certa.");
                    } else {
                        criarAtivoDoDiario(pid, p);
                        criados++;
                        continue;
                    }
                }
                semCadastro.add(m);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("posicoes", linhas);
        out.put("sem_cadastro", semCadastro);
        out.put("avisos", avisosPosicoes);
        out.put("alterados", alterados);
        out.put("criados", criados);
        out.put("nota", "O diário precisa conter todas as compras e vendas desde o início; posições anteriores ao diário serão "
                + "substituídas pelo que o diário mostra. Confira a coluna “difere” antes de aplicar.");
        return out;
    }

    /** Cadastra o ativo que só existia no diário, na classe do código (criando ETF/BDR sob demanda). */
    private void criarAtivoDoDiario(long pid, PrecoMedio.Posicao p) {
        String chave = p.classe();
        Object classeId = db.val("SELECT id FROM invest_classes WHERE pessoa_id=? AND chave=?", pid, chave);
        if (classeId == null) {
            String nome = switch (chave) {
                case "etf" -> "ETFs";
                case "bdr" -> "BDRs";
                default -> chave.substring(0, 1).toUpperCase(Locale.ROOT) + chave.substring(1).replace('_', ' ');
            };
            long ordem = db.count("SELECT COUNT(*) FROM invest_classes WHERE pessoa_id=?", pid);
            classeId = db.insert("invest_classes", Db.mapa("pessoa_id", pid, "chave", chave, "nome", nome, "pct_ideal", 0.0,
                    "retorno", 11.0, "volatilidade", 18.0, "modo", "nota", "por_valor", 0, "fracionavel", 0, "cor", "#6b7a89", "ordem", ordem));
        }
        // sem cotação ainda: usa o preço da última operação até a primeira atualização de preços
        Map<String, Object> ultima = db.row("SELECT preco, data FROM invest_ops WHERE pessoa_id=? AND UPPER(ticker)=? AND preco>0 "
                + "ORDER BY data DESC, id DESC LIMIT 1", pid, p.ticker());
        Map<String, Object> cols = new LinkedHashMap<>();
        cols.put("pessoa_id", pid);
        cols.put("classe_id", ((Number) classeId).longValue());
        cols.put("ticker", p.ticker());
        cols.put("nome", p.ticker());
        cols.put("quantidade", p.quantidade());
        cols.put("preco_medio", p.precoMedio());
        cols.put("preco_atual", ultima == null ? 0.0 : d(ultima, "preco"));
        cols.put("preco_em", ultima == null ? null : s(ultima, "data"));
        cols.put("status", "carteira");
        db.insert("invest_ativos", cols);
    }

    // ------------------------------------------------------------------------ DARF
    public Map<String, Object> darf(long pid, int ano) {
        Map<String, Object> cfg = invest.config(pid);
        Darf.Regras regras = new Darf.Regras(aliqComum, aliqDayTrade, aliqFii, d(cfg, "isencao_acoes"), d(cfg, "isencao_cripto"),
                minimo, 0.00005, 0.01, abaterIrrf, "6015", "4600");
        PrecoMedio.Resultado res = PrecoMedio.calcular(carregarOperacoes(pid));
        List<Darf.Mes> todos = Darf.apurar(res.vendas(), Map.of(), regras);
        Map<String, Map<String, Object>> pagos = new HashMap<>();
        for (Map<String, Object> p : db.rows("SELECT * FROM invest_darf WHERE pessoa_id=?", pid)) {
            pagos.put(s(p, "competencia") + "|" + s(p, "codigo"), p);
        }
        List<Map<String, Object>> meses = new ArrayList<>();
        double totalAno = 0;
        double pendente = 0;
        for (Darf.Mes m : todos) {
            if (!m.competencia().startsWith(String.format("%04d-", ano))) {
                continue;
            }
            Map<String, Object> mm = snake.convertValue(m, new TypeReference<Map<String, Object>>() { });
            Map<String, Object> pago = pagos.get(m.competencia() + "|" + m.codigo());
            mm.put("pago", pago != null && pago.get("pago_em") != null);
            mm.put("pago_em", pago == null ? null : pago.get("pago_em"));
            boolean atrasado = !((boolean) mm.get("pago")) && m.darfAPagar() > 0 && LocalDate.parse(m.vencimento()).isBefore(hoje());
            mm.put("atrasado", atrasado);
            meses.add(mm);
            totalAno += m.darfAPagar() + m.darfCripto();
            if (!((boolean) mm.get("pago")) && m.darfAPagar() > 0) {
                pendente += m.darfAPagar();
            }
        }
        List<String> fora = new ArrayList<>();
        for (Map<String, Object> c : db.rows("SELECT nome, chave FROM invest_classes WHERE pessoa_id=?", pid)) {
            if (Darf.grupoDaClasse(s(c, "chave")) == Darf.Grupo.FORA) {
                fora.add(s(c, "nome"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ano", ano);
        out.put("meses", meses);
        out.put("total_ano", r2(totalAno));
        out.put("pendente", r2(pendente));
        out.put("codigo", "6015");
        out.put("classes_fora_do_calculo", fora);
        List<String> avisosDarf = new ArrayList<>(res.avisos());
        java.util.Set<String> semClasse = new java.util.TreeSet<>();
        for (PrecoMedio.Venda v : res.vendas()) {
            if (v.classe() == null || v.classe().isBlank()) {
                semClasse.add(v.ticker());
            }
        }
        if (!semClasse.isEmpty()) {
            avisosDarf.add("Vendas de " + String.join(", ", semClasse) + " ficaram fora do cálculo: a classe do ativo não é reconhecida. "
                    + "Cadastre o ativo na classe certa ou registre a operação informando a classe.");
        }
        out.put("avisos", avisosDarf);
        out.put("regras", Map.of("aliquota_comum", aliqComum, "aliquota_daytrade", aliqDayTrade, "aliquota_fii", aliqFii,
                "isencao_acoes", d(cfg, "isencao_acoes"), "isencao_cripto", d(cfg, "isencao_cripto"), "darf_minimo", minimo,
                "abater_irrf", abaterIrrf));
        out.put("aviso", AVISO_FISCAL);
        out.put("exterior", "Ações e FIIs no exterior não entram no DARF mensal: o ganho é apurado uma vez por ano na declaração (Lei 14.754/2023).");
        return out;
    }

    /** Marca a DARF de uma competência como paga (ou desfaz, com pago_em vazio). */
    public Map<String, Object> marcarDarf(long pid, String competencia, Map<String, Object> corpo) {
        if (!competencia.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new ErroApi("Competência inválida: use AAAA-MM.");
        }
        String codigo = "6015";
        Object pagoEm = corpo.get("pago_em");
        String data = pagoEm == null || "".equals(pagoEm) ? null : pagoEm.toString();
        if (data != null) {
            try {
                LocalDate.parse(data);
            } catch (DateTimeParseException e) {
                throw new ErroApi("Data inválida.");
            }
        }
        double valor = corpo.get("valor") instanceof Number n ? n.doubleValue() : 0;
        if (valor < 0) {
            throw new ErroApi("O valor não pode ser negativo.");
        }
        String obs = corpo.get("obs") == null ? "" : corpo.get("obs").toString();
        obs = obs.length() > 500 ? obs.substring(0, 500) : obs;
        if (db.existe("SELECT 1 FROM invest_darf WHERE pessoa_id=? AND competencia=? AND codigo=?", pid, competencia, codigo)) {
            db.exec("UPDATE invest_darf SET valor=?, pago_em=?, obs=? WHERE pessoa_id=? AND competencia=? AND codigo=?",
                    valor, data, obs, pid, competencia, codigo);
        } else {
            db.exec("INSERT INTO invest_darf (pessoa_id, competencia, codigo, valor, pago_em, obs) VALUES (?,?,?,?,?,?)",
                    pid, competencia, codigo, valor, data, obs);
        }
        return db.row("SELECT * FROM invest_darf WHERE pessoa_id=? AND competencia=? AND codigo=?", pid, competencia, codigo);
    }

    // ------------------------------------------------------------- calendário de proventos
    public Map<String, Object> calendarioProventos(long pid, int meses) {
        meses = Math.max(1, Math.min(meses, 24));
        LocalDate hoje = hoje();
        List<Proventos.Registro> cadastrados = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT * FROM invest_proventos WHERE pessoa_id=? AND data_pagamento>=? ORDER BY data_pagamento",
                pid, hoje.withDayOfMonth(1).toString())) {
            cadastrados.add(registro(r));
        }
        List<Proventos.Registro> historico = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT * FROM invest_proventos WHERE pessoa_id=? AND status='pago' AND data_pagamento>=? AND data_pagamento<=? ORDER BY data_pagamento",
                pid, hoje.minusDays(365).toString(), hoje.toString())) {
            historico.add(registro(r));
        }
        List<Proventos.PosicaoAtual> posicoes = new ArrayList<>();
        for (Map<String, Object> a : db.rows("SELECT a.ticker, a.quantidade, a.dividendo_12m, c.chave FROM invest_ativos a "
                + "JOIN invest_classes c ON c.id=a.classe_id WHERE a.pessoa_id=? AND a.status IN ('carteira','sair')", pid)) {
            posicoes.add(new Proventos.PosicaoAtual(s(a, "ticker"), s(a, "chave"), d(a, "quantidade"), d(a, "dividendo_12m")));
        }
        Proventos.Calendario cal = Proventos.projetar(cadastrados, historico, posicoes, hoje, meses);
        Map<String, Object> out = snake.convertValue(cal, new TypeReference<Map<String, Object>>() { });
        // histórico recebido nos últimos 12 meses, por mês
        Map<String, Double> recebido = new TreeMap<>();
        for (Proventos.Registro h : historico) {
            recebido.merge(h.dataPagamento().toString().substring(0, 7), h.total(), Double::sum);
        }
        recebido.replaceAll((k, v) -> r2(v));
        out.put("recebido_12m_por_mes", recebido);
        out.put("recebido_12m", r2(recebido.values().stream().mapToDouble(Double::doubleValue).sum()));
        out.put("nota", "Valores projetados dependem do histórico lançado e do dividendo informado em cada ativo; "
                + "empresas e fundos podem mudar o que distribuem.");
        return out;
    }

    private static Proventos.Registro registro(Map<String, Object> r) {
        double total = d(r, "total");
        if (total <= 0) {
            total = d(r, "valor_por_cota") * d(r, "quantidade");
        }
        return new Proventos.Registro(s(r, "ticker"), s(r, "tipo"), LocalDate.parse(s(r, "data_pagamento")),
                d(r, "valor_por_cota"), d(r, "quantidade"), total, s(r, "status"));
    }

    // -------------------------------------------------------------------- CDI e Ibovespa
    public Map<String, Object> benchmark(long pid) {
        List<Benchmark.Foto> fotos = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT data, total FROM invest_snapshots WHERE pessoa_id=? ORDER BY data", pid)) {
            fotos.add(new Benchmark.Foto(LocalDate.parse(s(r, "data")), d(r, "total")));
        }
        List<Benchmark.Fluxo> fluxos = new ArrayList<>();
        for (Map<String, Object> r : db.rows("SELECT data, tipo, total, taxas FROM invest_ops WHERE pessoa_id=? AND tipo IN ('compra','venda')", pid)) {
            double valor = "compra".equals(s(r, "tipo")) ? d(r, "total") + d(r, "taxas") : -(d(r, "total") - d(r, "taxas"));
            fluxos.add(new Benchmark.Fluxo(LocalDate.parse(s(r, "data")), valor));
        }
        TreeMap<LocalDate, Double> cdi = new TreeMap<>();
        TreeMap<LocalDate, Double> ibov = new TreeMap<>();
        for (Map<String, Object> r : db.rows("SELECT indice, data, valor FROM indices_mercado ORDER BY data")) {
            (s(r, "indice").equals("CDI") ? cdi : ibov).put(LocalDate.parse(s(r, "data")), d(r, "valor"));
        }
        Benchmark.Resultado res = Benchmark.comparar(fotos, fluxos, cdi, ibov);
        Map<String, Object> out = snake.convertValue(res, new TypeReference<Map<String, Object>>() { });
        out.put("fotos", fotos.size());
        out.put("nota", "A rentabilidade da carteira desconta aportes e retiradas lidos do diário de operações, entre uma foto e a seguinte. "
                + "Quanto mais fotos (botão “Registrar hoje”), mais fiel a curva. Rentabilidade passada não garante resultado futuro.");
        return out;
    }

    // ------------------------------------------------------------------- importação de operações
    private static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static double numeroBr(String bruto) {
        String t = bruto.trim().replace("R$", "").replace(" ", "");
        if (t.isEmpty()) {
            return 0;
        }
        if (t.contains(",")) {
            t = t.replace(".", "").replace(",", ".");
        }
        return Double.parseDouble(t);
    }

    /** Importa operações de um texto CSV: {@code data;ticker;tipo;quantidade;preco;taxas;classe} (cabeçalho e as duas últimas colunas opcionais). */
    public Map<String, Object> importarOperacoes(long pid, String texto) {
        if (texto == null || texto.isBlank()) {
            throw new ErroApi("Cole o conteúdo do CSV no campo “texto”.");
        }
        String[] linhas = texto.split("\\R");
        if (linhas.length > 5000) {
            throw new ErroApi("Máximo de 5.000 linhas por importação.");
        }
        int importadas = 0;
        int duplicadas = 0;
        List<Map<String, Object>> erros = new ArrayList<>();
        java.util.Set<String> avisados = new java.util.LinkedHashSet<>();
        List<String> avisos = new ArrayList<>();
        for (int n = 0; n < linhas.length; n++) {
            String linha = linhas[n].trim();
            if (linha.isEmpty() || linha.startsWith("#")) {
                continue;
            }
            String[] c = linha.split("[;\\t]");
            if (c.length < 5) {
                if (n == 0) {
                    continue;
                }
                erros.add(erro(n + 1, "Esperado: data;ticker;tipo;quantidade;preco;taxas"));
                continue;
            }
            try {
                String dataTxt = c[0].trim();
                LocalDate data;
                try {
                    data = LocalDate.parse(dataTxt, BR);
                } catch (DateTimeParseException e) {
                    data = LocalDate.parse(dataTxt);
                }
                String tipoTxt = c[2].trim().toLowerCase(Locale.ROOT);
                String tipo = switch (tipoTxt) {
                    case "c", "compra", "buy" -> "compra";
                    case "v", "venda", "sell" -> "venda";
                    case "provento", "dividendo", "jcp", "rendimento" -> "provento";
                    default -> throw new IllegalArgumentException("Tipo inválido: " + c[2]);
                };
                double qtd = numeroBr(c[3]);
                double preco = numeroBr(c[4]);
                double taxas = c.length > 5 ? numeroBr(c[5]) : 0;
                double total = qtd * preco;
                String ticker = c[1].trim().toUpperCase(Locale.ROOT);
                if (db.existe("SELECT 1 FROM invest_ops WHERE pessoa_id=? AND data=? AND UPPER(ticker)=? AND tipo=? AND ABS(quantidade-?)<0.000001 AND ABS(total-?)<0.005",
                        pid, data.toString(), ticker, tipo, qtd, total)) {
                    duplicadas++;
                    continue;
                }
                Map<String, Object> corpo = new LinkedHashMap<>();
                corpo.put("data", data.toString());
                corpo.put("ticker", ticker);
                corpo.put("tipo", tipo);
                corpo.put("quantidade", qtd);
                corpo.put("preco", preco);
                corpo.put("taxas", taxas);
                corpo.put("total", total);
                String classeInformada = c.length > 6 ? c[6].trim().toLowerCase(Locale.ROOT) : "";
                if (!classeInformada.isEmpty()) {
                    if (!ClasseDoTicker.valida(classeInformada)) {
                        throw new IllegalArgumentException("Classe inválida: " + c[6].trim());
                    }
                    corpo.put("classe", classeInformada);
                } else if (avisados.add(ticker)) {
                    if (ClasseDoTicker.incerto(ticker)) {
                        avisos.add(ticker + ": terminado em 11, foi tratado como fundo imobiliário. Se for ETF ou Unit, informe a classe na 7ª coluna (etf ou acoes).");
                    } else if (ClasseDoTicker.inferir(ticker).isEmpty()) {
                        avisos.add(ticker + ": classe não reconhecida; o ativo fica fora do DARF até ser cadastrado ou ter a classe informada na 7ª coluna.");
                    }
                }
                invest.registrarOp(pid, corpo);
                importadas++;
            } catch (NumberFormatException | DateTimeParseException e) {
                if (n == 0) {
                    continue;   // cabeçalho
                }
                erros.add(erro(n + 1, "Valor ou data inválidos."));
            } catch (IllegalArgumentException | ErroApi e) {
                erros.add(erro(n + 1, e.getMessage()));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("importadas", importadas);
        out.put("duplicadas_ignoradas", duplicadas);
        out.put("erros", erros);
        out.put("avisos", avisos);
        out.put("proximo_passo", "Use “Reconstruir posições” para atualizar quantidade e preço médio a partir do diário.");
        return out;
    }

    private static Map<String, Object> erro(int linha, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("linha", linha);
        m.put("erro", msg);
        return m;
    }

    // ---------------------------------------------------------------------- exportação CSV
    public Csv csvOperacoes(long pid) {
        Csv csv = new Csv().linha("Data", "Ticker", "Tipo", "Quantidade", "Preço", "Taxas", "Total", "Resultado", "Day trade", "Observação");
        for (Map<String, Object> o : db.rows("SELECT * FROM invest_ops WHERE pessoa_id=? ORDER BY data, id", pid)) {
            csv.linha(o.get("data"), s(o, "ticker"), s(o, "tipo"), o.get("quantidade"), o.get("preco"), o.get("taxas"), o.get("total"),
                    o.get("resultado"), b(o, "daytrade") ? "sim" : "não", s(o, "obs"));
        }
        return csv;
    }

    public Csv csvAtivos(long pid) {
        Csv csv = new Csv().linha("Classe", "Ticker", "Nome", "Quantidade", "Preço médio", "Preço atual", "Moeda", "Valor (R$)", "Status");
        double cambio = d(invest.config(pid), "cambio");
        for (Map<String, Object> a : db.rows("SELECT a.*, c.nome AS classe_nome FROM invest_ativos a JOIN invest_classes c ON c.id=a.classe_id "
                + "WHERE a.pessoa_id=? ORDER BY c.ordem, a.ordem, a.id", pid)) {
            double fx = "USD".equals(s(a, "moeda")) ? cambio : 1.0;
            csv.linha(s(a, "classe_nome"), s(a, "ticker"), s(a, "nome"), a.get("quantidade"), a.get("preco_medio"), a.get("preco_atual"),
                    s(a, "moeda"), r2(d(a, "quantidade") * d(a, "preco_atual") * fx), s(a, "status"));
        }
        return csv;
    }

    public Csv csvProventos(long pid) {
        Csv csv = new Csv().linha("Ticker", "Tipo", "Data com", "Data de pagamento", "Valor por cota", "Quantidade", "Total", "Status");
        for (Map<String, Object> p : db.rows("SELECT * FROM invest_proventos WHERE pessoa_id=? ORDER BY data_pagamento, id", pid)) {
            csv.linha(s(p, "ticker"), s(p, "tipo"), p.get("data_com"), p.get("data_pagamento"), p.get("valor_por_cota"), p.get("quantidade"),
                    p.get("total"), s(p, "status"));
        }
        return csv;
    }

    public Csv csvDarf(long pid, int ano) {
        Map<String, Object> r = darf(pid, ano);
        Csv csv = new Csv().linha("Competência", "Vencimento", "Código", "Imposto bruto", "IRRF abatido", "DARF calculado",
                "Acumulado de meses anteriores", "DARF a pagar", "DARF cripto", "Pago");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> meses = (List<Map<String, Object>>) r.get("meses");
        for (Map<String, Object> m : meses) {
            csv.linha(m.get("competencia"), m.get("vencimento"), m.get("codigo"), m.get("imposto_bruto"), m.get("irrf"), m.get("darf_calculado"),
                    m.get("acumulado_de_meses_anteriores"), m.get("darf_a_pagar"), m.get("darf_cripto"), (boolean) m.get("pago") ? "sim" : "não");
        }
        return csv;
    }
}
