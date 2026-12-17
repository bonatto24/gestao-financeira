"""Investimentos: alocação do aporte, operações, indicadores, projeções, Monte Carlo e rotas."""
import math

from gestao import api, invest
from .base import BaseTest


class InvestBase(BaseTest):
    def setUp(self):
        super().setUp()
        invest.garantir_invest(self.con, self.pid)

    # --- ajudantes ---------------------------------------------------------
    def classe(self, chave):
        return self.con.execute("SELECT * FROM invest_classes WHERE pessoa_id=? AND chave=?",
                                (self.pid, chave)).fetchone()

    def metas(self, **pcts):
        """Define a meta (%) de cada classe; as não citadas ficam em 0."""
        for c in self.con.execute("SELECT chave, id FROM invest_classes WHERE pessoa_id=?", (self.pid,)).fetchall():
            self.con.execute("UPDATE invest_classes SET pct_ideal=? WHERE id=?", (pcts.get(c["chave"], 0), c["id"]))
        self.con.commit()

    def ativo(self, classe, ticker, nota=5, qtd=0, preco=10, **extra):
        corpo = {"classe_id": self.classe(classe)["id"], "ticker": ticker, "nota": nota,
                 "quantidade": qtd, "preco_atual": preco, **extra}
        return self.chamar("POST", f"/api/p/{self.pid}/invest_ativos", corpo)

    def resumo(self, aporte=None):
        return invest.resumo(self.con, self.pid, hoje=self.hoje, aporte=aporte)

    def achar(self, r, ticker):
        for c in r["classes"]:
            for a in c["ativos"]:
                if a["ticker"] == ticker:
                    return a
        raise AssertionError(f"{ticker} não está no resumo")

    def cls(self, r, chave):
        return next(c for c in r["classes"] if c["chave"] == chave)


class TestPreparo(InvestBase):
    def test_classes_e_config_padrao(self):
        classes = self.con.execute("SELECT chave FROM invest_classes WHERE pessoa_id=?", (self.pid,)).fetchall()
        self.assertEqual({c["chave"] for c in classes},
                         {"renda_fixa", "acoes", "fiis", "acoes_eua", "fii_eua", "cripto", "fundos"})
        cfg = invest.obter_config(self.con, self.pid)
        self.assertEqual(cfg["inflacao"], 4.5)
        self.assertEqual(cfg["limite_ativo"], 10)

    def test_garantir_e_idempotente(self):
        invest.garantir_invest(self.con, self.pid)
        invest.garantir_invest(self.con, self.pid)
        n = self.con.execute("SELECT COUNT(*) AS n FROM invest_classes WHERE pessoa_id=?", (self.pid,)).fetchone()["n"]
        self.assertEqual(n, 7)

    def test_carteira_vazia_nao_quebra(self):
        r = self.resumo(aporte=1000)
        self.assertEqual(r["totais"]["patrimonio"], 0)
        p = invest.projetar(self.con, self.pid, anos=5, aporte_mensal=100)
        self.assertGreater(p["cenarios"]["base"][-1]["nominal"], 0)

    def test_pessoas_isoladas(self):
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        self.ativo("acoes", "AAAA3", qtd=10)
        r = invest.resumo(self.con, outra, hoje=self.hoje)
        self.assertEqual(r["totais"]["patrimonio"], 0)
        self.assertEqual(sum(len(c["ativos"]) for c in r["classes"]), 0)


