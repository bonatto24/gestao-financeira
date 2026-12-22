"""Importa o histórico do projeto controle-mercado (dados_iniciais.json ou o banco mercado.db).

Os itens entram como compras sem lançamento: nada muda nos totais do painel até você ligar cada
compra a um lançamento (ou criar um) na tela Mercado. Importar duas vezes não duplica itens.
"""
from __future__ import annotations

import json
import os
import sqlite3
import tempfile
from collections import Counter

from . import mercado
from . import mercado_nomes as nomes


class ErroImportacao(ValueError):
    pass


# O controle-mercado usa nomes curtos; aqui eles viram as categorias padrão deste app
# (o resto, como "Beleza" ou "Saúde", entra com o nome que já tem).
MAPA_CATEGORIAS = {
    "bebida": "Bebidas", "carne": "Carnes", "laticínios": "Laticínios e frios", "laticinios": "Laticínios e frios",
    "leite": "Laticínios e frios", "ovos": "Laticínios e frios", "doce": "Doces e snacks", "pão": "Padaria",
    "pao": "Padaria", "outro": "Outros", "desconhecido": "Outros", "banheiro": "Higiene pessoal",
    "cachorra": "Pet", "cachorro": "Pet", "fruta": "Hortifruti", "legume": "Hortifruti", "verdura": "Hortifruti",
    "cozinha": "Casa e utensílios", "grãos": "Mercearia", "graos": "Mercearia", "massa": "Mercearia",
    "café": "Mercearia", "cafe": "Mercearia",
}


def importar_bytes(con: sqlite3.Connection, pid: int, raw: bytes) -> dict:
    """Detecta se o arquivo é o JSON inicial ou o banco SQLite e importa para a pessoa."""
    if raw[:16] == b"SQLite format 3\x00":
        dados = _ler_banco(raw)
    else:
        try:
            dados = json.loads(raw.decode("utf-8-sig"))
        except (ValueError, UnicodeDecodeError):
            raise ErroImportacao("Arquivo não reconhecido: envie o dados_iniciais.json ou o mercado.db.")
    return importar_dados(con, pid, dados)


