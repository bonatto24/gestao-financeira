"""Rotas de Investimentos (resumo, rebalanceamento, projeções, operações, cotações)."""
from __future__ import annotations

from . import calc, invest
from .api import ErroApi, Req, _checar_pessoa, _float, _int, _pos, rota

CONFIG_CAMPOS = {
    "aporte": (_pos, 0, 1e12), "aporte_mensal": (_pos, 0, 1e12),
    "reajuste_aporte": (_float, -50, 100), "inflacao": (_float, -50, 100),
    "cambio": (_pos, 0.0001, 1000), "banda_pp": (_pos, 0, 100), "limite_ativo": (_pos, 0, 100),
    "renda_meta": (_pos, 0, 1e12), "taxa_retirada": (_pos, 0, 100),
    "horizonte": (_int, 1, 50), "delta_cenario": (_pos, 0, 50),
    "correlacao": (_float, 0, 0.99), "dy_alvo": (_pos, 0, 100),
    "isencao_acoes": (_pos, 0, 1e12), "isencao_cripto": (_pos, 0, 1e12),
}


def atualizar_config(con, pid: int, body: dict) -> dict:
    invest.garantir_invest(con, pid)
    dados = {}
    for campo, (fn, minimo, maximo) in CONFIG_CAMPOS.items():
        if campo in body:
            v = fn(body[campo])
            if not minimo <= v <= maximo:
                raise ErroApi(f"{campo}: use um valor entre {minimo:g} e {maximo:g}.")
            dados[campo] = v
    if dados:
        sets = ", ".join(f"{k}=?" for k in dados)
        con.execute(f"UPDATE invest_config SET {sets} WHERE pessoa_id=?", [*dados.values(), pid])
        con.commit()
    return invest.obter_config(con, pid)


def _q_float(query: dict, nome: str, padrao=None):
    if query.get(nome) in (None, ""):
        return padrao
    try:
        return float(str(query[nome]).replace(",", "."))
    except ValueError:
        raise ErroApi(f"Parâmetro inválido: {nome}")