class TestAlocacao(InvestBase):
    def montar(self):
        self.metas(acoes=50, fiis=50)
        self.ativo("acoes", "ACAO1", nota=5, qtd=100, preco=10)     # R$ 1.000
        self.ativo("fiis", "FII11", nota=5, qtd=5, preco=100)       # R$ 500

    def test_patrimonio_e_percentuais(self):
        self.montar()
        r = self.resumo()
        self.assertEqual(r["totais"]["patrimonio"], 1500)
        self.assertAlmostEqual(self.cls(r, "acoes")["pct_atual"], 66.67, places=1)
        self.assertAlmostEqual(self.cls(r, "fiis")["desvio_pp"], -16.67, places=1)

    def test_aporte_vai_para_a_classe_mais_abaixo_da_meta(self):
        self.montar()
        r = self.resumo(aporte=500)
        # ideal de cada classe = 50% de 2.000 = 1.000; ações já têm 1.000, FIIs têm 500
        self.assertEqual(self.cls(r, "acoes")["aporte_sugerido"], 0)
        self.assertEqual(self.cls(r, "fiis")["aporte_sugerido"], 500)
        a = self.achar(r, "FII11")
        self.assertEqual(a["comprar_qtd"], 5)
        self.assertEqual(a["comprar_valor"], 500)
        self.assertEqual(self.achar(r, "ACAO1")["comprar_valor"], 0)

    def test_so_compra_nunca_vende_para_equilibrar(self):
        self.montar()
        r = self.resumo(aporte=100)
        for c in r["classes"]:
            for a in c["ativos"]:
                self.assertGreaterEqual(a["comprar_valor"], 0)
        self.assertLessEqual(sum(a["comprar_valor"] for c in r["classes"] for a in c["ativos"]), 100.0001)

    def test_lote_inteiro_e_sobra_em_caixa(self):
        self.metas(fiis=100)
        self.ativo("fiis", "CARO11", nota=5, qtd=0, preco=150)
        r = self.resumo(aporte=400)
        a = self.achar(r, "CARO11")
        self.assertEqual(a["comprar_qtd"], 2)                 # 2 × 150 = 300
        self.assertEqual(a["comprar_valor"], 300)
        self.assertAlmostEqual(r["totais"]["aporte_nao_usado"], 100, places=2)

    def test_distribui_pelo_peso_das_notas(self):
        self.metas(acoes=100)
        self.ativo("acoes", "NOTA9", nota=9, qtd=0, preco=1)
        self.ativo("acoes", "NOTA1", nota=1, qtd=0, preco=1)
        r = self.resumo(aporte=1000)
        self.assertAlmostEqual(self.achar(r, "NOTA9")["comprar_valor"], 900, delta=2)
        self.assertAlmostEqual(self.achar(r, "NOTA1")["comprar_valor"], 100, delta=2)

    def test_nota_zero_e_status_fora_da_carteira_nao_recebem_aporte(self):
        self.metas(acoes=100)
        self.ativo("acoes", "BOM3", nota=5, preco=1)
        self.ativo("acoes", "ZERO3", nota=0, preco=1)
        self.ativo("acoes", "OBS3", nota=9, preco=1, status="observar")
        self.ativo("acoes", "SAI3", nota=9, preco=1, status="sair")
        r = self.resumo(aporte=100)
        self.assertEqual(self.achar(r, "BOM3")["comprar_valor"], 100)
        for t in ("ZERO3", "OBS3", "SAI3"):
            self.assertEqual(self.achar(r, t)["comprar_valor"], 0, t)

    def test_cripto_fracionavel_usa_8_casas(self):
        self.metas(cripto=100)
        self.ativo("cripto", "BTC", nota=10, qtd=0, preco=300000)
        r = self.resumo(aporte=1000)
        a = self.achar(r, "BTC")
        self.assertAlmostEqual(a["comprar_qtd"], 1000 / 300000, places=8)
        self.assertEqual(round(a["comprar_qtd"], 8), a["comprar_qtd"])

    def test_cotacao_em_dolar_usa_o_cambio(self):
        self.metas(acoes_eua=100)
        self.chamar("PUT", f"/api/p/{self.pid}/invest/config", {"cambio": 5})
        self.ativo("acoes_eua", "AAPL", nota=5, qtd=2, preco=10, moeda="USD")
        r = self.resumo()
        self.assertEqual(self.achar(r, "AAPL")["valor"], 100)   # 2 × US$ 10 × 5

    def test_renda_fixa_por_valor_com_percentual_alvo(self):
        self.metas(renda_fixa=100)
        rf = self.classe("renda_fixa")["id"]
        for nome, pct, valor in (("Tesouro Selic", 60, 600), ("Tesouro IPCA", 40, 400)):
            self.chamar("POST", f"/api/p/{self.pid}/invest_ativos",
                        {"classe_id": rf, "ticker": nome, "pct_alvo": pct, "quantidade": 1, "preco_atual": valor})
        r = self.resumo(aporte=1000)
        # patrimônio 1.000 + aporte 1.000 → ideal por ativo: Selic 1.200 e IPCA 800
        self.assertAlmostEqual(self.achar(r, "Tesouro Selic")["comprar_valor"], 600, delta=1)
        self.assertAlmostEqual(self.achar(r, "Tesouro IPCA")["comprar_valor"], 400, delta=1)

    def test_classe_sem_pesos_gera_aviso_e_nao_quebra(self):
        self.metas(acoes=100)
        self.ativo("acoes", "SEMNOTA3", nota=0, qtd=1, preco=10)
        r = self.resumo(aporte=100)
        self.assertTrue(self.cls(r, "acoes")["sem_pesos"])
        self.assertTrue(any("notas" in a["texto"] for a in r["alertas"]))

    def test_aporte_para_reequilibrar_sem_vender(self):
        self.montar()
        r = self.resumo()
        # ações valem 1.000 e a meta é 50%: o total precisa ser 2.000 → faltam 500 (FIIs)
        self.assertAlmostEqual(r["totais"]["aporte_para_reequilibrar"], 500, places=1)

    def test_metas_que_nao_somam_100_geram_aviso(self):
        self.metas(acoes=60, fiis=30)
        self.ativo("acoes", "X3", qtd=1)
        r = self.resumo()
        self.assertTrue(any("ideais somam" in a["texto"] for a in r["alertas"]))

    def test_alerta_de_desvio_concorda_com_o_nome_da_classe(self):
        self.metas(renda_fixa=50, acoes=50)
        self.ativo("renda_fixa", "Tesouro Selic", qtd=1, preco=100)
        self.ativo("acoes", "AAAA3", qtd=1, preco=900)
        textos = [a["texto"] for a in self.resumo()["alertas"] if "p.p." in a["texto"]]
        self.assertTrue(any(t.startswith("Renda fixa está ") for t in textos), textos)
        self.assertTrue(any(t.startswith("Ações estão ") for t in textos), textos)


