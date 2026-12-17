"""Investimentos: carteira por classe, rebalanceamento por aporte, indicadores e projeções.

Tudo funciona offline: as cotações são digitadas (ou coladas em lote) pelo usuário.
Os números são ferramentas de planejamento, não recomendação de investimento.
"""
from __future__ import annotations

import datetime as _dt
import math
import random
import re
import sqlite3

from . import calc

# chave, nome, % ideal, retorno a.a., volatilidade a.a., modo, por_valor, fracionável, cor
CLASSES_PADRAO = [
    ("renda_fixa", "Renda fixa", 40, 10.5, 3, "percentual", 1, 0, "#0b8f8f"),
    ("acoes", "Ações", 20, 12.5, 24, "nota", 0, 0, "#2b3fd0"),
    ("fiis", "Fundos imobiliários", 15, 11.5, 14, "nota", 0, 0, "#d9822b"),
    ("acoes_eua", "Ações EUA", 15, 12.0, 20, "nota", 0, 0, "#6a4fd1"),
    ("fii_eua", "FIIs EUA", 0, 10.0, 20, "nota", 0, 0, "#c2417c"),
    ("cripto", "Criptomoedas", 5, 10.0, 70, "nota", 0, 1, "#d4a017"),
    ("fundos", "Fundos", 5, 10.0, 5, "percentual", 1, 0, "#1f9d63"),
]
STATUS = ("carteira", "sair", "observar", "descartada")
HORIZONTES = (1, 3, 5, 10, 15, 20, 30)
CENARIOS = (("pessimista", -1), ("base", 0), ("otimista", 1))
DIAS_PRECO_VELHO = 30


