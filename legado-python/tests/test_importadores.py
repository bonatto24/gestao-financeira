"""Importadores de planilha de rebalanceamento e do controle-mercado, só com dados sintéticos."""
import datetime as dt
import io
import json
import os
import sqlite3
import tempfile
import unittest

from gestao import api, importar_invest, importar_mercado, invest, mercado
from .base import BaseTest

try:
    import openpyxl
except ImportError:  # pragma: no cover
    openpyxl = None


def planilha_sintetica(com_lancamentos=True, placeholder=True) -> bytes:
    """Mini planilha de rebalanceamento: mesmas abas e cabeçalhos, valores inventados."""
    wb = openpyxl.Workbook()
    comp = wb.active
    comp.title = "Composição"
    comp.append([])
    comp.append(["Disponível p/aportar"])
    comp.append([1500.0])
    comp.append(["Tipo", "% Ideal", "Valor atual", "Financeira", "Caixa", "Movimentar", "Valor", "Obs"])
    comp.append(["Renda Fixa", 0.30, 3000.0, "Banco A", 200.0, "Banco A", 500.0, "reserva"])
    comp.append(["Ações", 0.40, 1000.0, "Banco B", 300.0, "*Texto livre", None, None])
    comp.append(["Fundos Imobiliários", 0.20, 400.0, None, None, None, None, None])
    comp.append(["Criptomoedas", 0.10, 100.0, None, None, None, None, None])
    comp.append(["Total", 1.0, 4500.0])

    acoes = wb.create_sheet("Ações")
    acoes.append(["Nota", "Ativo", "Setor", "Tenho", "Preço", "Valor", None, "Candidatas a deixar a carteira"])
    acoes.append([10, "AAAA3", "Energia", 10, 30.0, 300.0, None, "BBBB3"])
    acoes.append([8, "BBBB3", "Bancos", 20, 35.0, 700.0])
    acoes.append([None, "CCCC3", "AVALIAR"])
    acoes.append([8, "AAAA3", "Energia", 99, 1.0, 99.0])        # duplicado: o primeiro vale

    fiis = wb.create_sheet("Fundos imobiliarios")
    fiis.append(["Nota", "Ativo", "Setor", "Tenho", "Preço", "Valor"])
    fiis.append([9, "FIIA11", "Papel", 4, 100.0, 400.0])

    cripto = wb.create_sheet("Criptomoedas")
    cripto.append(["Nota", "Ativo", "Setor", "Tenho", "Preço", "Valor"])
    cripto.append([10, "BTC", "Reserva", 0.001, 100000.0, 100.0])

    rf = wb.create_sheet("Renda fixa")
    rf.append([])
    rf.append(["% Desejado", "Tipo", "Categoria", "Valor investido"])
    rf.append([0.5, "Tesouro Selic", "Pós", 2000.0])
    rf.append([0.5, "CDB Banco", "Pós", 1000.0])

    if com_lancamentos:
        lan = wb.create_sheet("LANÇAMENTOS")
        lan.append(["Mês", "Tipo", "Ação", "Quantidade", "Valor", "Total", None, "Observações"])
        lan.append([dt.datetime(2026, 3, 1), "Compra", "AAAA3", 10, 30.0, 300.0, None, "* Reavaliar em junho"])
        lan.append([dt.datetime(2026, 5, 1), "Venda", "AAAA3", 2, 36.0, 72.0])
        lan.append(["03/26", "Compra", "ZZZZ3", 5, 10.0, 50.0])                # ativo que não está na carteira
        if placeholder:
            lan.append([dt.datetime(2026, 4, 1), "Compra", "XX", 1, 1.0, 2074.0])   # placeholder
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


