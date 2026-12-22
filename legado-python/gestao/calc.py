"""Regras de negócio: geração de meses, parcelas, resumos mensais e anuais.

Convenções (iguais às da planilha original):
  * "Realizado" conta apenas lançamentos marcados como pagos/recebidos.
  * Total gasto = Necessidades + Desejos + Poupança + parcelas do cartão.
  * Saldo = Receitas realizadas − total gasto.
  * Termômetro = total gasto ÷ receitas (verde ≤ limite, limite < 100%, vermelho ≥ 100%).
"""
from __future__ import annotations

import calendar
import datetime as _dt
import json
import sqlite3
from collections import defaultdict

MESES = ["Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
         "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"]
MESES_ABREV = ["Jan", "Fev", "Mar", "Abr", "Mai", "Jun",
               "Jul", "Ago", "Set", "Out", "Nov", "Dez"]
TIPOS = ("Renda", "Necessidades", "Desejos", "Poupança")
FORMAS = ("cartao", "pix", "dinheiro", "debito")
SECOES_PATRIMONIO = ("guardado", "investimento", "veiculo", "imovel", "bem")


# ----------------------------------------------------------------- utilidades
def r2(x: float) -> float:
    return round(float(x or 0) + 0.0, 2)


def indice(ano: int, mes: int) -> int:
    return ano * 12 + (mes - 1)


def de_indice(i: int) -> tuple[int, int]:
    return i // 12, i % 12 + 1


def ym(texto: str) -> tuple[int, int]:
    ano, mes = texto.split("-")
    return int(ano), int(mes)


def fmt_ym(ano: int, mes: int) -> str:
    return f"{ano:04d}-{mes:02d}"


def dia_valido(ano: int, mes: int, dia: int) -> int:
    ultimo = calendar.monthrange(ano, mes)[1]
    return max(1, min(int(dia or 1), ultimo))


def hoje() -> _dt.date:
    return _dt.date.today()


# ----------------------------------------------------------- leitura de dados
def obter_config(con: sqlite3.Connection, pid: int) -> dict:
    row = con.execute("SELECT * FROM config WHERE pessoa_id=?", (pid,)).fetchone()
    return dict(row) if row else {
        "pessoa_id": pid, "pct_necessidades": 50, "pct_desejos": 20,
        "pct_poupanca": 30, "renda_planejada": 0, "limite_verde": 80}


def renda_planejada_mes(con, pid, ano, mes, cfg=None) -> float:
    cfg = cfg or obter_config(con, pid)
    row = con.execute(
        "SELECT renda_planejada FROM meses WHERE pessoa_id=? AND ano=? AND mes=?",
        (pid, ano, mes)).fetchone()
    if row and row["renda_planejada"] is not None:
        return float(row["renda_planejada"])
    return float(cfg["renda_planejada"] or 0)


# -------------------------------------------------------- meses e entradas fixas
def mes_gerado(con, pid, ano, mes) -> bool:
    return con.execute("SELECT 1 FROM meses WHERE pessoa_id=? AND ano=? AND mes=?",
                       (pid, ano, mes)).fetchone() is not None


def fixas_ativas_no_mes(con, pid, ano, mes) -> list[sqlite3.Row]:
    ref = fmt_ym(ano, mes)
    return con.execute(
        """SELECT * FROM fixas WHERE pessoa_id=?
             AND (inicio IS NULL OR inicio='' OR inicio <= ?)
             AND (fim IS NULL OR fim='' OR fim >= ?)
           ORDER BY ordem, id""", (pid, ref, ref)).fetchall()


def _pago_padrao(ano: int, mes: int, dia: int, ref: _dt.date) -> int:
    """Um mês passado nasce 'pago'; o mês atual, só o que já venceu; o futuro, nada."""
    alvo = indice(ano, mes)
    atual = indice(ref.year, ref.month)
    if alvo < atual:
        return 1
    if alvo == atual:
        return 1 if dia <= ref.day else 0
    return 0