# ------------------------------------------------------------------- preparo
def garantir_invest(con: sqlite3.Connection, pid: int) -> None:
    """Cria a configuração e as classes padrão na primeira vez que a pessoa usa Investimentos."""
    if not con.execute("SELECT 1 FROM invest_config WHERE pessoa_id=?", (pid,)).fetchone():
        con.execute("INSERT INTO invest_config (pessoa_id) VALUES (?)", (pid,))
    if not con.execute("SELECT 1 FROM invest_classes WHERE pessoa_id=?", (pid,)).fetchone():
        con.executemany(
            """INSERT INTO invest_classes (pessoa_id, chave, nome, pct_ideal, retorno, volatilidade,
               modo, por_valor, fracionavel, cor, ordem) VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
            [(pid, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], i)
             for i, c in enumerate(CLASSES_PADRAO)])
    con.commit()


def obter_config(con, pid: int) -> dict:
    garantir_invest(con, pid)
    return dict(con.execute("SELECT * FROM invest_config WHERE pessoa_id=?", (pid,)).fetchone())


def classe_por_chave(con, pid: int, chave: str):
    return con.execute("SELECT * FROM invest_classes WHERE pessoa_id=? AND chave=?",
                       (pid, chave)).fetchone()


def _br(v: float, casas: int = 1) -> str:
    """Número no formato brasileiro (vírgula decimal) para os textos dos alertas."""
    return f"{v:,.{casas}f}".replace(",", "§").replace(".", ",").replace("§", ".")


def _r(v, n=2):
    return None if v is None else round(v + 0.0, n)


def _fx(cfg: dict, ativo) -> float:
    return cfg["cambio"] if ativo["moeda"] == "USD" else 1.0


def valor_do_ativo(cfg: dict, a) -> float:
    return a["quantidade"] * a["preco_atual"] * _fx(cfg, a)


# --------------------------------------------------------------- leitura geral
def _dias(data_iso: str | None, hoje: _dt.date) -> int | None:
    if not data_iso:
        return None
    try:
        return (hoje - _dt.date.fromisoformat(data_iso[:10])).days
    except ValueError:
        return None


def _pesos_da_classe(cl, ativos: list) -> dict[int, float]:
    """Peso-alvo de cada ativo dentro da classe (somam 1). Só ativos na carteira têm peso."""
    elegiveis = [a for a in ativos if a["status"] == "carteira"]
    campo = "pct_alvo" if cl["modo"] == "percentual" else "nota"
    soma = sum(max(0.0, a[campo]) for a in elegiveis)
    if soma <= 0:
        return {}
    return {a["id"]: max(0.0, a[campo]) / soma for a in elegiveis if a[campo] > 0}


def _alocar_aporte(classes: list[dict], aporte: float) -> None:
    """Divide o aporte só entre as classes abaixo do alvo (sem vender nada)."""
    for c in classes:
        c["aporte_sugerido"] = 0.0
    if aporte <= 0 or not classes:
        return
    deficits = [max(0.0, c["falta"]) for c in classes]
    soma = sum(deficits)
    if soma <= 0:  # tudo acima do alvo: segue as proporções ideais
        pesos = [c["pct_ideal"] for c in classes]
        soma = sum(pesos)
        if soma <= 0:
            return
        deficits = pesos
    for c, d in zip(classes, deficits):
        c["aporte_sugerido"] = aporte * d / soma


def _comprar_na_classe(cl, ativos_calc: list[dict], pesos: dict, valor_classe: float,
                       verba: float) -> float:
    """Distribui a verba da classe entre os ativos. Devolve a sobra (arredondamento de lote)."""
    for a in ativos_calc:
        w = pesos.get(a["id"], 0.0)
        a["peso_alvo"] = _r(w * 100, 2)
        a["valor_alvo"] = w * (valor_classe + verba)
        a["falta"] = a["valor_alvo"] - a["valor"]
        a["comprar_valor"], a["comprar_qtd"] = 0.0, 0.0
    if verba <= 0:
        return 0.0
    cand = [a for a in ativos_calc if a["id"] in pesos and a["falta"] > 0]
    soma = sum(a["falta"] for a in cand)
    if soma <= 0:
        return verba
    gasto = 0.0
    for a in cand:
        alvo_compra = verba * a["falta"] / soma
        if cl["por_valor"]:
            a["comprar_valor"] = alvo_compra
            gasto += alvo_compra
            continue
        p = a["preco_brl"]
        if p <= 0:
            continue  # sem cotação não dá para sugerir quantidade
        if cl["fracionavel"]:
            q = math.floor(alvo_compra / p * 1e8) / 1e8
        else:
            q = math.floor(alvo_compra / p + 1e-9)
        a["comprar_qtd"], a["comprar_valor"] = q, q * p
        gasto += q * p
    sobra = verba - gasto
    if not cl["por_valor"] and not cl["fracionavel"]:
        # usa a sobra comprando mais uma unidade do ativo mais defasado que ainda cabe
        for _ in range(2000):
            opcoes = [a for a in cand if 0 < a["preco_brl"] <= sobra + 1e-9
                      and a["falta"] - a["comprar_valor"] > 0]
            if not opcoes:
                break
            a = max(opcoes, key=lambda x: x["falta"] - x["comprar_valor"])
            a["comprar_qtd"] += 1
            a["comprar_valor"] += a["preco_brl"]
            sobra -= a["preco_brl"]
    return max(0.0, sobra)


def _proventos(con, pid: int, hoje: _dt.date) -> dict:
    desde = (hoje - _dt.timedelta(days=365)).isoformat()
    por_ativo, por_ticker = {}, {}
    for r in con.execute(
            "SELECT ativo_id, ticker, SUM(total) t FROM invest_ops "
            "WHERE pessoa_id=? AND tipo='provento' AND data>=? GROUP BY ativo_id, ticker",
            (pid, desde)):
        if r["ativo_id"]:
            por_ativo[r["ativo_id"]] = por_ativo.get(r["ativo_id"], 0) + r["t"]
        else:
            por_ticker[r["ticker"].upper()] = por_ticker.get(r["ticker"].upper(), 0) + r["t"]
    return {"ativo": por_ativo, "ticker": por_ticker}


def resumo(con: sqlite3.Connection, pid: int, hoje: _dt.date | None = None,
           aporte: float | None = None) -> dict:
    """Visão completa da carteira: posição, desvios do alvo e o que comprar com o aporte."""
    hoje = hoje or calc.hoje()
    cfg = obter_config(con, pid)
    if aporte is None:
        aporte = cfg["aporte"]
    classes_db = con.execute("SELECT * FROM invest_classes WHERE pessoa_id=? ORDER BY ordem, id",
                             (pid,)).fetchall()
    ativos_db = con.execute("SELECT * FROM invest_ativos WHERE pessoa_id=? ORDER BY ordem, id",
                            (pid,)).fetchall()
    prov = _proventos(con, pid, hoje)

    por_classe: dict[int, list] = {c["id"]: [] for c in classes_db}
    for a in ativos_db:
        por_classe.setdefault(a["classe_id"], []).append(a)

    # 1) valores
    classes: list[dict] = []
    ativos_calc_por_classe: dict[int, list[dict]] = {}
    for cl in classes_db:
        lista = []
        for a in por_classe.get(cl["id"], []):
            fx = _fx(cfg, a)
            valor = a["quantidade"] * a["preco_atual"] * fx
            custo = a["quantidade"] * a["preco_medio"] * fx if a["preco_medio"] > 0 else None
            lista.append({
                **dict(a), "valor": valor, "preco_brl": a["preco_atual"] * fx, "custo": custo,
                "resultado": (valor - custo) if custo is not None else None,
                "resultado_pct": ((valor / custo - 1) * 100) if custo else None,
            })
        ativos_calc_por_classe[cl["id"]] = lista
        valor_cl = sum(x["valor"] for x in lista)
        conhecidos = [x for x in lista if x["custo"] is not None and x["quantidade"] > 0]
        classes.append({
            **dict(cl), "valor": valor_cl,
            "custo": sum(x["custo"] for x in conhecidos),
            "valor_com_custo": sum(x["valor"] for x in conhecidos),
        })

    patrimonio = sum(c["valor"] for c in classes)
    soma_ideal = sum(c["pct_ideal"] for c in classes)
    base = patrimonio + max(0.0, aporte)

    # 2) alvos por classe e divisão do aporte
    for c in classes:
        c["pct_atual"] = (c["valor"] / patrimonio * 100) if patrimonio > 0 else 0.0
        c["valor_ideal"] = c["pct_ideal"] / 100 * base
        c["falta"] = c["valor_ideal"] - c["valor"]
        c["excesso"] = max(0.0, c["valor"] - c["valor_ideal"])
        c["desvio_pp"] = c["pct_atual"] - c["pct_ideal"] if patrimonio > 0 else 0.0
        c["fora_banda"] = patrimonio > 0 and abs(c["desvio_pp"]) > cfg["banda_pp"]
    _alocar_aporte(classes, max(0.0, aporte))

    # 3) dentro de cada classe
    vender, sobra_total = [], 0.0
    for c in classes:
        lista = ativos_calc_por_classe[c["id"]]
        cl = next(x for x in classes_db if x["id"] == c["id"])
        pesos = _pesos_da_classe(cl, por_classe.get(c["id"], []))
        sobra = _comprar_na_classe(cl, lista, pesos, c["valor"], c["aporte_sugerido"])
        c["aporte_sobra"] = sobra
        sobra_total += sobra
        c["sem_pesos"] = (not pesos) and any(a["status"] == "carteira" for a in lista)
        for a in lista:
            a["por_valor"] = bool(cl["por_valor"])
            a["tem_posicao"] = a["valor"] > 0 if cl["por_valor"] else a["quantidade"] > 0
            a["pct_classe"] = (a["valor"] / c["valor"] * 100) if c["valor"] > 0 else 0.0
            a["pct_patrimonio"] = (a["valor"] / patrimonio * 100) if patrimonio > 0 else 0.0
            sem_alvo = a["id"] not in pesos
            if a["tem_posicao"] and (a["status"] in ("sair", "descartada")
                                     or (a["status"] == "carteira" and sem_alvo)):
                motivo = {"sair": "marcado para sair da carteira",
                          "descartada": "descartado"}.get(a["status"], "peso-alvo zero")
                vender.append({"ativo_id": a["id"], "ticker": a["ticker"], "classe": c["nome"],
                               "quantidade": a["quantidade"], "valor": _r(a["valor"]),
                               "motivo": motivo})
            a["vender"] = bool(a["tem_posicao"] and (
                a["status"] in ("sair", "descartada") or (a["status"] == "carteira" and sem_alvo)))
            _indicadores(a, cfg, prov, hoje)
        c["ativos"] = lista

    # 4) totais e alertas
    custo_t = sum(c["custo"] for c in classes)
    valor_c = sum(c["valor_com_custo"] for c in classes)
    todos = [a for c in classes for a in c["ativos"]]
    renda_anual = sum(a["renda_estimada"] or 0 for a in todos)
    prov12 = sum(prov["ativo"].values()) + sum(prov["ticker"].values())
    caixa = [dict(r) for r in con.execute(
        "SELECT * FROM invest_caixa WHERE pessoa_id=? ORDER BY ordem, id", (pid,))]
    notas = [dict(r) for r in con.execute(
        "SELECT * FROM invest_notas WHERE pessoa_id=? ORDER BY feito, ordem, id", (pid,))]
    movs = [dict(r) for r in con.execute(
        "SELECT * FROM invest_movs WHERE pessoa_id=? ORDER BY ordem, id", (pid,))]
    movs_pend = sum(m["valor"] for m in movs if not m["feito"])
    conc = _concentracao(todos, patrimonio)
    totais = {
        "patrimonio": _r(patrimonio), "aporte": _r(aporte),
        "patrimonio_com_aporte": _r(base),
        "custo": _r(custo_t), "resultado": _r(valor_c - custo_t) if custo_t else None,
        "resultado_pct": _r((valor_c / custo_t - 1) * 100) if custo_t else None,
        "cobertura_custo_pct": _r(valor_c / patrimonio * 100, 1) if patrimonio else 0,
        "soma_pct_ideal": _r(soma_ideal, 2),
        "proventos_12m": _r(prov12), "renda_estimada_anual": _r(renda_anual),
        "renda_estimada_mensal": _r(renda_anual / 12),
        "dy_carteira": _r(renda_anual / patrimonio * 100) if patrimonio else 0,
        "caixa_total": _r(sum(x["valor"] for x in caixa)), "movimentos_pendentes": _r(movs_pend),
        "aporte_nao_usado": _r(sobra_total),
        "aporte_para_reequilibrar": _r(_aporte_para_reequilibrar(classes, patrimonio)),
        "liberado_vendas": _r(sum(v["valor"] for v in vender)),
        "retorno_esperado": _r(_retorno_carteira(classes, patrimonio), 2),
        "volatilidade": _r(_volatilidade_carteira(classes, patrimonio, cfg["correlacao"]), 2),
    }
    alertas = _alertas(classes, todos, cfg, totais, conc, hoje)
    for c in classes:
        for k in ("valor", "custo", "valor_com_custo", "valor_ideal", "falta", "aporte_sugerido",
                  "aporte_sobra", "excesso"):
            c[k] = _r(c[k])
        c["pct_atual"] = _r(c["pct_atual"], 2)
        c["desvio_pp"] = _r(c["desvio_pp"], 2)
        for a in c["ativos"]:
            a["comprar_qtd"] = round(a["comprar_qtd"], 8)
            for k in ("valor", "valor_alvo", "falta", "comprar_valor", "custo", "resultado",
                      "preco_brl", "renda_estimada", "bazin", "graham", "proventos_12m"):
                if k in a:
                    a[k] = _r(a[k])
            for k in ("pct_classe", "pct_patrimonio", "resultado_pct", "dy", "yoc",
                      "margem_bazin", "margem_graham"):
                if k in a:
                    a[k] = _r(a[k], 2)
    return {
        "config": cfg, "classes": classes, "totais": totais, "alertas": alertas,
        "vender": vender, "concentracao": conc, "caixa": caixa, "movimentos": movs,
        "notas": notas,
    }


def _indicadores(a: dict, cfg: dict, prov: dict, hoje: _dt.date) -> None:
    """DY, yield on cost, preço teto de Bazin e preço justo de Graham.

    O dividendo por unidade dos últimos 12 meses é o informado no ativo; se faltar, usa os proventos
    registrados em Operações (total dos 12 meses ÷ quantidade atual).
    """
    fx = _fx(cfg, a)
    preco = a["preco_atual"]
    a["proventos_12m"] = prov["ativo"].get(a["id"], 0) + prov["ticker"].get(a["ticker"].upper(), 0)
    div, origem = a["dividendo_12m"], "informado"
    if div <= 0 and a["proventos_12m"] > 0 and a["quantidade"] > 0:
        div, origem = a["proventos_12m"] / a["quantidade"] / (fx or 1), "proventos"
    a["dividendo_usado"] = div if div > 0 else None
    a["dividendo_origem"] = origem if div > 0 else None
    a["renda_estimada"] = a["quantidade"] * div * fx if div > 0 else None
    a["dy"] = (div / preco * 100) if preco > 0 and div > 0 else None
    a["yoc"] = (div / a["preco_medio"] * 100) if a["preco_medio"] > 0 and div > 0 else None
    a["bazin"] = (div / (cfg["dy_alvo"] / 100)) if div > 0 and cfg["dy_alvo"] > 0 else None
    a["margem_bazin"] = ((a["bazin"] / preco - 1) * 100) if a["bazin"] and preco > 0 else None
    a["graham"] = math.sqrt(22.5 * a["lpa"] * a["vpa"]) if a["lpa"] > 0 and a["vpa"] > 0 else None
    a["margem_graham"] = ((a["graham"] / preco - 1) * 100) if a["graham"] and preco > 0 else None
    dias = _dias(a["preco_em"], hoje)
    a["sem_preco"] = a["tem_posicao"] and a["preco_atual"] <= 0 and not a["por_valor"]
    a["preco_velho"] = bool(a["tem_posicao"] and a["preco_atual"] > 0 and not a["por_valor"]
                            and (dias is None or dias > DIAS_PRECO_VELHO))
    a["acima_limite"] = a["pct_patrimonio"] > cfg["limite_ativo"] > 0


def _concentracao(todos: list[dict], patrimonio: float) -> dict:
    if patrimonio <= 0:
        return {"hhi": 0, "ativos_efetivos": 0, "maior": None, "top5_pct": 0}
    fatias = sorted(((a["valor"] / patrimonio, a["ticker"]) for a in todos if a["valor"] > 0),
                    reverse=True)
    hhi = sum(f * f for f, _ in fatias)
    return {
        "hhi": _r(hhi, 4), "ativos_efetivos": _r(1 / hhi, 1) if hhi else 0,
        "maior": {"ticker": fatias[0][1], "pct": _r(fatias[0][0] * 100, 2)} if fatias else None,
        "top5_pct": _r(sum(f for f, _ in fatias[:5]) * 100, 2),
    }


def _aporte_para_reequilibrar(classes: list[dict], patrimonio: float) -> float:
    """Quanto aportar (sem vender nada) para que nenhuma classe fique acima do alvo.

    Classes com alvo 0% e dinheiro dentro nunca se resolvem só com aporte, então ficam de fora.
    """
    razoes = [c["valor"] / (c["pct_ideal"] / 100) for c in classes if c["pct_ideal"] > 0]
    if not razoes:
        return 0.0
    return max(0.0, max(razoes) - patrimonio)


def _retorno_carteira(classes: list[dict], patrimonio: float) -> float:
    if patrimonio <= 0:
        return 0.0
    return sum(c["retorno"] * c["valor"] for c in classes) / patrimonio


def _volatilidade_carteira(classes: list[dict], patrimonio: float, rho: float) -> float:
    if patrimonio <= 0:
        return 0.0
    w = [c["valor"] / patrimonio for c in classes]
    s = [c["volatilidade"] for c in classes]
    var = sum((wi * si) ** 2 for wi, si in zip(w, s))
    for i in range(len(w)):
        for j in range(len(w)):
            if i != j:
                var += rho * w[i] * w[j] * s[i] * s[j]
    return math.sqrt(max(0.0, var))


def _alertas(classes, todos, cfg, totais, conc, hoje) -> list[dict]:
    out = []

    def add(nivel, texto):
        out.append({"nivel": nivel, "texto": texto})

    if abs(totais["soma_pct_ideal"] - 100) > 0.01 and classes:
        add("aviso", f"Os percentuais ideais somam {_br(totais['soma_pct_ideal'], 2)}%. Ajuste para 100%.")
    sem = [a["ticker"] for a in todos if a["sem_preco"]]
    if sem:
        add("aviso", f"{len(sem)} ativo(s) com quantidade e sem cotação ({', '.join(sem[:8])}"
                     f"{'…' if len(sem) > 8 else ''}). Eles valem R$ 0 nas contas até você informar o preço.")
    velhos = [a for a in todos if a["preco_velho"] and not _por_valor(classes, a)]
    if velhos:
        add("info", f"{len(velhos)} cotação(ões) sem data ou com mais de {DIAS_PRECO_VELHO} dias. "
                    "Use “Atualizar cotações” para colar preços novos.")
    for c in classes:
        if c["fora_banda"]:
            lado = "acima" if c["desvio_pp"] > 0 else "abaixo"
            verbo = "estão" if c["nome"].split()[0].lower().endswith("s") else "está"      # Ações estão, Renda fixa está
            add("aviso", f"{c['nome']} {verbo} {_br(abs(c['desvio_pp']))} p.p. {lado} do alvo "
                         f"(tolerância de {cfg['banda_pp']:.0f} p.p.).")
        if c["pct_ideal"] > 0 and not c["ativos"]:
            add("info", f"{c['nome']} tem meta de {c['pct_ideal']:.0f}% mas nenhum ativo cadastrado.")
        if c["sem_pesos"]:
            campo = "percentuais-alvo" if c["modo"] == "percentual" else "notas"
            add("info", f"Defina {campo} dos ativos de {c['nome']} para receber sugestões de compra.")
    for a in todos:
        if a["acima_limite"]:
            add("aviso", f"{a['ticker']} representa {_br(a['pct_patrimonio'])}% do patrimônio "
                         f"(limite configurado: {_br(cfg['limite_ativo'], 0)}%).")
    if totais["aporte_nao_usado"] and totais["aporte_nao_usado"] > 0.5:
        add("info", f"R$ {_br(totais['aporte_nao_usado'], 2)} do aporte não têm onde entrar (lote inteiro, "
                    "classe sem ativos com peso ou sem cotação) e ficam em caixa.")
    return out


def _por_valor(classes, a) -> bool:
    for c in classes:
        if c["id"] == a["classe_id"]:
            return bool(c["por_valor"])
    return False


# ----------------------------------------------------------------- operações
class ErroInvest(ValueError):
    pass


def _num(v, nome: str, minimo: float = 0.0) -> float:
    try:
        n = float(str(v).replace(",", ".")) if isinstance(v, str) else float(v or 0)
    except (TypeError, ValueError):
        raise ErroInvest(f"{nome}: informe um número.")
    if n < minimo:
        raise ErroInvest(f"{nome} não pode ser negativo.")
    return n


def registrar_op(con, pid: int, d: dict, hoje: _dt.date | None = None) -> dict:
    """Registra compra, venda ou provento. Com `aplicar`, atualiza quantidade e preço médio."""
    hoje = hoje or calc.hoje()
    tipo = d.get("tipo", "compra")
    if tipo not in ("compra", "venda", "provento"):
        raise ErroInvest("Tipo inválido: use compra, venda ou provento.")
    data = str(d.get("data") or hoje.isoformat())[:10]
    try:
        _dt.date.fromisoformat(data)
    except ValueError:
        raise ErroInvest("Data inválida.")
    ativo = None
    if d.get("ativo_id") not in (None, "", 0, "0"):
        ativo = con.execute("SELECT * FROM invest_ativos WHERE id=? AND pessoa_id=?",
                            (int(d["ativo_id"]), pid)).fetchone()
        if not ativo:
            raise ErroInvest("Ativo não encontrado.")
    elif d.get("ticker"):
        ativo = con.execute(
            "SELECT * FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=UPPER(?)",
            (pid, str(d["ticker"]).strip())).fetchone()
    ticker = ativo["ticker"] if ativo else str(d.get("ticker") or "").strip().upper()
    if not ticker:
        raise ErroInvest("Informe o ativo.")
    qtd = _num(d.get("quantidade"), "Quantidade")
    preco = _num(d.get("preco"), "Preço")
    taxas = _num(d.get("taxas"), "Taxas")
    total = _num(d.get("total"), "Total")
    if not total and qtd and preco:
        total = qtd * preco
    if not total:
        raise ErroInvest("Informe o total (ou quantidade e preço).")
    if not preco and qtd:
        preco = total / qtd
    classe = ""
    if ativo:
        cl = con.execute("SELECT chave FROM invest_classes WHERE id=?", (ativo["classe_id"],)).fetchone()
        classe = cl["chave"] if cl else ""
    resultado, aviso, aplicado = None, None, 0
    if d.get("aplicar") and tipo in ("compra", "venda"):
        if not ativo:
            raise ErroInvest("Para atualizar a posição, escolha um ativo cadastrado.")
        if qtd <= 0 or preco <= 0:
            raise ErroInvest("Para atualizar a posição, informe quantidade e preço.")
        q, pm = ativo["quantidade"], ativo["preco_medio"]
        if tipo == "compra":
            novo_q = q + qtd
            if q == 0 or pm > 0:
                pm = (q * pm + qtd * preco + taxas) / novo_q
            else:
                aviso = "Preço médio desconhecido: informe o preço médio atual do ativo."
            con.execute("UPDATE invest_ativos SET quantidade=?, preco_medio=? WHERE id=?",
                        (novo_q, pm, ativo["id"]))
        else:
            if qtd > q + 1e-9:
                raise ErroInvest(f"Você tem {q:g} de {ativo['ticker']} e tentou vender {qtd:g}.")
            if pm > 0:
                resultado = total - qtd * pm - taxas
            con.execute("UPDATE invest_ativos SET quantidade=? WHERE id=?",
                        (max(0.0, q - qtd), ativo["id"]))
        if ativo["preco_atual"] <= 0:
            con.execute("UPDATE invest_ativos SET preco_atual=?, preco_em=? WHERE id=?",
                        (preco, data, ativo["id"]))
        aplicado = 1
    cur = con.execute(
        """INSERT INTO invest_ops (pessoa_id, ativo_id, ticker, classe, data, tipo, quantidade,
           preco, total, taxas, resultado, aplicado, obs) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
        (pid, ativo["id"] if ativo else None, ticker, classe, data, tipo, qtd, preco, total, taxas,
         resultado, aplicado, str(d.get("obs") or "").strip()))
    con.commit()
    op = dict(con.execute("SELECT * FROM invest_ops WHERE id=?", (cur.lastrowid,)).fetchone())
    if aviso:
        op["aviso"] = aviso
    return op