@rota("GET", r"/api/p/(\d+)/invest/resumo")
def _r_resumo(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    aporte = _q_float(r.query, "aporte")
    return invest.resumo(r.con, int(pid), aporte=aporte)


@rota("GET", r"/api/p/(\d+)/invest/config")
def _r_config(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.obter_config(r.con, int(pid))


@rota("PUT", r"/api/p/(\d+)/invest/config")
def _r_config_put(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return atualizar_config(r.con, int(pid), r.body or {})


@rota("GET", r"/api/p/(\d+)/invest/projecao")
def _r_projecao(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.projetar(r.con, int(pid), anos=int(_q_float(r.query, "anos", 30)),
                           aporte_mensal=_q_float(r.query, "aporte_mensal"))


@rota("GET", r"/api/p/(\d+)/invest/monte-carlo")
def _r_mc(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.monte_carlo(r.con, int(pid), anos=int(_q_float(r.query, "anos", 30)),
                              caminhos=int(_q_float(r.query, "caminhos", 400)),
                              aporte_mensal=_q_float(r.query, "aporte_mensal"))


@rota("GET", r"/api/p/(\d+)/invest/ops")
def _r_ops(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.listar_ops(r.con, int(pid), r.query)


@rota("POST", r"/api/p/(\d+)/invest/ops")
def _r_ops_nova(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    try:
        return invest.registrar_op(r.con, int(pid), r.body or {})
    except invest.ErroInvest as e:
        raise ErroApi(str(e))


@rota("PUT", r"/api/p/(\d+)/invest/ops/(\d+)")
def _r_ops_edit(r: Req, pid, oid):
    _checar_pessoa(r.con, int(pid))
    atual = r.con.execute("SELECT * FROM invest_ops WHERE id=? AND pessoa_id=?",
                          (int(oid), int(pid))).fetchone()
    if not atual:
        raise ErroApi("Operação não encontrada.", 404)
    body = r.body or {}
    dados = {}
    if "data" in body:
        import datetime as _dt
        try:
            _dt.date.fromisoformat(str(body["data"])[:10])
        except ValueError:
            raise ErroApi("Data inválida.")
        dados["data"] = str(body["data"])[:10]
    for campo in ("quantidade", "preco", "total", "taxas"):
        if campo in body:
            v = _float(body[campo]) if campo in ("total", "taxas") else float(body[campo] or 0)
            if v < 0:
                raise ErroApi(f"{campo} não pode ser negativo.")
            dados[campo] = v
    if "obs" in body:
        dados["obs"] = str(body["obs"] or "").strip()
    if dados:
        sets = ", ".join(f"{k}=?" for k in dados)
        r.con.execute(f"UPDATE invest_ops SET {sets} WHERE id=?", [*dados.values(), int(oid)])
        r.con.commit()
    return dict(r.con.execute("SELECT * FROM invest_ops WHERE id=?", (int(oid),)).fetchone())


@rota("DELETE", r"/api/p/(\d+)/invest/ops/(\d+)")
def _r_ops_del(r: Req, pid, oid):
    _checar_pessoa(r.con, int(pid))
    op = r.con.execute("SELECT * FROM invest_ops WHERE id=? AND pessoa_id=?",
                       (int(oid), int(pid))).fetchone()
    if not op:
        raise ErroApi("Operação não encontrada.", 404)
    r.con.execute("DELETE FROM invest_ops WHERE id=?", (int(oid),))
    r.con.commit()
    out = {"ok": True}
    if op["aplicado"]:
        out["aviso"] = "A quantidade e o preço médio do ativo não foram alterados. Ajuste-os no ativo, se preciso."
    return out


@rota("POST", r"/api/p/(\d+)/invest/precos")
def _r_precos(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    body = r.body or {}
    try:
        return invest.atualizar_precos(r.con, int(pid), body.get("texto", ""), body.get("precos"))
    except invest.ErroInvest as e:
        raise ErroApi(str(e))


@rota("GET", r"/api/p/(\d+)/invest/evolucao")
def _r_evolucao(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.evolucao(r.con, int(pid))


@rota("POST", r"/api/p/(\d+)/invest/snapshot")
def _r_snapshot(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    return invest.registrar_snapshot(r.con, int(pid))


@rota("GET", r"/api/p/(\d+)/invest/impostos/(\d{4})")
def _r_impostos(r: Req, pid, ano):
    _checar_pessoa(r.con, int(pid))
    return invest.impostos(r.con, int(pid), int(ano))


@rota("GET", r"/api/geral/invest")
def _r_geral(r: Req):
    """Patrimônio investido de todas as pessoas, somado por classe."""
    pessoas = [dict(p) for p in r.con.execute("SELECT * FROM pessoas ORDER BY id")]
    por_pessoa, classes, total = [], {}, 0.0
    for p in pessoas:
        res = invest.resumo(r.con, p["id"])
        por_pessoa.append({"id": p["id"], "nome": p["nome"], "cor": p["cor"],
                           "patrimonio": res["totais"]["patrimonio"],
                           "resultado": res["totais"]["resultado"]})
        total += res["totais"]["patrimonio"]
        for c in res["classes"]:
            chave = c["chave"] or c["nome"]
            item = classes.setdefault(chave, {"nome": c["nome"], "cor": c["cor"], "valor": 0.0})
            item["valor"] += c["valor"]
    for item in classes.values():
        item["valor"] = round(item["valor"], 2)
        item["pct"] = round(item["valor"] / total * 100, 2) if total else 0
    return {"total": round(total, 2), "por_pessoa": por_pessoa, "classes": list(classes.values())}


@rota("POST", r"/api/p/(\d+)/invest/importar")
def _r_importar(r: Req, pid):
    _checar_pessoa(r.con, int(pid))
    try:
        from . import importar_invest
    except ImportError:
        raise ErroApi("Para importar planilhas, instale o openpyxl: pip install openpyxl", 501)
    if not r.bruto:
        raise ErroApi("Envie a planilha .xlsx no corpo da requisição.")
    try:
        return importar_invest.importar_bytes(r.con, int(pid), r.bruto,
                                              substituir=str(r.query.get("substituir", "")) in ("1", "true"))
    except importar_invest.ErroImportacao as e:
        raise ErroApi(str(e))
