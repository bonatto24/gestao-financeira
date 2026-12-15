"""Mercado: produtos, itens ligados a lançamentos, compras, resumos, preços e lista de compras."""
import datetime as dt

from gestao import api, mercado
from .base import BaseTest


class MercadoBase(BaseTest):
    def setUp(self):
        super().setUp()
        mercado.garantir_mercado(self.con, self.pid)

    def compra(self, itens, data="2026-12-10", loja="Zaffari", **extra):
        return mercado.registrar_compra(
            self.con, self.pid, {"data": data, "loja": loja, "itens": itens, **extra}, hoje=self.hoje)

    def item(self, nome="Arroz", valor=10, qtd=1, unidade="un", categoria="Mercearia", **extra):
        return {"nome": nome, "valor": valor, "qtd": qtd, "unidade": unidade, "categoria": categoria, **extra}

    def lancamento(self, lid):
        return self.con.execute("SELECT * FROM lancamentos WHERE id=?", (lid,)).fetchone()

    def produto(self, nome):
        return self.con.execute("SELECT * FROM mercado_produtos WHERE pessoa_id=? AND nome=?",
                                (self.pid, nome)).fetchone()


class TestPreparo(MercadoBase):
    def test_categorias_de_produto_padrao(self):
        nomes = {r["nome"] for r in self.con.execute(
            "SELECT nome FROM mercado_categorias WHERE pessoa_id=?", (self.pid,))}
        for esperado in ("Mercearia", "Hortifruti", "Carnes", "Higiene pessoal", "Beleza", "Saúde", "Pet", "Outros"):
            self.assertIn(esperado, nomes)

    def test_so_a_categoria_mercado_aceita_itens(self):
        marcadas = [r["nome"] for r in self.con.execute(
            "SELECT nome FROM categorias WHERE pessoa_id=? AND itens=1", (self.pid,))]
        self.assertEqual(marcadas, ["Mercado"])

    def test_garantir_e_idempotente(self):
        mercado.garantir_mercado(self.con, self.pid)
        n = self.con.execute("SELECT COUNT(*) FROM mercado_categorias WHERE pessoa_id=?", (self.pid,)).fetchone()[0]
        self.assertEqual(n, 14)

    def test_orcamento(self):
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 0)
        mercado.atualizar_config(self.con, self.pid, "2.500,00")
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 2500)
        mercado.atualizar_config(self.con, self.pid, "R$ 1.234,56")
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 1234.56)
        mercado.atualizar_config(self.con, self.pid, 800.5)
        self.assertEqual(mercado.obter_config(self.con, self.pid)["orcamento"], 800.5)
        with self.assertRaises(mercado.ErroMercado):
            mercado.atualizar_config(self.con, self.pid, -5)