@unittest.skipIf(openpyxl is None, "openpyxl não instalado")
class TestImportarPlanilhaRebalanceamento(BaseTest):
    def importar(self, **kw):
        return importar_invest.importar_bytes(self.con, self.pid, planilha_sintetica(), hoje=self.hoje, **kw)

    def test_importa_classes_ativos_e_totais(self):
        r = self.importar()
        c = r["contagens"]
        self.assertEqual(c["ativos"], 6)                  # AAAA3, BBBB3, FIIA11, BTC + 2 de renda fixa
        self.assertEqual(c["observar"], 1)                # CCCC3 (AVALIAR)
        self.assertEqual(r["aporte"], 1500.0)
        pct = {x["chave"]: x["pct_ideal"] for x in invest.resumo(self.con, self.pid, self.hoje)["classes"]}
        self.assertEqual((pct["renda_fixa"], pct["acoes"], pct["fiis"], pct["cripto"]), (30, 40, 20, 10))
        # o que a planilha mostrava como valor atual tem que bater com o que o app calcula
        self.assertTrue(r["conferencia"])
        self.assertTrue(all(x["confere"] for x in r["conferencia"]), r["conferencia"])
        self.assertEqual(r["patrimonio"], 3000 + 1000 + 400 + 100)

    def test_ativos_ficam_na_classe_certa_e_o_duplicado_e_ignorado(self):
        self.importar()
        linhas = {a["ticker"]: a for a in self.con.execute(
            "SELECT a.*, c.chave AS classe FROM invest_ativos a JOIN invest_classes c ON c.id=a.classe_id "
            "WHERE a.pessoa_id=?", (self.pid,))}
        self.assertEqual(linhas["AAAA3"]["classe"], "acoes")
        self.assertEqual(linhas["AAAA3"]["quantidade"], 10)           # não virou 99
        self.assertEqual(linhas["FIIA11"]["classe"], "fiis")
        self.assertEqual(linhas["BTC"]["classe"], "cripto")
        self.assertEqual(linhas["CCCC3"]["status"], "observar")
        self.assertEqual(linhas["Tesouro Selic"]["classe"], "renda_fixa")
        self.assertEqual(linhas["Tesouro Selic"]["preco_atual"], 2000)    # renda fixa guarda o valor investido

    def test_candidata_a_sair_vira_status(self):
        self.importar()
        st = self.con.execute("SELECT status FROM invest_ativos WHERE pessoa_id=? AND ticker='BBBB3'",
                              (self.pid,)).fetchone()["status"]
        self.assertEqual(st, "sair")

    def test_caixa_e_movimentacoes(self):
        r = self.importar()
        self.assertEqual(r["contagens"]["caixa"], 2)
        self.assertEqual(r["contagens"]["movimentos"], 1)
        caixa = {x["instituicao"]: x["valor"] for x in self.con.execute(
            "SELECT instituicao, valor FROM invest_caixa WHERE pessoa_id=?", (self.pid,))}
        self.assertEqual(caixa, {"Banco A": 200, "Banco B": 300})

    def test_lancamentos_viram_operacoes_sem_alterar_a_posicao(self):
        r = self.importar()
        self.assertEqual(r["contagens"]["operacoes"], 3)
        ops = self.con.execute("SELECT * FROM invest_ops WHERE pessoa_id=? ORDER BY data, id", (self.pid,)).fetchall()
        self.assertEqual([(o["ticker"], o["tipo"], o["data"]) for o in ops],
                         [("AAAA3", "compra", "2026-03-01"), ("ZZZZ3", "compra", "2026-03-01"),
                          ("AAAA3", "venda", "2026-05-01")])
        self.assertTrue(all(o["aplicado"] == 0 for o in ops))        # a posição veio da planilha
        q = self.con.execute("SELECT quantidade FROM invest_ativos WHERE pessoa_id=? AND ticker='AAAA3'",
                             (self.pid,)).fetchone()[0]
        self.assertEqual(q, 10)

    def test_avisos_sobre_placeholder_e_ativo_fora_da_carteira(self):
        r = self.importar()
        texto = " ".join(r["avisos"])
        self.assertIn("XX", texto)
        self.assertIn("ZZZZ3", texto)

    def test_cotacao_importada_nao_e_marcada_como_antiga(self):
        self.importar()
        resumo = invest.resumo(self.con, self.pid, self.hoje)
        antigos = [a["ticker"] for c in resumo["classes"] for a in c["ativos"] if a.get("preco_velho")]
        self.assertEqual(antigos, [])

    def test_anotacoes_viram_notas(self):
        r = self.importar()
        self.assertGreaterEqual(r["contagens"]["notas"], 1)
        textos = [n["texto"] for n in self.con.execute("SELECT texto FROM invest_notas WHERE pessoa_id=?", (self.pid,))]
        self.assertTrue(any("Reavaliar" in t for t in textos))

    def test_sem_lancamentos_tambem_funciona(self):
        r = importar_invest.importar_bytes(self.con, self.pid, planilha_sintetica(com_lancamentos=False),
                                           hoje=self.hoje)
        self.assertEqual(r["contagens"]["operacoes"], 0)
        self.assertEqual(r["contagens"]["ativos"], 6)

    def test_reimportar_exige_substituir(self):
        self.importar()
        with self.assertRaises(importar_invest.ErroImportacao):
            self.importar()
        n = self.con.execute("SELECT COUNT(*) FROM invest_ativos WHERE pessoa_id=?", (self.pid,)).fetchone()[0]
        self.importar(substituir=True)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM invest_ativos WHERE pessoa_id=?",
                                          (self.pid,)).fetchone()[0], n)             # substitui, não soma
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM invest_ops WHERE pessoa_id=?",
                                          (self.pid,)).fetchone()[0], 3)

    def test_substituir_nao_mexe_em_outra_pessoa(self):
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        importar_invest.importar_bytes(self.con, outra, planilha_sintetica(), hoje=self.hoje)
        self.importar()
        self.importar(substituir=True)
        n = self.con.execute("SELECT COUNT(*) FROM invest_ativos WHERE pessoa_id=?", (outra,)).fetchone()[0]
        self.assertEqual(n, 7)

    def test_arquivo_invalido(self):
        with self.assertRaises(importar_invest.ErroImportacao):
            importar_invest.importar_bytes(self.con, self.pid, b"nao e um xlsx")
        wb = openpyxl.Workbook()
        wb.active.title = "Outra coisa"
        buf = io.BytesIO()
        wb.save(buf)
        with self.assertRaises(importar_invest.ErroImportacao):
            importar_invest.importar_bytes(self.con, self.pid, buf.getvalue())
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM invest_ativos").fetchone()[0], 0)

    def test_rota(self):
        req = api.Req(self.con, "POST", f"/api/p/{self.pid}/invest/importar", {}, None, planilha_sintetica())
        r = api.despachar(req)
        self.assertEqual(r["contagens"]["ativos"], 6)
        with self.assertRaises(api.ErroApi):                                   # já tem carteira
            api.despachar(api.Req(self.con, "POST", f"/api/p/{self.pid}/invest/importar", {}, None,
                                  planilha_sintetica()))
        r = api.despachar(api.Req(self.con, "POST", f"/api/p/{self.pid}/invest/importar",
                                  {"substituir": "1"}, None, planilha_sintetica()))
        self.assertEqual(r["contagens"]["ativos"], 6)
        with self.assertRaises(api.ErroApi):                                   # sem corpo
            api.despachar(api.Req(self.con, "POST", f"/api/p/{self.pid}/invest/importar", {}, None, b""))

    def test_resumo_depois_da_importacao_roda_o_rebalanceamento(self):
        self.importar()
        res = invest.resumo(self.con, self.pid, self.hoje, aporte=1000)
        self.assertEqual(res["totais"]["patrimonio"], 4500)
        compras = [a for c in res["classes"] for a in c["ativos"] if a.get("comprar_qtd")]
        self.assertTrue(compras, "com aporte informado deve sugerir ao menos uma compra")


