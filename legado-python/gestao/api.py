"""Camada de API: validação, CRUD genérico e rotas JSON (sem dependências externas)."""
from __future__ import annotations

import json
import re
import sqlite3
from dataclasses import dataclass, field
from typing import Any, Callable

from . import backup, calc, invest, mercado, seed


class ErroApi(Exception):
    def __init__(self, mensagem: str, status: int = 400):
        super().__init__(mensagem)
        self.status = status


# ------------------------------------------------------------------ coerções
def _texto(v):
    return "" if v is None else str(v).strip()


def _int(v):
    if v in (None, ""):
        return 0
    try:
        return int(float(v))
    except (TypeError, ValueError):
        raise ErroApi(f"Número inválido: {v!r}")


def _float(v):
    if v in (None, ""):
        return 0.0
    if isinstance(v, str):
        v = v.replace("R$", "").strip()
        if "," in v:
            v = v.replace(".", "").replace(",", ".")
    try:
        return round(float(v), 2)
    except (TypeError, ValueError):
        raise ErroApi(f"Valor inválido: {v!r}")


def _qtd(v):
    """Quantidade com até 8 casas (cripto). Aceita vírgula decimal."""
    if v in (None, ""):
        return 0.0
    if isinstance(v, str):
        v = v.strip().replace(" ", "")
        if "," in v:
            v = v.replace(".", "").replace(",", ".")
    try:
        n = round(float(v), 8)
    except (TypeError, ValueError):
        raise ErroApi(f"Quantidade inválida: {v!r}")
    if n < 0:
        raise ErroApi("Quantidade não pode ser negativa.")
    return n


def _preco(v):
    """Preço unitário com até 6 casas, nunca negativo."""
    n = _qtd(v)
    return round(n, 6)


def _pos(v):
    n = _float(v)
    if n < 0:
        raise ErroApi("O valor não pode ser negativo.")
    return n


def _ticker(v):
    t = re.sub(r"\s+", " ", _texto(v))
    if not t:
        raise ErroApi("Informe o código do ativo.")
    if " " not in t:              # códigos (PETR4, BTC) em maiúsculas; nomes como "Tesouro Selic" ficam como digitados
        t = t.upper()
    return t[:40]


def _bool(v):
    return 1 if v in (True, 1, "1", "true", "True", "sim", "Sim") else 0


def _fk(v):
    if v in (None, "", 0, "0"):
        return None
    try:
        return int(v)
    except (TypeError, ValueError):
        raise ErroApi("Referência inválida: informe o número do registro.")


def _enum(*opcoes):
    def f(v):
        if v not in opcoes:
            raise ErroApi(f"Valor inválido: {v!r}. Use um de: {', '.join(opcoes)}")
        return v
    return f


def _ym(v):
    if v in (None, ""):
        return None
    if not re.fullmatch(r"\d{4}-(0[1-9]|1[0-2])", str(v)):
        raise ErroApi(f"Mês inválido: {v!r} (use AAAA-MM)")
    return str(v)


def _ym_obrig(v):
    r = _ym(v)
    if r is None:
        raise ErroApi("Informe o mês inicial (AAAA-MM).")
    return r


def _cor(v):
    v = _texto(v)
    if not re.fullmatch(r"#[0-9a-fA-F]{6}", v):
        raise ErroApi("Cor inválida (use #rrggbb).")
    return v


def _json(v):
    if isinstance(v, str):
        try:
            v = json.loads(v or "{}")
        except ValueError:
            raise ErroApi("Dados inválidos.")
    if not isinstance(v, dict):
        raise ErroApi("Dados inválidos.")
    return json.dumps(v, ensure_ascii=False)


# ------------------------------------------------------------------- recursos
@dataclass
class Recurso:
    tabela: str
    campos: dict[str, Callable]
    obrigatorios: tuple = ()
    ordem: str = "ordem, id"
    fks: dict[str, str] = field(default_factory=dict)   # campo -> tabela