def listar_ops(con, pid: int, query: dict | None = None) -> list[dict]:
    query = query or {}
    sql, par = "SELECT * FROM invest_ops WHERE pessoa_id=?", [pid]
    if query.get("ano"):
        sql += " AND substr(data,1,4)=?"
        par.append(str(query["ano"]))
    if query.get("tipo"):
        sql += " AND tipo=?"
        par.append(query["tipo"])
    if query.get("ticker"):
        sql += " AND UPPER(ticker)=UPPER(?)"
        par.append(query["ticker"])
    sql += " ORDER BY data DESC, id DESC"
    return [dict(r) for r in con.execute(sql, par)]


def atualizar_precos(con, pid: int, texto: str = "", lista: list | None = None,
                     hoje: _dt.date | None = None) -> dict:
    """Atualiza cotações em lote. Aceita linhas como `PETR4;38,50` ou `PETR4 38.50`."""
    hoje = hoje or calc.hoje()
    pares: list[tuple[str, float]] = []
    if lista is not None and not (isinstance(lista, list) and all(isinstance(i, dict) for i in lista)):
        raise ErroInvest("Lista de preços inválida: envie [{ticker, preco}, ...].")
    for item in lista or []:
        pares.append((str(item.get("ticker", "")).strip().upper(), _num(item.get("preco"), "Preço")))
    for linha in (texto or "").splitlines():
        linha = linha.strip()
        if not linha or linha.startswith("#"):
            continue
        partes = re.split(r"[;\t ]+", linha, maxsplit=1)
        if len(partes) < 2:
            continue
        bruto = partes[1].replace("R$", "").replace(" ", "")
        if "," in bruto:
            bruto = bruto.replace(".", "").replace(",", ".")
        try:
            pares.append((partes[0].upper(), float(bruto)))
        except ValueError:
            continue
    atualizados, nao = [], []
    for ticker, preco in pares:
        if preco <= 0:
            nao.append(ticker)
            continue
        cur = con.execute(
            "UPDATE invest_ativos SET preco_atual=?, preco_em=? WHERE pessoa_id=? AND UPPER(ticker)=?",
            (preco, hoje.isoformat(), pid, ticker))
        (atualizados if cur.rowcount else nao).append(ticker)
    con.commit()
    return {"atualizados": len(atualizados), "tickers": atualizados, "nao_encontrados": nao}