class TestProdutos(MercadoBase):
    def test_criar_produto_e_validar(self):
        pid = mercado.criar_produto(self.con, self.pid, "Leite integral", "Laticínios e frios", "L")
        self.assertEqual(self.produto("Leite integral")["id"], pid)
        with self.assertRaises(mercado.ErroMercado):
            mercado.criar_produto(self.con, self.pid, "leite  integral", "Laticínios e frios")   # mesmo nome
        with self.assertRaises(mercado.ErroMercado):
            mercado.criar_produto(self.con, self.pid, "Outro", "Mercearia", "caixa")             # unidade inválida
        with self.assertRaises(mercado.ErroMercado):
            mercado.criar_produto(self.con, self.pid, "", "Mercearia")

    def test_identificar_nome_exato_e_tamanho(self):
        pid = mercado.criar_produto(self.con, self.pid, "Leite condensado", "Laticínios e frios")
        r = mercado.identificar(self.con, self.pid, "LEITE CONDENSADO 395g")
        self.assertEqual(r["produto_id"], pid)
        self.assertIn("395", r["tamanho"])
        self.assertEqual(r["categoria"], "Laticínios e frios")

    def test_marca_desconhecida_vira_sugestao_e_depois_e_lembrada(self):
        pid = mercado.criar_produto(self.con, self.pid, "Leite condensado", "Laticínios e frios")
        r = mercado.identificar(self.con, self.pid, "Leite condensado Italac 395g")
        self.assertIsNone(r["produto_id"])                                      # não adivinha sozinho…
        self.assertIn(pid, [s["produto_id"] for s in r["sugestoes"]])           # …mas sugere
        # ao escolher o produto certo, o nome digitado (e a marca) ficam lembrados
        mercado.adicionar_item(self.con, self.pid, {"produto_id": pid, "nome": "Leite condensado Italac 395g",
                                                    "marca": "Italac", "valor": 5}, hoje=self.hoje)
        r = mercado.identificar(self.con, self.pid, "Leite condensado Italac 395g")
        self.assertEqual((r["produto_id"], r["marca"]), (pid, "Italac"))
        # e a marca aprendida vale para outros produtos da pessoa
        arroz = mercado.criar_produto(self.con, self.pid, "Arroz", "Mercearia")
        self.assertEqual(mercado.identificar(self.con, self.pid, "arroz")["produto_id"], arroz)

    def test_erro_de_digitacao_leve_e_reconhecido(self):
        pid = mercado.criar_produto(self.con, self.pid, "Leite condensado", "Laticínios e frios")
        self.assertEqual(mercado.identificar(self.con, self.pid, "leite condesado")["produto_id"], pid)

    def test_identificar_desconhecido(self):
        r = mercado.identificar(self.con, self.pid, "produto que nunca vi")
        self.assertIsNone(r["produto_id"])

    def test_editar_produto_renomeia_e_valida(self):
        pid = mercado.criar_produto(self.con, self.pid, "Arroz", "Mercearia")
        mercado.criar_produto(self.con, self.pid, "Feijão", "Mercearia")
        p = mercado.editar_produto(self.con, self.pid, pid, {"nome": "Arroz branco", "unidade": "kg"})
        self.assertEqual((p["nome"], p["unidade"]), ("Arroz branco", "kg"))
        with self.assertRaises(mercado.ErroMercado):
            mercado.editar_produto(self.con, self.pid, pid, {"nome": "feijão"})
        with self.assertRaises(mercado.ErroMercado):
            mercado.editar_produto(self.con, self.pid, pid, {"unidade": "xx"})

    def test_excluir_produto_com_compras_e_recusado(self):
        self.compra([self.item("Arroz")])
        with self.assertRaises(mercado.ErroMercado):
            mercado.excluir_produto(self.con, self.pid, self.produto("Arroz")["id"])
        livre = mercado.criar_produto(self.con, self.pid, "Sem uso", "Outros")
        mercado.excluir_produto(self.con, self.pid, livre)
        self.assertIsNone(self.produto("Sem uso"))

    def test_unificar_move_compras_e_apelidos(self):
        a = mercado.criar_produto(self.con, self.pid, "Cebola", "Hortifruti")
        b = mercado.criar_produto(self.con, self.pid, "Cebola branca", "Hortifruti")
        self.compra([{"produto_id": a, "valor": 5, "qtd": 1, "unidade": "kg", "nome": "CEBOLA"}])
        self.compra([{"produto_id": b, "valor": 6, "qtd": 1, "unidade": "kg", "nome": "CEBOLA BR"}], data="2026-12-11")
        mercado.unificar(self.con, self.pid, a, b)
        self.assertIsNone(self.produto("Cebola"))
        n = self.con.execute("SELECT COUNT(*) FROM mercado_itens WHERE produto_id=?", (b,)).fetchone()[0]
        self.assertEqual(n, 2)
        self.assertEqual(mercado.identificar(self.con, self.pid, "CEBOLA")["produto_id"], b)
        with self.assertRaises(mercado.ErroMercado):
            mercado.unificar(self.con, self.pid, b, b)