# --------------------------------------------------------------- controle-mercado
def dados_mercado():
    """Formato do dados_iniciais.json do controle-mercado (valores em centavos)."""
    return {
        "produtos": [
            {"nome": "Arroz", "categoria": "Grãos"},
            {"nome": "Leite integral", "categoria": "Leite"},
            {"nome": "Shampoo", "categoria": "Banheiro"},
            {"nome": "Vitamina C", "categoria": "Saúde"},
            {"nome": "Coisa nova", "categoria": "Jardim"},
        ],
        "apelidos": [{"nome": "ARROZ T1 5KG", "produto": "Arroz", "marca": "Tio João", "tamanho": "5 kg"}],
        "compras": [
            {"produto": "Arroz", "mercado": "Zaffari", "data": "2026-11-05", "qtd": 5, "unidade": "kg",
             "valor": 2500, "nome_original": "ARROZ T1 5KG", "marca": "Tio João", "tamanho": "5 kg", "obs": ""},
            {"produto": "Arroz", "mercado": "Carrefour", "data": "2026-12-05", "qtd": 5, "unidade": "kg",
             "valor": 2300, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},
            {"produto": "Leite integral", "mercado": "Zaffari", "data": "2026-12-05", "qtd": 6, "unidade": "L",
             "valor": 3600, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},
            {"produto": "Leite integral", "mercado": "Zaffari", "data": "2026-12-05", "qtd": 6, "unidade": "L",
             "valor": 3600, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},   # repetida de verdade
            {"produto": "Shampoo", "mercado": "Zaffari", "data": "2026-12-05", "qtd": 1, "unidade": "un",
             "valor": 1800, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},
            {"produto": "Vitamina C", "mercado": "Farmácia", "data": "2026-12-06", "qtd": 1, "unidade": "un",
             "valor": 3000, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},
            {"produto": "Arroz", "mercado": "Zaffari", "data": "2026-12-07", "qtd": 1, "unidade": "un",
             "valor": 0, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},     # valor zero: ignora
            {"produto": "Não existe", "mercado": "Zaffari", "data": "2026-12-07", "qtd": 1, "unidade": "un",
             "valor": 500, "nome_original": "", "marca": "", "tamanho": "", "obs": ""},   # produto desconhecido
        ],
        "lista": [
            {"produto": "Arroz", "incluir": 1, "estoque": None, "qtd": 10},
            {"produto": "Shampoo", "incluir": 0, "estoque": None, "qtd": None},
            {"produto": "Leite integral", "incluir": 1, "estoque": 2, "qtd": None},
        ],
        "config": {"orcamento": 120000},
    }