# ----------------------------------------------------------- evolução e impostos
def registrar_snapshot(con, pid: int, hoje: _dt.date | None = None) -> dict:
    """Guarda o valor atual da carteira (um registro por dia) para o gráfico de evolução."""
    import json
    hoje = hoje or calc.hoje()
    r = resumo(con, pid, hoje)
    dados = {"classes": {c["chave"] or c["nome"]: c["valor"] for c in r["classes"]},
             "custo": r["totais"]["custo"]}
    con.execute(
        """INSERT INTO invest_snapshots (pessoa_id, data, total, dados) VALUES (?,?,?,?)
           ON CONFLICT(pessoa_id, data) DO UPDATE SET total=excluded.total, dados=excluded.dados""",
        (pid, hoje.isoformat(), r["totais"]["patrimonio"], json.dumps(dados, ensure_ascii=False)))
    con.commit()
    return {"data": hoje.isoformat(), "total": r["totais"]["patrimonio"], **dados}


def evolucao(con, pid: int) -> list[dict]:
    import json
    return [{"data": r["data"], "total": r["total"], **json.loads(r["dados"] or "{}")}
            for r in con.execute(
                "SELECT * FROM invest_snapshots WHERE pessoa_id=? ORDER BY data", (pid,))]


def impostos(con, pid: int, ano: int) -> dict:
    """Vendas e resultado por mês e classe, comparados às faixas de isenção configuradas."""
    cfg = obter_config(con, pid)
    meses = []
    for m in range(1, 13):
        prefixo = f"{ano:04d}-{m:02d}"
        linhas = con.execute(
            "SELECT classe, SUM(total) vendas, SUM(COALESCE(resultado,0)) resultado, "
            "SUM(CASE WHEN resultado IS NULL THEN 1 ELSE 0 END) sem_resultado "
            "FROM invest_ops WHERE pessoa_id=? AND tipo='venda' AND substr(data,1,7)=? GROUP BY classe",
            (pid, prefixo)).fetchall()
        por_classe = {(r["classe"] or "outros"): {"vendas": _r(r["vendas"]), "resultado": _r(r["resultado"]),
                                                   "sem_resultado": r["sem_resultado"]} for r in linhas}
        acoes = por_classe.get("acoes", {}).get("vendas", 0) or 0
        cripto = por_classe.get("cripto", {}).get("vendas", 0) or 0
        meses.append({
            "mes": m, "por_classe": por_classe,
            "vendas_total": _r(sum(v["vendas"] for v in por_classe.values())),
            "acoes_vendas": _r(acoes), "acoes_acima_isencao": acoes > cfg["isencao_acoes"] > 0,
            "cripto_vendas": _r(cripto), "cripto_acima_isencao": cripto > cfg["isencao_cripto"] > 0,
        })
    return {
        "ano": ano, "meses": meses,
        "resultado_ano": _r(sum(v["resultado"] for m in meses for v in m["por_classe"].values())),
        "aviso": ("Referência para planejamento. As faixas de isenção (ações no mercado à vista e "
                  "criptoativos em corretoras nacionais) são configuráveis e mudam com a lei; FIIs, "
                  "BDRs e ativos no exterior seguem regras próprias. Confirme com a Receita ou um contador."),
    }


