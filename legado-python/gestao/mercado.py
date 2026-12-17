"""Mercado: itens das compras, produtos com categoria própria, histórico de preços e lista de compras.

Uma compra de mercado é um lançamento na categoria "Mercado" (qualquer categoria marcada para aceitar
itens). Quando o lançamento tem itens, o valor dele é sempre a soma dos itens. Cada item pertence a um
produto, e cada produto tem a sua categoria (alimentos, limpeza, saúde, beleza...).
"""
from __future__ import annotations

import datetime as _dt
import sqlite3
from collections import defaultdict

from . import calc
from . import mercado_nomes as nomes

UNIDADES = ("un", "kg", "g", "L", "ml")
# emoji, nome, categoria geral equivalente (pelo nome), para o relatório "fora do mercado"
CATEGORIAS_PADRAO = [
    ("🛒", "Mercearia", None), ("🥬", "Hortifruti", None), ("🥩", "Carnes", None),
    ("🧀", "Laticínios e frios", None), ("🍞", "Padaria", None), ("🥤", "Bebidas", None),
    ("🍫", "Doces e snacks", None), ("🧽", "Limpeza", None), ("🧴", "Higiene pessoal", None),
    ("💅", "Beleza", "Beleza"), ("💊", "Saúde", "Saúde"), ("🐶", "Pet", "Pet"),
    ("🍳", "Casa e utensílios", "Casa/Mobília"), ("🤷", "Outros", None),
]
EQUIVALENCIAS = {"Beleza": "Beleza", "Saúde": "Saúde", "Pet": "Pet", "Cachorra": "Pet",
                 "Banheiro": None}


class ErroMercado(ValueError):
    pass


# ------------------------------------------------------------------- preparo
def garantir_mercado(con: sqlite3.Connection, pid: int) -> None:
    """Cria configuração e categorias de produto na primeira vez. Só grava (e confirma) se faltar algo."""
    mudou = False
    if not con.execute("SELECT 1 FROM mercado_config WHERE pessoa_id=?", (pid,)).fetchone():
        con.execute("INSERT INTO mercado_config (pessoa_id) VALUES (?)", (pid,))
        mudou = True
    if not con.execute("SELECT 1 FROM mercado_categorias WHERE pessoa_id=?", (pid,)).fetchone():
        for i, (emoji, nome, geral) in enumerate(CATEGORIAS_PADRAO):
            con.execute(
                "INSERT INTO mercado_categorias (pessoa_id, nome, emoji, categoria_id, ordem) "
                "VALUES (?,?,?,?,?)", (pid, nome, emoji, _categoria_geral(con, pid, geral), i))
        mudou = True
    if mudou:
        con.commit()


def _categoria_geral(con, pid: int, nome: str | None):
    if not nome:
        return None
    r = con.execute("SELECT id FROM categorias WHERE pessoa_id=? AND nome=?", (pid, nome)).fetchone()
    return r["id"] if r else None


def garantir_categoria(con, pid: int, nome: str) -> None:
    """Cria a categoria de produto se ainda não existir (usada por produtos novos e importações)."""
    if con.execute("SELECT 1 FROM mercado_categorias WHERE pessoa_id=? AND UPPER(nome)=UPPER(?)",
                   (pid, nome)).fetchone():
        return
    ordem = con.execute("SELECT COALESCE(MAX(ordem),0)+1 FROM mercado_categorias WHERE pessoa_id=?",
                        (pid,)).fetchone()[0]
    con.execute("INSERT INTO mercado_categorias (pessoa_id, nome, categoria_id, ordem) VALUES (?,?,?,?)",
                (pid, nome, _categoria_geral(con, pid, EQUIVALENCIAS.get(nome)), ordem))


def obter_config(con, pid: int) -> dict:
    garantir_mercado(con, pid)
    return dict(con.execute("SELECT * FROM mercado_config WHERE pessoa_id=?", (pid,)).fetchone())


def atualizar_config(con, pid: int, orcamento) -> dict:
    garantir_mercado(con, pid)
    try:
        v = round(_numero_br(orcamento), 2)
    except (TypeError, ValueError):
        raise ErroMercado("Orçamento: informe um número.")
    if v < 0:
        raise ErroMercado("O orçamento não pode ser negativo.")
    con.execute("UPDATE mercado_config SET orcamento=? WHERE pessoa_id=?", (v, pid))
    con.commit()
    return obter_config(con, pid)


# ------------------------------------------------------------------- produtos
def _produtos_e_apelidos(con, pid):
    produtos = [dict(r) for r in con.execute("SELECT id, nome FROM mercado_produtos WHERE pessoa_id=?", (pid,))]
    apelidos = [dict(r) for r in con.execute(
        "SELECT nome, produto_id, marca, tamanho FROM mercado_apelidos WHERE pessoa_id=?", (pid,))]
    return produtos, apelidos