class TestItensELancamentos(MercadoBase):
    def test_compra_cria_lancamento_com_a_soma_dos_itens(self):
        r = self.compra([self.item("Arroz", 20), self.item("Feijão", 8.5)], forma="pix")
        self.assertEqual(r["total"], 28.5)
        l = self.lancamento(r["lancamento_id"])
        self.assertEqual(l["valor"], 28.5)
        self.assertEqual(l["descricao"], "Mercado Zaffari")
        self.assertEqual((l["ano"], l["mes"], l["dia"]), (2026, 12, 10))
        self.assertEqual(l["pago"], 1)                                    # data já passou
        cat = self.con.execute("SELECT nome FROM categorias WHERE id=?", (l["categoria_id"],)).fetchone()["nome"]
        self.assertEqual(cat, "Mercado")

    def test_compra_futura_nasce_nao_paga(self):
        r = self.compra([self.item("Arroz", 20)], data="2026-12-28")
        self.assertEqual(self.lancamento(r["lancamento_id"])["pago"], 0)

    def test_compra_no_cartao(self):
        cartao = self.chamar("POST", f"/api/p/{self.pid}/cartoes", {"nome": "C1"})["id"]
        r = self.compra([self.item("Arroz", 20)], forma="cartao", cartao_id=cartao)
        l = self.lancamento(r["lancamento_id"])
        self.assertEqual((l["forma"], l["cartao_id"]), ("cartao", cartao))

    def test_vincular_soma_ao_lancamento_existente(self):
        r1 = self.compra([self.item("Arroz", 20)])
        r2 = self.compra([self.item("Feijão", 5)], lancamento="vincular", lancamento_id=r1["lancamento_id"])
        self.assertEqual(r2["lancamento_id"], r1["lancamento_id"])
        self.assertEqual(self.lancamento(r1["lancamento_id"])["valor"], 25)

    def test_modo_nenhum_nao_cria_lancamento(self):
        r = self.compra([self.item("Arroz", 20)], lancamento="nenhum")
        self.assertIsNone(r["lancamento_id"])
        n = self.con.execute("SELECT COUNT(*) FROM lancamentos WHERE descricao LIKE 'Mercado%'").fetchone()[0]
        self.assertEqual(n, 0)

    def test_categoria_que_nao_aceita_itens_e_recusada(self):
        with self.assertRaises(mercado.ErroMercado):
            self.compra([self.item()], categoria_id=self.cat("Lazer"))
        # e nada foi gravado
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens").fetchone()[0], 0)

    def test_compra_atomica_se_um_item_falha(self):
        antes = self.con.execute("SELECT COUNT(*) FROM lancamentos").fetchone()[0]
        with self.assertRaises(mercado.ErroMercado):
            self.compra([self.item("Arroz", 10), {"nome": "Sem valor", "categoria": "Outros", "valor": -1}])
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM mercado_itens").fetchone()[0], 0)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM lancamentos").fetchone()[0], antes)

    def test_produto_novo_exige_categoria(self):
        with self.assertRaises(mercado.ErroMercado):
            mercado.adicionar_item(self.con, self.pid, {"nome": "Coisa nova", "valor": 3}, hoje=self.hoje)

    def test_item_calcula_preco_unitario(self):
        r = self.compra([self.item("Carne", 50, qtd=2.5, unidade="kg")])
        self.assertEqual(r["itens"][0]["preco_unit"], 20)

    def test_valor_do_item_em_formato_brasileiro(self):
        r = self.compra([self.item("Carne", "1.234,56", qtd="2,5", unidade="kg")])
        self.assertEqual(r["itens"][0]["valor"], 1234.56)
        self.assertEqual(r["itens"][0]["qtd"], 2.5)

    def test_valida_item(self):
        for ruim in ({"valor": "abc"}, {"valor": -2}, {"qtd": 0}, {"unidade": "xx"}):
            with self.assertRaises(mercado.ErroMercado, msg=str(ruim)):
                mercado.adicionar_item(self.con, self.pid, self.item() | ruim, hoje=self.hoje)
        with self.assertRaises(mercado.ErroMercado):
            mercado.adicionar_item(self.con, self.pid, self.item() | {"data": "2026-02-30"}, hoje=self.hoje)

    def test_editar_e_excluir_item_recalcula_o_lancamento(self):
        r = self.compra([self.item("Arroz", 20), self.item("Feijão", 8)])
        lid = r["lancamento_id"]
        arroz = next(i for i in r["itens"] if i["produto"] == "Arroz")
        mercado.editar_item(self.con, self.pid, arroz["id"], {"valor": 25})
        self.assertEqual(self.lancamento(lid)["valor"], 33)
        mercado.excluir_item(self.con, self.pid, arroz["id"])
        self.assertEqual(self.lancamento(lid)["valor"], 8)

    def test_mover_item_entre_lancamentos_recalcula_os_dois(self):
        a = self.compra([self.item("Arroz", 20), self.item("Feijão", 8)])
        b = self.compra([self.item("Café", 12)], data="2026-12-11")
        feijao = next(i for i in a["itens"] if i["produto"] == "Feijão")
        mercado.editar_item(self.con, self.pid, feijao["id"], {"lancamento_id": b["lancamento_id"]})
        self.assertEqual(self.lancamento(a["lancamento_id"])["valor"], 20)
        self.assertEqual(self.lancamento(b["lancamento_id"])["valor"], 20)

    def test_nao_deixa_editar_valor_do_lancamento_com_itens(self):
        r = self.compra([self.item("Arroz", 20)])
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{r['lancamento_id']}", {"valor": 99})
        # outros campos continuam editáveis
        l = self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{r['lancamento_id']}", {"pago": False, "dia": 12})
        self.assertEqual((l["pago"], l["dia"], l["valor"]), (0, 12, 20))
        # mandar o mesmo valor não é uma alteração
        self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{r['lancamento_id']}", {"valor": 20})

    def test_lancamento_sem_itens_continua_editavel(self):
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 12, "dia": 3, "tipo": "Necessidades", "valor": 50,
                         "categoria_id": self.cat("Mercado")})
        n = self.chamar("PUT", f"/api/p/{self.pid}/lancamentos/{l['id']}", {"valor": 70})
        self.assertEqual(n["valor"], 70)

    def test_adicionar_item_a_lancamento_existente(self):
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 12, "dia": 3, "tipo": "Necessidades", "valor": 50,
                         "categoria_id": self.cat("Mercado")})
        mercado.adicionar_item(self.con, self.pid, self.item("Arroz", 12) | {"lancamento_id": l["id"]}, hoje=self.hoje)
        mercado.adicionar_item(self.con, self.pid, self.item("Feijão", 8) | {"lancamento_id": l["id"]}, hoje=self.hoje)
        self.assertEqual(self.lancamento(l["id"])["valor"], 20)         # passa a ser a soma dos itens
        r = mercado.itens_do_lancamento(self.con, self.pid, l["id"])
        self.assertEqual(len(r["itens"]), 2)
        self.assertEqual(r["total"], 20)

    def test_item_em_lancamento_de_outra_categoria_e_recusado(self):
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 12, "dia": 3, "tipo": "Desejos", "valor": 50,
                         "categoria_id": self.cat("Lazer")})
        with self.assertRaises(mercado.ErroMercado):
            mercado.adicionar_item(self.con, self.pid, self.item() | {"lancamento_id": l["id"]}, hoje=self.hoje)

    def test_excluir_lancamento_preserva_itens_soltos(self):
        r = self.compra([self.item("Arroz", 20)])
        self.chamar("DELETE", f"/api/p/{self.pid}/lancamentos/{r['lancamento_id']}")
        row = self.con.execute("SELECT lancamento_id FROM mercado_itens").fetchone()
        self.assertIsNotNone(row)
        self.assertIsNone(row["lancamento_id"])

    def test_ligar_itens_soltos_a_um_lancamento(self):
        r = self.compra([self.item("Arroz", 20), self.item("Feijão", 8)], lancamento="nenhum")
        res = mercado.lancamento_da_compra(self.con, self.pid, {"data": "2026-12-10", "loja": "Zaffari"},
                                           hoje=self.hoje)
        self.assertEqual(res["itens"], 2)
        self.assertEqual(self.lancamento(res["lancamento_id"])["valor"], 28)
        with self.assertRaises(mercado.ErroMercado):                    # nada mais solto
            mercado.lancamento_da_compra(self.con, self.pid, {"data": "2026-12-10", "loja": "Zaffari"}, hoje=self.hoje)

    def test_itens_de_outra_pessoa_nao_aparecem(self):
        outra = self.chamar("POST", "/api/pessoas", {"nome": "Outra"})["id"]
        self.compra([self.item("Arroz", 20)])
        self.assertEqual(mercado.resumo_mes(self.con, outra, 2026, 12)["total"], 0)
        self.assertEqual(mercado.listar_produtos(self.con, outra), [])