def _ler_banco(raw: bytes) -> dict:
    """Lê um mercado.db (somente leitura) e devolve o mesmo formato do JSON inicial."""
    with tempfile.TemporaryDirectory() as pasta:
        caminho = os.path.join(pasta, "mercado.db")
        with open(caminho, "wb") as f:
            f.write(raw)
        try:
            origem = sqlite3.connect(f"file:{caminho}?mode=ro", uri=True)
            origem.row_factory = sqlite3.Row
            tabelas = {r[0] for r in origem.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            if not {"produtos", "compras"} <= tabelas:
                raise ErroImportacao("Este banco não parece ser o do controle-mercado.")
            produtos = {r["id"]: dict(r) for r in origem.execute("SELECT * FROM produtos")}
            dados = {
                "produtos": [{"nome": p["nome"], "categoria": p["categoria"]} for p in produtos.values()],
                "apelidos": [{"nome": a["nome"], "produto": produtos[a["produto_id"]]["nome"],
                              "marca": a["marca"], "tamanho": a["tamanho"]}
                             for a in origem.execute("SELECT * FROM apelidos") if a["produto_id"] in produtos]
                if "apelidos" in tabelas else [],
                "compras": [{"produto": produtos[c["produto_id"]]["nome"], "mercado": c["mercado"],
                             "data": c["data"], "qtd": c["qtd"], "unidade": c["unidade"], "valor": c["valor"],
                             "nome_original": c["nome_original"], "marca": c["marca"],
                             "tamanho": c["tamanho"], "obs": c["obs"]}
                            for c in origem.execute("SELECT * FROM compras") if c["produto_id"] in produtos],
                "lista": [{"produto": produtos[l["produto_id"]]["nome"], "incluir": l["incluir"],
                           "qtd": l["qtd"], "estoque": l["estoque"]}
                          for l in origem.execute("SELECT * FROM lista") if l["produto_id"] in produtos]
                if "lista" in tabelas else [],
                "config": {},
            }
            if "config" in tabelas:
                for r in origem.execute("SELECT chave, valor FROM config"):
                    try:
                        dados["config"][r["chave"]] = json.loads(r["valor"])
                    except ValueError:
                        pass
            origem.close()
        except sqlite3.DatabaseError:
            raise ErroImportacao("Não consegui abrir o banco enviado.")
    return dados


def importar_dados(con: sqlite3.Connection, pid: int, d: dict) -> dict:
    if not isinstance(d, dict) or "compras" not in d or "produtos" not in d:
        raise ErroImportacao("O arquivo não tem produtos e compras do controle-mercado.")
    mercado.garantir_mercado(con, pid)
    try:
        return _importar(con, pid, d)
    except Exception:
        con.rollback()
        raise


def _importar(con, pid: int, d: dict) -> dict:
    existentes = {nomes.chave(r["nome"]): r["id"] for r in con.execute(
        "SELECT id, nome FROM mercado_produtos WHERE pessoa_id=?", (pid,))}
    ids, novos_prod, categorias_novas = {}, 0, set()
    categorias_antes = {r["nome"].upper() for r in con.execute(
        "SELECT nome FROM mercado_categorias WHERE pessoa_id=?", (pid,))}
    for p in d["produtos"]:
        nome = str(p.get("nome") or "").strip()
        if not nome:
            continue
        k = nomes.chave(nome)
        if k in existentes:
            ids[nome] = existentes[k]
            continue
        categoria = str(p.get("categoria") or "Outros").strip() or "Outros"
        categoria = MAPA_CATEGORIAS.get(categoria.casefold(), categoria)
        mercado.garantir_categoria(con, pid, categoria)
        if categoria.upper() not in categorias_antes:
            categorias_novas.add(categoria)
        ids[nome] = con.execute(
            "INSERT INTO mercado_produtos (pessoa_id, nome, categoria, unidade) VALUES (?,?,?,?)",
            (pid, nome, categoria, "un")).lastrowid
        existentes[k] = ids[nome]
        novos_prod += 1
    n_apelidos = 0
    for a in d.get("apelidos", []):
        prod = ids.get(a.get("produto"))
        if prod and a.get("nome"):
            cur = con.execute(
                "INSERT OR IGNORE INTO mercado_apelidos (pessoa_id, chave, nome, produto_id, marca, tamanho) "
                "VALUES (?,?,?,?,?,?)",
                (pid, nomes.bruto(a["nome"]), a["nome"], prod, a.get("marca") or "", a.get("tamanho") or ""))
            n_apelidos += cur.rowcount
    # assinatura -> quantas vezes já existe. Linhas iguais dentro do arquivo são compras reais
    # repetidas e entram todas; só o que já estava no banco antes é descontado (reimportar não duplica).
    assinaturas = Counter((r["data"], r["loja"], r["produto_id"], round(r["qtd"], 4), round(r["valor"], 2),
                           r["nome_original"]) for r in con.execute(
        "SELECT data, loja, produto_id, qtd, valor, nome_original FROM mercado_itens WHERE pessoa_id=?", (pid,)))
    n_itens = n_dup = 0
    total = 0.0
    datas = []
    unidades_produto: dict[int, dict] = {}
    for c in d["compras"]:
        prod = ids.get(c.get("produto"))
        if not prod:
            continue
        valor = round(float(c.get("valor") or 0) / 100, 2)   # o controle-mercado guarda centavos
        qtd = float(c["qtd"]) if c.get("qtd") not in (None, "") else 1.0
        if valor <= 0 or qtd <= 0:
            continue
        unidade = c.get("unidade") if c.get("unidade") in mercado.UNIDADES else "un"
        assin = (c["data"], c.get("mercado") or "", prod, round(qtd, 4), valor, c.get("nome_original") or "")
        if assinaturas[assin] > 0:
            assinaturas[assin] -= 1
            n_dup += 1
            continue
        con.execute(
            """INSERT INTO mercado_itens (pessoa_id, lancamento_id, data, loja, produto_id, nome_original, qtd,
               unidade, valor, marca, tamanho, obs, origem) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            (pid, None, c["data"], c.get("mercado") or "", prod, c.get("nome_original") or "", qtd, unidade,
             valor, c.get("marca") or "", c.get("tamanho") or "", c.get("obs") or "", "controle-mercado"))
        n_itens += 1
        total += valor
        datas.append(c["data"])
        unidades_produto.setdefault(prod, {}).setdefault(unidade, 0)
        unidades_produto[prod][unidade] += 1
    for prod, cont in unidades_produto.items():   # a unidade mais usada vira a do produto
        con.execute("UPDATE mercado_produtos SET unidade=? WHERE id=? AND pessoa_id=?",
                    (max(cont, key=cont.get), prod, pid))
    n_lista = 0
    for l in d.get("lista", []):
        prod = ids.get(l.get("produto"))
        if prod:
            con.execute(
                "INSERT OR IGNORE INTO mercado_lista (pessoa_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)",
                (pid, prod, 1 if l.get("incluir") else 0, l.get("qtd"), l.get("estoque")))
            n_lista += 1
    orc = (d.get("config") or {}).get("orcamento")
    if orc and not mercado.obter_config(con, pid)["orcamento"]:
        con.execute("UPDATE mercado_config SET orcamento=? WHERE pessoa_id=?", (round(float(orc) / 100, 2), pid))
    con.commit()
    return {
        "produtos_novos": novos_prod, "itens": n_itens, "itens_repetidos": n_dup, "apelidos": n_apelidos,
        "categorias_novas": sorted(categorias_novas), "lista": n_lista, "total": round(total, 2),
        "periodo": [min(datas), max(datas)] if datas else None,
        "aviso": "Os itens entraram sem lançamento: os totais do painel não mudaram. "
                 "Na tela Mercado, use “Criar lançamento” ou “Ligar a um lançamento” em cada compra.",
    }