RECURSOS: dict[str, Recurso] = {
    "categorias": Recurso(
        "categorias",
        {"emoji": _texto, "nome": _texto, "descricao": _texto, "ordem": _int, "ativa": _bool,
         "itens": _bool},
        ("nome",)),
    "cartoes": Recurso(
        "cartoes",
        {"nome": _texto, "banco": _texto, "limite": _float, "dia_fechamento": _int,
         "cor": _cor, "ordem": _int, "ativo": _bool}, ("nome",)),
    "fixas": Recurso(
        "fixas",
        {"descricao": _texto, "dia": _int, "tipo": _enum(*calc.TIPOS), "valor": _float,
         "categoria_id": _fk, "forma": _enum(*calc.FORMAS), "cartao_id": _fk,
         "observacao": _texto, "inicio": _ym, "fim": _ym, "ordem": _int},
        ("descricao",), fks={"categoria_id": "categorias", "cartao_id": "cartoes"}),
    "metas": Recurso(
        "metas",
        {"nome": _texto, "valor_total": _float, "valor_inicial": _float, "cor": _cor,
         "ordem": _int, "ativa": _bool}, ("nome",)),
    "parcelamentos": Recurso(
        "parcelamentos",
        {"descricao": _texto, "cartao_id": _fk, "dia": _int, "valor_total": _float,
         "parcelas": _int, "valor_parcela": _float, "inicio": _ym_obrig,
         "categoria_id": _fk, "observacao": _texto},
        ("descricao", "inicio"), ordem="inicio DESC, id DESC",
        fks={"categoria_id": "categorias", "cartao_id": "cartoes"}),
    "objetivos": Recurso(
        "objetivos_ano", {"ano": _int, "texto": _texto, "feito": _bool, "ordem": _int},
        ("texto", "ano")),
    "patrimonio": Recurso(
        "patrimonio",
        {"secao": _enum(*calc.SECOES_PATRIMONIO), "nome": _texto, "valor": _float,
         "atualizado_em": _texto, "dados": _json, "ordem": _int}, ("secao",)),
    "invest_classes": Recurso(
        "invest_classes",
        {"chave": _texto, "nome": _texto, "pct_ideal": _pos, "retorno": _float, "volatilidade": _pos,
         "modo": _enum("nota", "percentual"), "por_valor": _bool, "fracionavel": _bool,
         "cor": _cor, "ordem": _int}, ("nome",), ordem="ordem, id"),
    "invest_ativos": Recurso(
        "invest_ativos",
        {"classe_id": _fk, "ticker": _ticker, "nome": _texto, "setor": _texto, "nota": _pos,
         "pct_alvo": _pos, "quantidade": _qtd, "preco_medio": _preco, "preco_atual": _preco,
         "moeda": _enum("BRL", "USD"), "preco_em": _texto, "status": _enum(*invest.STATUS),
         "dividendo_12m": _preco, "lpa": _preco, "vpa": _preco, "obs": _texto, "ordem": _int},
        ("classe_id", "ticker"), ordem="ordem, id", fks={"classe_id": "invest_classes"}),
    "invest_caixa": Recurso(
        "invest_caixa", {"instituicao": _texto, "valor": _float, "obs": _texto, "ordem": _int},
        ("instituicao",), ordem="ordem, id"),
    "invest_movs": Recurso(
        "invest_movs", {"origem": _texto, "destino": _texto, "valor": _pos, "obs": _texto,
                        "feito": _bool, "ordem": _int}, ("destino",), ordem="ordem, id"),
    "invest_notas": Recurso(
        "invest_notas", {"texto": _texto, "feito": _bool, "ordem": _int}, ("texto",),
        ordem="feito, ordem, id"),
    "mercado_categorias": Recurso(
        "mercado_categorias", {"nome": _texto, "emoji": _texto, "categoria_id": _fk, "ordem": _int},
        ("nome",), ordem="ordem, nome", fks={"categoria_id": "categorias"}),
    "lancamentos": Recurso(
        "lancamentos",
        {"ano": _int, "mes": _int, "dia": _int, "descricao": _texto,
         "tipo": _enum(*calc.TIPOS), "valor": _float, "categoria_id": _fk,
         "forma": _enum(*calc.FORMAS), "cartao_id": _fk, "pago": _bool,
         "observacao": _texto, "meta_id": _fk}, (),
        ordem="ano, mes, dia, id",
        fks={"categoria_id": "categorias", "cartao_id": "cartoes", "meta_id": "metas"}),
}


