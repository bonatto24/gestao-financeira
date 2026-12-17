"""Exportação e restauração completa dos dados em JSON (um arquivo, fácil de guardar)."""
from __future__ import annotations

import datetime as _dt
import sqlite3

# ordem respeita as chaves estrangeiras
TABELAS = ["pessoas", "config", "categorias", "cartoes", "fixas", "meses", "metas",
           "lancamentos", "parcelamentos", "objetivos_ano", "patrimonio",
           "invest_config", "invest_classes", "invest_ativos", "invest_ops", "invest_caixa",
           "invest_movs", "invest_notas", "invest_snapshots",
           "mercado_config", "mercado_categorias", "mercado_produtos", "mercado_apelidos",
           "mercado_itens", "mercado_lista"]
FORMATO = "gestao-financeira-backup"


def exportar(con: sqlite3.Connection) -> dict:
    return {
        "formato": FORMATO, "versao": 2,
        "gerado_em": _dt.datetime.now().isoformat(timespec="seconds"),
        "tabelas": {t: [dict(r) for r in con.execute(f"SELECT * FROM {t}")] for t in TABELAS},
    }


def restaurar(con: sqlite3.Connection, dados: dict) -> None:
    if dados.get("formato") != FORMATO or "tabelas" not in dados:
        raise ValueError("Arquivo de backup inválido.")
    tabelas = dados["tabelas"]
    con.commit()
    con.execute("PRAGMA foreign_keys = OFF")
    try:
        con.execute("BEGIN")
        for t in reversed(TABELAS):
            con.execute(f"DELETE FROM {t}")
        for t in TABELAS:
            linhas = tabelas.get(t, [])
            if not linhas:
                continue
            colunas_validas = {r["name"] for r in con.execute(f"PRAGMA table_info({t})")}
            for linha in linhas:
                cols = [c for c in linha if c in colunas_validas]
                con.execute(
                    f"INSERT INTO {t} ({','.join(cols)}) VALUES ({','.join('?' * len(cols))})",
                    [linha[c] for c in cols])
        con.execute("COMMIT")
    except Exception:
        con.execute("ROLLBACK")
        raise
    finally:
        con.execute("PRAGMA foreign_keys = ON")
