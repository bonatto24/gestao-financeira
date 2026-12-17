"""Importa a "Planilha de rebalanceamento" (Cota e Ação) para a carteira de investimentos.

Lê os valores já calculados que ficaram gravados no arquivo (as fórmulas GOOGLEFINANCE/IMPORTXML
não rodam fora do Google Planilhas, então cotações com #N/A entram como "sem cotação").
"""
from __future__ import annotations

import datetime as _dt
import io
import re
import sqlite3
import unicodedata

from . import calc, invest


class ErroImportacao(ValueError):
    pass


# nome da aba (sem acento, minúsculo) -> chave da classe
ABAS_ATIVOS = {
    "acoes": "acoes", "fundos imobiliarios": "fiis", "acoes eua": "acoes_eua",
    "fundos imob (eua)": "fii_eua", "criptomoedas": "cripto",
}
# nomes que a planilha usa nas listas "candidatas a sair" / "descartadas"
APELIDOS_NOMES = {
    "banrisul": "BRSR6", "bmg": "BMGB4", "americanas": "AMER3", "casas bahia": "BHIA3", "cogna": "COGN3",
    "cvc": "CVCB3", "magazine": "MGLU3", "mafrig": "MRFG3", "eletrobras 3": "ELET3",
}


def _sem_acento(s) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", str(s or "")) if not unicodedata.combining(c))


def _norm(s) -> str:
    return " ".join(_sem_acento(s).lower().split())


def _texto(v) -> str:
    return "" if v is None else " ".join(str(v).split())


def _numero(v):
    """Número de uma célula (aceita '47', '0,024910', '1.234,56'). Erros como #N/A viram None."""
    if v is None or isinstance(v, bool):
        return None
    if isinstance(v, (int, float)):
        return float(v)
    s = str(v).strip().replace("R$", "").replace(" ", "")
    if not s or s.startswith("#"):
        return None
    if "," in s and "." in s:
        s = s.replace(".", "").replace(",", ".")
    elif "," in s:
        s = s.replace(",", ".")
    try:
        return float(s)
    except ValueError:
        return None


def _classe_por_nome(nome: str) -> str | None:
    n = _norm(nome)
    if "imob" in n and ("eua" in n or "exterior" in n):
        return "fii_eua"
    if "imob" in n:
        return "fiis"
    if "cripto" in n:
        return "cripto"
    if "renda fixa" in n:
        return "renda_fixa"
    if "multimercado" in n or n.startswith("fundo"):
        return "fundos"
    if "americ" in n or "eua" in n or "exterior" in n:
        return "acoes_eua"
    if "acoes" in n or "acao" in n:
        return "acoes"
    return None


def importar_bytes(con: sqlite3.Connection, pid: int, raw: bytes, substituir: bool = False,
                   hoje: _dt.date | None = None) -> dict:
    try:
        import openpyxl
    except ImportError:  # pragma: no cover
        raise ErroImportacao("Para importar planilhas, instale o openpyxl: pip install openpyxl")
    import warnings
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")
            wb = openpyxl.load_workbook(io.BytesIO(raw), data_only=True)
    except Exception:
        raise ErroImportacao("Não consegui abrir o arquivo. Envie a planilha .xlsx de rebalanceamento.")
    abas = {_norm(ws.title): ws for ws in wb.worksheets}
    if not (set(abas) & set(ABAS_ATIVOS)) and "composicao" not in abas:
        raise ErroImportacao("Não encontrei as abas da planilha de rebalanceamento "
                             "(Composição, Ações, Fundos imobiliarios, Criptomoedas...).")
    invest.garantir_invest(con, pid)
    if con.execute("SELECT 1 FROM invest_ativos WHERE pessoa_id=?", (pid,)).fetchone():
        if not substituir:
            raise ErroImportacao("Esta pessoa já tem ativos cadastrados. Marque “substituir” para apagar a "
                                 "carteira atual e importar a planilha, ou use outra pessoa.")
        for t in ("invest_ops", "invest_ativos", "invest_caixa", "invest_movs", "invest_notas"):
            con.execute(f"DELETE FROM {t} WHERE pessoa_id=?", (pid,))
    try:
        res = _importar(con, pid, abas, hoje or calc.hoje())
        con.commit()
        return res
    except Exception:
        con.rollback()
        raise