# ---------------------------------------------------------------- utilitários
def _checar_pessoa(con, pid: int) -> None:
    if not con.execute("SELECT 1 FROM pessoas WHERE id=?", (pid,)).fetchone():
        raise ErroApi("Pessoa não encontrada.", 404)


def _checar_fks(con, rec: Recurso, dados: dict, pid: int) -> None:
    for campo, tabela in rec.fks.items():
        v = dados.get(campo)
        if v is not None and not con.execute(
                f"SELECT 1 FROM {tabela} WHERE id=? AND pessoa_id=?", (v, pid)).fetchone():
            raise ErroApi(f"{campo} não pertence a esta pessoa.")


def _coagir(rec: Recurso, body: dict, parcial: bool) -> dict:
    return {nome: fn(body[nome]) for nome, fn in rec.campos.items() if nome in body}


def _linha(con, rec: Recurso, pid: int, rid: int) -> sqlite3.Row:
    row = con.execute(f"SELECT * FROM {rec.tabela} WHERE id=? AND pessoa_id=?",
                      (rid, pid)).fetchone()
    if not row:
        raise ErroApi("Registro não encontrado.", 404)
    return row


def _serializar(rec_nome: str, row: sqlite3.Row) -> dict:
    d = dict(row)
    if rec_nome == "patrimonio":
        d["dados"] = calc._dados(row)
    return d


# --------------------------------------------------------------- CRUD genérico
def listar(con, nome: str, pid: int, query: dict) -> list[dict]:
    rec = RECURSOS[nome]
    if nome.startswith("invest_"):
        invest.garantir_invest(con, pid)
    if nome.startswith("mercado_"):
        mercado.garantir_mercado(con, pid)
    if nome == "parcelamentos":
        return calc.listar_parcelamentos(con, pid)
    sql = f"SELECT * FROM {rec.tabela} WHERE pessoa_id=?"
    params: list = [pid]
    for filtro in ("ano", "mes", "secao"):
        if filtro in query and filtro in rec.campos:
            sql += f" AND {filtro}=?"
            params.append(query[filtro])
    sql += f" ORDER BY {rec.ordem}"
    return [_serializar(nome, r) for r in con.execute(sql, params)]


def criar(con, nome: str, pid: int, body: dict) -> dict:
    rec = RECURSOS[nome]
    if nome.startswith("invest_"):
        invest.garantir_invest(con, pid)
    if nome.startswith("mercado_"):
        mercado.garantir_mercado(con, pid)
    dados = _coagir(rec, body, parcial=False)
    for o in rec.obrigatorios:
        if o not in dados or dados[o] in ("", None):
            raise ErroApi(f"Campo obrigatório: {o}")
    _checar_fks(con, rec, dados, pid)
    _ajustes_antes(nome, dados, None)
    _validar_extra(con, nome, pid, dados, None)

    if nome == "lancamentos":
        if not (1 <= dados.get("mes", 0) <= 12) or dados.get("ano", 0) < 1900:
            raise ErroApi("Informe ano e mês válidos.")
        calc.garantir_mes(con, pid, dados["ano"], dados["mes"])
        dados["dia"] = calc.dia_valido(dados["ano"], dados["mes"], dados.get("dia") or 1)
    if nome == "fixas":
        dados.setdefault("ordem", con.execute(
            "SELECT COALESCE(MAX(ordem),0)+1 FROM fixas WHERE pessoa_id=?", (pid,)).fetchone()[0])
    cols = ["pessoa_id", *dados.keys()]
    cur = con.execute(
        f"INSERT INTO {rec.tabela} ({','.join(cols)}) VALUES ({','.join('?' * len(cols))})",
        [pid, *dados.values()])
    rid = cur.lastrowid
    con.commit()
    if nome == "fixas":
        calc.aplicar_fixa_nos_meses(con, rid)
    return _serializar(nome, _linha(con, rec, pid, rid))