# ------------------------------------------------------------------ projeções
def _estado_inicial(con, pid: int):
    r = resumo(con, pid)
    classes = r["classes"]
    valores = [c["valor"] for c in classes]
    retornos = [c["retorno"] for c in classes]
    vols = [c["volatilidade"] for c in classes]
    ideais = [max(0.0, c["pct_ideal"]) for c in classes]
    soma = sum(ideais)
    if soma > 0:
        pesos = [x / soma for x in ideais]
    elif sum(valores) > 0:
        pesos = [v / sum(valores) for v in valores]
    else:
        pesos = [1 / len(classes)] * len(classes) if classes else []
    return r, classes, valores, retornos, vols, pesos


def _simular(valores, retornos, pesos, aporte0: float, reajuste: float, meses: int) -> tuple:
    """Simulação mensal determinística. Devolve (totais_por_mes, por_classe_final, aportado_por_mes)."""
    v = list(valores)
    taxas = [(1 + max(-0.99, r / 100)) ** (1 / 12) - 1 for r in retornos]
    totais, aportado = [sum(v)], [sum(valores)]
    acum = sum(valores)
    snaps = {0: list(v)}
    for t in range(1, meses + 1):
        a = aporte0 * (1 + reajuste / 100) ** ((t - 1) // 12)
        for i in range(len(v)):
            v[i] = v[i] * (1 + taxas[i]) + a * pesos[i]
        acum += a
        totais.append(sum(v))
        aportado.append(acum)
        if t % 12 == 0:
            snaps[t] = list(v)
    return totais, snaps, aportado


def meta_patrimonio(cfg: dict) -> float:
    """Patrimônio (em R$ de hoje) que sustenta a renda desejada com a taxa de retirada escolhida."""
    if cfg["renda_meta"] > 0 and cfg["taxa_retirada"] > 0:
        return cfg["renda_meta"] * 12 / (cfg["taxa_retirada"] / 100)
    return 0.0


def projetar(con, pid: int, anos: int = 30, aporte_mensal: float | None = None) -> dict:
    """Projeção determinística em três cenários, em valores nominais e em R$ de hoje."""
    anos = max(1, min(int(anos), 50))
    r, classes, valores, retornos, _, pesos = _estado_inicial(con, pid)
    cfg = r["config"]
    aporte0 = cfg["aporte_mensal"] if aporte_mensal is None else float(aporte_mensal)
    infl = cfg["inflacao"]
    alvo_real = meta_patrimonio(cfg)
    saida_cen, series = {}, {}
    for nome, k in CENARIOS:
        rets = [x + k * cfg["delta_cenario"] for x in retornos]
        totais, snaps, aportado = _simular(valores, rets, pesos, aporte0, cfg["reajuste_aporte"],
                                           max(anos, 1) * 12)
        linhas = []
        for h in [h for h in HORIZONTES if h <= anos] + ([anos] if anos not in HORIZONTES else []):
            t = h * 12
            nominal = totais[t]
            real = nominal / (1 + infl / 100) ** h
            linha = {
                "anos": h, "nominal": _r(nominal), "real": _r(real), "aportado": _r(aportado[t]),
                "ganho": _r(nominal - aportado[t]),
                "renda_mensal_real": _r(real * cfg["taxa_retirada"] / 100 / 12),
            }
            if nome == "base":
                linha["por_classe"] = {c["nome"]: _r(snaps[t][i]) for i, c in enumerate(classes)}
            linhas.append(linha)
        linhas.sort(key=lambda x: x["anos"])
        saida_cen[nome] = linhas
        series[nome] = {
            "nominal": [_r(totais[y * 12]) for y in range(anos + 1)],
            "real": [_r(totais[y * 12] / (1 + infl / 100) ** y) for y in range(anos + 1)],
            "aportado": [_r(aportado[y * 12]) for y in range(anos + 1)],
        }
    meta = None
    if alvo_real > 0:
        meta = {"patrimonio_necessario": _r(alvo_real), "cenarios": {}}
        for nome, k in CENARIOS:
            rets = [x + k * cfg["delta_cenario"] for x in retornos]
            totais, _, _ = _simular(valores, rets, pesos, aporte0, cfg["reajuste_aporte"], 50 * 12)
            achou = next((t for t, tot in enumerate(totais)
                          if tot / (1 + infl / 100) ** (t / 12) >= alvo_real), None)
            meta["cenarios"][nome] = {"anos": _r(achou / 12, 1) if achou is not None else None}
        meta["aporte_necessario"] = _r(_aporte_necessario(
            valores, retornos, pesos, cfg, alvo_real, cfg["horizonte"]))
        meta["horizonte"] = cfg["horizonte"]
    return {
        "anos": anos, "aporte_mensal": _r(aporte0), "patrimonio_atual": r["totais"]["patrimonio"],
        "retorno_esperado": r["totais"]["retorno_esperado"], "volatilidade": r["totais"]["volatilidade"],
        "cenarios": saida_cen, "series": series, "meta": meta,
        "premissas": {
            "inflacao": infl, "delta_cenario": cfg["delta_cenario"],
            "reajuste_aporte": cfg["reajuste_aporte"], "taxa_retirada": cfg["taxa_retirada"],
            "classes": [{"nome": c["nome"], "retorno": c["retorno"], "volatilidade": c["volatilidade"],
                         "peso_aporte": _r(p * 100, 1)} for c, p in zip(classes, pesos)],
        },
    }


def _aporte_necessario(valores, retornos, pesos, cfg, alvo_real: float, anos: int) -> float | None:
    """Menor aporte mensal inicial que atinge a meta (em R$ de hoje) no horizonte, cenário base."""
    anos = max(1, int(anos))
    alvo_nominal = alvo_real * (1 + cfg["inflacao"] / 100) ** anos

    def final(a):
        return _simular(valores, retornos, pesos, a, cfg["reajuste_aporte"], anos * 12)[0][-1]

    if final(0.0) >= alvo_nominal:
        return 0.0
    baixo, alto = 0.0, max(1000.0, alvo_nominal / (anos * 12))
    for _ in range(40):
        if final(alto) >= alvo_nominal:
            break
        alto *= 2
    else:
        return None
    for _ in range(50):
        meio = (baixo + alto) / 2
        if final(meio) >= alvo_nominal:
            alto = meio
        else:
            baixo = meio
    return alto


def _percentil(ordenado: list[float], p: float) -> float:
    if not ordenado:
        return 0.0
    k = min(len(ordenado) - 1, max(0, int(round(p / 100 * (len(ordenado) - 1)))))
    return ordenado[k]


def monte_carlo(con, pid: int, anos: int = 30, caminhos: int = 400, semente: int = 42,
                aporte_mensal: float | None = None) -> dict:
    """Simulação estocástica: retornos lognormais por classe, com correlação média entre elas."""
    anos = max(1, min(int(anos), 50))
    caminhos = max(20, min(int(caminhos), 3000))
    r, classes, valores, retornos, vols, pesos = _estado_inicial(con, pid)
    cfg = r["config"]
    aporte0 = cfg["aporte_mensal"] if aporte_mensal is None else float(aporte_mensal)
    rho = min(0.99, max(0.0, cfg["correlacao"]))
    n = len(classes)
    mu, sg = [], []
    for ret, vol in zip(retornos, vols):
        s = vol / 100
        m = math.log(1 + max(-0.99, ret / 100)) - s * s / 2     # média aritmética = retorno esperado
        mu.append(m / 12)
        sg.append(s / math.sqrt(12))
    rng = random.Random(semente)
    a_f, a_e = math.sqrt(rho), math.sqrt(1 - rho)
    por_ano = [[] for _ in range(anos + 1)]
    for _ in range(caminhos):
        v = list(valores)
        por_ano[0].append(sum(v))
        for t in range(1, anos * 12 + 1):
            a = aporte0 * (1 + cfg["reajuste_aporte"] / 100) ** ((t - 1) // 12)
            f = rng.gauss(0, 1)
            for i in range(n):
                z = a_f * f + a_e * rng.gauss(0, 1)
                v[i] = v[i] * math.exp(mu[i] + sg[i] * z) + a * pesos[i]
            if t % 12 == 0:
                por_ano[t // 12].append(sum(v))
    infl = cfg["inflacao"]
    alvo_real = meta_patrimonio(cfg)
    serie = {"p10": [], "p50": [], "p90": [], "p10_real": [], "p50_real": [], "p90_real": []}
    for y, lista in enumerate(por_ano):
        lista.sort()
        for rotulo, p in (("p10", 10), ("p50", 50), ("p90", 90)):
            val = _percentil(lista, p)
            serie[rotulo].append(_r(val))
            serie[rotulo + "_real"].append(_r(val / (1 + infl / 100) ** y))
    horizontes = []
    for h in [h for h in HORIZONTES if h <= anos] + ([anos] if anos not in HORIZONTES else []):
        horizontes.append({"anos": h, **{k: serie[k][h] for k in serie}})
    horizontes.sort(key=lambda x: x["anos"])
    prob = None
    if alvo_real > 0:
        h = min(max(1, int(cfg["horizonte"])), anos)
        alvo_nominal = alvo_real * (1 + infl / 100) ** h
        prob = sum(1 for x in por_ano[h] if x >= alvo_nominal) / len(por_ano[h]) * 100
    return {"anos": anos, "caminhos": caminhos, "semente": semente, "series": serie,
            "horizontes": horizontes, "prob_meta": _r(prob, 1) if prob is not None else None,
            "horizonte_meta": min(int(cfg["horizonte"]), anos)}