class TestImportarControleMercado(BaseTest):
    def importar(self, d=None):
        return importar_mercado.importar_dados(self.con, self.pid, d or dados_mercado())

    def test_importa_produtos_itens_e_total(self):
        r = self.importar()
        self.assertEqual(r["produtos_novos"], 5)
        self.assertEqual(r["itens"], 6)                       # 8 linhas − valor zero − produto desconhecido
        self.assertEqual(r["total"], 25 + 23 + 36 + 36 + 18 + 30)
        self.assertEqual(r["periodo"], ["2026-11-05", "2026-12-06"])
        self.assertEqual(r["apelidos"], 1)

    def test_compras_repetidas_no_arquivo_entram_todas(self):
        self.importar()
        n = self.con.execute("SELECT COUNT(*) FROM mercado_itens WHERE pessoa_id=? AND valor=36",
                             (self.pid,)).fetchone()[0]
        self.assertEqual(n, 2)

    def test_reimportar_nao_duplica(self):
        self.importar()
        r = self.importar()
        self.assertEqual((r["itens"], r["produtos_novos"], r["apelidos"]), (0, 0, 0))
        self.assertEqual(r["itens_repetidos"], 6)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens").fetchone()[0], 6)

    def test_categorias_antigas_viram_as_do_app(self):
        r = self.importar()
        cats = {p["nome"]: p["categoria"] for p in self.con.execute(
            "SELECT nome, categoria FROM mercado_produtos WHERE pessoa_id=?", (self.pid,))}
        self.assertEqual(cats["Arroz"], "Mercearia")
        self.assertEqual(cats["Leite integral"], "Laticínios e frios")
        self.assertEqual(cats["Shampoo"], "Higiene pessoal")
        self.assertEqual(cats["Vitamina C"], "Saúde")
        self.assertEqual(cats["Coisa nova"], "Jardim")
        self.assertEqual(r["categorias_novas"], ["Jardim"])         # só a que o app não conhecia

    def test_unidade_do_produto_e_a_mais_usada(self):
        self.importar()
        u = {p["nome"]: p["unidade"] for p in self.con.execute(
            "SELECT nome, unidade FROM mercado_produtos WHERE pessoa_id=?", (self.pid,))}
        self.assertEqual((u["Arroz"], u["Leite integral"]), ("kg", "L"))

    def test_itens_entram_sem_lancamento_e_sem_mexer_no_painel(self):
        r = self.importar()
        self.assertIn("sem lançamento", r["aviso"])
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens WHERE lancamento_id IS NOT NULL"
                                          ).fetchone()[0], 0)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM lancamentos").fetchone()[0], 0)
        m = mercado.resumo_mes(self.con, self.pid, 2026, 12)
        self.assertEqual(m["itens_sem_lancamento"], m["total"])
        self.assertEqual(m["lancado_no_painel"], 0)

    def test_lista_e_orcamento_vem_junto(self):
        r = self.importar()
        self.assertEqual(r["lista"], 3)                       # inclusive o que estava desmarcado
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 1200)
        lista = mercado.lista_compras(self.con, self.pid, 2026, 12)
        por = {l["produto"]: l for l in lista["linhas"]}
        self.assertEqual(por["Arroz"]["qtd"], 10)
        self.assertEqual(por["Leite integral"]["comprar"], 10)     # 12 L do mês − 2 em estoque
        self.assertFalse(por["Shampoo"]["incluir"])                # desmarcado de propósito
        self.assertEqual(por["Shampoo"]["comprar"], 0)

    def test_nao_sobrescreve_orcamento_existente(self):
        mercado.garantir_mercado(self.con, self.pid)
        mercado.atualizar_config(self.con, self.pid, 800)
        self.importar()
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 800)

    def test_apelido_importado_identifica_nome_da_nota(self):
        self.importar()
        r = mercado.identificar(self.con, self.pid, "ARROZ T1 5KG")
        self.assertEqual(r["produto"], "Arroz")
        self.assertEqual(r["marca"], "Tio João")

    def test_depois_pode_ligar_ao_painel(self):
        self.importar()
        res = mercado.lancamento_da_compra(self.con, self.pid, {"data": "2026-12-06", "loja": "Farmácia"},
                                           hoje=self.hoje)
        self.assertEqual(res["itens"], 1)
        l = self.con.execute("SELECT * FROM lancamentos WHERE id=?", (res["lancamento_id"],)).fetchone()
        self.assertEqual(l["valor"], 30)

    def test_isolado_por_pessoa(self):
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        self.importar()
        self.assertEqual(mercado.listar_produtos(self.con, outra), [])
        importar_mercado.importar_dados(self.con, outra, dados_mercado())
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens").fetchone()[0], 12)

    def test_formato_invalido(self):
        with self.assertRaises(importar_mercado.ErroImportacao):
            importar_mercado.importar_dados(self.con, self.pid, {"x": 1})
        with self.assertRaises(importar_mercado.ErroImportacao):
            importar_mercado.importar_bytes(self.con, self.pid, b"lixo \xff\xfe")
        with self.assertRaises(importar_mercado.ErroImportacao):
            importar_mercado.importar_bytes(self.con, self.pid, b"[1,2,3]")

    def test_json_pela_rota(self):
        raw = json.dumps(dados_mercado()).encode()
        r = api.despachar(api.Req(self.con, "POST", f"/api/p/{self.pid}/mercado/importar", {}, None, raw))
        self.assertEqual(r["itens"], 6)
        with self.assertRaises(api.ErroApi):
            api.despachar(api.Req(self.con, "POST", f"/api/p/{self.pid}/mercado/importar", {}, None, b""))

    def test_banco_sqlite_do_controle_mercado(self):
        with tempfile.TemporaryDirectory() as pasta:
            caminho = os.path.join(pasta, "mercado.db")
            o = sqlite3.connect(caminho)
            o.executescript("""
                CREATE TABLE produtos (id INTEGER PRIMARY KEY, nome TEXT, categoria TEXT);
                CREATE TABLE apelidos (id INTEGER PRIMARY KEY, nome TEXT, produto_id INTEGER, marca TEXT, tamanho TEXT);
                CREATE TABLE compras (id INTEGER PRIMARY KEY, produto_id INTEGER, mercado TEXT, data TEXT, qtd REAL,
                    unidade TEXT, valor INTEGER, nome_original TEXT, marca TEXT, tamanho TEXT, obs TEXT);
                CREATE TABLE lista (produto_id INTEGER, incluir INTEGER, qtd REAL, estoque REAL);
                CREATE TABLE config (chave TEXT, valor TEXT);
                INSERT INTO produtos VALUES (1, 'Café', 'Café'), (2, 'Sabonete', 'Banheiro');
                INSERT INTO apelidos VALUES (1, 'CAFE 3 CORACOES', 1, 'Três Corações', '500 g');
                INSERT INTO compras VALUES (1, 1, 'Zaffari', '2026-12-01', 1, 'un', 2200, 'CAFE 3 CORACOES',
                                            'Três Corações', '500 g', '');
                INSERT INTO compras VALUES (2, 2, 'Zaffari', '2026-12-01', 3, 'un', 900, '', '', '', '');
                INSERT INTO lista VALUES (1, 1, 2, NULL);
                INSERT INTO config VALUES ('orcamento', '50000');
            """)
            o.commit()
            o.close()
            raw = open(caminho, "rb").read()
        r = importar_mercado.importar_bytes(self.con, self.pid, raw)
        self.assertEqual((r["produtos_novos"], r["itens"], r["lista"]), (2, 2, 1))
        self.assertEqual(r["total"], 31)
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 500)
        cats = {p["nome"]: p["categoria"] for p in self.con.execute(
            "SELECT nome, categoria FROM mercado_produtos WHERE pessoa_id=?", (self.pid,))}
        self.assertEqual(cats, {"Café": "Mercearia", "Sabonete": "Higiene pessoal"})

    def test_banco_que_nao_e_do_controle_mercado(self):
        with tempfile.TemporaryDirectory() as pasta:
            caminho = os.path.join(pasta, "x.db")
            o = sqlite3.connect(caminho)
            o.execute("CREATE TABLE outra (a INTEGER)")
            o.commit()
            o.close()
            raw = open(caminho, "rb").read()
        with self.assertRaises(importar_mercado.ErroImportacao):
            importar_mercado.importar_bytes(self.con, self.pid, raw)