class TestVenderEConcentracao(InvestBase):
    def test_lista_de_venda(self):
        self.metas(acoes=100)
        self.ativo("acoes", "BOM3", nota=5, qtd=10, preco=10)
        self.ativo("acoes", "SAI3", nota=5, qtd=10, preco=10, status="sair")
        self.ativo("acoes", "DESC3", nota=5, qtd=10, preco=10, status="descartada")
        self.ativo("acoes", "ZERO3", nota=0, qtd=10, preco=10)
        self.ativo("acoes", "VAZIO3", nota=0, qtd=0, preco=10)       # sem posição: não há o que vender
        r = self.resumo()
        tickers = {v["ticker"] for v in r["vender"]}
        self.assertEqual(tickers, {"SAI3", "DESC3", "ZERO3"})
        self.assertAlmostEqual(r["totais"]["liberado_vendas"], 300, places=2)

    def test_concentracao(self):
        self.metas(acoes=100)
        self.ativo("acoes", "UNICO3", nota=5, qtd=10, preco=10)
        r = self.resumo()
        self.assertEqual(r["concentracao"]["hhi"], 1)
        self.assertEqual(r["concentracao"]["ativos_efetivos"], 1)
        self.assertEqual(r["concentracao"]["maior"]["ticker"], "UNICO3")
        self.assertTrue(self.achar(r, "UNICO3")["acima_limite"])

    def test_concentracao_equilibrada(self):
        self.metas(acoes=100)
        for t in ("A3", "B3", "C3", "D3"):
            self.ativo("acoes", t, nota=5, qtd=10, preco=10)
        r = self.resumo()
        self.assertAlmostEqual(r["concentracao"]["hhi"], 0.25, places=2)
        self.assertAlmostEqual(r["concentracao"]["ativos_efetivos"], 4, places=1)
        self.assertAlmostEqual(r["concentracao"]["top5_pct"], 100, places=1)


