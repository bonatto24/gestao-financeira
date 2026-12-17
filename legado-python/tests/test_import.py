"""Importação de planilhas .xlsx — usa uma planilha sintética montada aqui mesmo."""
import io
import unittest

from gestao import calc, db

try:
    import openpyxl
except ImportError:  # pragma: no cover
    openpyxl = None

from gestao import importar_xlsx


def planilha_minima(texto_no_valor: bool = False, aba_jan_2027: bool = False) -> bytes:
    wb = openpyxl.Workbook()
    wb.active.title = "📑 Como Usar"
    ws = wb.active
    ws["C9"], ws["E9"], ws["G9"] = 0.3, 0.5, 0.2

    cats = wb.create_sheet("🏷️ Categories")
    cats["C7"], cats["D7"] = "🏠 Moradia", "Aluguel e contas"
    cats["C8"], cats["D8"] = "🛒 Mercado", "Compras do mês"

    fx = wb.create_sheet("💰 Despesas Fixas")
    for r, (desc, dia, tipo, valor, cat, forma) in enumerate([
            ("Salário", 5, "Renda", 3000, "Receita", "Pix"),
            ("Aluguel", 8, "Necessidades", 1000, "🏠 Moradia", "Pix")], start=10):
        fx.cell(r, 2, desc); fx.cell(r, 3, dia); fx.cell(r, 4, tipo)
        fx.cell(r, 5, valor); fx.cell(r, 6, cat); fx.cell(r, 7, forma)

    ct = wb.create_sheet("💳 Cartões")
    ct["E9"], ct["E11"], ct["E13"] = "Banco X", 5000, 10

    nov = wb.create_sheet("Nov")
    # linhas fixas ligadas às entradas fixas (slot 0 e 1)
    for r, (desc, dia, tipo, valor, cat, forma) in zip((37, 38), [
            ("Salário", 5, "Renda", 3000, "Receita", "Pix"),
            ("Aluguel", 8, "Necessidades", 1000, "🏠 Moradia", "Pix")]):
        nov.cell(r, 3, desc); nov.cell(r, 4, dia); nov.cell(r, 5, tipo); nov.cell(r, 6, valor)
        nov.cell(r, 7, cat); nov.cell(r, 8, forma); nov.cell(r, 9, True)
    # variável no cartão (valor possivelmente digitado como texto)
    nov.cell(60, 3, "Mercado"); nov.cell(60, 4, 12); nov.cell(60, 5, "Necessidades")
    nov.cell(60, 6, "R$200,00" if texto_no_valor else 200)
    nov.cell(60, 7, "🛒 Mercado"); nov.cell(60, 8, "Cartão 01"); nov.cell(60, 9, True)
    # parcela: TV 3x de 200, "Parcela Atual" 0 = primeira (convenção da planilha)
    for c, v in zip(range(12, 19), ["TV", 2, "Cartão 01", 600, "3", "0", 200]):
        nov.cell(37, c, v)
    nov["U20"], nov["U21"], nov["U22"], nov["U23"], nov["U24"] = 3000, 200, 1000 + (0 if texto_no_valor else 200), 0, 0

    if aba_jan_2027:
        j = wb.create_sheet("Jan_2027")
        j.cell(60, 3, "Café"); j.cell(60, 5, "Desejos"); j.cell(60, 6, 30); j.cell(60, 9, True)
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


@unittest.skipIf(openpyxl is None, "openpyxl não instalado")
class ImportarPlanilha(unittest.TestCase):
    def setUp(self):
        self.con = db.conectar(":memory:")

    def tearDown(self):
        self.con.close()

    def test_importa_e_confere_com_a_planilha(self):
        rel = importar_xlsx.importar_bytes(self.con, planilha_minima(), "Ana", 2026)
        self.assertEqual(rel["pessoa"], "Ana")
        self.assertEqual(rel["contagens"]["entradas_fixas"], 2)
        self.assertEqual(rel["contagens"]["lancamentos_fixos"], 2)
        self.assertEqual(rel["contagens"]["lancamentos_variaveis"], 1)
        self.assertEqual(rel["contagens"]["cartoes"], 1)
        self.assertEqual(rel["contagens"]["parcelamentos"], 1)
        (mes,) = rel["conferencia"]
        self.assertEqual((mes["ano"], mes["mes"]), (2026, 11))
        self.assertTrue(mes["ok"], mes["diferencas"])
        self.assertEqual(mes["app"]["parcelas"], 200)

    def test_config_e_categorias_vem_da_planilha(self):
        importar_xlsx.importar_bytes(self.con, planilha_minima(), "Ana", 2026)
        cfg = self.con.execute("SELECT * FROM config").fetchone()
        self.assertEqual((cfg["pct_necessidades"], cfg["pct_desejos"], cfg["pct_poupanca"]), (50, 20, 30))
        nomes = {r["nome"] for r in self.con.execute("SELECT nome FROM categorias")}
        self.assertIn("Moradia", nomes)
        self.assertIn("Receita", nomes)  # usada nos lançamentos, criada automaticamente

    def test_parcelas_continuam_nos_meses_seguintes(self):
        rel = importar_xlsx.importar_bytes(self.con, planilha_minima(), "Ana", 2026)
        pid = rel["pessoa_id"]
        dez = calc.parcelas_do_mes(self.con, pid, 2026, 12)
        jan = calc.parcelas_do_mes(self.con, pid, 2027, 1)
        fev = calc.parcelas_do_mes(self.con, pid, 2027, 2)
        self.assertEqual([p["parcela_atual"] for p in dez], [2])
        self.assertEqual([p["parcela_atual"] for p in jan], [3])
        self.assertEqual(fev, [])

    def test_valor_digitado_como_texto_gera_aviso(self):
        rel = importar_xlsx.importar_bytes(self.con, planilha_minima(texto_no_valor=True), "Ana", 2026)
        self.assertTrue(any("digitado como texto" in a for a in rel["avisos"]))
        # a planilha ignorava o texto; o app soma como número, então a conferência aponta a diferença
        (mes,) = rel["conferencia"]
        self.assertEqual(mes["diferencas"].get("necessidades"), 200)

    def test_aba_com_ano_no_nome(self):
        rel = importar_xlsx.importar_bytes(self.con, planilha_minima(aba_jan_2027=True), "Ana", 2026)
        self.assertEqual([(c["ano"], c["mes"]) for c in rel["conferencia"]], [(2026, 11), (2027, 1)])

    def test_nome_repetido_e_arquivo_invalido(self):
        importar_xlsx.importar_bytes(self.con, planilha_minima(), "Ana", 2026)
        with self.assertRaises(importar_xlsx.ErroImportacao):
            importar_xlsx.importar_bytes(self.con, planilha_minima(), "ana", 2026)
        with self.assertRaises(importar_xlsx.ErroImportacao):
            importar_xlsx.importar_bytes(self.con, b"isto nao e um xlsx", "Bia", 2026)
        # nada foi criado para o arquivo inválido
        self.assertIsNone(self.con.execute("SELECT 1 FROM pessoas WHERE nome='Bia'").fetchone())


if __name__ == "__main__":
    unittest.main()
