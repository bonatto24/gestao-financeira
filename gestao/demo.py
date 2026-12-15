"""Dados fictícios para conhecer o app (python -m gestao demo)."""
from __future__ import annotations

import json
import random

from . import calc, seed


def criar_demo(con, ano: int | None = None, nome: str = "Exemplo") -> int:
    ref = calc.hoje()
    ano = ano or ref.year
    rnd = random.Random(42)
    pid = seed.criar_pessoa(con, nome)
    cats = {r["nome"]: r["id"] for r in con.execute(
        "SELECT id, nome FROM categorias WHERE pessoa_id=?", (pid,))}

    cartao = {}
    for n, (nome_c, banco, lim, fech, cor) in enumerate([
            ("Cartão 01", "Banco Azul", 8000, 8, "#2b3fd0"),
            ("Cartão 02", "Banco Verde", 3000, 20, "#0fa3a3")], 1):
        cur = con.execute(
            "INSERT INTO cartoes (pessoa_id, nome, banco, limite, dia_fechamento, cor, ordem) VALUES (?,?,?,?,?,?,?)",
            (pid, nome_c, banco, lim, fech, cor, n))
        cartao[n] = cur.lastrowid

    fixas = [
        ("Salário", 5, "Renda", 6200, "Receita", "pix", None),
        ("Renda extra", 20, "Renda", 900, "Receita", "pix", None),
        ("Aluguel + condomínio", 8, "Necessidades", 1750, "Moradia", "pix", None),
        ("Internet", 10, "Necessidades", 119.9, "Moradia", "cartao", 1),
        ("Plano de saúde", 8, "Necessidades", 420, "Saúde", "cartao", 1),
        ("Celular", 12, "Necessidades", 59.9, "Eletrônicos", "cartao", 1),
        ("Streaming", 15, "Desejos", 55.9, "Assinaturas", "cartao", 2),
        ("Academia", 6, "Desejos", 129.9, "Saúde", "cartao", 2),
    ]
    for i, (desc, dia, tipo, valor, cat, forma, n) in enumerate(fixas):
        con.execute(
            """INSERT INTO fixas (pessoa_id, descricao, dia, tipo, valor, categoria_id, forma,
               cartao_id, ordem) VALUES (?,?,?,?,?,?,?,?,?)""",
            (pid, desc, dia, tipo, valor, cats[cat], forma, cartao.get(n), i))
    con.commit()

    metas = {}
    for n, (nome_m, total, cor) in enumerate([
            ("Reserva de emergência", 30000, "#0fa3a3"),
            ("Viagem de fim de ano", 8000, "#c2417c")], 1):
        cur = con.execute(
            "INSERT INTO metas (pessoa_id, nome, valor_total, cor, ordem) VALUES (?,?,?,?,?)",
            (pid, nome_m, total, cor, n))
        metas[n] = cur.lastrowid

    parcelas = [
        ("Notebook", 1, 4200, 10, ano, 2, "Eletrônicos"),
        ("Geladeira", 1, 3300, 12, ano, 1, "Casa/Mobília"),
        ("Passagens", 2, 1800, 6, ano, 7, "Lazer"),
    ]
    for desc, n, total, k, a, m, cat in parcelas:
        con.execute(
            """INSERT INTO parcelamentos (pessoa_id, descricao, cartao_id, dia, valor_total,
               parcelas, valor_parcela, inicio, categoria_id) VALUES (?,?,?,?,?,?,?,?,?)""",
            (pid, desc, cartao[n], 8, total, k, round(total / k, 2),
             calc.fmt_ym(a, m), cats[cat]))
    con.commit()

    variaveis = [
        ("Supermercado", "Necessidades", "Mercado", (240, 380), "cartao", 1, 2),
        ("Farmácia", "Necessidades", "Saúde", (40, 160), "pix", None, 1),
        ("Combustível", "Necessidades", "Transporte", (150, 260), "debito", None, 1),
        ("Restaurante", "Desejos", "Comida fora", (50, 140), "cartao", 2, 3),
        ("Delivery", "Desejos", "iFood", (35, 90), "cartao", 2, 2),
        ("Cinema", "Desejos", "Lazer", (45, 120), "cartao", 2, 1),
        ("Roupas", "Desejos", "Roupas", (60, 200), "cartao", 1, 1),
    ]
    ultimo = ref.month if ano == ref.year else (12 if ano < ref.year else 0)
    for mes in range(1, ultimo + 1):
        calc.garantir_mes(con, pid, ano, mes, ref=ref)
        for desc, tipo, cat, (a, b), forma, n, vezes in variaveis:
            for _ in range(vezes):
                dia = calc.dia_valido(ano, mes, rnd.randint(1, 28))
                pago = 1 if (mes < ref.month or ano < ref.year or dia <= ref.day) else 0
                con.execute(
                    """INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor,
                       categoria_id, forma, cartao_id, pago) VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
                    (pid, ano, mes, dia, desc, tipo, round(rnd.uniform(a, b), 2),
                     cats[cat], forma, cartao.get(n), pago))
        # aporte mensal nas metas
        for k, (valor, meta_n) in enumerate([(700, 1), (250, 2)]):
            con.execute(
                """INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor,
                   categoria_id, forma, pago, meta_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
                (pid, ano, mes, 10, "Aporte mensal", "Poupança", valor, cats["Investimento"],
                 "pix", 1 if (mes < ref.month or ano < ref.year or 10 <= ref.day) else 0,
                 metas[meta_n]))
    con.commit()

    patr = [
        ("guardado", "Reserva no banco", 6500, {"objetivo": "Emergência", "banco": "Banco Azul", "liquidez": "Imediata", "pode_mexer": "Não"}),
        ("investimento", "Tesouro Selic", 12400, {"corretora": "Corretora X", "categoria": "Renda Fixa", "objetivo": "Reserva"}),
        ("investimento", "Fundo de ações", 5200, {"corretora": "Corretora X", "categoria": "Renda Variável", "objetivo": "Longo prazo"}),
        ("veiculo", "Hatch 1.0", 42000, {"categoria": "Carro", "marca": "Marca", "modelo": "Hatch 1.0", "seguro": 2900, "ipva": 1300}),
        ("bem", "Notebook", 4200, {"finalidade": "Trabalho", "categoria": "Eletrônico", "condicao": "Novo", "observacao": ""}),
    ]
    for i, (secao, nome_p, valor, dados) in enumerate(patr):
        con.execute(
            "INSERT INTO patrimonio (pessoa_id, secao, nome, valor, atualizado_em, dados, ordem) VALUES (?,?,?,?,?,?,?)",
            (pid, secao, nome_p, valor, ref.isoformat(), json.dumps(dados, ensure_ascii=False), i))
    con.execute("INSERT INTO objetivos_ano (pessoa_id, ano, texto, feito, ordem) VALUES (?,?,?,?,?)",
                (pid, ano, "Fechar o ano com a reserva de emergência em 50%", 0, 0))
    con.execute("INSERT INTO objetivos_ano (pessoa_id, ano, texto, feito, ordem) VALUES (?,?,?,?,?)",
                (pid, ano, "Quitar o cartão 02", 1, 1))
    con.commit()
    return pid
