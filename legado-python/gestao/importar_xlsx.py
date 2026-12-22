"""Importa uma planilha de gestão (.xlsx, modelo "Gestão 12 meses") para o banco local.

Lê os valores já calculados da planilha (não as fórmulas), então funciona com arquivos
exportados do Google Sheets ou salvos no Excel. Os dados vão para uma pessoa nova.

Requer o pacote opcional `openpyxl` (pip install openpyxl).
"""
from __future__ import annotations

import datetime as _dt
import io
import re
import warnings
from collections import Counter, defaultdict
from pathlib import Path

import openpyxl

from . import calc, seed


class ErroImportacao(Exception):
    pass


MESES_ABREV_MIN = [m.lower() for m in calc.MESES_ABREV]
RE_ABA_MES = re.compile(r"^(jan|fev|mar|abr|mai|jun|jul|ago|set|out|nov|dez)(?:[_\- ]?(\d{4}))?$", re.I)
RE_META = re.compile(r"meta\s*0?(\d)", re.I)


# ----------------------------------------------------------------- conversões
def _num(v) -> float:
    if v is None or isinstance(v, bool):
        return 0.0
    if isinstance(v, (int, float)):
        return round(float(v), 2)
    s = re.sub(r"[^\d,.\-]", "", str(v))
    if not s:
        return 0.0
    if "," in s:
        s = s.replace(".", "").replace(",", ".")
    try:
        return round(float(s), 2)
    except ValueError:
        return 0.0


def _int(v, padrao=0) -> int:
    if isinstance(v, (_dt.datetime, _dt.date)):
        return v.day
    n = _num(v)
    return int(n) if n else padrao


def _txt(v) -> str:
    if v is None:
        return ""
    if isinstance(v, float) and v.is_integer():
        v = int(v)
    return str(v).replace("‍", "").strip()


def _bool(v) -> int:
    if isinstance(v, str):
        return 1 if v.strip().lower() in ("true", "verdadeiro", "sim", "1") else 0
    return 1 if v else 0


def _data(v) -> str:
    if isinstance(v, (_dt.datetime, _dt.date)):
        return v.date().isoformat() if isinstance(v, _dt.datetime) else v.isoformat()
    return _txt(v)


def _chave(txt: str) -> str:
    """Compara categorias ignorando emoji, espaços e maiúsculas."""
    return "".join(ch for ch in _txt(txt).lower() if ch.isalnum())


def _separar_emoji(txt: str) -> tuple[str, str]:
    txt = _txt(txt).replace("️", "️")
    for i, ch in enumerate(txt):
        if ch.isalnum():
            return txt[:i].strip(), txt[i:].strip()
    return "", txt


# ------------------------------------------------------------------ leitura
def _achar_aba(wb, *palavras) -> "openpyxl.worksheet.worksheet.Worksheet | None":
    for ws in wb.worksheets:
        nome = _chave(ws.title)
        if all(_chave(p) in nome for p in palavras):
            return ws
    return None


def _abas_de_mes(wb, ano_base: int) -> list[tuple[int, int, object]]:
    achadas = []
    for ws in wb.worksheets:
        m = RE_ABA_MES.match(ws.title.strip())
        if m:
            mes = MESES_ABREV_MIN.index(m.group(1).lower()) + 1
            ano = int(m.group(2)) if m.group(2) else ano_base
            achadas.append((ano, mes, ws))
    achadas.sort(key=lambda x: (x[0], x[1]))
    return achadas


def _forma(txt: str, cartoes_ref: set) -> tuple[str, int | None]:
    t = _txt(txt)
    m = re.match(r"cart[aã]o\s*0?(\d+)", t, re.I)
    if m:
        n = int(m.group(1))
        cartoes_ref.add(n)
        return "cartao", n
    baixo = _chave(t)
    if baixo.startswith("din"):
        return "dinheiro", None
    if baixo.startswith("deb") or baixo.startswith("déb"):
        return "debito", None
    return "pix", None


# ----------------------------------------------------------------- principal
def importar_arquivo(con, caminho, pessoa: str, ano: int) -> dict:
    return importar_bytes(con, Path(caminho).read_bytes(), pessoa, ano)


