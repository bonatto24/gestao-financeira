"""Dados iniciais de cada pessoa: configuração 50/30/20 e categorias padrão."""
from __future__ import annotations

import sqlite3

CORES_PESSOAS = ["#2b3fd0", "#0fa3a3", "#c2417c", "#d9822b", "#6a4fd1", "#1f9d63"]

# (emoji, nome, descrição)
CATEGORIAS_PADRAO = [
    ("🛒", "Mercado", "Compras de supermercado: alimentos, bebidas e itens de limpeza."),
    ("⚠️", "Necessidades", "Farmácia, higiene pessoal e itens essenciais da casa."),
    ("📱", "Eletrônicos", "Celular, computador, acessórios, consertos e telefonia."),
    ("🐶", "Pet", "Ração, veterinário, vacinas, banho e acessórios."),
    ("👚", "Roupas", "Roupas, calçados e acessórios."),
    ("💅", "Beleza", "Salão, manicure, maquiagem e cuidados pessoais."),
    ("🎁", "Presente", "Presentes para amigos e família."),
    ("💊", "Saúde", "Consultas, planos de saúde, suplementos e academia."),
    ("🤷", "Outros", "Gastos eventuais que não cabem nas outras categorias."),
    ("🧠", "Desenvolvimento", "Cursos, livros e tudo que ajuda a crescer."),
    ("🚗", "Transporte", "Combustível, manutenção, seguro do carro e transporte público."),
    ("🍽️", "Comida fora", "Restaurantes, lanches e padarias."),
    ("🏖️", "Lazer", "Cinema, festas, passeios e viagens."),
    ("🏠", "Moradia", "Aluguel, condomínio, água, luz, gás e internet."),
    ("🧾", "Contas", "IPVA, IPTU, impostos e taxas."),
    ("📈", "Investimento", "Aportes em investimentos e previdência."),
    ("🎓", "Educação", "Escola, faculdade e mensalidades."),
    ("🤝", "Dívida", "Empréstimos, financiamentos e renegociações."),
    ("💼", "Negócio", "Projetos pessoais e empresa."),
    ("💸", "Receita", "Salário, rendas extras, aluguéis recebidos e benefícios."),
    ("🧾", "Fatura do Cartão", "Pagamento da fatura do cartão de crédito."),
    ("🔁", "Transferência", "PIX, TED e DOC para outras pessoas ou contas."),
    ("🚖", "Uber/99", "Corridas por aplicativo."),
    ("🍔", "iFood", "Pedidos de delivery por aplicativo."),
    ("🎬", "Assinaturas", "Streaming, música, nuvem e outras cobranças recorrentes."),
    ("🤲", "Dízimo/Doações", "Dízimos, ofertas e doações."),
    ("👶", "Filhos", "Gastos com filhos em geral."),
    ("🛋️", "Casa/Mobília", "Móveis, eletrodomésticos, decoração e utensílios."),
]


def criar_pessoa(con: sqlite3.Connection, nome: str, cor: str | None = None) -> int:
    nome = nome.strip()
    if not nome:
        raise ValueError("Informe o nome da pessoa.")
    if cor is None:
        n = con.execute("SELECT COUNT(*) FROM pessoas").fetchone()[0]
        cor = CORES_PESSOAS[n % len(CORES_PESSOAS)]
    cur = con.execute("INSERT INTO pessoas (nome, cor) VALUES (?, ?)", (nome, cor))
    pid = cur.lastrowid
    con.execute("INSERT INTO config (pessoa_id) VALUES (?)", (pid,))
    con.executemany(
        "INSERT INTO categorias (pessoa_id, emoji, nome, descricao, ordem) VALUES (?,?,?,?,?)",
        [(pid, e, n, d, i) for i, (e, n, d) in enumerate(CATEGORIAS_PADRAO)],
    )
    # "Mercado" aceita itens (produtos com categoria própria: saúde, beleza, limpeza...)
    con.execute("UPDATE categorias SET itens = 1 WHERE pessoa_id = ? AND nome = 'Mercado'", (pid,))
    con.commit()
    return pid