class TestResumos(MercadoBase):
    def montar(self):
        self.compra([self.item("Arroz", 20, categoria="Mercearia"),
                     self.item("Shampoo", 15, categoria="Higiene pessoal"),
                     self.item("Vitamina", 30, categoria="Saúde"),
                     self.item("Ração", 40, categoria="Pet")], data="2026-12-10", loja="Zaffari")
        self.compra([self.item("Arroz", 18, categoria="Mercearia")], data="2026-12-12", loja="Carrefour",
                    lancamento="nenhum")
        self.compra([self.item("Arroz", 25, categoria="Mercearia")], data="2026-11-05", loja="Zaffari")

    def test_resumo_do_mes(self):
        self.montar()
        mercado.atualizar_config(self.con, self.pid, 500)
        m = mercado.resumo_mes(self.con, self.pid, 2026, 12)
        self.assertEqual(m["total"], 123)
        self.assertEqual(m["n_itens"], 5)
        self.assertEqual(m["n_compras"], 2)
        self.assertEqual(m["ticket_medio"], 61.5)
        self.assertEqual(m["mes_anterior"], 25)
        self.assertEqual(m["uso_orcamento"], 24.6)
        por_cat = {c["nome"]: c["valor"] for c in m["por_categoria"]}
        self.assertEqual(por_cat["Mercearia"], 38)
        por_loja = {c["nome"]: c["valor"] for c in m["por_loja"]}
        self.assertEqual(por_loja, {"Zaffari": 105, "Carrefour": 18})
        # percentuais fecham 100
        self.assertAlmostEqual(sum(c["pct"] for c in m["por_categoria"]), 100, delta=0.5)

    def test_painel_x_itens_e_itens_soltos(self):
        self.montar()
        m = mercado.resumo_mes(self.con, self.pid, 2026, 12)
        self.assertEqual(m["lancado_no_painel"], 105)           # só a compra que virou lançamento
        self.assertEqual(m["itens_sem_lancamento"], 18)
        self.assertEqual(m["diferenca"], 105 - 123)

    def test_o_que_nao_e_comida_vai_para_categorias_gerais(self):
        self.montar()
        fora = {f["categoria"]: f["valor"] for f in mercado.resumo_mes(self.con, self.pid, 2026, 12)["fora_do_mercado"]}
        self.assertEqual(fora.get("Saúde"), 30)
        self.assertEqual(fora.get("Pet"), 40)
        self.assertNotIn("Mercearia", fora)

    def test_compras_agrupadas_por_dia_loja(self):
        self.montar()
        compras = mercado.resumo_mes(self.con, self.pid, 2026, 12)["compras"]
        self.assertEqual([(c["data"], c["loja"], c["n"]) for c in compras],
                         [("2026-12-12", "Carrefour", 4 - 3), ("2026-12-10", "Zaffari", 4)])
        self.assertIsNone(compras[0]["lancamento"])
        self.assertEqual(compras[1]["lancamento"]["valor"], 105)

    def test_resumo_do_ano(self):
        self.montar()
        y = mercado.resumo_ano(self.con, self.pid, 2026)
        self.assertEqual(y["total"], 148)
        self.assertEqual(y["meses"][10]["total"], 25)           # novembro
        self.assertEqual(y["meses"][11]["total"], 123)
        self.assertEqual(y["top_produtos"][0]["nome"], "Arroz")
        self.assertEqual(y["top_produtos"][0]["valor"], 63)

    def test_mes_vazio(self):
        m = mercado.resumo_mes(self.con, self.pid, 2026, 3)
        self.assertEqual((m["total"], m["n_compras"], m["compras"]), (0, 0, []))
        self.assertIsNone(m["uso_orcamento"])