def _importar(con, pid: int, abas: dict, hoje: _dt.date) -> dict:
    avisos: list[str] = []
    classes = {r["chave"]: dict(r) for r in con.execute(
        "SELECT * FROM invest_classes WHERE pessoa_id=?", (pid,))}
    contagem = {"ativos": 0, "observar": 0, "operacoes": 0, "caixa": 0, "movimentos": 0, "notas": 0}
    planilha_valor: dict[str, float | None] = {}

    # ---- composição: percentuais ideais, caixa, movimentações e aporte
    cfg_aporte = None
    comp = abas.get("composicao")
    if comp is not None:
        cfg_aporte = _ler_composicao(con, pid, comp, classes, contagem, planilha_valor, avisos)

    # ---- ativos por aba
    ordem = {}
    for chave_aba, ws in abas.items():
        if chave_aba in ABAS_ATIVOS:
            chave = ABAS_ATIVOS[chave_aba]
            _ler_ativos(con, pid, ws, classes[chave], contagem, avisos, ordem, planilha_valor)
        elif chave_aba == "renda fixa":
            _ler_tabela_valores(con, pid, ws, classes["renda_fixa"], contagem, planilha_valor, avisos, simples=True)
        elif chave_aba == "fundos":
            _ler_tabela_valores(con, pid, ws, classes["fundos"], contagem, planilha_valor, avisos, simples=False)

    # ---- operações (aba LANÇAMENTOS) e anotações
    if "lancamentos" in abas:
        _ler_lancamentos(con, pid, abas["lancamentos"], contagem, avisos)
    if cfg_aporte:
        con.execute("UPDATE invest_config SET aporte=? WHERE pessoa_id=?", (cfg_aporte, pid))

    # ---- conferência com os totais que a própria planilha mostra
    conferencia = []
    # a planilha não traz a data das cotações: vale a do dia da importação
    con.execute("UPDATE invest_ativos SET preco_em=? WHERE pessoa_id=? AND preco_atual>0 AND preco_em IS NULL",
                (hoje.isoformat(), pid))
    resumo = invest.resumo(con, pid, hoje)
    for c in resumo["classes"]:
        esperado = planilha_valor.get(c["chave"])
        if esperado is not None:
            conferencia.append({"classe": c["nome"], "planilha": round(esperado, 2), "app": c["valor"],
                                "confere": abs(esperado - c["valor"]) < 0.05})
    sem_preco = [a["ticker"] for c in resumo["classes"] for a in c["ativos"] if a["sem_preco"]]
    if sem_preco:
        avisos.append(f"{len(sem_preco)} ativo(s) ficaram sem cotação (#N/A na planilha): "
                      f"{', '.join(sem_preco)}. Atualize os preços em “Atualizar cotações”.")
    return {"contagens": contagem, "aporte": cfg_aporte, "conferencia": conferencia, "avisos": avisos,
            "patrimonio": resumo["totais"]["patrimonio"]}


