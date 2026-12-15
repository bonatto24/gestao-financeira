import datetime as dt

from gestao import calc
from .base import BaseTest


class TestMes(BaseTest):
    def fixa(self, **kw):
        base = {"descricao": "Salário", "dia": 5, "tipo": "Renda", "valor": 5000, "forma": "pix"}
        base.update(kw)
        return self.chamar("POST", f"/api/p/{self.pid}/fixas", base)

    def test_mes_gera_fixas_uma_vez(self):
        self.fixa()
        self.fixa(descricao="Aluguel", tipo="Necessidades", valor=1500, dia=8)
        calc.garantir_mes(self.con, self.pid, 2027, 3, ref=self.hoje)
        calc.garantir_mes(self.con, self.pid, 2027, 3, ref=self.hoje)
        n = self.con.execute("SELECT COUNT(*) FROM lancamentos WHERE ano=2027 AND mes=3").fetchone()[0]
        self.assertEqual(n, 2)

    def test_pago_padrao_passado_atual_futuro(self):
        self.fixa(dia=5)
        self.fixa(descricao="Aluguel", tipo="Necessidades", valor=1500, dia=20)
        calc.garantir_mes(self.con, self.pid, 2026, 10, ref=self.hoje)   # passado
        calc.garantir_mes(self.con, self.pid, 2026, 12, ref=self.hoje)   # atual (dia 15)
        calc.garantir_mes(self.con, self.pid, 2027, 1, ref=self.hoje)    # futuro
        def pagos(a, m):
            return [r["pago"] for r in self.con.execute(
                "SELECT pago FROM lancamentos WHERE ano=? AND mes=? ORDER BY dia", (a, m))]
        self.assertEqual(pagos(2026, 10), [1, 1])
        self.assertEqual(pagos(2026, 12), [1, 0])
        self.assertEqual(pagos(2027, 1), [0, 0])

    def test_dia_31_em_mes_curto(self):
        self.fixa(dia=31)
        calc.garantir_mes(self.con, self.pid, 2027, 2, ref=self.hoje)
        d = self.con.execute("SELECT dia FROM lancamentos WHERE ano=2027 AND mes=2").fetchone()[0]
        self.assertEqual(d, 28)

    def test_vigencia_da_fixa(self):
        self.fixa(inicio="2027-03", fim="2027-04")
        for m in (2, 3, 4, 5):
            calc.garantir_mes(self.con, self.pid, 2027, m, ref=self.hoje)
        meses = [r["mes"] for r in self.con.execute("SELECT mes FROM lancamentos ORDER BY mes")]
        self.assertEqual(meses, [3, 4])

    def test_nova_fixa_aparece_em_meses_existentes(self):
        calc.garantir_mes(self.con, self.pid, 2027, 6, ref=self.hoje)
        self.fixa(inicio="2027-01")
        n = self.con.execute("SELECT COUNT(*) FROM lancamentos WHERE ano=2027 AND mes=6").fetchone()[0]
        self.assertEqual(n, 1)

    def test_editar_fixa_propaga_so_para_nao_editados(self):
        f = self.fixa(descricao="Aluguel", tipo="Necessidades", valor=1000)
        for m in (1, 2):
            calc.garantir_mes(self.con, self.pid, 2027, m, ref=self.hoje)
        jan = self.con.execute("SELECT id FROM lancamentos WHERE mes=1").fetchone()["id"]
        self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{jan}", {"valor": 900})   # edição manual
        self.chamar("PUT", f"/api/p/{self.pid}/fixas/{f['id']}", {"valor": 1100})
        vals = {r["mes"]: r["valor"] for r in self.con.execute("SELECT mes, valor FROM lancamentos")}
        self.assertEqual(vals, {1: 900, 2: 1100})