def importar_bytes(con, bruto: bytes, pessoa: str, ano: int) -> dict:
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        try:
            wb = openpyxl.load_workbook(io.BytesIO(bruto), data_only=True)
        except Exception as e:
            raise ErroImportacao(f"Não consegui abrir o arquivo como .xlsx ({e}).")

    abas_mes = _abas_de_mes(wb, ano)
    if not abas_mes:
        raise ErroImportacao(
            "Não encontrei as abas dos meses (Jan, Fev, … Dez). "
            "Este arquivo não parece uma planilha de gestão.")
    pessoa = pessoa.strip()
    if not pessoa:
        raise ErroImportacao("Informe o nome da pessoa.")
    if con.execute("SELECT 1 FROM pessoas WHERE lower(nome)=lower(?)", (pessoa,)).fetchone():
        raise ErroImportacao(
            f"Já existe uma pessoa chamada “{pessoa}”. Use outro nome (ex.: “{pessoa} 2026”) "
            "ou exclua a pessoa antes de importar de novo.")

    avisos: list[str] = []
    cont = Counter()
    pid = seed.criar_pessoa(con, pessoa)
    try:
        _importar_tudo(con, wb, pid, ano, abas_mes, avisos, cont)
        con.commit()
    except Exception:
        con.rollback()
        con.execute("DELETE FROM pessoas WHERE id=?", (pid,))
        con.commit()
        raise
    conf = _conferir(con, pid, abas_mes)
    for c in conf:
        extra = c["diferencas"].get("parcelas", 0)
        if extra > 0.01:
            nomes = ", ".join(sorted({p["descricao"] for p in calc.parcelas_do_mes(con, pid, c["ano"], c["mes"])}))
            avisos.append(
                f"{calc.MESES_ABREV[c['mes']-1]}/{c['ano']}: a planilha registrou {_brl(c['planilha']['parcelas'])} de parcelas, "
                f"mas o app mostra {_brl(c['app']['parcelas'])}, porque compras parceladas ainda em andamento ({nomes}) "
                "entram em todos os meses até a última parcela. Se alguma já foi quitada, ajuste em Parcelas.")
    return {"pessoa_id": pid, "pessoa": pessoa, "contagens": dict(cont),
            "avisos": avisos, "conferencia": conf}