# ------------------------------------------------------------------ composição
def _ler_composicao(con, pid, ws, classes, contagem, planilha_valor, avisos):
    cab = None
    for row in ws.iter_rows(min_row=1, max_row=12):
        for c in row:
            if _norm(c.value) == "tipo":
                cab = c.row
                break
        if cab:
            break
    if cab is None:
        avisos.append("Aba Composição sem cabeçalho reconhecido: percentuais ideais não importados.")
        return None
    cols = {_norm(c.value): c.column for c in ws[cab] if c.value is not None}

    def col(*nomes):
        for n in nomes:
            for k, v in cols.items():
                if k.startswith(n):
                    return v
        return None

    c_tipo, c_ideal, c_valor = col("tipo"), col("% ideal"), col("valor atual")
    c_fin, c_caixa = col("financeira"), col("caixa")
    c_mov, c_movv, c_movo = col("movimentar"), None, None
    if c_mov:
        c_movv, c_movo = c_mov + 1, c_mov + 2
    r = cab + 1
    soma = 0.0
    while True:
        tipo = ws.cell(r, c_tipo).value
        if tipo is None or _norm(tipo) == "total":
            break
        chave = _classe_por_nome(tipo)
        ideal = _numero(ws.cell(r, c_ideal).value) if c_ideal else None
        if chave and chave in classes and ideal is not None:
            pct = ideal * 100 if ideal <= 1.0 else ideal
            soma += pct
            con.execute("UPDATE invest_classes SET pct_ideal=? WHERE id=?", (round(pct, 4), classes[chave]["id"]))
            if c_valor:
                v = _numero(ws.cell(r, c_valor).value)
                if v is not None:
                    planilha_valor.setdefault(chave, v)
        elif not chave:
            avisos.append(f"Classe “{_texto(tipo)}” da Composição não foi reconhecida e ficou de fora.")
        r += 1
    if abs(soma - 100) > 0.01:
        avisos.append(f"Os percentuais ideais da planilha somam {soma:.2f}%.")
    aporte = None
    # caixa por instituição
    if c_fin and c_caixa:
        rr = cab + 1
        while True:
            nome, valor = ws.cell(rr, c_fin).value, ws.cell(rr, c_caixa).value
            if nome is None or _norm(nome).startswith("total"):
                break
            v = _numero(valor)
            if v is not None:
                con.execute("INSERT INTO invest_caixa (pessoa_id, instituicao, valor, ordem) VALUES (?,?,?,?)",
                            (pid, _texto(nome), v, contagem["caixa"]))
                contagem["caixa"] += 1
            rr += 1
    # movimentações planejadas
    if c_mov:
        for rr in range(cab + 1, cab + 40):
            destino, valor = ws.cell(rr, c_mov).value, _numero(ws.cell(rr, c_movv).value)
            if destino is None or str(destino).strip().startswith("*"):
                continue
            if valor:
                con.execute(
                    "INSERT INTO invest_movs (pessoa_id, origem, destino, valor, obs, ordem) VALUES (?,?,?,?,?,?)",
                    (pid, "", _texto(destino), valor, _texto(ws.cell(rr, c_movo).value), contagem["movimentos"]))
                contagem["movimentos"] += 1
    # aporte disponível: valor numérico logo abaixo do rótulo "Disponível p/aportar"
    for row in ws.iter_rows(min_row=1, max_row=30):
        for c in row:
            if "disponivel" in _norm(c.value) and "aportar" in _norm(c.value):
                v = _numero(ws.cell(c.row + 1, c.column).value)
                if v:
                    aporte = v
    # lista "vender ações abaixo"
    for row in ws.iter_rows(min_row=1, max_row=40):
        for c in row:
            if isinstance(c.value, str) and "vender" in _norm(c.value) and c.value.strip().startswith("*"):
                lista, rr = [], c.row + 1
                while ws.cell(rr, c.column).value not in (None, ""):
                    lista.append(_texto(ws.cell(rr, c.column).value))
                    rr += 1
                if lista:
                    _nota(con, pid, f"Vender (da planilha): {', '.join(lista)}", contagem)
    return aporte


def _nota(con, pid, texto, contagem):
    con.execute("INSERT INTO invest_notas (pessoa_id, texto, ordem) VALUES (?,?,?)",
                (pid, texto, contagem["notas"]))
    contagem["notas"] += 1


# ----------------------------------------------------------------- abas de ativos
def _achar_cabecalho(ws):
    for row in ws.iter_rows(min_row=1, max_row=10):
        nomes = {_norm(c.value): c.column for c in row if isinstance(c.value, str)}
        if "nota" in nomes and "ativo" in nomes:
            return row[0].row, nomes
    return None, {}