def _inserir_instancia_fixa(con, f, ano, mes, ref) -> None:
    dia = dia_valido(ano, mes, f["dia"])
    con.execute(
        """INSERT OR IGNORE INTO lancamentos
           (pessoa_id, ano, mes, dia, descricao, tipo, valor, categoria_id, forma,
            cartao_id, pago, observacao, fixa_id)
           VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
        (f["pessoa_id"], ano, mes, dia, f["descricao"], f["tipo"], f["valor"],
         f["categoria_id"], f["forma"], f["cartao_id"], _pago_padrao(ano, mes, dia, ref),
         f["observacao"], f["id"]))


def garantir_mes(con, pid, ano, mes, ref: _dt.date | None = None) -> bool:
    """Cria o mês (e as entradas fixas dele) na primeira vez que é aberto."""
    if mes_gerado(con, pid, ano, mes):
        return False
    ref = ref or hoje()
    con.execute("INSERT INTO meses (pessoa_id, ano, mes) VALUES (?,?,?)", (pid, ano, mes))
    for f in fixas_ativas_no_mes(con, pid, ano, mes):
        _inserir_instancia_fixa(con, f, ano, mes, ref)
    con.commit()
    return True


def aplicar_fixa_nos_meses(con, fixa_id: int, ref: _dt.date | None = None) -> None:
    """Depois de criar/editar uma fixa: reflete nos meses que já existem."""
    ref = ref or hoje()
    f = con.execute("SELECT * FROM fixas WHERE id=?", (fixa_id,)).fetchone()
    if not f:
        return
    pid = f["pessoa_id"]
    for m in con.execute("SELECT ano, mes FROM meses WHERE pessoa_id=?", (pid,)).fetchall():
        ref_m = fmt_ym(m["ano"], m["mes"])
        dentro = ((not f["inicio"] or f["inicio"] <= ref_m)
                  and (not f["fim"] or f["fim"] >= ref_m))
        if dentro:
            _inserir_instancia_fixa(con, f, m["ano"], m["mes"], ref)
        else:  # saiu da vigência: remove só o que ainda não foi pago nem editado
            con.execute(
                """DELETE FROM lancamentos WHERE fixa_id=? AND ano=? AND mes=?
                   AND pago=0 AND editado=0""", (fixa_id, m["ano"], m["mes"]))
    # propaga mudanças para instâncias de meses atuais/futuros ainda não mexidas
    limite = indice(ref.year, ref.month)
    pendentes = con.execute(
        """SELECT id, ano, mes FROM lancamentos
           WHERE fixa_id=? AND editado=0 AND pago=0 AND (ano*12 + mes - 1) >= ?""",
        (fixa_id, limite)).fetchall()
    for l in pendentes:
        con.execute(
            """UPDATE lancamentos SET descricao=?, tipo=?, valor=?, categoria_id=?,
                      forma=?, cartao_id=?, observacao=?, dia=? WHERE id=?""",
            (f["descricao"], f["tipo"], f["valor"], f["categoria_id"], f["forma"],
             f["cartao_id"], f["observacao"], dia_valido(l["ano"], l["mes"], f["dia"]),
             l["id"]))
    con.commit()


# ------------------------------------------------------------------- parcelas
def valor_da_parcela(p) -> float:
    vp = float(p["valor_parcela"] or 0)
    if vp > 0:
        return r2(vp)
    n = max(int(p["parcelas"] or 1), 1)
    return r2(float(p["valor_total"] or 0) / n)


def parcelas_do_mes(con, pid, ano, mes) -> list[dict]:
    ref = fmt_ym(ano, mes)
    alvo = indice(ano, mes)
    saida = []
    rows = con.execute(
        """SELECT p.*, c.nome AS cartao_nome FROM parcelamentos p
           LEFT JOIN cartoes c ON c.id = p.cartao_id
           WHERE p.pessoa_id=? AND p.inicio <= ? ORDER BY p.id""", (pid, ref)).fetchall()
    for p in rows:
        k = alvo - indice(*ym(p["inicio"])) + 1
        if 1 <= k <= int(p["parcelas"]):
            saida.append({
                "parcelamento_id": p["id"], "descricao": p["descricao"],
                "cartao_id": p["cartao_id"], "cartao_nome": p["cartao_nome"],
                "dia": dia_valido(ano, mes, p["dia"]), "valor_total": p["valor_total"],
                "parcelas": p["parcelas"], "parcela_atual": k,
                "valor": valor_da_parcela(p), "categoria_id": p["categoria_id"],
                "observacao": p["observacao"]})
    return saida


def listar_parcelamentos(con, pid, ref: _dt.date | None = None) -> list[dict]:
    ref = ref or hoje()
    agora = indice(ref.year, ref.month)
    out = []
    for p in con.execute(
            """SELECT p.*, c.nome AS cartao_nome FROM parcelamentos p
               LEFT JOIN cartoes c ON c.id=p.cartao_id
               WHERE p.pessoa_id=? ORDER BY p.inicio DESC, p.id DESC""", (pid,)):
        d = dict(p)
        ini = indice(*ym(p["inicio"]))
        n = int(p["parcelas"])
        d["valor_parcela_efetivo"] = valor_da_parcela(p)
        d["fim"] = fmt_ym(*de_indice(ini + n - 1))
        pagas = max(0, min(n, agora - ini + 1))   # parcelas já vencidas até este mês
        d["pagas"] = pagas
        d["restantes"] = n - pagas
        d["saldo_devedor"] = r2(d["restantes"] * d["valor_parcela_efetivo"])
        d["ativo"] = pagas < n
        out.append(d)
    return out


# ---------------------------------------------------------------- termômetro
def nivel_termometro(pct: float, limite_verde: float = 80, tem_base: bool = True) -> str:
    if not tem_base:
        return "neutro"
    if pct <= limite_verde:
        return "verde"
    if pct < 100:
        return "limite"
    return "vermelho"


def mensagem_termometro(nivel: str, pct: float, nome_mes: str | None = None,
                        anual: bool = False) -> tuple[str, str]:
    """(rótulo, mensagem) — textos próprios do app."""
    p = f"{pct:.0f}%".replace(".", ",")
    periodo = "o ano" if anual else (nome_mes or "o mês")
    sujeito = "O ano" if anual else (nome_mes or "O mês")
    if nivel == "verde":
        return "No verde 🟢", (f"{sujeito} está tranquilo: {p} da renda comprometida. "
                               f"Mantenha o ritmo e use a folga para suas metas.")
    if nivel == "limite":
        return "No limite 🟡", (f"Atenção: {p} da renda de {periodo} já foi usada. "
                                f"Segure os desejos para não passar de 100%.")
    if nivel == "vermelho":
        return "No vermelho 🔴", (f"Os gastos de {periodo} chegaram a {p} da renda. "
                                  f"Revise desejos e parcelas para voltar ao azul.")
    return "Sem receitas ainda", "Registre e marque as receitas como recebidas para ver o termômetro."


# ------------------------------------------------------------- núcleo mensal
def _carregar_lancamentos(con, pid, ano, mes) -> list[dict]:
    rows = con.execute(
        """SELECT l.*, c.nome AS categoria_nome, c.emoji AS categoria_emoji, c.itens AS categoria_itens,
                  (SELECT COUNT(*) FROM mercado_itens mi WHERE mi.lancamento_id = l.id) AS n_itens,
                  f.ordem AS fixa_ordem, ct.nome AS cartao_nome
           FROM lancamentos l
           LEFT JOIN categorias c ON c.id = l.categoria_id
           LEFT JOIN fixas f ON f.id = l.fixa_id
           LEFT JOIN cartoes ct ON ct.id = l.cartao_id
           WHERE l.pessoa_id=? AND l.ano=? AND l.mes=?
           ORDER BY CASE WHEN l.fixa_id IS NULL THEN 1 ELSE 0 END,
                    COALESCE(f.ordem, 0), l.dia, l.id""", (pid, ano, mes)).fetchall()
    return [dict(r) for r in rows]


def _totais(lancs: list[dict], parcelas: list[dict]) -> dict:
    real = {t: 0.0 for t in TIPOS}
    prev = {t: 0.0 for t in TIPOS}
    for l in lancs:
        prev[l["tipo"]] += l["valor"]
        if l["pago"]:
            real[l["tipo"]] += l["valor"]
    par = sum(p["valor"] for p in parcelas)
    gasto = real["Necessidades"] + real["Desejos"] + real["Poupança"] + par
    gasto_prev = prev["Necessidades"] + prev["Desejos"] + prev["Poupança"] + par
    return {
        "renda": r2(real["Renda"]), "necessidades": r2(real["Necessidades"]),
        "desejos": r2(real["Desejos"]), "poupanca": r2(real["Poupança"]),
        "parcelas": r2(par), "gasto_total": r2(gasto),
        "saldo": r2(real["Renda"] - gasto),
        "previsto": {
            "renda": r2(prev["Renda"]), "necessidades": r2(prev["Necessidades"]),
            "desejos": r2(prev["Desejos"]), "poupanca": r2(prev["Poupança"]),
            "parcelas": r2(par), "gasto_total": r2(gasto_prev),
            "saldo": r2(prev["Renda"] - gasto_prev)},
    }


def _uso_cartoes(con, pid, lancs, parcelas) -> list[dict]:
    cartoes = con.execute(
        "SELECT * FROM cartoes WHERE pessoa_id=? ORDER BY ordem, id", (pid,)).fetchall()
    out = []
    for c in cartoes:
        compras = sum(l["valor"] for l in lancs
                      if l["pago"] and l["cartao_id"] == c["id"] and l["tipo"] != "Renda")
        par = sum(p["valor"] for p in parcelas if p["cartao_id"] == c["id"])
        usado = compras + par
        lim = float(c["limite"] or 0)
        out.append({
            "id": c["id"], "nome": c["nome"], "banco": c["banco"], "cor": c["cor"],
            "limite": r2(lim), "dia_fechamento": c["dia_fechamento"], "ativo": c["ativo"],
            "compras": r2(compras), "parcelas": r2(par), "usado": r2(usado),
            "disponivel": r2(lim - usado),
            "pct_usado": round(usado / lim * 100, 1) if lim > 0 else 0.0})
    return out


def _por_categoria(con, pid, lancs, parcelas) -> list[dict]:
    soma: dict = defaultdict(float)
    for l in lancs:
        if l["pago"] and l["tipo"] != "Renda":
            soma[l["categoria_id"]] += l["valor"]
    for p in parcelas:
        soma[p["categoria_id"]] += p["valor"]
    cats = {c["id"]: c for c in con.execute(
        "SELECT id, emoji, nome FROM categorias WHERE pessoa_id=?", (pid,))}
    out = []
    for cid, total in soma.items():
        if total <= 0:
            continue
        c = cats.get(cid)
        out.append({"categoria_id": cid, "emoji": c["emoji"] if c else "💳",
                    "nome": c["nome"] if c else "Sem categoria", "total": r2(total)})
    out.sort(key=lambda x: -x["total"])
    return out


def resumo_mes(con, pid, ano, mes, ref: _dt.date | None = None) -> dict:
    cfg = obter_config(con, pid)
    garantir_mes(con, pid, ano, mes, ref)
    lancs = _carregar_lancamentos(con, pid, ano, mes)
    parcelas = parcelas_do_mes(con, pid, ano, mes)
    t = _totais(lancs, parcelas)
    planejada = renda_planejada_mes(con, pid, ano, mes, cfg)
    base = t["renda"] if t["renda"] > 0 else planejada
    pct = round(t["gasto_total"] / base * 100, 1) if base > 0 else 0.0
    nivel = nivel_termometro(pct, cfg["limite_verde"], tem_base=base > 0)
    if base <= 0 and t["gasto_total"] > 0:
        nivel = "neutro"
    rotulo, mensagem = mensagem_termometro(nivel, pct, MESES[mes - 1])

    baldes = {}
    for chave, campo in (("necessidades", "pct_necessidades"),
                         ("desejos", "pct_desejos"), ("poupanca", "pct_poupanca")):
        meta_pct = float(cfg[campo])
        meta_val = base * meta_pct / 100
        gasto = t[chave]
        baldes[chave] = {
            "pct_meta": meta_pct, "meta": r2(meta_val), "gasto": r2(gasto),
            "restante": r2(meta_val - gasto),
            "pct_usado": round(gasto / meta_val * 100, 1) if meta_val > 0 else 0.0}

    dias = calendar.monthrange(ano, mes)[1]
    por_dia = [0.0] * dias
    for l in lancs:
        if l["pago"] and l["tipo"] in ("Necessidades", "Desejos"):
            por_dia[dia_valido(ano, mes, l["dia"]) - 1] += l["valor"]
    for p in parcelas:
        por_dia[p["dia"] - 1] += p["valor"]
    acum = 0.0
    serie_dia = []
    for i, v in enumerate(por_dia, 1):
        acum += v
        serie_dia.append({"dia": i, "total": r2(v), "acumulado": r2(acum)})

    assin = sum(l["valor"] for l in lancs if l["pago"] and l["tipo"] != "Renda"
                and (l["categoria_nome"] or "").lower().startswith("assinatura"))

    return {
        "ano": ano, "mes": mes, "nome_mes": MESES[mes - 1],
        "config": cfg, "renda_planejada": r2(planejada), "base_renda": r2(base),
        "totais": t,
        "termometro": {"pct": pct, "nivel": nivel, "rotulo": rotulo, "mensagem": mensagem,
                       "limite_verde": cfg["limite_verde"]},
        "baldes": baldes,
        "cartoes": _uso_cartoes(con, pid, lancs, parcelas),
        "por_categoria": _por_categoria(con, pid, lancs, parcelas),
        "por_dia": serie_dia,
        "assinaturas": r2(assin),
        "lancamentos": lancs,
        "parcelas": parcelas,
    }


# ----------------------------------------------------------------- balanço anual
def resumo_ano(con, pid, ano) -> dict:
    cfg = obter_config(con, pid)
    meses = []
    tot = defaultdict(float)
    por_cat: dict = defaultdict(float)
    cartoes = con.execute(
        "SELECT id, nome, cor FROM cartoes WHERE pessoa_id=? ORDER BY ordem, id",
        (pid,)).fetchall()
    cartao_tot = {c["id"]: 0.0 for c in cartoes}
    cats = {c["id"]: c for c in con.execute(
        "SELECT id, emoji, nome FROM categorias WHERE pessoa_id=?", (pid,))}

    for m in range(1, 13):
        gerado = mes_gerado(con, pid, ano, m)
        lancs = _carregar_lancamentos(con, pid, ano, m) if gerado else []
        parcelas = parcelas_do_mes(con, pid, ano, m)
        t = _totais(lancs, parcelas)
        uso = {u["id"]: u["usado"] for u in _uso_cartoes(con, pid, lancs, parcelas)}
        for cid, v in uso.items():
            cartao_tot[cid] = cartao_tot.get(cid, 0) + v
        for item in _por_categoria(con, pid, lancs, parcelas):
            por_cat[item["categoria_id"]] += item["total"]
        base = t["renda"]
        pct = round(t["gasto_total"] / base * 100, 1) if base > 0 else 0.0
        if not gerado:   # mês nunca aberto: mostra o previsto das entradas fixas
            fx = fixas_ativas_no_mes(con, pid, ano, m)
            prev_renda = sum(f["valor"] for f in fx if f["tipo"] == "Renda")
            prev_gasto = sum(f["valor"] for f in fx if f["tipo"] != "Renda")
            t["previsto"]["renda"] = r2(prev_renda)
            t["previsto"]["gasto_total"] = r2(prev_gasto + t["parcelas"])
            t["previsto"]["saldo"] = r2(prev_renda - prev_gasto - t["parcelas"])
        meses.append({
            "mes": m, "nome": MESES_ABREV[m - 1], "gerado": gerado,
            "entradas": t["renda"], "saidas": r2(t["necessidades"] + t["desejos"]),
            "poupado": t["poupanca"], "parcelas": t["parcelas"],
            "saldo": t["saldo"], "gasto_total": t["gasto_total"], "pct": pct,
            "previsto": t["previsto"], "cartoes": uso})
        for k in ("renda", "necessidades", "desejos", "poupanca", "parcelas",
                  "gasto_total", "saldo"):
            tot[k] += t[k]

    pct_ano = round(tot["gasto_total"] / tot["renda"] * 100, 1) if tot["renda"] > 0 else 0.0
    nivel = nivel_termometro(pct_ano, cfg["limite_verde"], tem_base=tot["renda"] > 0)
    rotulo, mensagem = mensagem_termometro(nivel, pct_ano, anual=True)
    categorias = []
    for cid, total in por_cat.items():
        c = cats.get(cid)
        categorias.append({"categoria_id": cid, "emoji": c["emoji"] if c else "💳",
                           "nome": c["nome"] if c else "Sem categoria", "total": r2(total)})
    categorias.sort(key=lambda x: -x["total"])

    objetivos = [dict(r) for r in con.execute(
        "SELECT * FROM objetivos_ano WHERE pessoa_id=? AND ano=? ORDER BY ordem, id",
        (pid, ano))]
    return {
        "ano": ano, "meses": meses,
        "totais": {"entradas": r2(tot["renda"]),
                   "saidas": r2(tot["necessidades"] + tot["desejos"]),
                   "poupado": r2(tot["poupanca"]), "parcelas": r2(tot["parcelas"]),
                   "gasto_total": r2(tot["gasto_total"]), "saldo": r2(tot["saldo"])},
        "cartoes": [{"id": c["id"], "nome": c["nome"], "cor": c["cor"],
                     "total": r2(cartao_tot[c["id"]])} for c in cartoes],
        "total_cartoes": r2(sum(cartao_tot.values())),
        "termometro": {"pct": pct_ano, "nivel": nivel, "rotulo": rotulo, "mensagem": mensagem,
                       "limite_verde": cfg["limite_verde"]},
        "por_categoria": categorias, "objetivos": objetivos,
    }


# --------------------------------------------------------------------- metas
def resumo_metas(con, pid, ano) -> dict:
    metas = []
    for m in con.execute("SELECT * FROM metas WHERE pessoa_id=? ORDER BY ordem, id", (pid,)):
        linhas = con.execute(
            """SELECT ano, mes, SUM(valor) AS total FROM lancamentos
               WHERE pessoa_id=? AND meta_id=? AND tipo='Poupança' AND pago=1
               GROUP BY ano, mes""", (pid, m["id"])).fetchall()
        acumulado = sum(r["total"] for r in linhas)
        por_mes = [0.0] * 12
        for r in linhas:
            if r["ano"] == ano:
                por_mes[r["mes"] - 1] = r2(r["total"])
        poupado = acumulado + float(m["valor_inicial"] or 0)
        total = float(m["valor_total"] or 0)
        metas.append({
            **dict(m), "poupado": r2(poupado), "poupado_ano": r2(sum(por_mes)),
            "restante": r2(max(total - poupado, 0)),
            "pct": round(poupado / total * 100, 1) if total > 0 else 0.0,
            "por_mes": por_mes})
    # poupança mês a mês (todas as metas) — gráfico "Investimentos mês a mês"
    serie = [0.0] * 12
    for r in con.execute(
            """SELECT mes, SUM(valor) AS total FROM lancamentos
               WHERE pessoa_id=? AND ano=? AND tipo='Poupança' AND pago=1 GROUP BY mes""",
            (pid, ano)):
        serie[r["mes"] - 1] = r2(r["total"])
    aportes = [dict(r) for r in con.execute(
        """SELECT id, ano, mes, dia, descricao, valor, pago, meta_id FROM lancamentos
           WHERE pessoa_id=? AND ano=? AND tipo='Poupança' ORDER BY mes, dia, id""",
        (pid, ano))]
    return {"ano": ano, "metas": metas, "poupanca_por_mes": serie, "aportes": aportes,
            "total_ano": r2(sum(serie))}


# ----------------------------------------------------------------- patrimônio
def _dados(row) -> dict:
    try:
        return json.loads(row["dados"] or "{}")
    except ValueError:
        return {}


def resumo_patrimonio(con, pid) -> dict:
    secoes: dict = {s: [] for s in SECOES_PATRIMONIO}
    totais = {s: 0.0 for s in SECOES_PATRIMONIO}
    for r in con.execute(
            "SELECT * FROM patrimonio WHERE pessoa_id=? ORDER BY secao, ordem, id", (pid,)):
        d = dict(r)
        d["dados"] = _dados(r)
        if r["secao"] == "veiculo":
            d["custo_anual"] = r2(float(d["dados"].get("seguro") or 0)
                                  + float(d["dados"].get("ipva") or 0))
        elif r["secao"] == "imovel":
            d["custo_anual"] = r2(float(d["dados"].get("condominio") or 0)
                                  + float(d["dados"].get("iptu") or 0))
        if r["secao"] in secoes:
            secoes[r["secao"]].append(d)
            totais[r["secao"]] += float(r["valor"] or 0)
    return {"secoes": secoes, "totais": {k: r2(v) for k, v in totais.items()},
            "total_geral": r2(sum(totais.values()))}


# ------------------------------------------------------------ visão geral (todas as pessoas)

def _pessoas(con) -> list[dict]:
    return [dict(r) for r in con.execute("SELECT id, nome, cor FROM pessoas ORDER BY id")]


def _somar_por_categoria(itens: list[dict]) -> list[dict]:
    """Junta categorias de pessoas diferentes pelo nome (os ids são de cada pessoa)."""
    acum: dict = {}
    for i in itens:
        chave = (i["nome"] or "").strip().lower()
        if chave in acum:
            acum[chave]["total"] += i["total"]
        else:
            acum[chave] = {"emoji": i["emoji"], "nome": i["nome"], "total": i["total"]}
    saida = [{**v, "total": r2(v["total"])} for v in acum.values()]
    saida.sort(key=lambda x: -x["total"])
    return saida


def resumo_geral_mes(con, ano: int, mes: int, ref: _dt.date | None = None) -> dict:
    pessoas = _pessoas(con)
    chaves = ("renda", "necessidades", "desejos", "poupanca", "parcelas", "gasto_total", "saldo")
    tot = {k: 0.0 for k in chaves}
    prev = {k: 0.0 for k in chaves}
    base = 0.0
    por_pessoa, categorias = [], []
    limite = 80
    for i, p in enumerate(pessoas):
        r = resumo_mes(con, p["id"], ano, mes, ref)
        if i == 0:
            limite = r["termometro"]["limite_verde"]
        t = r["totais"]
        for k in chaves:
            tot[k] += t[k]
            prev[k] += t["previsto"][k]
        base += r["base_renda"]
        categorias += r["por_categoria"]
        por_pessoa.append({
            "id": p["id"], "nome": p["nome"], "cor": p["cor"],
            "totais": {k: t[k] for k in chaves},
            "pct": r["termometro"]["pct"], "nivel": r["termometro"]["nivel"]})
    pct = round(tot["gasto_total"] / base * 100, 1) if base > 0 else 0.0
    nivel = nivel_termometro(pct, limite, tem_base=base > 0)
    if base <= 0 and tot["gasto_total"] > 0:
        nivel = "neutro"
    rotulo, mensagem = mensagem_termometro(nivel, pct, MESES[mes - 1])
    return {
        "ano": ano, "mes": mes, "nome_mes": MESES[mes - 1],
        "totais": {**{k: r2(v) for k, v in tot.items()},
                   "previsto": {k: r2(v) for k, v in prev.items()}},
        "base_renda": r2(base),
        "termometro": {"pct": pct, "nivel": nivel, "rotulo": rotulo, "mensagem": mensagem,
                       "limite_verde": limite},
        "por_pessoa": por_pessoa,
        "por_categoria": _somar_por_categoria(categorias),
    }


def resumo_geral_ano(con, ano: int) -> dict:
    pessoas = _pessoas(con)
    campos = ("entradas", "saidas", "poupado", "parcelas", "saldo", "gasto_total")
    meses = [{"mes": m, "nome": MESES_ABREV[m - 1], **{k: 0.0 for k in campos}} for m in range(1, 13)]
    tot = {k: 0.0 for k in campos}
    por_pessoa, categorias = [], []
    limite = 80
    for i, p in enumerate(pessoas):
        r = resumo_ano(con, p["id"], ano)
        if i == 0:
            limite = r["termometro"]["limite_verde"]
        for acum, m in zip(meses, r["meses"]):
            for k in campos:
                acum[k] += m[k]
        for k, v in r["totais"].items():
            tot[k] += v
        categorias += r["por_categoria"]
        por_pessoa.append({
            "id": p["id"], "nome": p["nome"], "cor": p["cor"], "totais": r["totais"],
            "meses": [{k: m[k] for k in campos} for m in r["meses"]]})
    for m in meses:
        for k in campos:
            m[k] = r2(m[k])
    pct = round(tot["gasto_total"] / tot["entradas"] * 100, 1) if tot["entradas"] > 0 else 0.0
    nivel = nivel_termometro(pct, limite, tem_base=tot["entradas"] > 0)
    rotulo, mensagem = mensagem_termometro(nivel, pct, anual=True)
    return {
        "ano": ano, "meses": meses, "totais": {k: r2(v) for k, v in tot.items()},
        "termometro": {"pct": pct, "nivel": nivel, "rotulo": rotulo, "mensagem": mensagem,
                       "limite_verde": limite},
        "por_pessoa": por_pessoa,
        "por_categoria": _somar_por_categoria(categorias)}


def resumo_geral_patrimonio(con) -> dict:
    totais = {s: 0.0 for s in SECOES_PATRIMONIO}
    por_pessoa = []
    for p in _pessoas(con):
        r = resumo_patrimonio(con, p["id"])
        for s in SECOES_PATRIMONIO:
            totais[s] += r["totais"][s]
        por_pessoa.append({"id": p["id"], "nome": p["nome"], "cor": p["cor"],
                           "totais": r["totais"], "total_geral": r["total_geral"]})
    return {"totais": {k: r2(v) for k, v in totais.items()},
            "total_geral": r2(sum(totais.values())), "por_pessoa": por_pessoa}
