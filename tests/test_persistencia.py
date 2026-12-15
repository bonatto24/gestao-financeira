"""Persistência local: migração de banco antigo, reabrir o arquivo, backup diário e backup JSON."""
import datetime as dt
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from gestao import api, backup, db, invest, mercado, seed
from .base import BaseTest


def popular(t: BaseTest):
    """Um pouco de tudo: painel, investimentos e mercado."""
    t.chamar("POST", f"/api/p/{t.pid}/lancamentos",
             {"ano": 2026, "mes": 12, "dia": 2, "tipo": "Renda", "descricao": "Salário", "valor": 5000})
    cartao = t.chamar("POST", f"/api/p/{t.pid}/cartoes", {"nome": "Roxinho"})["id"]
    invest.garantir_invest(t.con, t.pid)
    classe = t.con.execute("SELECT id FROM invest_classes WHERE pessoa_id=? AND chave='acoes'", (t.pid,)).fetchone()["id"]
    t.chamar("POST", f"/api/p/{t.pid}/invest_ativos",
             {"classe_id": classe, "ticker": "AAAA3", "nota": 9, "quantidade": 10, "preco_atual": 20})
    invest.registrar_op(t.con, t.pid, {"ticker": "AAAA3", "tipo": "compra", "data": "2026-12-01",
                                       "quantidade": 10, "preco": 20, "aplicar": False}, hoje=t.hoje)
    t.chamar("PUT", f"/api/p/{t.pid}/invest/config", {"aporte": 1000})
    mercado.garantir_mercado(t.con, t.pid)
    r = mercado.registrar_compra(t.con, t.pid, {
        "data": "2026-12-10", "loja": "Zaffari",
        "itens": [{"nome": "Arroz", "valor": 20, "qtd": 5, "unidade": "kg", "categoria": "Mercearia"},
                  {"nome": "Shampoo", "valor": 15, "categoria": "Higiene pessoal"}]}, hoje=t.hoje)
    return cartao, r


def fotografia(con) -> dict:
    return {t: sorted(json.dumps(dict(r), sort_keys=True, default=str) for r in con.execute(f"SELECT * FROM {t}"))
            for t in backup.TABELAS}


class TestBackupJson(BaseTest):
    def test_ida_e_volta_com_investimentos_e_mercado(self):
        popular(self)
        antes = fotografia(self.con)
        dump = json.loads(json.dumps(backup.exportar(self.con)))      # tem que sobreviver ao JSON
        self.assertEqual(dump["formato"], backup.FORMATO)
        for t in ("invest_ativos", "invest_ops", "mercado_itens", "mercado_produtos"):
            self.assertTrue(dump["tabelas"][t], t)
        self.chamar("DELETE", f"/api/pessoas/{self.pid}")
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens").fetchone()[0], 0)
        self.chamar("POST", "/api/restaurar", dump)
        self.assertEqual(fotografia(self.con), antes)

    def test_depois_de_restaurar_o_banco_esta_integro_e_funcional(self):
        _, compra = popular(self)
        dump = json.loads(json.dumps(backup.exportar(self.con)))
        self.chamar("POST", "/api/restaurar", dump)
        self.assertEqual(self.con.execute("PRAGMA foreign_key_check").fetchall(), [])
        # o lançamento continua ligado aos itens e a soma continua valendo
        self.assertEqual(mercado.itens_do_lancamento(self.con, self.pid, compra["lancamento_id"])["total"], 35)
        self.assertEqual(invest.resumo(self.con, self.pid, self.hoje)["totais"]["patrimonio"], 200)
        # e dá para continuar usando (ids novos não colidem com os restaurados)
        novo = mercado.registrar_compra(self.con, self.pid, {
            "data": "2026-12-11", "loja": "Zaffari",
            "itens": [{"nome": "Feijão", "valor": 8, "categoria": "Mercearia"}]}, hoje=self.hoje)
        self.assertEqual(novo["total"], 8)

    def test_backup_antigo_sem_investimentos_ainda_restaura(self):
        popular(self)
        dump = json.loads(json.dumps(backup.exportar(self.con)))
        dump["versao"] = 1
        for t in [t for t in dump["tabelas"] if t.startswith(("invest_", "mercado_"))]:
            del dump["tabelas"][t]
        # categorias de backups antigos não tinham a coluna "itens"
        for c in dump["tabelas"]["categorias"]:
            c.pop("itens", None)
        self.chamar("POST", "/api/restaurar", dump)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM lancamentos").fetchone()[0] > 0, True)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM invest_ativos").fetchone()[0], 0)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM categorias WHERE itens=0").fetchone()[0] > 0, True)

    def test_colunas_desconhecidas_sao_ignoradas(self):
        dump = json.loads(json.dumps(backup.exportar(self.con)))
        dump["tabelas"]["pessoas"][0]["campo_do_futuro"] = 1
        self.chamar("POST", "/api/restaurar", dump)
        self.assertEqual(self.con.execute("SELECT nome FROM pessoas").fetchone()[0], "Teste")

    def test_backup_corrompido_nao_apaga_nada(self):
        popular(self)
        antes = fotografia(self.con)
        dump = json.loads(json.dumps(backup.exportar(self.con)))
        dump["tabelas"]["invest_ativos"][0]["pessoa_id"] = None            # viola NOT NULL no meio da restauração
        with self.assertRaises(Exception):
            backup.restaurar(self.con, dump)
        self.assertEqual(fotografia(self.con), antes)                      # tudo voltou ao que era

    def test_arquivo_que_nao_e_backup(self):
        for lixo in ({}, {"formato": "outro", "tabelas": {}}, {"formato": backup.FORMATO}):
            with self.assertRaises(api.ErroApi):
                self.chamar("POST", "/api/restaurar", lixo)

    def test_rota_de_backup(self):
        popular(self)
        dump = self.chamar("GET", "/api/backup")
        self.assertEqual(len(dump["tabelas"]["pessoas"]), 1)
        json.dumps(dump)