def atualizar(con, nome: str, pid: int, rid: int, body: dict) -> dict:
    rec = RECURSOS[nome]
    atual = _linha(con, rec, pid, rid)
    dados = _coagir(rec, body, parcial=True)
    for o in rec.obrigatorios:
        if o in dados and dados[o] in ("", None):
            raise ErroApi(f"Campo obrigatório: {o}")
    _checar_fks(con, rec, dados, pid)
    _ajustes_antes(nome, dados, atual)
    _validar_extra(con, nome, pid, dados, atual)

    if nome == "lancamentos":
        # mudar de mês/ano move o lançamento
        ano = dados.get("ano", atual["ano"])
        mes = dados.get("mes", atual["mes"])
        if not (1 <= mes <= 12):
            raise ErroApi("Mês inválido.")
        calc.garantir_mes(con, pid, ano, mes)
        if "dia" in dados or "mes" in dados or "ano" in dados:
            dados["dia"] = calc.dia_valido(ano, mes, dados.get("dia", atual["dia"]))
        if atual["fixa_id"] and any(k not in ("pago", "meta_id") for k in dados):
            dados["editado"] = 1
    if dados:
        sets = ", ".join(f"{k}=?" for k in dados)
        con.execute(f"UPDATE {rec.tabela} SET {sets} WHERE id=? AND pessoa_id=?",
                    [*dados.values(), rid, pid])
        con.commit()
    if nome == "fixas":
        calc.aplicar_fixa_nos_meses(con, rid)
    if nome == "mercado_categorias" and "nome" in dados and dados["nome"] != atual["nome"]:
        con.execute("UPDATE mercado_produtos SET categoria=? WHERE pessoa_id=? AND categoria=?",
                    (dados["nome"], pid, atual["nome"]))
        con.commit()
    return _serializar(nome, _linha(con, rec, pid, rid))


def _validar_extra(con, nome: str, pid: int, dados: dict, atual) -> None:
    """Regras que dependem de outras linhas do banco (duplicidade, vínculos)."""
    ident = atual["id"] if atual else None
    if nome == "invest_ativos" and "ticker" in dados:
        igual = con.execute(
            "SELECT id FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=UPPER(?) AND id IS NOT ?",
            (pid, dados["ticker"], ident)).fetchone()
        if igual:
            raise ErroApi(f"Já existe um ativo com o código {dados['ticker']}.")
    if nome == "invest_classes" and dados.get("pct_ideal", 0) > 100:
        raise ErroApi("O percentual ideal não pode passar de 100%.")
    if nome == "mercado_categorias" and "nome" in dados:
        igual = con.execute(
            "SELECT id FROM mercado_categorias WHERE pessoa_id=? AND UPPER(nome)=UPPER(?) AND id IS NOT ?",
            (pid, dados["nome"], ident)).fetchone()
        if igual:
            raise ErroApi(f"Já existe a categoria {dados['nome']}.")
    if nome == "lancamentos" and atual and "valor" in dados and dados["valor"] != atual["valor"]:
        if con.execute("SELECT 1 FROM mercado_itens WHERE lancamento_id=?", (atual["id"],)).fetchone():
            raise ErroApi("Este lançamento tem itens de mercado: altere os itens para mudar o valor.")


def _ajustes_antes(nome: str, dados: dict, atual) -> None:
    """Regras de consistência que dependem do tipo de registro."""
    if nome in ("lancamentos", "fixas"):
        forma = dados.get("forma", atual["forma"] if atual else None)
        if forma is not None and forma != "cartao":
            dados["cartao_id"] = None
    if nome == "lancamentos":
        tipo = dados.get("tipo", atual["tipo"] if atual else None)
        if tipo is not None and tipo != "Poupança":
            dados["meta_id"] = None
    if nome == "parcelamentos":
        n = dados.get("parcelas", atual["parcelas"] if atual else 1)
        if n < 1:
            raise ErroApi("O número de parcelas deve ser pelo menos 1.")
        vt = dados.get("valor_total", atual["valor_total"] if atual else 0)
        vp = dados.get("valor_parcela", atual["valor_parcela"] if atual else 0)
        if not vp and vt:
            dados["valor_parcela"] = round(vt / n, 2)
    for k in ("dia", "dia_fechamento"):
        if k in dados and not (0 <= dados[k] <= 31):
            raise ErroApi("O dia deve estar entre 1 e 31.")