def _ler_ativos(con, pid, ws, classe, contagem, avisos, ordem, planilha_valor):
    cab, cols = _achar_cabecalho(ws)
    if cab is None:
        avisos.append(f"Aba {ws.title}: cabeçalho (Nota, Ativo...) não encontrado.")
        return
    c_nota, c_ativo = cols["nota"], cols["ativo"]
    c_setor = cols.get("setor")
    c_tenho = next((v for k, v in cols.items() if k.startswith("tenho")), None)
    c_preco = next((v for k, v in cols.items() if k.startswith("preco")), None)
    c_valor = next((v for k, v in cols.items() if k.startswith("valor") and "investido" not in k), None)
    ultima_col_listas = max(c_tenho or 0, c_preco or 0, c_setor or 0, c_ativo) + 1
    vistos = {r["ticker"].upper() for r in con.execute("SELECT ticker FROM invest_ativos WHERE pessoa_id=?", (pid,))}
    soma_valores, achou_valor = 0.0, False
    r = cab + 1
    vazias = 0
    candidatas, descartadas, dicas = [], [], []
    while r <= ws.max_row and vazias < 3:
        nota, ticker = ws.cell(r, c_nota).value, ws.cell(r, c_ativo).value
        if nota is None and ticker is None:
            vazias += 1
            r += 1
            continue
        vazias = 0
        t = _texto(ticker).upper()
        nota_n = _numero(nota)
        if t and nota_n is not None:      # linha de ativo da carteira
            if t in vistos:
                avisos.append(f"{ws.title}: {t} aparece duas vezes; mantive a primeira.")
            else:
                qtd = _numero(ws.cell(r, c_tenho).value) if c_tenho else 0.0
                preco = _numero(ws.cell(r, c_preco).value) if c_preco else None
                setor = _texto(ws.cell(r, c_setor).value) if c_setor else ""
                _inserir_ativo(con, pid, classe, t, setor, nota_n, qtd or 0.0, preco or 0.0, "carteira", "",
                               len(vistos))
                vistos.add(t)
                contagem["ativos"] += 1
                if c_valor:
                    v = _numero(ws.cell(r, c_valor).value)
                    if v is not None:
                        soma_valores += v
                        achou_valor = True
        elif t:                           # lista de observação / "AVALIAR"
            _observar(con, pid, classe, ws, r, c_nota, c_ativo, vistos, contagem)
        r += 1
    # listas laterais ("Candidatas a deixar carteira", "Descartadas", "Dicas")
    for row in ws.iter_rows(min_row=1, max_row=min(ws.max_row, 80), min_col=ultima_col_listas):
        for c in row:
            rot = _norm(c.value)
            if rot.startswith("candidatas"):
                candidatas = _coluna_abaixo(ws, c)
            elif rot.startswith("descartadas"):
                descartadas = _coluna_abaixo(ws, c)
            elif rot == "dicas":
                dicas = _coluna_abaixo(ws, c)
    _aplicar_listas(con, pid, classe, candidatas, descartadas, contagem)
    for d in dicas:
        _nota(con, pid, f"Dica ({ws.title}): {d}", contagem)
    # texto livre com indicações (ex.: DY por FII)
    for row in ws.iter_rows(min_row=cab + 1, max_row=ws.max_row):
        for c in row:
            if isinstance(c.value, str) and "\n" in c.value and re.search(r"\bDY\b", c.value):
                _anexar_indicacoes(con, pid, classe, c.value, vistos, contagem)
    if achou_valor:
        planilha_valor["_soma_" + classe["chave"]] = soma_valores
        planilha_valor.setdefault(classe["chave"], soma_valores)


def _coluna_abaixo(ws, celula) -> list[str]:
    out, r = [], celula.row + 1
    while r <= ws.max_row and ws.cell(r, celula.column).value not in (None, ""):
        out.append(_texto(ws.cell(r, celula.column).value))
        r += 1
    return out


def _inserir_ativo(con, pid, classe, ticker, setor, nota, qtd, preco, status, obs, ordem, pct_alvo=0.0):
    con.execute(
        """INSERT INTO invest_ativos (pessoa_id, classe_id, ticker, nome, setor, nota, pct_alvo, quantidade,
           preco_atual, status, obs, ordem) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""",
        (pid, classe["id"], ticker, "", setor, nota, pct_alvo, qtd, preco, status, obs, ordem))


TICKER = re.compile(r"[A-Za-z]{4}\d{1,2}")


def _observar(con, pid, classe, ws, r, c_nota, c_ativo, vistos, contagem):
    """Linhas sem nota são ativos para avaliar: ticker + comentário. Há blocos lado a lado na linha."""
    for c in range(c_ativo, min(ws.max_column, c_ativo + 6) + 1):
        t = _texto(ws.cell(r, c).value)
        if not TICKER.fullmatch(t):
            continue
        t = t.upper()
        if t in vistos:
            continue
        obs = _texto(ws.cell(r, c + 1).value)
        if TICKER.fullmatch(obs) or _norm(obs) == "avaliar":
            obs = ""
        _inserir_ativo(con, pid, classe, t, "", 0.0, 0.0, 0.0, "observar", obs, 1000 + contagem["observar"])
        vistos.add(t)
        contagem["observar"] += 1