class TestArquivoEmDisco(unittest.TestCase):
    def test_dados_continuam_la_depois_de_fechar_e_reabrir(self):
        with tempfile.TemporaryDirectory() as pasta:
            caminho = Path(pasta) / "dados" / "gestao.db"
            con = db.conectar(caminho)
            pid = seed.criar_pessoa(con, "Ana")
            api.despachar(api.Req(con, "POST", f"/api/p/{pid}/lancamentos", {}, {
                "ano": 2026, "mes": 12, "tipo": "Renda", "valor": 123.45, "descricao": "Teste"}))
            con.close()
            con = db.conectar(caminho)
            self.assertEqual(con.execute("SELECT nome FROM pessoas").fetchone()[0], "Ana")
            self.assertEqual(con.execute("SELECT valor FROM lancamentos").fetchone()[0], 123.45)
            self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], db.VERSAO_ESQUEMA)
            con.close()

    def test_banco_antigo_v1_e_atualizado_sem_perder_nada(self):
        with tempfile.TemporaryDirectory() as pasta:
            caminho = Path(pasta) / "gestao.db"
            antigo = sqlite3.connect(caminho)
            antigo.executescript(db.ESQUEMA)                  # o esquema da primeira versão do programa
            antigo.execute("PRAGMA user_version = 1")
            antigo.execute("INSERT INTO pessoas (nome) VALUES ('Geni')")
            antigo.execute("INSERT INTO categorias (pessoa_id, nome, emoji, ordem) "
                           "VALUES (1, 'Mercado', '🛒', 0)")
            antigo.execute("INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor, categoria_id) "
                           "VALUES (1, 2026, 1, 5, 'Compra', 'Necessidades', 99.9, 1)")
            antigo.commit()
            antigo.close()
            con = db.conectar(caminho)
            self.assertEqual(con.execute("SELECT valor FROM lancamentos").fetchone()[0], 99.9)
            self.assertEqual(con.execute("SELECT itens FROM categorias WHERE nome='Mercado'").fetchone()[0], 1)
            tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            for t in ("invest_ativos", "invest_ops", "mercado_itens", "mercado_produtos", "mercado_lista"):
                self.assertIn(t, tabelas)
            # e já funciona para a pessoa que veio do banco antigo
            self.assertEqual(invest.resumo(con, 1, dt.date(2026, 12, 15))["totais"]["patrimonio"], 0)
            mercado.garantir_mercado(con, 1)
            con.close()
            self.assertEqual(sqlite3.connect(caminho).execute("PRAGMA user_version").fetchone()[0],
                             db.VERSAO_ESQUEMA)

    def test_migracao_pode_rodar_duas_vezes(self):
        con = db.conectar(":memory:")
        db.migrar(con)
        db.migrar(con)
        self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], db.VERSAO_ESQUEMA)

    def test_backup_diario_cria_uma_vez_e_guarda_so_os_ultimos(self):
        with tempfile.TemporaryDirectory() as pasta:
            caminho = Path(pasta) / "gestao.db"
            con = db.conectar(caminho)
            seed.criar_pessoa(con, "Ana")
            con.close()
            primeiro = db.backup_diario(caminho, manter=3)
            self.assertTrue(primeiro and primeiro.exists())
            self.assertIsNone(db.backup_diario(caminho, manter=3))          # no mesmo dia não repete
            pasta_b = caminho.parent / "backups"
            for d in ("2026-01-01", "2026-01-02", "2026-01-03", "2026-01-04"):
                (pasta_b / f"gestao-{d}.db").write_bytes(b"x")
            db.backup_diario(caminho, manter=3)                              # só limpa quando faz um novo
            (pasta_b / f"gestao-{dt.date.today().isoformat()}.db").unlink()
            db.backup_diario(caminho, manter=3)
            self.assertLessEqual(len(list(pasta_b.glob("gestao-*.db"))), 3)
            # o backup é um banco SQLite de verdade
            copia = sqlite3.connect(primeiro)
            self.assertEqual(copia.execute("SELECT nome FROM pessoas").fetchone()[0], "Ana")


class TestIsolamentoEntrePessoas(BaseTest):
    def test_excluir_pessoa_leva_investimentos_e_mercado_junto_e_preserva_a_outra(self):
        popular(self)
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        mercado.registrar_compra(self.con, outra, {
            "data": "2026-12-10", "loja": "X",
            "itens": [{"nome": "Pão", "valor": 5, "categoria": "Padaria"}]}, hoje=self.hoje)
        self.chamar("DELETE", f"/api/pessoas/{self.pid}")
        for t in ("invest_ativos", "invest_ops", "invest_classes", "invest_config", "mercado_itens",
                  "mercado_produtos", "mercado_categorias", "mercado_lista", "mercado_apelidos"):
            n = self.con.execute(f"SELECT COUNT(*) FROM {t} WHERE pessoa_id=?", (self.pid,)).fetchone()[0]
            self.assertEqual(n, 0, t)
        self.assertEqual(mercado.resumo_mes(self.con, outra, 2026, 12)["total"], 5)
        self.assertEqual(self.con.execute("PRAGMA foreign_key_check").fetchall(), [])


if __name__ == "__main__":
    unittest.main()