def excluir(con, nome: str, pid: int, rid: int) -> dict:
    rec = RECURSOS[nome]
    _linha(con, rec, pid, rid)
    if nome == "mercado_categorias":
        usada = con.execute(
            "SELECT COUNT(*) FROM mercado_produtos p JOIN mercado_categorias c "
            "ON c.pessoa_id=p.pessoa_id AND c.nome=p.categoria WHERE c.id=?", (rid,)).fetchone()[0]
        if usada:
            raise ErroApi(f"Há {usada} produto(s) nesta categoria. Mova-os para outra antes de excluir.")
    if nome == "fixas":
        # entradas fixas futuras ainda não pagas/editadas somem; o histórico permanece
        con.execute("DELETE FROM lancamentos WHERE fixa_id=? AND pago=0 AND editado=0",
                    (rid,))
    con.execute(f"DELETE FROM {rec.tabela} WHERE id=? AND pessoa_id=?", (rid, pid))
    con.commit()
    return {"ok": True}


# -------------------------------------------------------------- rotas especiais
def estado(con) -> dict:
    return {
        "pessoas": [dict(r) for r in con.execute("SELECT * FROM pessoas ORDER BY id")],
        "hoje": calc.hoje().isoformat(),
        "meses": calc.MESES, "tipos": list(calc.TIPOS), "formas": list(calc.FORMAS),
    }


def criar_pessoa(con, body: dict) -> dict:
    try:
        pid = seed.criar_pessoa(con, _texto(body.get("nome")), body.get("cor") and _cor(body["cor"]))
    except ValueError as e:
        raise ErroApi(str(e))
    return dict(con.execute("SELECT * FROM pessoas WHERE id=?", (pid,)).fetchone())


def atualizar_pessoa(con, pid: int, body: dict) -> dict:
    _checar_pessoa(con, pid)
    if "nome" in body:
        nome = _texto(body["nome"])
        if not nome:
            raise ErroApi("Informe o nome.")
        con.execute("UPDATE pessoas SET nome=? WHERE id=?", (nome, pid))
    if "cor" in body:
        con.execute("UPDATE pessoas SET cor=? WHERE id=?", (_cor(body["cor"]), pid))
    con.commit()
    return dict(con.execute("SELECT * FROM pessoas WHERE id=?", (pid,)).fetchone())


def excluir_pessoa(con, pid: int) -> dict:
    _checar_pessoa(con, pid)
    con.execute("DELETE FROM pessoas WHERE id=?", (pid,))
    con.commit()
    return {"ok": True}


def atualizar_config(con, pid: int, body: dict) -> dict:
    campos = {"pct_necessidades": _float, "pct_desejos": _float, "pct_poupanca": _float,
              "renda_planejada": _float, "limite_verde": _float}
    dados = {k: fn(body[k]) for k, fn in campos.items() if k in body}
    for k, v in dados.items():
        if v < 0:
            raise ErroApi("Os valores não podem ser negativos.")
    if dados:
        sets = ", ".join(f"{k}=?" for k in dados)
        con.execute(f"UPDATE config SET {sets} WHERE pessoa_id=?", [*dados.values(), pid])
        con.commit()
    cfg = calc.obter_config(con, pid)
    cfg["soma_pct"] = round(cfg["pct_necessidades"] + cfg["pct_desejos"] + cfg["pct_poupanca"], 2)
    return cfg


def atualizar_mes(con, pid: int, ano: int, mes: int, body: dict) -> dict:
    calc.garantir_mes(con, pid, ano, mes)
    v = body.get("renda_planejada")
    con.execute("UPDATE meses SET renda_planejada=? WHERE pessoa_id=? AND ano=? AND mes=?",
                (None if v in (None, "") else _float(v), pid, ano, mes))
    con.commit()
    return calc.resumo_mes(con, pid, ano, mes)


def marcar_pagos(con, pid: int, body: dict) -> dict:
    ids = [int(i) for i in body.get("ids", [])]
    pago = _bool(body.get("pago", True))
    if ids:
        marcas = ",".join("?" * len(ids))
        con.execute(f"UPDATE lancamentos SET pago=? WHERE pessoa_id=? AND id IN ({marcas})",
                    [pago, pid, *ids])
        con.commit()
    return {"ok": True, "alterados": len(ids)}


