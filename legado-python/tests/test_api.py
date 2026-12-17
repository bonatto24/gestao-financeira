import json
import threading
import tempfile
import urllib.request
import urllib.error
from http.server import ThreadingHTTPServer
from pathlib import Path

from gestao import api, backup, db, server
from .base import BaseTest


class TestApi(BaseTest):
    def test_validacoes(self):
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 13, "tipo": "Renda", "valor": 1})
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 1, "tipo": "Outro", "valor": 1})
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/cartoes", {"nome": ""})
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/parcelamentos",
                        {"descricao": "x", "inicio": "2026-13", "parcelas": 2})

    def test_valor_em_formato_brasileiro(self):
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 5, "tipo": "Desejos", "valor": "R$ 1.234,56"})
        self.assertEqual(l["valor"], 1234.56)

    def test_dados_de_outra_pessoa_sao_isolados(self):
        outro = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        cart_outro = self.chamar("POST", f"/api/p/{outro}/cartoes", {"nome": "C"})["id"]
        with self.assertRaises(api.ErroApi):   # cartão de outra pessoa
            self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 1, "tipo": "Desejos", "valor": 1,
                         "forma": "cartao", "cartao_id": cart_outro})
        l = self.chamar("POST", f"/api/p/{outro}/lancamentos",
                        {"ano": 2026, "mes": 1, "tipo": "Renda", "valor": 10})
        with self.assertRaises(api.ErroApi):
            self.chamar("DELETE", f"/api/p/{self.pid}/lancamentos/{l['id']}")

    def test_forma_diferente_de_cartao_limpa_cartao(self):
        c = self.chamar("POST", f"/api/p/{self.pid}/cartoes", {"nome": "C"})["id"]
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 1, "tipo": "Desejos", "valor": 5,
                         "forma": "cartao", "cartao_id": c})
        self.assertEqual(l["cartao_id"], c)
        l = self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{l['id']}", {"forma": "pix"})
        self.assertIsNone(l["cartao_id"])

    def test_meta_so_em_poupanca(self):
        m = self.chamar("POST", f"/api/p/{self.pid}/metas", {"nome": "M", "valor_total": 10})["id"]
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 1, "tipo": "Desejos", "valor": 5, "meta_id": m})
        self.assertIsNone(l["meta_id"])

    def test_excluir_pessoa_apaga_tudo(self):
        self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                    {"ano": 2026, "mes": 1, "tipo": "Renda", "valor": 5})
        self.chamar("DELETE", f"/api/pessoas/{self.pid}")
        for t in ("lancamentos", "categorias", "config", "meses"):
            self.assertEqual(self.con.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0], 0)

    def test_backup_ida_e_volta(self):
        self.chamar("POST", f"/api/p/{self.pid}/fixas",
                    {"descricao": "S", "tipo": "Renda", "valor": 10})
        self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                    {"ano": 2026, "mes": 1, "tipo": "Renda", "valor": 5})
        dump = json.loads(json.dumps(backup.exportar(self.con)))
        self.chamar("DELETE", f"/api/pessoas/{self.pid}")
        self.chamar("POST", "/api/restaurar", dump)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM lancamentos").fetchone()[0], 2)
        self.assertEqual(self.con.execute("SELECT nome FROM pessoas").fetchone()[0], "Teste")
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", "/api/restaurar", {"x": 1})


class TestServidorHttp(BaseTest):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.caminho = Path(cls.tmp.name) / "gestao.db"
        db.conectar(cls.caminho).close()
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.criar_handler(cls.caminho))
        cls.porta = cls.httpd.server_address[1]
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.tmp.cleanup()

    def req(self, metodo, caminho, corpo=None, headers=None):
        h = {"Content-Type": "application/json"}
        h.update(headers or {})
        r = urllib.request.Request(f"http://127.0.0.1:{self.porta}{caminho}", method=metodo,
                                   data=json.dumps(corpo).encode() if corpo is not None else None,
                                   headers=h)
        try:
            with urllib.request.urlopen(r) as resp:
                return resp.status, json.loads(resp.read() or b"null") if resp.headers["Content-Type"].startswith("application/json") else resp.read()
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"{}")

    def test_pagina_inicial_e_api(self):
        s, corpo = self.req("GET", "/")
        self.assertEqual(s, 200)
        self.assertIn(b"<html", corpo.lower())
        s, est = self.req("GET", "/api/estado")
        self.assertEqual(s, 200)
        self.assertIn("pessoas", est)

    def test_escrita_exige_cabecalho_do_app(self):
        s, _ = self.req("POST", "/api/pessoas", {"nome": "X"})
        self.assertEqual(s, 403)
        s, p = self.req("POST", "/api/pessoas", {"nome": "X"}, {"X-Gestao-App": "1"})
        self.assertEqual(s, 200)
        self.assertEqual(p["nome"], "X")

    def test_rejeita_host_externo_e_origem_externa(self):
        s, _ = self.req("GET", "/api/estado", headers={"Host": "evil.example.com"})
        self.assertEqual(s, 403)
        s, _ = self.req("GET", "/api/estado", headers={"Origin": "https://evil.example.com"})
        self.assertEqual(s, 403)

    def test_nao_sai_da_pasta_web(self):
        s, corpo = self.req("GET", "/..%2f..%2fgestao%2fdb.py")
        self.assertNotIn(b"ESQUEMA", corpo if isinstance(corpo, bytes) else b"")