class TestOperacoes(InvestBase):
    def setUp(self):
        super().setUp()
        self.ativo("acoes", "OPER3", nota=5, qtd=0, preco=10)

    def op(self, **kw):
        corpo = {"ticker": "OPER3", "data": "2026-12-01", **kw}
        return invest.registrar_op(self.con, self.pid, corpo, hoje=self.hoje)

    def pos(self):
        return self.con.execute("SELECT quantidade, preco_medio FROM invest_ativos WHERE ticker='OPER3'").fetchone()

    def test_compra_atualiza_quantidade_e_preco_medio(self):
        self.op(tipo="compra", quantidade=10, preco=10, aplicar=True)
        self.op(tipo="compra", quantidade=10, preco=20, aplicar=True)
        p = self.pos()
        self.assertEqual(p["quantidade"], 20)
        self.assertAlmostEqual(p["preco_medio"], 15, places=4)

    def test_venda_gera_resultado_e_mantem_preco_medio(self):
        self.op(tipo="compra", quantidade=10, preco=10, aplicar=True)
        self.op(tipo="compra", quantidade=10, preco=20, aplicar=True)
        self.op(tipo="venda", quantidade=5, preco=30, aplicar=True)
        p = self.pos()
        self.assertEqual(p["quantidade"], 15)
        self.assertAlmostEqual(p["preco_medio"], 15, places=4)
        linha = self.con.execute("SELECT resultado, aplicado FROM invest_ops WHERE tipo='venda'").fetchone()
        self.assertAlmostEqual(linha["resultado"], 5 * (30 - 15), places=2)
        self.assertEqual(linha["aplicado"], 1)

    def test_vender_mais_do_que_tem_e_recusado(self):
        self.op(tipo="compra", quantidade=3, preco=10, aplicar=True)
        with self.assertRaises(invest.ErroInvest):
            self.op(tipo="venda", quantidade=5, preco=10, aplicar=True)
        self.assertEqual(self.pos()["quantidade"], 3)

    def test_sem_aplicar_so_registra_historico(self):
        self.op(tipo="compra", quantidade=10, preco=10, aplicar=False)
        self.assertEqual(self.pos()["quantidade"], 0)
        self.assertEqual(self.con.execute("SELECT aplicado FROM invest_ops").fetchone()["aplicado"], 0)

    def test_total_ou_quantidade_e_preco(self):
        self.op(tipo="compra", total=500, quantidade=50)
        linha = self.con.execute("SELECT preco, total FROM invest_ops").fetchone()
        self.assertAlmostEqual(linha["preco"], 10)
        self.assertEqual(linha["total"], 500)
        with self.assertRaises(invest.ErroInvest):
            self.op(tipo="compra")

    def test_validacoes(self):
        with self.assertRaises(invest.ErroInvest):
            self.op(tipo="troca", total=10)
        with self.assertRaises(invest.ErroInvest):
            self.op(tipo="compra", total=10, data="2026-13-40")
        with self.assertRaises(invest.ErroInvest):
            invest.registrar_op(self.con, self.pid, {"tipo": "compra", "total": 10}, hoje=self.hoje)

    def test_excluir_operacao_nao_mexe_na_posicao(self):
        r = self.op(tipo="compra", quantidade=10, preco=10, aplicar=True)
        res = self.chamar("DELETE", f"/api/p/{self.pid}/invest/ops/{r['id']}")
        self.assertIn("aviso", res)
        self.assertEqual(self.pos()["quantidade"], 10)

    def test_proventos_entram_no_dy_e_no_yield(self):
        self.con.execute("UPDATE invest_ativos SET quantidade=100, preco_medio=8 WHERE ticker='OPER3'")
        self.con.commit()
        self.op(tipo="provento", total=50, data="2026-06-01")
        self.op(tipo="provento", total=30, data="2025-01-01")      # fora dos últimos 12 meses
        a = self.achar(self.resumo(), "OPER3")
        self.assertAlmostEqual(a["proventos_12m"], 50)
        self.assertAlmostEqual(a["dy"], 5.0, places=1)             # 50 / (100 × 10)
        self.assertAlmostEqual(a["yoc"], 6.25, places=1)           # 50 / (100 × 8)

    def test_resultado_nao_realizado(self):
        self.con.execute("UPDATE invest_ativos SET quantidade=10, preco_medio=8, preco_atual=10 WHERE ticker='OPER3'")
        self.con.commit()
        a = self.achar(self.resumo(), "OPER3")
        self.assertAlmostEqual(a["resultado"], 20)
        self.assertAlmostEqual(a["resultado_pct"], 25, places=1)


