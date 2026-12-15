import datetime as dt
import unittest

from gestao import api, calc, db, seed


class BaseTest(unittest.TestCase):
    def setUp(self):
        self.con = db.conectar(":memory:")
        self.pid = seed.criar_pessoa(self.con, "Teste")
        self.hoje = dt.date(2026, 12, 15)

    def tearDown(self):
        self.con.close()

    def chamar(self, metodo, caminho, corpo=None, query=None):
        return api.despachar(api.Req(self.con, metodo, caminho, query or {}, corpo))

    def cat(self, nome):
        return self.con.execute(
            "SELECT id FROM categorias WHERE pessoa_id=? AND nome=?", (self.pid, nome)).fetchone()["id"]
