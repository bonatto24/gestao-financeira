"""Teste de ponta a ponta no navegador (Chromium headless via Playwright). Pula se não estiver instalado.

Sobe o servidor de verdade num banco temporário e usa a interface como uma pessoa usaria.
"""
import json
import tempfile
import threading
import unittest
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

from gestao import db, server

try:
    from playwright.sync_api import sync_playwright
except ImportError:  # pragma: no cover
    sync_playwright = None


def _chromium_disponivel() -> bool:
    if sync_playwright is None:
        return False
    try:
        with sync_playwright() as p:
            p.chromium.launch().close()
        return True
    except Exception:
        return False


DISPONIVEL = _chromium_disponivel()


@unittest.skipUnless(DISPONIVEL, "Playwright/Chromium não disponível")
class TestNavegador(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        caminho = Path(cls.tmp.name) / "gestao.db"
        db.conectar(caminho).close()
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.criar_handler(caminho))
        cls.url = f"http://127.0.0.1:{cls.httpd.server_address[1]}"
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()
        cls.pw = sync_playwright().start()
        cls.browser = cls.pw.chromium.launch()
        cls.pid = cls.api("POST", "/api/pessoas", {"nome": "Ana"})["id"]
        cls.api("POST", f"/api/p/{cls.pid}/cartoes", {"nome": "Cartão Original", "fechamento": 10, "vencimento": 17})

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.pw.stop()
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.tmp.cleanup()

    @classmethod
    def api(cls, metodo, caminho, corpo=None):
        r = urllib.request.Request(cls.url + caminho, method=metodo,
                                   data=json.dumps(corpo).encode() if corpo is not None else None,
                                   headers={"Content-Type": "application/json", "X-Gestao-App": "1"})
        with urllib.request.urlopen(r) as resp:
            return json.loads(resp.read() or b"null")

    def setUp(self):
        self.erros = []
        self.pg = self.browser.new_page(viewport={"width": 1360, "height": 900})
        self.pg.on("console", lambda m: self.erros.append(m.text) if m.type == "error" else None)
        self.pg.on("pageerror", lambda e: self.erros.append(str(e)))
        self.pg.on("response", lambda r: self.erros.append(f"HTTP {r.status} {r.url}") if r.status >= 400 else None)

    def tearDown(self):
        self.pg.close()
        self.assertEqual(self.erros, [], "erros no console ou no servidor")

    def ir(self, hash_):
        self.pg.goto(f"{self.url}/#{hash_}")
        self.pg.wait_for_selector("#conteudo, main", timeout=5000)
        self.pg.wait_for_timeout(500)

    def dialogo_aberto(self) -> bool:
        return self.pg.evaluate("document.querySelector('#dialogo').open")

    # --------------------------------------------------------------- cartões
    def test_editar_cartao(self):
        """Regressão: o botão de editar do cartão não respondia ao clique."""
        self.ir("/cartoes")
        self.pg.locator("[data-editar]").first.click()
        self.pg.wait_for_timeout(300)
        self.assertTrue(self.dialogo_aberto())
        self.assertEqual(self.pg.locator('#dialogo input[name="nome"]').input_value(), "Cartão Original")
        self.pg.locator('#dialogo input[name="nome"]').fill("Cartão Editado")
        self.pg.locator("#dialogo button[type=submit]").click()
        self.pg.wait_for_timeout(500)
        self.assertFalse(self.dialogo_aberto())
        self.assertGreater(self.pg.locator("text=Cartão Editado").count(), 0)
        self.assertEqual(self.api("GET", f"/api/p/{self.pid}/cartoes")[0]["nome"], "Cartão Editado")

    # --------------------------------------------------------- investimentos
    def semear_carteira(self):
        classes = self.api("GET", f"/api/p/{self.pid}/invest_classes")
        acoes = next(c for c in classes if c["chave"] == "acoes")
        if not any(a["ticker"] == "AAAA3" for a in self.api("GET", f"/api/p/{self.pid}/invest_ativos")):
            self.api("POST", f"/api/p/{self.pid}/invest_ativos",
                     {"classe_id": acoes["id"], "ticker": "AAAA3", "nota": 9, "quantidade": 10, "preco_atual": 20})
        self.api("PUT", f"/api/p/{self.pid}/invest/config", {"aporte": 1000})

    def test_todas_as_abas_de_investimentos_abrem(self):
        self.semear_carteira()
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        for aba, titulo in (("geral", "Patrimônio"), ("rebalancear", "AAAA3"), ("ativos", "AAAA3"),
                            ("ops", "Operações"), ("projecoes", "Projeções"), ("premissas", "Premissas")):
            with self.subTest(aba=aba):
                self.ir(f"/invest/{aba}")
                self.assertIn(titulo, self.pg.locator("main").inner_text())

    def test_projecoes_mostram_os_horizontes(self):
        self.semear_carteira()
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        self.ir("/invest/projecoes")
        texto = self.pg.locator("main").inner_text()
        for ano in ("1 ano", "5 anos", "10 anos"):
            self.assertIn(ano, texto)

    # ---------------------------------------------------------------- mercado
    def test_compra_de_mercado_vira_lancamento_com_itens(self):
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        self.ir("/mercado/2026/12")
        self.pg.locator("#nova-compra").click()
        self.pg.wait_for_timeout(400)
        self.pg.fill("#mc-loja", "Zaffari")
        linhas = self.pg.locator(".item-compra")

        def preencher(i, nome, qtd, valor, categoria=None):
            r = linhas.nth(i)
            r.locator('[data-f="nome"]').fill(nome)
            r.locator('[data-f="nome"]').blur()
            self.pg.wait_for_timeout(400)
            r.locator('[data-f="qtd"]').fill(qtd)
            r.locator('[data-f="valor"]').fill(valor)
            r.locator('[data-f="valor"]').blur()
            if categoria:
                r.locator('[data-f="categoria"]').select_option(categoria)

        preencher(0, "Arroz tipo 1 teste", "5", "27,50", "Mercearia")
        preencher(1, "Shampoo teste", "1", "18,00", "Higiene pessoal")
        self.assertIn("45,50", self.pg.locator("#mc-total").inner_text())
        self.pg.locator("#dialogo button[type=submit]").click()
        self.pg.wait_for_timeout(700)
        self.assertFalse(self.dialogo_aberto())
        self.assertGreater(self.pg.locator(".cartao-compra").count(), 0)
        # a compra virou um lançamento na categoria Mercado, com a soma dos itens
        lancs = self.api("GET", f"/api/p/{self.pid}/lancamentos?ano=2026&mes=12")
        compra = next(l for l in lancs if l["descricao"] == "Mercado Zaffari")
        self.assertEqual(compra["valor"], 45.5)
        # e o Painel mostra o botão de itens no lugar do valor editável
        self.ir("/painel/2026/12")
        self.assertGreater(self.pg.locator('[data-acao="itens"]').count(), 0)

    def test_abas_do_mercado_abrem(self):
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        self.ir("/mercado/2026/12")
        for nome in ("Resumo", "Produtos e preços", "Lista de compras", "Categorias e dados", "Compras"):
            with self.subTest(aba=nome):
                self.pg.get_by_role("button", name=nome).first.click()
                self.pg.wait_for_timeout(400)
                self.assertTrue(self.pg.locator("main").inner_text().strip())

    # --------------------------------------------------------------- navegação
    def test_paginas_principais_abrem_sem_erro(self):
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        for p in ("painel/2026/12", "anual/2026", "fixas", "parcelas", "metas", "categorias", "patrimonio",
                  "config", "ajuda", "geral/2026/12"):
            with self.subTest(pagina=p):
                self.ir("/" + p)
                self.assertTrue(self.pg.locator("main").inner_text().strip())

    def test_carteira_aparece_em_todas_as_pessoas_e_no_patrimonio(self):
        self.semear_carteira()
        self.ir("/")
        self.pg.locator(f'[data-pessoa="{self.pid}"]').click()
        self.ir("/geral/2026/12")
        self.assertIn("Carteira de investimentos", self.pg.locator("main").inner_text())
        self.ir("/patrimonio")
        self.assertIn("carteira detalhada", self.pg.locator("main").inner_text())

    # ------------------------------------------------------------- segurança
    def test_texto_com_html_nao_executa(self):
        """Nomes vindos de importações ou digitados com HTML/script têm que aparecer como texto."""
        mal = '"\'><img src=x onerror="window.__xss=1">'
        pid = self.api("POST", "/api/pessoas", {"nome": mal})["id"]
        self.api("POST", f"/api/p/{pid}/categorias", {"nome": mal, "emoji": "x"})
        self.api("POST", f"/api/p/{pid}/cartoes", {"nome": mal})
        self.api("POST", f"/api/p/{pid}/fixas", {"descricao": mal, "tipo": "Renda", "valor": 1})
        self.api("POST", f"/api/p/{pid}/lancamentos",
                 {"ano": 2026, "mes": 12, "dia": 1, "tipo": "Renda", "descricao": mal, "valor": 1, "observacao": mal})
        self.api("POST", f"/api/p/{pid}/metas", {"nome": mal, "valor_alvo": 100})
        classe = self.api("GET", f"/api/p/{pid}/invest_classes")[0]["id"]
        self.api("POST", f"/api/p/{pid}/invest_ativos",
                 {"classe_id": classe, "ticker": mal, "nome": mal, "setor": mal, "obs": mal, "quantidade": 1,
                  "preco_atual": 10})
        self.api("POST", f"/api/p/{pid}/invest_caixa", {"instituicao": mal, "valor": 5})
        self.api("POST", f"/api/p/{pid}/invest_notas", {"texto": mal})
        self.api("POST", f"/api/p/{pid}/mercado/compra", {
            "data": "2026-12-10", "loja": mal,
            "itens": [{"nome": mal, "valor": 5, "categoria": mal, "marca": mal}]})
        self.pg.goto(self.url + "/")
        self.pg.wait_for_timeout(500)
        self.pg.locator(f'[data-pessoa="{pid}"]').click()
        paginas = ["painel/2026/12", "anual/2026", "fixas", "metas", "cartoes", "categorias", "geral/2026/12",
                   "invest/geral", "invest/rebalancear", "invest/ativos", "invest/ops", "invest/premissas",
                   "mercado/2026/12"]
        for p in paginas:
            with self.subTest(pagina=p):
                self.ir("/" + p)
                self.assertIsNone(self.pg.evaluate("window.__xss"), f"script executado em {p}")
        for aba in ("Resumo", "Produtos e preços", "Lista de compras", "Categorias e dados"):
            self.ir("/mercado/2026/12")
            self.pg.get_by_role("button", name=aba).first.click()
            self.pg.wait_for_timeout(300)
            self.assertIsNone(self.pg.evaluate("window.__xss"), f"script executado em Mercado/{aba}")
        self.assertIn("<img", self.pg.locator("main").inner_text())          # aparece como texto, não como tag


if __name__ == "__main__":
    unittest.main()