class TestIndicadores(InvestBase):
    def test_bazin_e_graham(self):
        self.ativo("acoes", "VAL3", nota=5, qtd=1, preco=10, dividendo_12m=1, lpa=2, vpa=10)
        a = self.achar(self.resumo(), "VAL3")
        self.assertAlmostEqual(a["bazin"], 1 / 0.06, places=1)            # dy_alvo padrão: 6%
        self.assertAlmostEqual(a["graham"], math.sqrt(22.5 * 2 * 10), places=1)
        self.assertGreater(a["margem_graham"], 0)                          # preço 10 < justo 21,2

    def test_indicadores_ausentes_ficam_vazios(self):
        self.ativo("acoes", "SEM3", nota=5, qtd=1, preco=10)
        a = self.achar(self.resumo(), "SEM3")
        self.assertIsNone(a["bazin"])
        self.assertIsNone(a["graham"])


class TestCotacoes(InvestBase):
    def test_colar_cotacoes(self):
        self.ativo("acoes", "ACAO1", qtd=10, preco=10)
        self.ativo("fiis", "FII11", qtd=10, preco=100)
        r = invest.atualizar_precos(self.con, self.pid, "ACAO1 12,50\nXXXX3 3\nFII11\tR$ 101,00\nlixo")
        self.assertEqual(r["atualizados"], 2)
        self.assertIn("XXXX3", r["nao_encontrados"])
        a = self.achar(self.resumo(), "ACAO1")
        self.assertEqual(a["preco_atual"], 12.5)
        self.assertEqual(self.achar(self.resumo(), "FII11")["preco_atual"], 101)

    def test_cotacao_atualizada_tem_data_e_nao_e_velha(self):
        self.ativo("acoes", "ACAO1", qtd=10, preco=10)
        self.assertTrue(self.achar(self.resumo(), "ACAO1")["preco_velho"])       # sem data
        invest.atualizar_precos(self.con, self.pid, "ACAO1 11", hoje=self.hoje)
        self.assertFalse(self.achar(self.resumo(), "ACAO1")["preco_velho"])

    def test_ativo_sem_cotacao_gera_alerta(self):
        self.ativo("acoes", "NOQ3", qtd=10, preco=0)
        r = self.resumo()
        self.assertTrue(self.achar(r, "NOQ3")["sem_preco"])
        self.assertTrue(any("sem cotação" in a["texto"] for a in r["alertas"]))

    def test_rota_de_precos_aceita_lista(self):
        self.ativo("acoes", "ACAO1", qtd=1, preco=10)
        r = self.chamar("POST", f"/api/p/{self.pid}/invest/precos", {"precos": [{"ticker": "ACAO1", "preco": 15}]})
        self.assertEqual(r["atualizados"], 1)