@unittest.skipIf(openpyxl is None, "openpyxl não instalado")
class TestImportacaoPeloServidor(unittest.TestCase):
    """O upload chega como corpo bruto (não JSON): confere o caminho completo, com cabeçalhos e tudo."""

    @classmethod
    def setUpClass(cls):
        import threading
        from http.server import ThreadingHTTPServer
        from pathlib import Path
        from gestao import db, server
        cls.tmp = tempfile.TemporaryDirectory()
        caminho = Path(cls.tmp.name) / "gestao.db"
        db.conectar(caminho).close()
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.criar_handler(caminho))
        cls.porta = cls.httpd.server_address[1]
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()
        cls.pid = cls.enviar("POST", "/api/pessoas", json.dumps({"nome": "Ana"}).encode(),
                             "application/json")[1]["id"]

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.tmp.cleanup()

    @classmethod
    def enviar(cls, metodo, caminho, corpo, tipo, app=True):
        import urllib.error
        import urllib.request
        h = {"Content-Type": tipo}
        if app:
            h["X-Gestao-App"] = "1"
        r = urllib.request.Request(f"http://127.0.0.1:{cls.porta}{caminho}", method=metodo, data=corpo, headers=h)
        try:
            with urllib.request.urlopen(r) as resp:
                return resp.status, json.loads(resp.read())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"{}")

    def test_planilha_xlsx(self):
        status, r = self.enviar("POST", f"/api/p/{self.pid}/invest/importar", planilha_sintetica(),
                                "application/octet-stream")
        self.assertEqual(status, 200, r)
        self.assertEqual(r["contagens"]["ativos"], 6)
        status, r = self.enviar("POST", f"/api/p/{self.pid}/invest/importar", planilha_sintetica(),
                                "application/octet-stream")
        self.assertEqual(status, 400)                                  # já tem carteira
        self.assertIn("substituir", r["erro"])
        status, r = self.enviar("POST", f"/api/p/{self.pid}/invest/importar?substituir=1", planilha_sintetica(),
                                "application/octet-stream")
        self.assertEqual(status, 200, r)

    def test_json_do_controle_mercado(self):
        status, r = self.enviar("POST", f"/api/p/{self.pid}/mercado/importar",
                                json.dumps(dados_mercado()).encode(), "application/octet-stream")
        self.assertEqual(status, 200, r)
        self.assertEqual(r["itens"], 6)
        status, r = self.enviar("POST", f"/api/p/{self.pid}/mercado/importar",
                                json.dumps(dados_mercado()).encode(), "application/octet-stream")
        self.assertEqual(r["itens"], 0)                                # reimportar não duplica

    def test_sem_cabecalho_do_app_e_recusado(self):
        status, _ = self.enviar("POST", f"/api/p/{self.pid}/mercado/importar", b"{}", "application/octet-stream",
                                app=False)
        self.assertEqual(status, 403)

    def test_lixo_vira_erro_claro(self):
        status, r = self.enviar("POST", f"/api/p/{self.pid}/invest/importar?substituir=1", b"nao e xlsx",
                                "application/octet-stream")
        self.assertEqual(status, 400)
        self.assertIn("xlsx", r["erro"])


if __name__ == "__main__":
    unittest.main()