def identificar(con, pid: int, nome: str) -> dict:
    produtos, apelidos = _produtos_e_apelidos(con, pid)
    res = nomes.identificar(str(nome or ""), produtos, apelidos)
    por_id = {p["id"]: p["nome"] for p in produtos}
    categorias = {r["id"]: r["categoria"] for r in con.execute(
        "SELECT id, categoria FROM mercado_produtos WHERE pessoa_id=?", (pid,))}
    res["produto"] = por_id.get(res["produto_id"])
    res["categoria"] = categorias.get(res["produto_id"])
    for s in res["sugestoes"]:
        s["nome"] = por_id.get(s["produto_id"])
        s["categoria"] = categorias.get(s["produto_id"])
    return res


def _lembrar(con, pid: int, nome: str, produto_id: int, marca: str = "", tamanho: str = "") -> None:
    con.execute(
        "INSERT OR IGNORE INTO mercado_apelidos (pessoa_id, chave, nome, produto_id, marca, tamanho) "
        "VALUES (?,?,?,?,?,?)", (pid, nomes.bruto(nome), nome, produto_id, marca, tamanho))


def _nome_livre(con, pid: int, nome: str, exceto: int | None = None) -> None:
    k = nomes.chave(nome)
    if not k:
        raise ErroMercado("O nome do produto precisa ter letras ou números.")
    for p in con.execute("SELECT id, nome FROM mercado_produtos WHERE pessoa_id=?", (pid,)):
        if p["id"] != exceto and nomes.chave(p["nome"]) == k:
            raise ErroMercado(f"Já existe o produto “{p['nome']}”.")


def criar_produto(con, pid: int, nome: str, categoria: str, unidade: str = "un") -> int:
    garantir_mercado(con, pid)
    limpo, _ = nomes.extrair_tamanho(" ".join(str(nome or "").split())[:120])
    if not limpo:
        raise ErroMercado("Informe o nome do produto.")
    limpo = limpo[0].upper() + limpo[1:]
    categoria = " ".join(str(categoria or "").split())[:40]
    if not categoria:
        raise ErroMercado("Produto novo: escolha a categoria.")
    if unidade not in UNIDADES:
        raise ErroMercado("Unidade inválida.")
    _nome_livre(con, pid, limpo)
    garantir_categoria(con, pid, categoria)
    pid_prod = con.execute(
        "INSERT INTO mercado_produtos (pessoa_id, nome, categoria, unidade) VALUES (?,?,?,?)",
        (pid, limpo, categoria, unidade)).lastrowid
    _lembrar(con, pid, limpo, pid_prod)
    return pid_prod


def _produto(con, pid: int, prod_id) -> sqlite3.Row:
    r = con.execute("SELECT * FROM mercado_produtos WHERE id=? AND pessoa_id=?", (prod_id, pid)).fetchone()
    if not r:
        raise ErroMercado("Produto não encontrado.")
    return r


def editar_produto(con, pid: int, prod_id: int, d: dict) -> dict:
    p = _produto(con, pid, prod_id)
    nome = " ".join(str(d.get("nome", p["nome"])).split())[:120]
    categoria = " ".join(str(d.get("categoria", p["categoria"])).split())[:40]
    unidade = d.get("unidade", p["unidade"])
    if not nome or not categoria:
        raise ErroMercado("Nome e categoria são obrigatórios.")
    if unidade not in UNIDADES:
        raise ErroMercado("Unidade inválida.")
    _nome_livre(con, pid, nome, exceto=prod_id)
    garantir_categoria(con, pid, categoria)
    con.execute("UPDATE mercado_produtos SET nome=?, categoria=?, unidade=? WHERE id=?",
                (nome, categoria, unidade, prod_id))
    _lembrar(con, pid, p["nome"], prod_id)
    _lembrar(con, pid, nome, prod_id)
    con.commit()
    return dict(_produto(con, pid, prod_id))


def excluir_produto(con, pid: int, prod_id: int) -> None:
    _produto(con, pid, prod_id)
    if con.execute("SELECT 1 FROM mercado_itens WHERE produto_id=?", (prod_id,)).fetchone():
        raise ErroMercado("Este produto tem compras. Use “Unificar” em vez de excluir.")
    con.execute("DELETE FROM mercado_produtos WHERE id=?", (prod_id,))
    con.commit()