class TestSnapshotEImpostos(InvestBase):
    def test_snapshot_substitui_o_do_mesmo_dia(self):
        self.ativo("acoes", "ACAO1", qtd=10, preco=10)
        invest.registrar_snapshot(self.con, self.pid, hoje=self.hoje)
        self.con.execute("UPDATE invest_ativos SET quantidade=20")
        self.con.commit()
        invest.registrar_snapshot(self.con, self.pid, hoje=self.hoje)
        ev = invest.evolucao(self.con, self.pid)
        self.assertEqual(len(ev), 1)
        self.assertEqual(ev[0]["total"], 200)
        self.assertEqual(ev[0]["classes"]["acoes"], 200)

    def test_vendas_acima_do_limite_de_isencao(self):
        self.ativo("acoes", "ACAO1", qtd=1000, preco=100)
        self.ativo("cripto", "BTC", qtd=1, preco=1000)
        invest.registrar_op(self.con, self.pid, {"ticker": "ACAO1", "tipo": "venda", "total": 25000,
                                                 "data": "2026-03-10"}, hoje=self.hoje)
        invest.registrar_op(self.con, self.pid, {"ticker": "ACAO1", "tipo": "venda", "total": 5000,
                                                 "data": "2026-04-10"}, hoje=self.hoje)
        invest.registrar_op(self.con, self.pid, {"ticker": "BTC", "tipo": "venda", "total": 36000,
                                                 "data": "2026-03-20"}, hoje=self.hoje)
        r = invest.impostos(self.con, self.pid, 2026)
        mar, abr = r["meses"][2], r["meses"][3]
        self.assertEqual(mar["acoes_vendas"], 25000)
        self.assertTrue(mar["acoes_acima_isencao"])
        self.assertFalse(abr["acoes_acima_isencao"])
        self.assertTrue(mar["cripto_acima_isencao"])
        self.assertIn("confirm", r["aviso"].lower())


class TestProjecao(InvestBase):
    def um_so_ativo(self, valor, retorno=12.0):
        self.metas(renda_fixa=100)
        self.con.execute("UPDATE invest_classes SET retorno=?, volatilidade=0 WHERE chave='renda_fixa'", (retorno,))
        self.con.execute("UPDATE invest_classes SET volatilidade=0 WHERE pessoa_id=?", (self.pid,))
        self.con.execute("UPDATE invest_config SET inflacao=0, reajuste_aporte=0 WHERE pessoa_id=?", (self.pid,))
        self.con.commit()
        self.chamar("POST", f"/api/p/{self.pid}/invest_ativos",
                    {"classe_id": self.classe("renda_fixa")["id"], "ticker": "CDB", "pct_alvo": 100,
                     "quantidade": 1, "preco_atual": valor})

    def test_forma_fechada_de_juros_com_aporte(self):
        self.um_so_ativo(10000)
        p = invest.projetar(self.con, self.pid, anos=5, aporte_mensal=500)
        m = 1.12 ** (1 / 12) - 1
        n = 12 * 5
        esperado = 10000 * (1 + m) ** n + 500 * ((1 + m) ** n - 1) / m
        base = next(x for x in p["cenarios"]["base"] if x["anos"] == 5)
        self.assertAlmostEqual(base["nominal"], esperado, delta=0.5)
        self.assertAlmostEqual(base["aportado"], 10000 + 500 * n, places=1)
        self.assertAlmostEqual(base["ganho"], esperado - (10000 + 500 * n), delta=0.5)

    def test_cenarios_em_ordem_e_horizontes(self):
        self.um_so_ativo(10000)
        p = invest.projetar(self.con, self.pid, anos=30, aporte_mensal=0)
        for h in (1, 3, 5, 10, 15, 20, 30):
            pe, ba, ot = (next(x for x in p["cenarios"][c] if x["anos"] == h) for c in ("pessimista", "base", "otimista"))
            self.assertLess(pe["nominal"], ba["nominal"])
            self.assertLess(ba["nominal"], ot["nominal"])
        self.assertEqual(len(p["series"]["base"]["nominal"]), 31)

    def test_valor_real_desconta_inflacao(self):
        self.um_so_ativo(10000)
        self.con.execute("UPDATE invest_config SET inflacao=5 WHERE pessoa_id=?", (self.pid,))
        self.con.commit()
        p = invest.projetar(self.con, self.pid, anos=10, aporte_mensal=0)
        b = next(x for x in p["cenarios"]["base"] if x["anos"] == 10)
        self.assertAlmostEqual(b["real"], b["nominal"] / 1.05 ** 10, delta=0.5)

    def test_aporte_cresce_com_o_reajuste(self):
        self.um_so_ativo(0, retorno=0.0)
        self.con.execute("UPDATE invest_config SET reajuste_aporte=10 WHERE pessoa_id=?", (self.pid,))
        self.con.commit()
        p = invest.projetar(self.con, self.pid, anos=2, aporte_mensal=100)
        s = p["series"]["base"]["aportado"]
        self.assertAlmostEqual(s[1], 1200, places=1)
        self.assertAlmostEqual(s[2], 1200 + 1320, places=1)

    def test_meta_de_renda(self):
        self.um_so_ativo(10000)
        self.con.execute("UPDATE invest_config SET renda_meta=1000, taxa_retirada=4, horizonte=10 WHERE pessoa_id=?",
                         (self.pid,))
        self.con.commit()
        p = invest.projetar(self.con, self.pid, anos=30, aporte_mensal=0)
        self.assertEqual(p["meta"]["patrimonio_necessario"], 300000)
        # o aporte calculado precisa mesmo chegar à meta no horizonte (cenário base)
        a = p["meta"]["aporte_necessario"]
        m = 1.12 ** (1 / 12) - 1
        n = 120
        final = 10000 * (1 + m) ** n + a * ((1 + m) ** n - 1) / m
        self.assertAlmostEqual(final, 300000, delta=300)
        anos = p["meta"]["cenarios"]["base"]["anos"]
        self.assertTrue(anos is None or anos > 10)                     # sem aporte, 10 anos não bastam

    def test_sem_meta_nao_ha_bloco_de_meta(self):
        self.um_so_ativo(10000)
        self.assertIsNone(invest.projetar(self.con, self.pid, anos=5)["meta"])