def _importar_tudo(con, wb, pid, ano, abas_mes, avisos, cont) -> None:
    # --- configuração 50/30/20
    ws = _achar_aba(wb, "como", "usar")
    if ws is not None:
        poup, nec, des = _num(ws["C9"].value), _num(ws["E9"].value), _num(ws["G9"].value)
        if poup + nec + des > 0:
            esc = 100 if poup + nec + des <= 3 else 1
            con.execute(
                "UPDATE config SET pct_poupanca=?, pct_necessidades=?, pct_desejos=? WHERE pessoa_id=?",
                (round(poup * esc, 2), round(nec * esc, 2), round(des * esc, 2), pid))

    # --- categorias da planilha substituem as padrão (mantém a ordem do usuário)
    cat_ids: dict[str, int] = {}
    ws = _achar_aba(wb, "categories") or _achar_aba(wb, "categorias")
    if ws is not None:
        itens = []
        for r in range(7, 60):
            nome = _txt(ws.cell(r, 3).value)
            if nome:
                itens.append((nome, _txt(ws.cell(r, 4).value)))
        if itens:
            con.execute("DELETE FROM categorias WHERE pessoa_id=?", (pid,))
            for i, (nome, desc) in enumerate(itens):
                emoji, limpo = _separar_emoji(nome)
                if _chave(limpo) in cat_ids:
                    continue
                cur = con.execute(
                    "INSERT INTO categorias (pessoa_id, emoji, nome, descricao, ordem) VALUES (?,?,?,?,?)",
                    (pid, emoji, limpo, desc, i))
                cat_ids[_chave(limpo)] = cur.lastrowid
    if not cat_ids:
        for r in con.execute("SELECT id, nome FROM categorias WHERE pessoa_id=?", (pid,)):
            cat_ids[_chave(r["nome"])] = r["id"]
    n_cat_inicial = len(cat_ids)

    def categoria(txt) -> int | None:
        txt = _txt(txt)
        if not txt:
            return None
        emoji, nome = _separar_emoji(txt)
        k = _chave(nome)
        if not k:
            return None
        if k not in cat_ids:
            cur = con.execute(
                "INSERT INTO categorias (pessoa_id, emoji, nome, ordem) VALUES (?,?,?,?)",
                (pid, emoji, nome, 900 + len(cat_ids)))
            cat_ids[k] = cur.lastrowid
        return cat_ids[k]

    cartoes_ref: set[int] = set()

    # --- entradas fixas
    fixas_slot: dict[int, dict] = {}
    ws = _achar_aba(wb, "despesas", "fixas")
    if ws is not None:
        for slot, r in enumerate(range(10, 30)):
            desc = _txt(ws.cell(r, 2).value)
            valor = _num(ws.cell(r, 5).value)
            if not desc and not valor:
                continue
            tipo = _txt(ws.cell(r, 4).value)
            tipo = tipo if tipo in calc.TIPOS else "Necessidades"
            forma, ncart = _forma(ws.cell(r, 7).value, cartoes_ref)
            fixas_slot[slot] = {
                "descricao": desc or "Sem nome", "dia": _int(ws.cell(r, 3).value, 1),
                "tipo": tipo, "valor": valor, "categoria_id": categoria(ws.cell(r, 6).value),
                "forma": forma, "ncart": ncart, "observacao": _txt(ws.cell(r, 8).value),
                "ordem": slot}
    # --- cartões (posições fixas da aba "Cartões")
    cartoes: dict[int, dict] = {}
    ws = _achar_aba(wb, "cartões") or _achar_aba(wb, "cartoes")
    if ws is not None:
        pos = {1: (9, 11, 13, 5), 2: (16, 18, 20, 5), 3: (9, 11, 13, 9), 4: (16, 18, 20, 9)}
        for n, (r_banco, r_lim, r_dia, col) in pos.items():
            banco = _txt(ws.cell(r_banco, col).value)
            limite = _num(ws.cell(r_lim, col).value)
            dia = _int(ws.cell(r_dia, col).value)
            if banco or limite or dia:
                cartoes[n] = {"banco": banco, "limite": limite, "dia": dia}

    # --- meses: coleta lançamentos e parcelas
    lanc_meses: list[tuple] = []
    parc_ocorr: list[tuple] = []   # (idx_mes, desc, ncart, dia, total, n, vp, atual)
    totais_planilha: dict = {}
    for ano_m, mes, ws in abas_mes:
        for slot, r in enumerate(range(37, 57)):
            desc = _txt(ws.cell(r, 3).value)
            valor = _num(ws.cell(r, 6).value)
            if desc in ("", "0") and not valor:
                continue
            tipo = _txt(ws.cell(r, 5).value)
            if tipo not in calc.TIPOS:
                if valor:
                    avisos.append(f"{calc.MESES_ABREV[mes-1]}/{ano_m}: linha fixa “{desc}” sem tipo — ignorada.")
                continue
            lanc_meses.append((ano_m, mes, slot, ws, r, True))
        for r in range(60, ws.max_row + 1):
            desc = _txt(ws.cell(r, 3).value)
            valor = _num(ws.cell(r, 6).value)
            if not desc and not valor:
                continue
            tipo = _txt(ws.cell(r, 5).value)
            if tipo not in calc.TIPOS:
                if valor:
                    avisos.append(f"{calc.MESES_ABREV[mes-1]}/{ano_m}: “{desc or 'sem descrição'}” (linha {r}) sem tipo — ignorada, como na planilha.")
                continue
            lanc_meses.append((ano_m, mes, None, ws, r, False))
        # parcelas
        for r in range(37, 502):
            desc = _txt(ws.cell(r, 12).value)
            vp = _num(ws.cell(r, 18).value)
            total = _num(ws.cell(r, 15).value)
            if not desc and not vp:
                continue
            forma, n = _forma(ws.cell(r, 14).value, cartoes_ref)
            parc_ocorr.append((calc.indice(ano_m, mes), desc or "Parcela", n,
                               _int(ws.cell(r, 13).value, 1), total,
                               max(_int(ws.cell(r, 16).value, 1), 1), vp,
                               ws.cell(r, 17).value))
        totais_planilha[(ano_m, mes)] = {
            "renda": _num(ws["U20"].value), "necessidades": _num(ws["U22"].value),
            "desejos": _num(ws["U23"].value), "poupanca": _num(ws["U24"].value),
            "parcelas": _num(ws["U21"].value)}

    # cartões referenciados nas linhas
    for (_, _, _, ws, r, _) in lanc_meses:
        _forma(ws.cell(r, 8).value, cartoes_ref)

    # --- grava cartões
    cartao_id: dict[int, int] = {}
    paleta = ["#2b3fd0", "#c2417c", "#0fa3a3", "#d9822b"]
    for n in sorted(set(cartoes) | cartoes_ref):
        c = cartoes.get(n, {"banco": "", "limite": 0, "dia": 0})
        cur = con.execute(
            """INSERT INTO cartoes (pessoa_id, nome, banco, limite, dia_fechamento, cor, ordem)
               VALUES (?,?,?,?,?,?,?)""",
            (pid, f"Cartão {n:02d}", c["banco"], c["limite"], c["dia"],
             paleta[(n - 1) % len(paleta)], n))
        cartao_id[n] = cur.lastrowid
    cont["cartoes"] = len(cartao_id)

    # --- grava fixas
    fixa_id: dict[int, int] = {}
    for slot, f in fixas_slot.items():
        cur = con.execute(
            """INSERT INTO fixas (pessoa_id, descricao, dia, tipo, valor, categoria_id, forma,
               cartao_id, observacao, ordem) VALUES (?,?,?,?,?,?,?,?,?,?)""",
            (pid, f["descricao"], f["dia"], f["tipo"], f["valor"], f["categoria_id"],
             f["forma"], cartao_id.get(f["ncart"]), f["observacao"], f["ordem"]))
        fixa_id[slot] = cur.lastrowid
    cont["entradas_fixas"] = len(fixa_id)

    # --- grava meses e lançamentos
    for ano_m, mes, _ in abas_mes:
        con.execute("INSERT OR IGNORE INTO meses (pessoa_id, ano, mes) VALUES (?,?,?)", (pid, ano_m, mes))
    for (ano_m, mes, slot, ws, r, eh_fixa) in lanc_meses:
        desc = _txt(ws.cell(r, 3).value)
        dia = calc.dia_valido(ano_m, mes, _int(ws.cell(r, 4).value, 1))
        tipo = _txt(ws.cell(r, 5).value)
        valor = _num(ws.cell(r, 6).value)
        forma, ncart = _forma(ws.cell(r, 8).value, cartoes_ref)
        bruto_valor = ws.cell(r, 6).value
        if isinstance(bruto_valor, str) and valor:
            avisos.append(f"{calc.MESES_ABREV[mes-1]}/{ano_m}: “{desc}” tinha o valor “{bruto_valor}” digitado como texto "
                          f"(a planilha não somava). Importei como {valor:.2f}.")
        fid, editado = None, 0
        if eh_fixa and slot in fixa_id:
            fid = fixa_id[slot]
            f = fixas_slot[slot]
            editado = int(abs(valor - f["valor"]) > 0.004 or desc != f["descricao"] or tipo != f["tipo"])
        con.execute(
            """INSERT INTO lancamentos (pessoa_id, ano, mes, dia, descricao, tipo, valor,
               categoria_id, forma, cartao_id, pago, observacao, fixa_id, editado)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            (pid, ano_m, mes, dia, desc, tipo, valor, categoria(ws.cell(r, 7).value), forma,
             cartao_id.get(ncart), _bool(ws.cell(r, 9).value), _txt(ws.cell(r, 10).value),
             fid, editado))
        cont["lancamentos_fixos" if eh_fixa else "lancamentos_variaveis"] += 1
    cont["categorias"] = len(cat_ids)
    if len(cat_ids) > n_cat_inicial:
        avisos.append(f"{len(cat_ids) - n_cat_inicial} categoria(s) usada(s) nos meses não estavam na aba Categorias e foram criadas.")

    # --- parcelamentos (reconstruídos a partir das linhas digitadas mês a mês)
    todos_atuais = [str(o[7]).strip() for o in parc_ocorr if o[7] not in (None, "")]
    base0 = any(re.fullmatch(r"0+(\.0+)?", a) for a in todos_atuais) or not todos_atuais
    grupos: dict[tuple, list] = defaultdict(list)
    for (idx, desc, n, dia, total, parcelas, vp, atual) in parc_ocorr:
        grupos[(desc, n, round(total, 2), parcelas)].append((idx, _int(atual, 0), dia, round(vp, 2)))
    for (desc, n, total, parcelas), oc in grupos.items():
        vps = Counter(o[3] for o in oc)
        vp = sorted(vps.items(), key=lambda kv: (-kv[1], -kv[0]))[0][0]
        if len(vps) > 1:
            avisos.append(f"Parcelas de “{desc}”: valores diferentes entre os meses ({', '.join(f'{v:.2f}' for v in sorted(vps))}); usei {vp:.2f} em todas.")
        inicios = Counter(idx - (a if base0 else a - 1) for idx, a, _, _ in oc)
        melhor = sorted(inicios.items(), key=lambda kv: (-kv[1], kv[0]))[0][0]
        if len(inicios) > 1:
            avisos.append(f"Parcelas de “{desc}”: meses inconsistentes na planilha; usei o início mais frequente ({calc.fmt_ym(*calc.de_indice(melhor))}).")
        con.execute(
            """INSERT INTO parcelamentos (pessoa_id, descricao, cartao_id, dia, valor_total,
               parcelas, valor_parcela, inicio) VALUES (?,?,?,?,?,?,?,?)""",
            (pid, desc, cartao_id.get(n), oc[0][2], total, parcelas, vp,
             calc.fmt_ym(*calc.de_indice(melhor))))
        cont["parcelamentos"] += 1

    # --- metas
    ws = _achar_aba(wb, "metas")
    meta_id: dict[int, int] = {}
    if ws is not None:
        blocos = {1: ("K6", "K8"), 2: ("K13", "K15"), 3: ("P6", "P8"), 4: ("P13", "P15")}
        paleta_m = {1: "#2b3fd0", 2: "#c2417c", 3: "#0fa3a3", 4: "#d9822b"}
        for n, (c_nome, c_valor) in blocos.items():
            nome, total = _txt(ws[c_nome].value), _num(ws[c_valor].value)
            if not nome or nome.upper().startswith("XXX"):
                if total <= 0:
                    continue
                nome = f"Meta {n:02d}"
            cur = con.execute(
                "INSERT INTO metas (pessoa_id, nome, valor_total, cor, ordem) VALUES (?,?,?,?,?)",
                (pid, nome, total, paleta_m[n], n))
            meta_id[n] = cur.lastrowid
        cont["metas"] = len(meta_id)
        # vínculo aporte ↔ meta (tabelas coladas à mão na aba Metas)
        grade = {1: (25, 3), 2: (25, 8), 3: (25, 13), 4: (36, 3), 5: (36, 8), 6: (36, 13),
                 7: (47, 3), 8: (47, 8), 9: (47, 13), 10: (58, 3), 11: (58, 8), 12: (58, 13)}
        ano_do_mes = {mes: ano_m for ano_m, mes, _ in abas_mes}
        sem_par = 0
        for mes, (r0, c0) in grade.items():
            ano_m = ano_do_mes.get(mes, ano)
            for r in range(r0, r0 + 8):
                m = RE_META.search(_txt(ws.cell(r, c0 + 3).value))
                if not m or int(m.group(1)) not in meta_id:
                    continue
                valor = _num(ws.cell(r, c0 + 2).value)
                desc = _chave(ws.cell(r, c0).value)
                cands = con.execute(
                    """SELECT id, descricao FROM lancamentos WHERE pessoa_id=? AND ano=? AND mes=?
                       AND tipo='Poupança' AND meta_id IS NULL AND abs(valor-?)<0.005""",
                    (pid, ano_m, mes, valor)).fetchall()
                cands = sorted(cands, key=lambda c: _chave(c["descricao"]) != desc)
                if cands:
                    con.execute("UPDATE lancamentos SET meta_id=? WHERE id=?",
                                (meta_id[int(m.group(1))], cands[0]["id"]))
                    cont["aportes_ligados_a_metas"] += 1
                else:
                    sem_par += 1
        if sem_par:
            avisos.append(f"{sem_par} aporte(s) da aba Metas não correspondem a nenhum lançamento de poupança dos meses (valores desatualizados na planilha). Ligue-os às metas dentro do app, se quiser.")

    # --- patrimônio
    ws = _achar_aba(wb, "patrim")
    if ws is not None:
        _importar_patrimonio(con, ws, pid, cont)

    # --- objetivos do ano (lista com check no Balanço Anual)
    ws = _achar_aba(wb, "balan")
    if ws is not None:
        for i, r in enumerate(range(14, 34)):
            texto = _txt(ws.cell(r, 15).value)
            if texto:
                con.execute("INSERT INTO objetivos_ano (pessoa_id, ano, texto, feito, ordem) VALUES (?,?,?,?,?)",
                            (pid, ano, texto, _bool(ws.cell(r, 17).value), i))
                cont["objetivos_do_ano"] += 1


def _importar_patrimonio(con, ws, pid, cont) -> None:
    import json

    def ins(secao, nome, valor, atual, dados, ordem):
        con.execute(
            "INSERT INTO patrimonio (pessoa_id, secao, nome, valor, atualizado_em, dados, ordem) VALUES (?,?,?,?,?,?,?)",
            (pid, secao, nome, valor, atual, json.dumps(dados, ensure_ascii=False), ordem))
        cont["patrimonio"] += 1

    def c(r, col):
        return ws.cell(r, col).value

    for i, r in enumerate(range(26, 36)):       # dinheiro guardado
        if any(c(r, k) not in (None, "") for k in (2, 3, 4, 5)):
            ins("guardado", _txt(c(r, 2)), _num(c(r, 5)), _data(c(r, 6)),
                {"objetivo": _txt(c(r, 3)), "banco": _txt(c(r, 4)),
                 "liquidez": _txt(c(r, 7)), "pode_mexer": _txt(c(r, 8))}, i)
        if any(c(r, k) not in (None, "") for k in (10, 11, 12)):  # investimentos
            ins("investimento", _txt(c(r, 10)), _num(c(r, 11)), _data(c(r, 13)),
                {"corretora": _txt(c(r, 12)), "categoria": _txt(c(r, 14)),
                 "objetivo": _txt(c(r, 16))}, i)
    for i, r in enumerate(range(41, 51)):       # veículos e imóveis
        if any(c(r, k) not in (None, "") for k in (2, 3, 4, 5)):
            nome = " ".join(x for x in (_txt(c(r, 3)), _txt(c(r, 4))) if x) or _txt(c(r, 2))
            ins("veiculo", nome, _num(c(r, 5)), "",
                {"categoria": _txt(c(r, 2)), "marca": _txt(c(r, 3)), "modelo": _txt(c(r, 4)),
                 "seguro": _num(c(r, 6)), "ipva": _num(c(r, 7))}, i)
        if any(c(r, k) not in (None, "") for k in (10, 11, 12)):
            ins("imovel", _txt(c(r, 10)), _num(c(r, 12)), "",
                {"valor_pago": _num(c(r, 11)), "estado": _txt(c(r, 13)),
                 "condominio": _num(c(r, 14)), "iptu": _num(c(r, 15))}, i)
    for i, r in enumerate(range(56, 66)):       # bens de valor
        if any(c(r, k) not in (None, "") for k in (2, 3, 4, 5)):
            ins("bem", _txt(c(r, 2)), _num(c(r, 5)), _data(c(r, 6)),
                {"finalidade": _txt(c(r, 3)), "categoria": _txt(c(r, 4)),
                 "condicao": _txt(c(r, 7)), "observacao": _txt(c(r, 8))}, i)


# ---------------------------------------------------------------- conferência
def _brl(v: float) -> str:
    return "R$ " + f"{v:,.2f}".replace(",", "X").replace(".", ",").replace("X", ".")


def _conferir(con, pid, abas_mes) -> list[dict]:
    """Compara os totais da planilha com os calculados pelo app, mês a mês."""
    out = []
    for ano_m, mes, ws in abas_mes:
        r = calc.resumo_mes(con, pid, ano_m, mes)
        t = r["totais"]
        plan = {"renda": _num(ws["U20"].value), "necessidades": _num(ws["U22"].value),
                "desejos": _num(ws["U23"].value), "poupanca": _num(ws["U24"].value),
                "parcelas": _num(ws["U21"].value)}
        app = {k: t[k] for k in plan}
        dif = {k: round(app[k] - plan[k], 2) for k in plan if abs(app[k] - plan[k]) > 0.01}
        out.append({"ano": ano_m, "mes": mes, "planilha": plan, "app": app,
                    "diferencas": dif, "ok": not dif})
    return out


def formatar_relatorio(rel: dict) -> str:
    linhas = [f"Importação concluída para “{rel['pessoa']}” (id {rel['pessoa_id']})."]
    linhas.append("  " + ", ".join(f"{v} {k.replace('_', ' ')}" for k, v in sorted(rel["contagens"].items())))
    linhas.append("\nConferência com a planilha (receitas, necessidades, desejos, poupança, parcelas):")
    for c in rel["conferencia"]:
        rotulo = f"{calc.MESES_ABREV[c['mes']-1]}/{c['ano']}"
        if c["ok"]:
            if any(c["planilha"].values()):
                linhas.append(f"  ✔ {rotulo}: bate com a planilha")
        else:
            d = ", ".join(f"{k} {v:+.2f}" for k, v in c["diferencas"].items())
            linhas.append(f"  ≠ {rotulo}: diferença {d}")
    if rel["avisos"]:
        linhas.append("\nAvisos:")
        linhas += [f"  - {a}" for a in rel["avisos"]]
    return "\n".join(linhas)