def _aplicar_listas(con, pid, classe, candidatas, descartadas, contagem):
    nao = {"candidatas": [], "descartadas": []}
    for lista, status, rotulo in ((candidatas, "sair", "candidatas"), (descartadas, "descartada", "descartadas")):
        for nome in lista:
            ticker = nome.upper() if re.fullmatch(r"[A-Za-z]{4}\d{1,2}", nome.strip()) else None
            ticker = ticker or APELIDOS_NOMES.get(_norm(re.sub(r"\(.*?\)", "", nome)).strip())
            cur = con.execute(
                "UPDATE invest_ativos SET status=? WHERE pessoa_id=? AND classe_id=? AND UPPER(ticker)=?",
                (status, pid, classe["id"], ticker or "?")) if ticker else None
            if not cur or not cur.rowcount:
                nao[rotulo].append(nome)
    if nao["candidatas"]:
        _nota(con, pid, f"Candidatas a deixar a carteira ({classe['nome']}): {', '.join(nao['candidatas'])}", contagem)
    if nao["descartadas"]:
        _nota(con, pid, f"Descartadas ({classe['nome']}): {', '.join(nao['descartadas'])}", contagem)


def _anexar_indicacoes(con, pid, classe, texto, vistos, contagem):
    for linha in texto.splitlines():
        m = re.match(r"\s*([A-Za-z]{4}\d{1,2})\s*-\s*(.+)", linha)
        if not m:
            continue
        t, info = m.group(1).upper(), _texto(m.group(2))
        existe = con.execute("SELECT id, obs FROM invest_ativos WHERE pessoa_id=? AND UPPER(ticker)=?",
                             (pid, t)).fetchone()
        if existe:
            obs = (existe["obs"] + " | " if existe["obs"] else "") + f"Indicação: {info}"
            con.execute("UPDATE invest_ativos SET obs=? WHERE id=?", (obs, existe["id"]))
        else:
            _inserir_ativo(con, pid, classe, t, "", 0.0, 0.0, 0.0, "observar", f"Indicação: {info}",
                           1000 + contagem["observar"])
            vistos.add(t)
            contagem["observar"] += 1


# ---------------------------------------------------- renda fixa e fundos (tabelas)
def _ler_tabela_valores(con, pid, ws, classe, contagem, planilha_valor, avisos, simples: bool):
    cab = None
    for row in ws.iter_rows(min_row=1, max_row=10):
        if any(_norm(c.value) == "% desejado" for c in row):
            cab = row[0].row
            break
    if cab is None:
        avisos.append(f"Aba {ws.title}: tabela de % desejado não encontrada.")
        return
    cols = {_norm(c.value): c.column for c in ws[cab] if c.value is not None}
    c_pct, c_tipo = cols["% desejado"], cols.get("tipo", 2)
    c_cat = next((v for k, v in cols.items() if k.startswith("categoria")), None)
    c_val = next((v for k, v in cols.items() if k.startswith("valor investido")), None)
    r, soma, n = cab + 1, 0.0, 0
    while ws.cell(r, c_tipo).value not in (None, ""):
        pct = _numero(ws.cell(r, c_pct).value)
        nome = _texto(ws.cell(r, c_tipo).value)
        metade = len(nome) // 2
        if len(nome) % 2 == 0 and nome[:metade] == nome[metade:]:
            nome = nome[:metade]               # o Google Planilhas duplicou o texto da célula
        valor = _numero(ws.cell(r, c_val).value) if c_val else 0.0
        if pct is None:
            break
        pct100 = pct * 100 if pct <= 1.0 else pct
        _inserir_ativo(con, pid, classe, nome, _texto(ws.cell(r, c_cat).value) if c_cat else "", 0.0,
                       1.0, valor or 0.0, "carteira", "", n, pct_alvo=round(pct100, 4))
        con.execute("UPDATE invest_ativos SET nome=? WHERE pessoa_id=? AND classe_id=? AND ticker=?",
                    (nome, pid, classe["id"], nome))
        soma += valor or 0.0
        n += 1
        r += 1
    contagem["ativos"] += n
    planilha_valor["_soma_" + classe["chave"]] = soma
    planilha_valor.setdefault(classe["chave"], soma)