class TestMonteCarlo(InvestBase):
    def montar(self, vol):
        self.metas(acoes=100)
        self.con.execute("UPDATE invest_classes SET volatilidade=?, retorno=10 WHERE chave='acoes'", (vol,))
        self.con.execute("UPDATE invest_config SET inflacao=0, reajuste_aporte=0 WHERE pessoa_id=?", (self.pid,))
        self.con.commit()
        self.ativo("acoes", "MC3", nota=5, qtd=100, preco=100)

    def test_deterministico_com_a_mesma_semente(self):
        self.montar(20)
        a = invest.monte_carlo(self.con, self.pid, anos=3, caminhos=50)
        b = invest.monte_carlo(self.con, self.pid, anos=3, caminhos=50)
        self.assertEqual(a["series"], b["series"])

    def test_faixas_em_ordem(self):
        self.montar(20)
        r = invest.monte_carlo(self.con, self.pid, anos=5, caminhos=100)
        for i in range(1, 6):
            self.assertLessEqual(r["series"]["p10"][i], r["series"]["p50"][i])
            self.assertLessEqual(r["series"]["p50"][i], r["series"]["p90"][i])
        self.assertEqual(r["series"]["p50"][0], 10000)

    def test_sem_volatilidade_vira_a_projecao_determinista(self):
        self.montar(0)
        r = invest.monte_carlo(self.con, self.pid, anos=3, caminhos=20)
        p = invest.projetar(self.con, self.pid, anos=3, aporte_mensal=0)
        base = p["series"]["base"]["nominal"]
        for i in range(4):
            self.assertAlmostEqual(r["series"]["p10"][i], r["series"]["p90"][i], delta=0.5)
            self.assertAlmostEqual(r["series"]["p50"][i], base[i], delta=max(1, base[i] * 0.003))

    def test_probabilidade_da_meta(self):
        self.montar(20)
        self.con.execute("UPDATE invest_config SET renda_meta=1, taxa_retirada=4, horizonte=3 WHERE pessoa_id=?", (self.pid,))
        self.con.commit()
        r = invest.monte_carlo(self.con, self.pid, anos=3, caminhos=50)
        self.assertGreater(r["prob_meta"], 99)            # meta de R$ 300 com R$ 10 mil investidos