def copiar_mes(con, pid: int, body: dict) -> dict:
    """Copia os lançamentos variáveis de um mês para outro (como modelo, sem pagar)."""
    de, para = body.get("de") or {}, body.get("para") or {}
    a1, m1, a2, m2 = _int(de.get("ano")), _int(de.get("mes")), _int(para.get("ano")), _int(para.get("mes"))
    if not (1 <= m1 <= 12 and 1 <= m2 <= 12):
        raise ErroApi("Mês inválido.")
    calc.garantir_mes(con, pid, a2, m2)
    n = 0
    for l in con.execute(
            "SELECT * FROM lancamentos WHERE pessoa_id=? AND ano=? AND mes=? AND fixa_id IS NULL",
            (pid, a1, m1)).fetchall():
        con.execute(
            """INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor,
               categoria_id, forma, cartao_id, pago, observacao, meta_id)
               VALUES (?,?,?,?,?,?,?,?,?,?,0,?,?)""",
            (pid, a2, m2, calc.dia_valido(a2, m2, l["dia"]), l["descricao"], l["tipo"],
             l["valor"], l["categoria_id"], l["forma"], l["cartao_id"], l["observacao"],
             l["meta_id"]))
        n += 1
    con.commit()
    return {"ok": True, "copiados": n}


# ---------------------------------------------------------------------- rotas
@dataclass
class Req:
    con: sqlite3.Connection
    metodo: str
    caminho: str
    query: dict
    body: Any
    bruto: bytes = b""


Rota = tuple[str, "re.Pattern", Callable[..., Any]]
ROTAS: list[Rota] = []


def rota(metodo: str, padrao: str):
    def deco(fn):
        ROTAS.append((metodo, re.compile(f"^{padrao}$"), fn))
        return fn
    return deco


@rota("GET", r"/api/estado")
def _r_estado(r: Req):
    return estado(r.con)


@rota("POST", r"/api/pessoas")
def _r_pessoa_nova(r: Req):
    return criar_pessoa(r.con, r.body or {})


@rota("PUT", r"/api/pessoas/(\d+)")
def _r_pessoa_edit(r: Req, pid):
    return atualizar_pessoa(r.con, int(pid), r.body or {})


@rota("DELETE", r"/api/pessoas/(\d+)")
def _r_pessoa_del(r: Req, pid):
    return excluir_pessoa(r.con, int(pid))