def unificar(con, pid: int, de: int, para: int) -> dict:
    a, b = _produto(con, pid, de), _produto(con, pid, para)
    if a["id"] == b["id"]:
        raise ErroMercado("Escolha dois produtos diferentes.")
    con.execute("UPDATE mercado_itens SET produto_id=? WHERE produto_id=?", (b["id"], a["id"]))
    con.execute("UPDATE mercado_apelidos SET produto_id=? WHERE produto_id=?", (b["id"], a["id"]))
    la = con.execute("SELECT * FROM mercado_lista WHERE produto_id=?", (a["id"],)).fetchone()
    if la:
        lb = con.execute("SELECT * FROM mercado_lista WHERE produto_id=?", (b["id"],)).fetchone()
        estoques = [x["estoque"] for x in (la, lb) if x and x["estoque"] is not None]
        marcas = [x["incluir"] for x in (la, lb) if x and x["incluir"] is not None]
        con.execute(
            "INSERT OR REPLACE INTO mercado_lista (pessoa_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)",
            (pid, b["id"], max(marcas) if marcas else None,
             (lb["qtd"] if lb and lb["qtd"] is not None else la["qtd"]), sum(estoques) if estoques else None))
        con.execute("DELETE FROM mercado_lista WHERE produto_id=?", (a["id"],))
    _lembrar(con, pid, a["nome"], b["id"])
    con.execute("DELETE FROM mercado_produtos WHERE id=?", (a["id"],))
    con.commit()
    return {"ok": True, "para": b["id"]}


# ---------------------------------------------------------------------- itens
def _validar_data(valor) -> str:
    try:
        return _dt.date.fromisoformat(str(valor)[:10]).isoformat()
    except ValueError:
        raise ErroMercado("Data inválida.")


def _numero_br(v) -> float:
    """Aceita 1234.5, "1.234,56", "R$ 12,50" e "12.5"."""
    if isinstance(v, (int, float)) and not isinstance(v, bool):
        return float(v)
    t = str(v).replace("R$", "").replace(" ", "").strip()
    if "," in t:
        t = t.replace(".", "").replace(",", ".")
    return float(t)


def _decimal(v, nome: str, positivo: bool = True) -> float:
    try:
        n = _numero_br(v)
    except (TypeError, ValueError):
        raise ErroMercado(f"{nome}: informe um número.")
    if n < 0 or (positivo and n == 0):
        raise ErroMercado(f"{nome}: informe um valor maior que zero.")
    return n


def _lancamento_com_itens(con, pid: int, lid) -> sqlite3.Row:
    r = con.execute(
        "SELECT l.*, c.itens AS cat_itens FROM lancamentos l LEFT JOIN categorias c ON c.id=l.categoria_id "
        "WHERE l.id=? AND l.pessoa_id=?", (lid, pid)).fetchone()
    if not r:
        raise ErroMercado("Lançamento não encontrado.")
    if not r["cat_itens"]:
        raise ErroMercado("A categoria deste lançamento não aceita itens. Ative “Permite itens” na categoria.")
    return r


def sincronizar_lancamento(con, lid) -> None:
    """O valor do lançamento passa a ser a soma dos itens ligados a ele."""
    if not lid:
        return
    r = con.execute("SELECT COUNT(*) n, COALESCE(SUM(valor),0) t FROM mercado_itens WHERE lancamento_id=?",
                    (lid,)).fetchone()
    if r["n"]:
        con.execute("UPDATE lancamentos SET valor=?, editado = CASE WHEN fixa_id IS NULL THEN editado ELSE 1 END "
                    "WHERE id=?", (round(r["t"], 2), lid))


def _resolver_produto(con, pid: int, d: dict) -> tuple[int, str, str, str]:
    """Devolve (produto_id, marca, tamanho, nome_original)."""
    marca = " ".join(str(d.get("marca") or "").split())[:60]
    tamanho = " ".join(str(d.get("tamanho") or "").split())[:30]
    original = " ".join(str(d.get("nome") or d.get("nome_original") or "").split())[:120]
    if d.get("produto_id") not in (None, "", 0, "0"):
        p = _produto(con, pid, int(d["produto_id"]))
        if original and nomes.bruto(original) != nomes.bruto(p["nome"]):
            _lembrar(con, pid, original, p["id"], marca, tamanho)       # aprende o nome que veio na nota
        return p["id"], marca, tamanho, original or p["nome"]
    if not original:
        raise ErroMercado("Informe o produto.")
    res = identificar(con, pid, original)
    if res["produto_id"]:
        prod_id = res["produto_id"]
        marca = marca or res["marca"]
        tamanho = tamanho or res["tamanho"]
    else:
        categoria = d.get("categoria")
        if not categoria:
            raise ErroMercado("Produto novo: escolha a categoria.")
        _, tam = nomes.extrair_tamanho(original)
        tamanho = tamanho or tam
        prod_id = criar_produto(con, pid, original, categoria, d.get("unidade") or "un")
    _lembrar(con, pid, original, prod_id, marca, tamanho)
    return prod_id, marca, tamanho, original