class TestRotasInvest(InvestBase):
    def test_config_valida_faixas(self):
        r = self.chamar("PUT", f"/api/p/{self.pid}/invest/config", {"inflacao": "5,5", "aporte": "1.500,00"})
        self.assertEqual(r["inflacao"], 5.5)
        self.assertEqual(r["aporte"], 1500)
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/invest/config", {"correlacao": 2})
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/invest/config", {"limite_ativo": 500})

    def test_ativo_ticker_unico_por_pessoa(self):
        self.ativo("acoes", "DUP3")
        with self.assertRaises(api.ErroApi):
            self.ativo("fiis", "dup3")
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        invest.garantir_invest(self.con, outra)
        cid = self.con.execute("SELECT id FROM invest_classes WHERE pessoa_id=? AND chave='acoes'", (outra,)).fetchone()["id"]
        self.chamar("POST", f"/api/p/{outra}/invest_ativos", {"classe_id": cid, "ticker": "DUP3"})   # outra pessoa pode

    def test_quantidade_com_virgula_e_oito_casas(self):
        a = self.ativo("cripto", "ETH", qtd="0,22892369", preco="28,22")
        self.assertEqual(a["quantidade"], 0.22892369)
        self.assertEqual(a["preco_atual"], 28.22)

    def test_ativo_de_classe_de_outra_pessoa_e_recusado(self):
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        invest.garantir_invest(self.con, outra)
        cid = self.con.execute("SELECT id FROM invest_classes WHERE pessoa_id=?", (outra,)).fetchone()["id"]
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/invest_ativos", {"classe_id": cid, "ticker": "ZZZ3"})

    def test_meta_da_classe_nao_passa_de_100(self):
        cid = self.classe("acoes")["id"]
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/invest_classes/{cid}", {"pct_ideal": 150})

    def test_rota_resumo_e_projecao(self):
        self.ativo("acoes", "ACAO1", qtd=10, preco=10)
        r = self.chamar("GET", f"/api/p/{self.pid}/invest/resumo", query={"aporte": "250,5"})
        self.assertEqual(r["totais"]["aporte"], 250.5)
        p = self.chamar("GET", f"/api/p/{self.pid}/invest/projecao", query={"anos": "10", "aporte_mensal": "100"})
        self.assertEqual(p["aporte_mensal"], 100)
        with self.assertRaises(api.ErroApi):
            self.chamar("GET", f"/api/p/{self.pid}/invest/resumo", query={"aporte": "abc"})

    def test_rota_de_operacao_e_edicao(self):
        self.ativo("acoes", "ACAO1", qtd=0, preco=10)
        op = self.chamar("POST", f"/api/p/{self.pid}/invest/ops",
                         {"ticker": "ACAO1", "tipo": "compra", "quantidade": 3, "preco": 10, "aplicar": True,
                          "data": "2026-12-01"})
        self.assertEqual(op["total"], 30)
        novo = self.chamar("PUT", f"/api/p/{self.pid}/invest/ops/{op['id']}", {"obs": "teste"})
        self.assertEqual(novo["obs"], "teste")
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/invest/ops/{op['id']}", {"data": "xx"})
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/invest/ops/99999", {"obs": "x"})

    def test_caixa_movimentos_e_notas(self):
        c = self.chamar("POST", f"/api/p/{self.pid}/invest_caixa", {"instituicao": "Corretora", "valor": "1.000,50"})
        self.assertEqual(c["valor"], 1000.5)
        m = self.chamar("POST", f"/api/p/{self.pid}/invest_movs", {"destino": "Corretora", "valor": 200})
        self.chamar("PUT", f"/api/p/{self.pid}/invest_movs/{m['id']}", {"feito": True})
        n = self.chamar("POST", f"/api/p/{self.pid}/invest_notas", {"texto": "Rever FIIs"})
        r = self.resumo()
        self.assertEqual(r["totais"]["caixa_total"], 1000.5)
        self.assertEqual(r["totais"]["movimentos_pendentes"], 0)      # a única já foi feita
        self.assertEqual(r["notas"][0]["texto"], "Rever FIIs")
        self.chamar("DELETE", f"/api/p/{self.pid}/invest_notas/{n['id']}")

    def test_visao_geral_de_todas_as_pessoas(self):
        self.ativo("acoes", "ACAO1", qtd=10, preco=10)
        g = self.chamar("GET", "/api/geral/invest")
        self.assertTrue(g)
        texto = str(g)
        self.assertIn("Teste", texto)