# ----------------------------------------------------------------- lançamentos
def _mes_ano(v):
    """A planilha guarda "mês/ano" como data (ex.: jan/24 virou 24/01/2024): usa mês e ano."""
    if isinstance(v, (_dt.datetime, _dt.date)):
        return v.year, v.month
    s = _texto(v)
    m = re.fullmatch(r"(\d{1,2})/(\d{2,4})", s)
    if m:
        ano = int(m.group(2))
        return (2000 + ano if ano < 100 else ano), int(m.group(1))
    return None


def _ler_lancamentos(con, pid, ws, contagem, avisos):
    cab = None
    for row in ws.iter_rows(min_row=1, max_row=5):
        if any(_norm(c.value) in ("tipo", "acao") for c in row):
            cab = row[0].row
            break
    if cab is None:
        return
    cols = {_norm(c.value): c.column for c in ws[cab] if c.value is not None}
    c_data = cols.get("mes", 1)
    c_tipo, c_ativo = cols.get("tipo", 2), cols.get("acao", 3)
    c_qtd, c_preco = cols.get("quantidade", 4), next((v for k, v in cols.items() if k.startswith("valor")), 5)
    c_total = cols.get("total", 6)
    ativos = {r["ticker"].upper(): r for r in con.execute(
        "SELECT a.*, c.chave AS cchave FROM invest_ativos a JOIN invest_classes c ON c.id=a.classe_id "
        "WHERE a.pessoa_id=?", (pid,))}
    descartadas, sem_ativo = 0, set()
    for r in range(cab + 1, ws.max_row + 1):
        bruto = _texto(ws.cell(r, c_ativo).value)
        if not bruto and ws.cell(r, c_total).value is None:
            continue
        total = _numero(ws.cell(r, c_total).value)
        ym = _mes_ano(ws.cell(r, c_data).value)
        if not bruto or ym is None or not total or bruto.upper() == "XX":
            descartadas += 1
            avisos.append(f"Lançamentos linha {r}: linha incompleta ou placeholder (XX) ignorada"
                          f"{f' — R$ {total:,.2f}'.replace(',', 'X').replace('.', ',').replace('X', '.') if total else ''}.")
            continue
        t = bruto.upper()
        if t not in ativos and re.fullmatch(r"[A-Z]{4}\d{1,2}F", t) and t[:-1] in ativos:
            t = t[:-1]                           # lote fracionário (ex.: GGBR3F) é o mesmo ativo
        ativo = ativos.get(t)
        if not ativo:
            sem_ativo.add(t)
        tipo = "venda" if "vend" in _norm(ws.cell(r, c_tipo).value) else "compra"
        qtd = _numero(ws.cell(r, c_qtd).value) or 0.0
        preco = _numero(ws.cell(r, c_preco).value) or 0.0
        if qtd and preco and total and abs(qtd * preco - total) > 0.05 * total \
                and abs(qtd * preco * 1000 - total) < 0.05 * total:
            preco *= 1000                        # a planilha mostra o preço em milhares (ex.: 662,3 = R$ 662.300)
        data = f"{ym[0]:04d}-{ym[1]:02d}-01"
        con.execute(
            """INSERT INTO invest_ops (pessoa_id, ativo_id, ticker, classe, data, tipo, quantidade, preco, total,
               aplicado, obs) VALUES (?,?,?,?,?,?,?,?,?,0,?)""",
            (pid, ativo["id"] if ativo else None, t, ativo["cchave"] if ativo else "", data, tipo, qtd, preco, total,
             "Importado da planilha (mês de referência; o dia não foi informado)."))
        contagem["operacoes"] += 1
    if sem_ativo:
        avisos.append("Operações de ativos que não estão na carteira atual: " + ", ".join(sorted(sem_ativo)) + ".")
    # anotações soltas ao lado da tabela
    c_nota = max(c_total, c_data) + 2
    for r in range(cab + 1, ws.max_row + 1):
        t = ws.cell(r, c_nota).value
        if isinstance(t, str) and t.strip():
            _nota(con, pid, t.strip().lstrip("*- ").strip(), contagem)