@rota("GET", r"/api/p/(\d+)/config")
def _r_config(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    cfg = calc.obter_config(r.con, int(pid))
    cfg["soma_pct"] = round(cfg["pct_necessidades"] + cfg["pct_desejos"] + cfg["pct_poupanca"], 2)
    return cfg


@rota("PUT", r"/api/p/(\d+)/config")
def _r_config_put(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return atualizar_config(r.con, int(pid), r.body or {})


@rota("GET", r"/api/p/(\d+)/mes/(\d{4})/(\d{1,2})")
def _r_mes(r: Req, pid, ano, mes):
    _checar_pessoa(r.con, int(pid))
    if not 1 <= int(mes) <= 12:
        raise ErroApi("Mês inválido.")
    return calc.resumo_mes(r.con, int(pid), int(ano), int(mes))


@rota("PUT", r"/api/p/(\d+)/mes/(\d{4})/(\d{1,2})")
def _r_mes_put(r: Req, pid, ano, mes):
    _checar_pessoa(r.con, int(pid))
    return atualizar_mes(r.con, int(pid), int(ano), int(mes), r.body or {})


@rota("GET", r"/api/p/(\d+)/ano/(\d{4})")
def _r_ano(r: Req, pid, ano):
    _checar_pessoa(r.con, int(pid))
    return calc.resumo_ano(r.con, int(pid), int(ano))


@rota("GET", r"/api/p/(\d+)/metas-resumo/(\d{4})")
def _r_metas(r: Req, pid, ano):
    _checar_pessoa(r.con, int(pid))
    return calc.resumo_metas(r.con, int(pid), int(ano))


@rota("GET", r"/api/p/(\d+)/patrimonio-resumo")
def _r_patr(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return calc.resumo_patrimonio(r.con, int(pid))


@rota("GET", r"/api/geral/mes/(\d{4})/(\d{1,2})")
def _r_geral_mes(r: Req, ano, mes):
    if not 1 <= int(mes) <= 12:
        raise ErroApi("Mês inválido.")
    return calc.resumo_geral_mes(r.con, int(ano), int(mes))


@rota("GET", r"/api/geral/ano/(\d{4})")
def _r_geral_ano(r: Req, ano):
    return calc.resumo_geral_ano(r.con, int(ano))


@rota("GET", r"/api/geral/patrimonio")
def _r_geral_patr(r: Req):
    return calc.resumo_geral_patrimonio(r.con)


@rota("POST", r"/api/p/(\d+)/lancamentos/marcar")
def _r_marcar(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return marcar_pagos(r.con, int(pid), r.body or {})


@rota("POST", r"/api/p/(\d+)/copiar-mes")
def _r_copiar(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return copiar_mes(r.con, int(pid), r.body or {})


@rota("GET", r"/api/p/(\d+)/(\w+)")
def _r_lista(r: Req, pid, nome):
    if nome not in RECURSOS:
        raise ErroApi("Recurso desconhecido.", 404)
    _checar_pessoa(r.con, int(pid))
    return listar(r.con, nome, int(pid), r.query)


@rota("POST", r"/api/p/(\d+)/(\w+)")
def _r_criar(r: Req, pid, nome):
    if nome not in RECURSOS:
        raise ErroApi("Recurso desconhecido.", 404)
    _checar_pessoa(r.con, int(pid))
    return criar(r.con, nome, int(pid), r.body or {})


@rota("PUT", r"/api/p/(\d+)/(\w+)/(\d+)")
def _r_atualizar(r: Req, pid, nome, rid):
    if nome not in RECURSOS:
        raise ErroApi("Recurso desconhecido.", 404)
    return atualizar(r.con, nome, int(pid), int(rid), r.body or {})


@rota("DELETE", r"/api/p/(\d+)/(\w+)/(\d+)")
def _r_excluir(r: Req, pid, nome, rid):
    if nome not in RECURSOS:
        raise ErroApi("Recurso desconhecido.", 404)
    return excluir(r.con, nome, int(pid), int(rid))


@rota("GET", r"/api/backup")
def _r_backup(r: Req):
    return backup.exportar(r.con)


@rota("POST", r"/api/restaurar")
def _r_restaurar(r: Req):
    try:
        backup.restaurar(r.con, r.body or {})
    except ValueError as e:
        raise ErroApi(str(e))
    return {"ok": True}


@rota("POST", r"/api/importar-xlsx")
def _r_importar(r: Req):
    try:
        from . import importar_xlsx
    except ImportError:
        raise ErroApi("Para importar planilhas, instale o openpyxl: pip install openpyxl", 501)
    if not r.bruto:
        raise ErroApi("Envie o arquivo .xlsx no corpo da requisição.")
    nome = r.query.get("pessoa", "").strip()
    if not nome:
        raise ErroApi("Informe o nome da pessoa.")
    try:
        ano = int(r.query.get("ano") or calc.hoje().year)
        return importar_xlsx.importar_bytes(r.con, r.bruto, nome, ano)
    except importar_xlsx.ErroImportacao as e:
        raise ErroApi(str(e))


# módulos de rotas específicas (importados no fim para reaproveitar `rota`, `Req` e `ErroApi`)
from . import api_invest, api_mercado  # noqa: E402,F401


def despachar(req: Req):
    if req.metodo in ("POST", "PUT") and req.body is not None and not isinstance(req.body, dict):
        raise ErroApi("Corpo inválido: envie um objeto JSON.")
    achou_caminho = False
    for metodo, padrao, fn in ROTAS:
        m = padrao.match(req.caminho)
        if not m:
            continue
        achou_caminho = True
        if metodo == req.metodo:
            return fn(req, *m.groups())
    if achou_caminho:
        raise ErroApi("Método não permitido.", 405)
    raise ErroApi("Rota não encontrada.", 404)