class TestPrecos(MercadoBase):
    def test_menor_preco_por_unidade_e_loja(self):
        self.compra([self.item("Arroz", 20, qtd=5, unidade="kg")], data="2026-10-01", loja="A")      # 4,00/kg
        self.compra([self.item("Arroz", 9, qtd=3, unidade="kg")], data="2026-11-01", loja="B")       # 3,00/kg
        self.compra([self.item("Arroz", 5.5, qtd=1, unidade="kg")], data="2026-12-01", loja="A")     # 5,50/kg
        p = next(x for x in mercado.listar_produtos(self.con, self.pid) if x["nome"] == "Arroz")
        self.assertEqual(p["n"], 3)
        self.assertEqual(p["menor_preco"], 3)
        self.assertEqual(p["menor_loja"], "B")
        self.assertEqual(p["ultimo_preco"], 5.5)
        self.assertEqual(p["unidade_preco"], "kg")
        self.assertAlmostEqual(p["media_preco"], (4 + 3 + 5.5) / 3, places=2)
        lojas = {l["loja"]: l["menor"] for l in p["lojas"]}
        self.assertEqual(lojas, {"A": 4, "B": 3})

    def test_nao_mistura_unidades_diferentes(self):
        self.compra([self.item("Suco", 10, qtd=2, unidade="L")], data="2026-10-01")                  # 5,00/L
        self.compra([self.item("Suco", 1, qtd=1, unidade="un")], data="2026-11-01", loja="B")        # 1,00/un
        self.compra([self.item("Suco", 12, qtd=2, unidade="L")], data="2026-12-01")                  # 6,00/L
        p = next(x for x in mercado.listar_produtos(self.con, self.pid) if x["nome"] == "Suco")
        self.assertEqual(p["unidade_preco"], "L")
        self.assertEqual(p["menor_preco"], 5)                    # o preço por "un" não entra na comparação

    def test_busca_por_nome(self):
        self.compra([self.item("Arroz integral", 10), self.item("Feijão preto", 8)])
        achados = mercado.listar_produtos(self.con, self.pid, "arroz")
        self.assertEqual([p["nome"] for p in achados], ["Arroz integral"])

    def test_historico_do_produto(self):
        pid = mercado.criar_produto(self.con, self.pid, "Arroz", "Mercearia")
        self.compra([{"produto_id": pid, "nome": "ARROZ TIPO 1", "valor": 10}], data="2026-10-01")
        self.compra([{"produto_id": pid, "nome": "ARROZ T1 5KG", "valor": 12}], data="2026-11-01")
        h = mercado.historico_produto(self.con, self.pid, pid)
        self.assertEqual([i["data"] for i in h["itens"]], ["2026-11-01", "2026-10-01"])      # mais recente primeiro
        self.assertEqual(len(h["nomes_usados"]), 2)