def adicionar_item(con, pid: int, d: dict, hoje: _dt.date | None = None, commit: bool = True) -> dict:
    garantir_mercado(con, pid)
    hoje = hoje or calc.hoje()
    lid = d.get("lancamento_id") or None
    lanc = _lancamento_com_itens(con, pid, int(lid)) if lid else None
    if d.get("data"):
        data = _validar_data(d["data"])
    elif lanc:
        data = _dt.date(lanc["ano"], lanc["mes"], calc.dia_valido(lanc["ano"], lanc["mes"], lanc["dia"])).isoformat()
    else:
        data = hoje.isoformat()
    unidade = d.get("unidade") or "un"
    if unidade not in UNIDADES:
        raise ErroMercado("Unidade inválida.")
    qtd = _decimal(d.get("qtd", 1), "Quantidade")
    valor = round(_decimal(d.get("valor"), "Valor"), 2)
    prod_id, marca, tamanho, original = _resolver_produto(con, pid, d)
    loja = " ".join(str(d.get("loja") or "").split())[:60]
    cur = con.execute(
        """INSERT INTO mercado_itens (pessoa_id, lancamento_id, data, loja, produto_id, nome_original, qtd,
           unidade, valor, marca, tamanho, obs, origem) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
        (pid, int(lid) if lid else None, data, loja, prod_id, original, qtd, unidade, valor, marca,
         tamanho, " ".join(str(d.get("obs") or "").split())[:300], d.get("origem") or "app"))
    sincronizar_lancamento(con, int(lid) if lid else None)
    if commit:
        con.commit()
    return obter_item(con, pid, cur.lastrowid)


def obter_item(con, pid: int, iid: int) -> dict:
    r = con.execute(
        "SELECT i.*, p.nome AS produto, p.categoria FROM mercado_itens i JOIN mercado_produtos p "
        "ON p.id=i.produto_id WHERE i.id=? AND i.pessoa_id=?", (iid, pid)).fetchone()
    if not r:
        raise ErroMercado("Item não encontrado.")
    d = dict(r)
    d["preco_unit"] = round(d["valor"] / d["qtd"], 4) if d["qtd"] else None
    return d


def editar_item(con, pid: int, iid: int, d: dict) -> dict:
    atual = obter_item(con, pid, iid)
    novo = {}
    if "data" in d:
        novo["data"] = _validar_data(d["data"])
    if "loja" in d:
        novo["loja"] = " ".join(str(d["loja"] or "").split())[:60]
    if "qtd" in d:
        novo["qtd"] = _decimal(d["qtd"], "Quantidade")
    if "valor" in d:
        novo["valor"] = round(_decimal(d["valor"], "Valor"), 2)
    if "unidade" in d:
        if d["unidade"] not in UNIDADES:
            raise ErroMercado("Unidade inválida.")
        novo["unidade"] = d["unidade"]
    for campo, limite in (("marca", 60), ("tamanho", 30), ("obs", 300)):
        if campo in d:
            novo[campo] = " ".join(str(d[campo] or "").split())[:limite]
    if "produto_id" in d and d["produto_id"]:
        novo["produto_id"] = _produto(con, pid, int(d["produto_id"]))["id"]
    antigo_lid = atual["lancamento_id"]
    if "lancamento_id" in d:
        lid = d["lancamento_id"] or None
        if lid:
            _lancamento_com_itens(con, pid, int(lid))
        novo["lancamento_id"] = int(lid) if lid else None
    if novo:
        sets = ", ".join(f"{k}=?" for k in novo)
        con.execute(f"UPDATE mercado_itens SET {sets} WHERE id=?", [*novo.values(), iid])
    sincronizar_lancamento(con, antigo_lid)
    sincronizar_lancamento(con, novo.get("lancamento_id", antigo_lid))
    con.commit()
    return obter_item(con, pid, iid)


def excluir_item(con, pid: int, iid: int) -> None:
    atual = obter_item(con, pid, iid)
    con.execute("DELETE FROM mercado_itens WHERE id=?", (iid,))
    sincronizar_lancamento(con, atual["lancamento_id"])
    con.commit()


def itens_do_lancamento(con, pid: int, lid: int) -> dict:
    l = con.execute(
        "SELECT l.*, c.itens AS cat_itens FROM lancamentos l LEFT JOIN categorias c ON c.id=l.categoria_id "
        "WHERE l.id=? AND l.pessoa_id=?", (lid, pid)).fetchone()
    if not l:
        raise ErroMercado("Lançamento não encontrado.")
    itens = [dict(r) | {"preco_unit": round(r["valor"] / r["qtd"], 4) if r["qtd"] else None}
             for r in con.execute(
        "SELECT i.*, p.nome AS produto, p.categoria FROM mercado_itens i JOIN mercado_produtos p "
        "ON p.id=i.produto_id WHERE i.lancamento_id=? ORDER BY i.id", (lid,))]
    total = round(sum(i["valor"] for i in itens), 2)
    return {"lancamento": {"id": l["id"], "descricao": l["descricao"], "valor": l["valor"], "ano": l["ano"],
                           "mes": l["mes"], "dia": l["dia"], "aceita_itens": bool(l["cat_itens"])},
            "itens": itens, "total": total}


def registrar_compra(con, pid: int, d: dict, hoje: _dt.date | None = None) -> dict:
    """Uma ida ao mercado: vários itens de uma vez, ligados a um lançamento (novo ou existente)."""
    garantir_mercado(con, pid)
    hoje = hoje or calc.hoje()
    itens = d.get("itens") or []
    if not itens:
        raise ErroMercado("Inclua pelo menos um item.")
    data = _validar_data(d.get("data") or hoje.isoformat())
    loja = " ".join(str(d.get("loja") or "").split())[:60]
    modo = d.get("lancamento") or "criar"
    if modo not in ("criar", "vincular", "nenhum"):
        raise ErroMercado("Modo de lançamento inválido.")
    try:
        lid = None
        if modo == "vincular":
            lid = _lancamento_com_itens(con, pid, int(d.get("lancamento_id") or 0))["id"]
        elif modo == "criar":
            lid = _criar_lancamento_de_compra(con, pid, data, loja, d, hoje)
        criados = []
        for it in itens:
            item = adicionar_item(con, pid, {**it, "data": data, "loja": loja, "lancamento_id": lid}, hoje, commit=False)
            criados.append(item)
        con.commit()
    except Exception:
        con.rollback()
        raise
    total = round(sum(i["valor"] for i in criados), 2)
    return {"lancamento_id": lid, "itens": criados, "total": total, "data": data, "loja": loja}


def _criar_lancamento_de_compra(con, pid: int, data: str, loja: str, d: dict, hoje: _dt.date) -> int:
    dt = _dt.date.fromisoformat(data)
    cat = d.get("categoria_id")
    if cat:
        _lancamento_cat_ok(con, pid, int(cat))
    else:
        r = con.execute("SELECT id FROM categorias WHERE pessoa_id=? AND itens=1 ORDER BY "
                        "(nome='Mercado') DESC, ordem LIMIT 1", (pid,)).fetchone()
        if not r:
            raise ErroMercado("Nenhuma categoria aceita itens. Ative “Permite itens” em Categorias.")
        cat = r["id"]
    forma = d.get("forma") or "pix"
    if forma not in calc.FORMAS:
        raise ErroMercado("Forma de pagamento inválida.")
    cartao = d.get("cartao_id") if forma == "cartao" else None
    if cartao and not con.execute("SELECT 1 FROM cartoes WHERE id=? AND pessoa_id=?", (cartao, pid)).fetchone():
        raise ErroMercado("Cartão não encontrado.")
    calc.garantir_mes(con, pid, dt.year, dt.month)
    pago = d.get("pago")
    pago = (dt <= hoje) if pago is None else bool(pago)
    return con.execute(
        """INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor, categoria_id, forma,
           cartao_id, pago, observacao) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""",
        (pid, dt.year, dt.month, dt.day, f"Mercado {loja}".strip(), "Necessidades", 0, cat, forma,
         cartao, int(pago), "")).lastrowid


def _lancamento_cat_ok(con, pid: int, cat_id: int) -> None:
    r = con.execute("SELECT itens FROM categorias WHERE id=? AND pessoa_id=?", (cat_id, pid)).fetchone()
    if not r:
        raise ErroMercado("Categoria não encontrada.")
    if not r["itens"]:
        raise ErroMercado("Esta categoria não aceita itens.")


def lancamento_da_compra(con, pid: int, d: dict, hoje: _dt.date | None = None) -> dict:
    """Liga os itens sem lançamento de um dia/loja a um lançamento (cria um novo, se não informado)."""
    hoje = hoje or calc.hoje()
    data = _validar_data(d.get("data"))
    loja = " ".join(str(d.get("loja") or "").split())[:60]
    ids = [r["id"] for r in con.execute(
        "SELECT id FROM mercado_itens WHERE pessoa_id=? AND data=? AND loja=? AND lancamento_id IS NULL",
        (pid, data, loja))]
    if not ids:
        raise ErroMercado("Não há itens soltos nesta compra.")
    try:
        if d.get("lancamento_id"):
            lid = _lancamento_com_itens(con, pid, int(d["lancamento_id"]))["id"]
        else:
            lid = _criar_lancamento_de_compra(con, pid, data, loja, d, hoje)
        con.execute(f"UPDATE mercado_itens SET lancamento_id=? WHERE id IN ({','.join('?' * len(ids))})",
                    [lid, *ids])
        sincronizar_lancamento(con, lid)
        con.commit()
    except Exception:
        con.rollback()
        raise
    return {"lancamento_id": lid, "itens": len(ids)}


# ------------------------------------------------------------------ relatórios
def _mes_prefixo(ano: int, mes: int) -> str:
    return f"{ano:04d}-{mes:02d}"


def _itens_do_periodo(con, pid: int, prefixo: str) -> list[dict]:
    return [dict(r) for r in con.execute(
        "SELECT i.*, p.nome AS produto, p.categoria FROM mercado_itens i JOIN mercado_produtos p "
        "ON p.id=i.produto_id WHERE i.pessoa_id=? AND substr(i.data,1,?)=? ORDER BY i.data DESC, i.loja, i.id",
        (pid, len(prefixo), prefixo))]


def _agrupar(itens: list[dict], chave) -> list[dict]:
    soma, n = defaultdict(float), defaultdict(int)
    for i in itens:
        soma[chave(i)] += i["valor"]
        n[chave(i)] += 1
    total = sum(soma.values())
    return sorted(({"nome": k, "valor": round(v, 2), "n": n[k],
                    "pct": round(v / total * 100, 1) if total else 0} for k, v in soma.items()),
                  key=lambda x: -x["valor"])


def resumo_mes(con, pid: int, ano: int, mes: int) -> dict:
    garantir_mercado(con, pid)
    itens = _itens_do_periodo(con, pid, _mes_prefixo(ano, mes))
    cfg = obter_config(con, pid)
    cats = {r["nome"]: dict(r) for r in con.execute(
        "SELECT m.*, c.nome AS geral_nome, c.itens AS geral_itens FROM mercado_categorias m "
        "LEFT JOIN categorias c ON c.id=m.categoria_id WHERE m.pessoa_id=?", (pid,))}
    viagens: dict[tuple, dict] = {}
    for i in itens:
        k = (i["data"], i["loja"], i["lancamento_id"])
        v = viagens.setdefault(k, {"data": i["data"], "loja": i["loja"], "lancamento_id": i["lancamento_id"],
                                   "total": 0.0, "n": 0, "itens": []})
        v["total"] += i["valor"]
        v["n"] += 1
        v["itens"].append(i | {"preco_unit": round(i["valor"] / i["qtd"], 4) if i["qtd"] else None})
    lanc = {}
    for k, v in viagens.items():
        if v["lancamento_id"] and v["lancamento_id"] not in lanc:
            l = con.execute("SELECT id, descricao, valor, dia FROM lancamentos WHERE id=?",
                            (v["lancamento_id"],)).fetchone()
            lanc[v["lancamento_id"]] = dict(l) if l else None
    lista_viagens = []
    for v in sorted(viagens.values(), key=lambda x: (x["data"], x["loja"]), reverse=True):
        v["total"] = round(v["total"], 2)
        v["lancamento"] = lanc.get(v["lancamento_id"]) if v["lancamento_id"] else None
        lista_viagens.append(v)
    total = round(sum(i["valor"] for i in itens), 2)
    lancado = con.execute(
        "SELECT COALESCE(SUM(l.valor),0) FROM lancamentos l JOIN categorias c ON c.id=l.categoria_id "
        "WHERE l.pessoa_id=? AND l.ano=? AND l.mes=? AND c.itens=1 AND l.tipo<>'Renda'",
        (pid, ano, mes)).fetchone()[0]
    soltos = round(sum(i["valor"] for i in itens if not i["lancamento_id"]), 2)
    fora = defaultdict(float)
    for i in itens:
        c = cats.get(i["categoria"])
        if c and c["geral_nome"] and not c["geral_itens"]:
            fora[c["geral_nome"]] += i["valor"]
    por_cat = _agrupar(itens, lambda i: i["categoria"])
    for c in por_cat:
        info = cats.get(c["nome"], {})
        c["emoji"] = info.get("emoji", "")
        c["geral"] = info.get("geral_nome")
    ano_ant, mes_ant = (ano - 1, 12) if mes == 1 else (ano, mes - 1)
    anterior = con.execute(
        "SELECT COALESCE(SUM(valor),0) FROM mercado_itens WHERE pessoa_id=? AND substr(data,1,7)=?",
        (pid, _mes_prefixo(ano_ant, mes_ant))).fetchone()[0]
    return {
        "ano": ano, "mes": mes, "total": total, "n_itens": len(itens), "n_compras": len(viagens),
        "ticket_medio": round(total / len(viagens), 2) if viagens else 0,
        "lancado_no_painel": round(lancado, 2), "itens_sem_lancamento": soltos,
        "diferenca": round(lancado - total, 2), "orcamento": cfg["orcamento"],
        "uso_orcamento": round(total / cfg["orcamento"] * 100, 1) if cfg["orcamento"] else None,
        "mes_anterior": round(anterior, 2),
        "por_categoria": por_cat, "por_loja": _agrupar(itens, lambda i: i["loja"] or "Sem loja"),
        "fora_do_mercado": [{"categoria": k, "valor": round(v, 2)} for k, v in sorted(fora.items())],
        "compras": lista_viagens,
    }


def resumo_ano(con, pid: int, ano: int) -> dict:
    garantir_mercado(con, pid)
    itens = _itens_do_periodo(con, pid, f"{ano:04d}")
    meses = []
    for m in range(1, 13):
        do_mes = [i for i in itens if int(i["data"][5:7]) == m]
        meses.append({"mes": m, "total": round(sum(i["valor"] for i in do_mes), 2),
                      "n_compras": len({(i["data"], i["loja"]) for i in do_mes}),
                      "por_categoria": {c["nome"]: c["valor"] for c in _agrupar(do_mes, lambda i: i["categoria"])}})
    por_prod = _agrupar(itens, lambda i: i["produto"])[:10]
    return {"ano": ano, "total": round(sum(i["valor"] for i in itens), 2), "meses": meses,
            "por_categoria": _agrupar(itens, lambda i: i["categoria"]),
            "por_loja": _agrupar(itens, lambda i: i["loja"] or "Sem loja"), "top_produtos": por_prod}


def _unidade_comum(itens: list[dict], padrao: str) -> str:
    cont = defaultdict(int)
    for i in itens:
        cont[i["unidade"]] += 1
    return max(cont, key=cont.get) if cont else padrao


def listar_produtos(con, pid: int, busca: str = "") -> list[dict]:
    garantir_mercado(con, pid)
    produtos = [dict(r) for r in con.execute(
        "SELECT * FROM mercado_produtos WHERE pessoa_id=? ORDER BY nome COLLATE NOCASE", (pid,))]
    itens = defaultdict(list)
    for r in con.execute("SELECT * FROM mercado_itens WHERE pessoa_id=? ORDER BY data, id", (pid,)):
        itens[r["produto_id"]].append(dict(r))
    termo = nomes.sem_acento(busca or "").upper().strip()
    out = []
    for p in produtos:
        if termo and termo not in nomes.sem_acento(p["nome"]).upper() \
                and termo not in nomes.sem_acento(p["categoria"]).upper():
            continue
        lista = itens.get(p["id"], [])
        un = _unidade_comum(lista, p["unidade"])
        mesma = [i for i in lista if i["unidade"] == un and i["qtd"]]
        precos = [(i["valor"] / i["qtd"], i) for i in mesma]
        lojas: dict[str, dict] = {}
        for pu, i in precos:
            l = lojas.setdefault(i["loja"] or "Sem loja", {"loja": i["loja"] or "Sem loja", "menor": pu, "n": 0,
                                                            "ultimo": pu, "ultima_data": i["data"]})
            l["n"] += 1
            l["menor"] = min(l["menor"], pu)
            l["ultimo"], l["ultima_data"] = pu, i["data"]
        menor = min(precos, key=lambda x: x[0]) if precos else None
        out.append({
            **p, "unidade_preco": un, "n": len(lista), "gasto": round(sum(i["valor"] for i in lista), 2),
            "ultima_data": lista[-1]["data"] if lista else None,
            "ultimo_preco": round(precos[-1][0], 4) if precos else None,
            "menor_preco": round(menor[0], 4) if menor else None,
            "menor_loja": menor[1]["loja"] if menor else None,
            "menor_data": menor[1]["data"] if menor else None,
            "media_preco": round(sum(x[0] for x in precos) / len(precos), 4) if precos else None,
            "lojas": [{**l, "menor": round(l["menor"], 4), "ultimo": round(l["ultimo"], 4)}
                      for l in sorted(lojas.values(), key=lambda x: x["menor"])],
        })
    return out


def historico_produto(con, pid: int, prod_id: int) -> dict:
    p = _produto(con, pid, prod_id)
    itens = [dict(r) | {"preco_unit": round(r["valor"] / r["qtd"], 4) if r["qtd"] else None}
             for r in con.execute("SELECT * FROM mercado_itens WHERE produto_id=? ORDER BY data DESC, id DESC",
                                  (prod_id,))]
    usados = defaultdict(int)
    for i in itens:
        usados[i["nome_original"]] += 1
    return {"produto": dict(p), "itens": itens,
            "nomes_usados": [{"nome": n, "n": q} for n, q in sorted(usados.items(), key=lambda x: -x[1])]}


def lojas(con, pid: int) -> list[str]:
    return [r["loja"] for r in con.execute(
        "SELECT loja, COUNT(*) n FROM mercado_itens WHERE pessoa_id=? AND loja<>'' GROUP BY loja "
        "ORDER BY n DESC", (pid,))]


# ----------------------------------------------------------- lista de compras
def lista_compras(con, pid: int, ano: int | None = None, mes: int | None = None) -> dict:
    """Lista do que comprar: base no mês escolhido (ou marcados à mão), menos o que há em casa."""
    garantir_mercado(con, pid)
    produtos = listar_produtos(con, pid)
    prefs = {r["produto_id"]: dict(r) for r in con.execute(
        "SELECT * FROM mercado_lista WHERE pessoa_id=?", (pid,))}
    do_mes = defaultdict(list)
    if ano and mes:
        for i in _itens_do_periodo(con, pid, _mes_prefixo(ano, mes)):
            do_mes[i["produto_id"]].append(i)
    linhas = []
    for p in produtos:
        base = do_mes.get(p["id"], [])
        pref = prefs.get(p["id"])
        if not base and not (pref and pref["incluir"]):
            continue
        un = _unidade_comum(base, p["unidade_preco"] or p["unidade"])
        qtd_base = round(sum(i["qtd"] for i in base if i["unidade"] == un), 3) if base else 1
        # sem marca explícita, entra na lista o que foi comprado no mês-base
        incluir = bool(pref["incluir"]) if pref and pref["incluir"] is not None else bool(base)
        pedir = pref["qtd"] if pref and pref["qtd"] is not None else qtd_base
        estoque = pref["estoque"] if pref else None
        comprar = max(round(pedir - (estoque or 0), 3), 0) if incluir else 0
        melhor = _melhor_preco(con, pid, p["id"], un)
        linhas.append({
            "produto_id": p["id"], "produto": p["nome"], "categoria": p["categoria"], "unidade": un,
            "qtd_base": qtd_base, "incluir": incluir, "qtd": pedir, "estoque": estoque, "comprar": comprar,
            "loja": melhor["loja"] if melhor else None, "preco_unit": melhor["preco"] if melhor else None,
            "estimado": round(comprar * melhor["preco"], 2) if melhor else 0.0,
        })
    linhas.sort(key=lambda x: (x["categoria"].lower(), x["produto"].lower()))
    marcados = [l for l in linhas if l["incluir"] and l["comprar"] > 0]
    total = round(sum(l["estimado"] for l in marcados), 2)
    orc = obter_config(con, pid)["orcamento"]
    return {"base": {"ano": ano, "mes": mes}, "linhas": linhas, "n_comprar": len(marcados),
            "estimado": total, "orcamento": orc, "saldo": round(orc - total, 2) if orc else None}


def _melhor_preco(con, pid: int, prod_id: int, unidade: str):
    r = con.execute(
        "SELECT loja, valor/qtd AS pu FROM mercado_itens WHERE produto_id=? AND unidade=? AND qtd>0 "
        "ORDER BY pu ASC, data DESC LIMIT 1", (prod_id, unidade)).fetchone()
    return {"loja": r["loja"] or "Sem loja", "preco": round(r["pu"], 4)} if r else None


def gravar_lista(con, pid: int, prod_id: int, d: dict) -> dict:
    _produto(con, pid, prod_id)
    atual = con.execute("SELECT * FROM mercado_lista WHERE pessoa_id=? AND produto_id=?",
                        (pid, prod_id)).fetchone()
    v = dict(atual) if atual else {"incluir": None, "qtd": None, "estoque": None}
    if "incluir" in d:
        v["incluir"] = None if d["incluir"] is None else (1 if d["incluir"] else 0)
    for campo, rotulo in (("qtd", "Quantidade"), ("estoque", "Estoque")):
        if campo in d:
            v[campo] = None if d[campo] in (None, "") else _decimal(d[campo], rotulo, positivo=False)
    con.execute(
        "INSERT OR REPLACE INTO mercado_lista (pessoa_id, produto_id, incluir, qtd, estoque) VALUES (?,?,?,?,?)",
        (pid, prod_id, v["incluir"], v["qtd"], v["estoque"]))
    con.commit()
    return {"produto_id": prod_id, "incluir": v["incluir"], "qtd": v["qtd"], "estoque": v["estoque"]}


def limpar_ajustes_lista(con, pid: int) -> None:
    con.execute("UPDATE mercado_lista SET qtd=NULL, estoque=NULL WHERE pessoa_id=?", (pid,))
    con.commit()
