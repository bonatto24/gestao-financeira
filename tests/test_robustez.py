"""Robustez: nenhuma rota pode quebrar (erro 500) com ids inexistentes ou corpos mal formados."""
import re

from gestao import api, invest, mercado
from .base import BaseTest

CORPOS_RUINS = [None, {}, {"x": 1}, [], "texto", {"valor": "abc"}, {"valor": None}, {"valor": -5},
                {"valor": 1e30}, {"nome": 123}, {"nome": ""}, {"nome": "x" * 5000}, {"itens": "x"},
                {"itens": [None]}, {"itens": [{"valor": "x"}]}, {"ano": "x", "mes": "y"}, {"quantidade": "1,2,3"},
                {"ticker": None}, {"classe_id": "x"}, {"data": 20260101}, {"precos": "x"}, {"precos": [1, 2]},
                {"orcamento": "abc"}, {"incluir": "talvez"}]


def caminho_de(rx: re.Pattern, pessoa: str, outro: str, nome="lancamentos") -> str:
    p = rx.pattern.strip("^$")
    p = p.replace(r"(\d{4})", "2026").replace(r"(\d{1,2})", "12")
    p = p.replace(r"(\d+)", pessoa, 1).replace(r"(\d+)", outro).replace(r"(\w+)", nome)
    return p.replace("\\", "")


class TestRobustez(BaseTest):
    def varrer(self, pessoa, outro, nomes):
        problemas = []
        for metodo, rx, _ in api.ROTAS:
            for nome in (nomes if r"(\w+)" in rx.pattern else [nomes[0]]):
                caminho = caminho_de(rx, str(pessoa), str(outro), nome)
                for corpo in CORPOS_RUINS:
                    for query in ({}, {"ano": "x", "mes": "99", "aporte": "abc", "anos": "-3", "q": "%"}):
                        try:
                            api.despachar(api.Req(self.con, metodo, caminho, query, corpo))
                        except api.ErroApi:
                            pass
                        except Exception as e:                      # qualquer outra coisa viraria erro 500
                            problemas.append(f"{metodo} {caminho} {str(corpo)[:40]} -> {type(e).__name__}: {str(e)[:70]}")
                        finally:
                            self.con.rollback()
        return sorted(set(problemas))

    def test_ids_inexistentes(self):
        self.assertEqual(self.varrer(99999, 99999, ["lancamentos", "invest_ativos", "mercado_itens"]), [])

    def test_pessoa_valida_com_corpos_ruins(self):
        invest.garantir_invest(self.con, self.pid)
        mercado.garantir_mercado(self.con, self.pid)
        recursos = sorted(api.RECURSOS)
        problemas = self.varrer(self.pid, 99999, recursos)
        self.assertEqual(problemas, [], "\n".join(problemas[:30]))

    def test_pessoa_valida_com_registros_existentes(self):
        """Mesma varredura, mas com ids que existem (PUT/DELETE de verdade com corpo ruim)."""
        invest.garantir_invest(self.con, self.pid)
        mercado.garantir_mercado(self.con, self.pid)
        mercado.registrar_compra(self.con, self.pid, {"data": "2026-12-10", "loja": "L", "itens": [
            {"nome": "Arroz", "valor": 10, "categoria": "Mercearia"}]}, hoje=self.hoje)
        classe = self.con.execute("SELECT id FROM invest_classes WHERE pessoa_id=?", (self.pid,)).fetchone()["id"]
        self.chamar("POST", f"/api/p/{self.pid}/invest_ativos", {"classe_id": classe, "ticker": "AAAA3"})
        problemas = []
        for metodo, rx, _ in api.ROTAS:
            if metodo not in ("PUT", "POST"):
                continue
            for nome in (sorted(api.RECURSOS) if r"(\w+)" in rx.pattern else ["lancamentos"]):
                caminho = caminho_de(rx, str(self.pid), "1", nome)
                for corpo in CORPOS_RUINS:
                    try:
                        api.despachar(api.Req(self.con, metodo, caminho, {}, corpo))
                    except api.ErroApi:
                        pass
                    except Exception as e:
                        problemas.append(f"{metodo} {caminho} {str(corpo)[:40]} -> {type(e).__name__}: {str(e)[:70]}")
                    finally:
                        self.con.rollback()
        problemas = sorted(set(problemas))
        self.assertEqual(problemas, [], "\n".join(problemas[:30]))