class TestListaDeCompras(MercadoBase):
    def montar(self):
        self.compra([self.item("Arroz", 20, qtd=5, unidade="kg", categoria="Mercearia"),
                     self.item("Leite", 12, qtd=3, unidade="L", categoria="Laticínios e frios")],
                    data="2026-11-05", loja="Zaffari")
        self.compra([self.item("Arroz", 15, qtd=5, unidade="kg", categoria="Mercearia")],
                    data="2026-11-20", loja="Carrefour")                                          # 3,00/kg: mais barato

    def linha(self, lista, nome):
        return next(l for l in lista["linhas"] if l["produto"] == nome)

    def test_lista_parte_do_mes_base_e_usa_o_menor_preco(self):
        self.montar()
        lista = mercado.lista_compras(self.con, self.pid, 2026, 11)
        arroz = self.linha(lista, "Arroz")
        self.assertEqual(arroz["qtd"], 10)                       # 5 + 5 kg comprados no mês
        self.assertEqual(arroz["loja"], "Carrefour")
        self.assertEqual(arroz["preco_unit"], 3)
        self.assertEqual(arroz["estimado"], 30)
        self.assertEqual(lista["estimado"], 30 + 12)

    def test_estoque_em_casa_reduz_a_compra(self):
        self.montar()
        arroz_id = self.produto("Arroz")["id"]
        mercado.gravar_lista(self.con, self.pid, arroz_id, {"estoque": 4})
        arroz = self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Arroz")
        self.assertEqual(arroz["comprar"], 6)
        mercado.gravar_lista(self.con, self.pid, arroz_id, {"estoque": 50})
        arroz = self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Arroz")
        self.assertEqual(arroz["comprar"], 0)                    # nunca negativo
        self.assertEqual(arroz["estimado"], 0)

    def test_quantidade_manual_e_limpar_ajustes(self):
        self.montar()
        leite_id = self.produto("Leite")["id"]
        mercado.gravar_lista(self.con, self.pid, leite_id, {"qtd": 12})
        self.assertEqual(self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Leite")["qtd"], 12)
        mercado.limpar_ajustes_lista(self.con, self.pid)
        self.assertEqual(self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Leite")["qtd"], 3)

    def test_desmarcar_tira_da_lista_e_marcar_de_novo_volta(self):
        self.montar()
        leite = self.produto("Leite")["id"]
        mercado.gravar_lista(self.con, self.pid, leite, {"incluir": False})
        lista = mercado.lista_compras(self.con, self.pid, 2026, 11)
        self.assertEqual(self.linha(lista, "Leite")["comprar"], 0)
        self.assertEqual(lista["estimado"], 30)
        mercado.gravar_lista(self.con, self.pid, leite, {"incluir": True})
        self.assertEqual(self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Leite")["comprar"], 3)

    def test_ajustar_estoque_nao_tira_o_produto_da_lista(self):
        self.montar()
        mercado.gravar_lista(self.con, self.pid, self.produto("Leite")["id"], {"estoque": 1})
        leite = self.linha(mercado.lista_compras(self.con, self.pid, 2026, 11), "Leite")
        self.assertTrue(leite["incluir"])
        self.assertEqual(leite["comprar"], 2)

    def test_incluir_produto_fora_do_mes_base(self):
        self.montar()
        cafe = mercado.criar_produto(self.con, self.pid, "Café", "Mercearia", "un")
        mercado.gravar_lista(self.con, self.pid, cafe, {"incluir": True, "qtd": 2})
        lista = mercado.lista_compras(self.con, self.pid, 2026, 10)          # mês sem compras
        self.assertEqual([l["produto"] for l in lista["linhas"]], ["Café"])
        self.assertEqual(lista["linhas"][0]["comprar"], 2)

    def test_saldo_contra_orcamento(self):
        self.montar()
        mercado.atualizar_config(self.con, self.pid, 100)
        lista = mercado.lista_compras(self.con, self.pid, 2026, 11)
        self.assertEqual(lista["saldo"], 100 - lista["estimado"])


class TestCategoriasDeProduto(MercadoBase):
    def test_renomear_categoria_atualiza_produtos(self):
        self.compra([self.item("Arroz", 10, categoria="Mercearia")])
        cid = self.con.execute("SELECT id FROM mercado_categorias WHERE pessoa_id=? AND nome='Mercearia'",
                               (self.pid,)).fetchone()["id"]
        self.chamar("PUT", f"/api/p/{self.pid}/mercado_categorias/{cid}", {"nome": "Secos"})
        self.assertEqual(self.produto("Arroz")["categoria"], "Secos")

    def test_nao_exclui_categoria_com_produtos_nem_duplica_nome(self):
        self.compra([self.item("Arroz", 10, categoria="Mercearia")])
        cid = self.con.execute("SELECT id FROM mercado_categorias WHERE pessoa_id=? AND nome='Mercearia'",
                               (self.pid,)).fetchone()["id"]
        with self.assertRaises(api.ErroApi):
            self.chamar("DELETE", f"/api/p/{self.pid}/mercado_categorias/{cid}")
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/mercado_categorias", {"nome": "mercearia"})
        livre = self.chamar("POST", f"/api/p/{self.pid}/mercado_categorias", {"nome": "Jardim", "emoji": "🌱"})
        self.chamar("DELETE", f"/api/p/{self.pid}/mercado_categorias/{livre['id']}")

    def test_categoria_nova_de_produto_vira_opcao(self):
        self.compra([self.item("Adubo", 10, categoria="Jardim")])
        nomes = [r["nome"] for r in self.con.execute("SELECT nome FROM mercado_categorias WHERE pessoa_id=?", (self.pid,))]
        self.assertIn("Jardim", nomes)

    def test_permitir_itens_em_outra_categoria(self):
        cid = self.cat("Necessidades")
        self.chamar("PUT", f"/api/p/{self.pid}/categorias/{cid}", {"itens": True})
        l = self.chamar("POST", f"/api/p/{self.pid}/lancamentos",
                        {"ano": 2026, "mes": 12, "dia": 4, "tipo": "Necessidades", "valor": 1, "categoria_id": cid})
        mercado.adicionar_item(self.con, self.pid, self.item("Remédio", 30, categoria="Saúde") | {"lancamento_id": l["id"]},
                               hoje=self.hoje)
        self.assertEqual(self.lancamento(l["id"])["valor"], 30)


class TestRotasMercado(MercadoBase):
    def test_fluxo_pela_api(self):
        r = self.chamar("POST", f"/api/p/{self.pid}/mercado/compra",
                        {"data": "2026-12-10", "loja": "Zaffari", "forma": "pix",
                         "itens": [{"nome": "Arroz", "valor": "20,50", "qtd": "2", "unidade": "kg", "categoria": "Mercearia"}]})
        self.assertEqual(r["total"], 20.5)
        mes = self.chamar("GET", f"/api/p/{self.pid}/mercado/mes/2026/12")
        self.assertEqual(mes["total"], 20.5)
        with self.assertRaises(api.ErroApi):
            self.chamar("GET", f"/api/p/{self.pid}/mercado/mes/2026/13")
        prods = self.chamar("GET", f"/api/p/{self.pid}/mercado/produtos", query={"q": "arr"})
        self.assertEqual(len(prods), 1)
        hist = self.chamar("GET", f"/api/p/{self.pid}/mercado/produtos/{prods[0]['id']}/historico")
        self.assertEqual(len(hist["itens"]), 1)
        lanc = self.chamar("GET", f"/api/p/{self.pid}/mercado/lancamento/{r['lancamento_id']}")
        self.assertEqual(lanc["total"], 20.5)
        ident = self.chamar("GET", f"/api/p/{self.pid}/mercado/identificar", query={"nome": "arroz"})
        self.assertEqual(ident["produto"], "Arroz")
        self.assertEqual(self.chamar("GET", f"/api/p/{self.pid}/mercado/lojas"), ["Zaffari"])
        self.chamar("PUT", f"/api/p/{self.pid}/mercado/config", {"orcamento": 300})
        self.assertEqual(self.chamar("GET", f"/api/p/{self.pid}/mercado/config")["orcamento"], 300)
        ano = self.chamar("GET", f"/api/p/{self.pid}/mercado/ano/2026")
        self.assertEqual(ano["total"], 20.5)

    def test_erros_viram_erro_de_api(self):
        with self.assertRaises(api.ErroApi):
            self.chamar("POST", f"/api/p/{self.pid}/mercado/compra", {"itens": []})
        with self.assertRaises(api.ErroApi):
            self.chamar("PUT", f"/api/p/{self.pid}/mercado/itens/9999", {"valor": 1})
        with self.assertRaises(api.ErroApi):
            self.chamar("GET", "/api/p/9999/mercado/lojas")

    def test_lista_pela_api(self):
        self.compra([self.item("Arroz", 10)], data="2026-11-02")
        lista = self.chamar("GET", f"/api/p/{self.pid}/mercado/lista", query={"ano": "2026", "mes": "11"})
        self.assertEqual(lista["n_comprar"], 1)
        pid = self.produto("Arroz")["id"]
        self.chamar("PUT", f"/api/p/{self.pid}/mercado/lista/{pid}", {"estoque": 5})
        self.chamar("POST", f"/api/p/{self.pid}/mercado/lista/limpar", {})