class TestResumo(BaseTest):
    def lanc(self, ano, mes, tipo, valor, pago=1, **kw):
        d = {"ano": ano, "mes": mes, "dia": 10, "descricao": tipo, "tipo": tipo,
             "valor": valor, "pago": pago, "forma": "pix"}
        d.update(kw)
        return self.chamar("POST", f"/api/p/{self.pid}/lancamentos", d)

    def test_totais_e_saldo(self):
        self.lanc(2026, 11, "Renda", 5000)
        self.lanc(2026, 11, "Necessidades", 2000)
        self.lanc(2026, 11, "Desejos", 500)
        self.lanc(2026, 11, "Poupança", 1000)
        self.lanc(2026, 11, "Desejos", 300, pago=0)           # previsto, não realizado
        r = calc.resumo_mes(self.con, self.pid, 2026, 11, ref=self.hoje)
        t = r["totais"]
        self.assertEqual((t["renda"], t["necessidades"], t["desejos"], t["poupanca"]),
                         (5000, 2000, 500, 1000))
        self.assertEqual(t["gasto_total"], 3500)
        self.assertEqual(t["saldo"], 1500)
        self.assertEqual(t["previsto"]["desejos"], 800)
        self.assertEqual(r["termometro"]["pct"], 70.0)
        self.assertEqual(r["termometro"]["nivel"], "verde")

    def test_baldes_50_30_20(self):
        self.lanc(2026, 11, "Renda", 10000)
        self.lanc(2026, 11, "Necessidades", 4000)
        b = calc.resumo_mes(self.con, self.pid, 2026, 11, ref=self.hoje)["baldes"]
        self.assertEqual(b["necessidades"]["meta"], 5000)
        self.assertEqual(b["necessidades"]["restante"], 1000)
        self.assertEqual(b["desejos"]["meta"], 2000)
        self.assertEqual(b["poupanca"]["meta"], 3000)

    def test_niveis_do_termometro(self):
        self.assertEqual(calc.nivel_termometro(80), "verde")
        self.assertEqual(calc.nivel_termometro(80.1), "limite")
        self.assertEqual(calc.nivel_termometro(99.9), "limite")
        self.assertEqual(calc.nivel_termometro(100), "vermelho")
        self.assertEqual(calc.nivel_termometro(0, tem_base=False), "neutro")

    def test_parcelas_projetadas_entram_no_gasto_e_no_cartao(self):
        cid = self.chamar("POST", f"/api/p/{self.pid}/cartoes",
                          {"nome": "Cartão 01", "limite": 1000, "dia_fechamento": 8})["id"]
        self.chamar("POST", f"/api/p/{self.pid}/parcelamentos",
                    {"descricao": "TV", "cartao_id": cid, "valor_total": 900, "parcelas": 3,
                     "inicio": "2026-11"})
        self.lanc(2026, 11, "Renda", 3000)
        meses = {m: calc.parcelas_do_mes(self.con, self.pid, 2026, m) for m in (10, 11, 12, 1)}
        self.assertEqual([len(meses[m]) for m in (10, 11, 12)], [0, 1, 1])
        self.assertEqual(len(calc.parcelas_do_mes(self.con, self.pid, 2027, 1)), 1)
        self.assertEqual(len(calc.parcelas_do_mes(self.con, self.pid, 2027, 2)), 0)
        r = calc.resumo_mes(self.con, self.pid, 2026, 12, ref=self.hoje)
        self.assertEqual(r["totais"]["parcelas"], 300)
        self.assertEqual(r["cartoes"][0]["usado"], 300)
        self.assertEqual(r["cartoes"][0]["disponivel"], 700)
        self.assertEqual(r["parcelas"][0]["parcela_atual"], 2)

    def test_renda_nao_conta_como_gasto_no_cartao(self):
        cid = self.chamar("POST", f"/api/p/{self.pid}/cartoes", {"nome": "C1", "limite": 5000})["id"]
        self.lanc(2026, 11, "Renda", 3000, forma="cartao", cartao_id=cid)
        self.lanc(2026, 11, "Desejos", 200, forma="cartao", cartao_id=cid)
        r = calc.resumo_mes(self.con, self.pid, 2026, 11, ref=self.hoje)
        self.assertEqual(r["cartoes"][0]["usado"], 200)

    def test_metas_acumulam_entre_anos(self):
        mid = self.chamar("POST", f"/api/p/{self.pid}/metas", {"nome": "Casa", "valor_total": 1000})["id"]
        self.lanc(2026, 12, "Poupança", 100, meta_id=mid)
        self.lanc(2027, 1, "Poupança", 200, meta_id=mid)
        self.lanc(2027, 1, "Poupança", 50, meta_id=mid, pago=0)    # não pago: não conta
        m = calc.resumo_metas(self.con, self.pid, 2027)["metas"][0]
        self.assertEqual(m["poupado"], 300)
        self.assertEqual(m["poupado_ano"], 200)
        self.assertEqual(m["restante"], 700)
        self.assertEqual(m["pct"], 30.0)

    def test_resumo_ano_soma_meses(self):
        self.lanc(2026, 1, "Renda", 1000)
        self.lanc(2026, 2, "Renda", 2000)
        self.lanc(2026, 2, "Necessidades", 500)
        a = calc.resumo_ano(self.con, self.pid, 2026)
        self.assertEqual(a["totais"]["entradas"], 3000)
        self.assertEqual(a["totais"]["saidas"], 500)
        self.assertEqual(a["totais"]["saldo"], 2500)
        self.assertEqual(a["meses"][1]["entradas"], 2000)
        self.assertEqual(len(a["meses"]), 12)

    def test_trocar_de_ano_nao_exige_nada_novo(self):
        self.chamar("POST", f"/api/p/{self.pid}/fixas",
                    {"descricao": "Salário", "tipo": "Renda", "valor": 1000, "dia": 5})
        for ano in (2026, 2027, 2035):
            r = calc.resumo_mes(self.con, self.pid, ano, 1, ref=self.hoje)
            self.assertEqual(r["totais"]["previsto"]["renda"], 1000)
