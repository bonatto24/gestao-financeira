"""Visão geral: soma de todas as pessoas, sem misturar os dados individuais."""
import datetime as dt

from gestao import api, calc, seed
from .base import BaseTest


class TestGeral(BaseTest):
    def setUp(self):
        super().setUp()
        self.pid2 = seed.criar_pessoa(self.con, "Outra")

    def lanc(self, pid, **kw):
        base = {"ano": 2026, "mes": 11, "dia": 10, "descricao": "x", "tipo": "Necessidades",
                "valor": 100, "pago": 1, "forma": "pix"}
        base.update(kw)
        return self.chamar("POST", f"/api/p/{pid}/lancamentos", base)

    def cenario(self):
        self.lanc(self.pid, descricao="Salário", tipo="Renda", valor=5000)
        self.lanc(self.pid, descricao="Mercado", valor=800, categoria_id=self.cat("Mercado"))
        self.lanc(self.pid2, descricao="Salário", tipo="Renda", valor=3000)
        self.lanc(self.pid2, descricao="Mercado", valor=200,
                  categoria_id=self.con.execute("SELECT id FROM categorias WHERE pessoa_id=? AND nome='Mercado'",
                                                (self.pid2,)).fetchone()["id"])
        self.lanc(self.pid2, descricao="Cinema", tipo="Desejos", valor=100)

    def test_mes_soma_as_pessoas_e_mantem_cada_uma(self):
        self.cenario()
        g = calc.resumo_geral_mes(self.con, 2026, 11, ref=self.hoje)
        self.assertEqual(g["totais"]["renda"], 8000)
        self.assertEqual(g["totais"]["necessidades"], 1000)
        self.assertEqual(g["totais"]["desejos"], 100)
        self.assertEqual(g["totais"]["saldo"], 6900)
        self.assertEqual(g["termometro"]["pct"], 13.8)   # 1100 / 8000
        a, b = g["por_pessoa"]
        self.assertEqual((a["nome"], a["totais"]["renda"], a["totais"]["gasto_total"]), ("Teste", 5000, 800))
        self.assertEqual((b["nome"], b["totais"]["renda"], b["totais"]["gasto_total"]), ("Outra", 3000, 300))

    def test_categorias_de_pessoas_diferentes_sao_juntadas_pelo_nome(self):
        self.cenario()
        g = calc.resumo_geral_mes(self.con, 2026, 11, ref=self.hoje)
        mercado = [c for c in g["por_categoria"] if c["nome"] == "Mercado"]
        self.assertEqual(len(mercado), 1)
        self.assertEqual(mercado[0]["total"], 1000)

    def test_o_total_geral_nao_altera_os_dados_individuais(self):
        self.cenario()
        antes = calc.resumo_mes(self.con, self.pid, 2026, 11, ref=self.hoje)["totais"]
        calc.resumo_geral_mes(self.con, 2026, 11, ref=self.hoje)
        depois = calc.resumo_mes(self.con, self.pid, 2026, 11, ref=self.hoje)["totais"]
        self.assertEqual(antes, depois)

    def test_ano_soma_mes_a_mes(self):
        self.cenario()
        calc.garantir_mes(self.con, self.pid, 2026, 11, ref=self.hoje)
        g = calc.resumo_geral_ano(self.con, 2026)
        nov = g["meses"][10]
        self.assertEqual((nov["entradas"], nov["saidas"], nov["gasto_total"]), (8000, 1100, 1100))
        self.assertEqual(g["totais"]["entradas"], 8000)
        self.assertEqual([p["totais"]["entradas"] for p in g["por_pessoa"]], [5000, 3000])
        self.assertEqual(g["meses"][0]["entradas"], 0)

    def test_patrimonio_soma_secoes(self):
        self.chamar("POST", f"/api/p/{self.pid}/patrimonio", {"secao": "guardado", "nome": "Reserva", "valor": 1000})
        self.chamar("POST", f"/api/p/{self.pid2}/patrimonio", {"secao": "guardado", "nome": "Poupança", "valor": 500})
        self.chamar("POST", f"/api/p/{self.pid2}/patrimonio", {"secao": "veiculo", "nome": "Carro", "valor": 30000})
        g = calc.resumo_geral_patrimonio(self.con)
        self.assertEqual(g["totais"]["guardado"], 1500)
        self.assertEqual(g["total_geral"], 31500)
        self.assertEqual([p["total_geral"] for p in g["por_pessoa"]], [1000, 30500])

    def test_rotas_da_api(self):
        self.cenario()
        mes = self.chamar("GET", "/api/geral/mes/2026/11")
        self.assertEqual(mes["totais"]["renda"], 8000)
        self.assertEqual(self.chamar("GET", "/api/geral/ano/2026")["totais"]["entradas"], 8000)
        self.assertIn("total_geral", self.chamar("GET", "/api/geral/patrimonio"))
        with self.assertRaises(api.ErroApi):
            self.chamar("GET", "/api/geral/mes/2026/13")

    def test_sem_nenhuma_pessoa_nao_quebra(self):
        self.con.execute("DELETE FROM pessoas")
        g = calc.resumo_geral_mes(self.con, 2026, 11, ref=self.hoje)
        self.assertEqual(g["totais"]["renda"], 0)
        self.assertEqual(g["por_pessoa"], [])
