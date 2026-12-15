"""Banco de dados local (SQLite): esquema, conexão e backups automáticos."""
from __future__ import annotations

import datetime as _dt
import os
import sqlite3
from pathlib import Path

VERSAO_ESQUEMA = 1

ESQUEMA = """
CREATE TABLE IF NOT EXISTS pessoas (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    nome      TEXT NOT NULL,
    cor       TEXT NOT NULL DEFAULT '#2b3fd0',
    criado_em TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS config (
    pessoa_id        INTEGER PRIMARY KEY REFERENCES pessoas(id) ON DELETE CASCADE,
    pct_necessidades REAL NOT NULL DEFAULT 50,
    pct_desejos      REAL NOT NULL DEFAULT 20,
    pct_poupanca     REAL NOT NULL DEFAULT 30,
    renda_planejada  REAL NOT NULL DEFAULT 0,
    limite_verde     REAL NOT NULL DEFAULT 80
);

CREATE TABLE IF NOT EXISTS categorias (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    emoji     TEXT NOT NULL DEFAULT '',
    nome      TEXT NOT NULL,
    descricao TEXT NOT NULL DEFAULT '',
    ordem     INTEGER NOT NULL DEFAULT 0,
    ativa     INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS cartoes (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id      INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    nome           TEXT NOT NULL,
    banco          TEXT NOT NULL DEFAULT '',
    limite         REAL NOT NULL DEFAULT 0,
    dia_fechamento INTEGER NOT NULL DEFAULT 0,
    cor            TEXT NOT NULL DEFAULT '#2b3fd0',
    ordem          INTEGER NOT NULL DEFAULT 0,
    ativo          INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS fixas (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id    INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    descricao    TEXT NOT NULL,
    dia          INTEGER NOT NULL DEFAULT 1,
    tipo         TEXT NOT NULL DEFAULT 'Necessidades',
    valor        REAL NOT NULL DEFAULT 0,
    categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
    forma        TEXT NOT NULL DEFAULT 'pix',
    cartao_id    INTEGER REFERENCES cartoes(id) ON DELETE SET NULL,
    observacao   TEXT NOT NULL DEFAULT '',
    inicio       TEXT,              -- 'AAAA-MM' (vazio = desde sempre)
    fim          TEXT,              -- 'AAAA-MM' (vazio = sem fim)
    ordem        INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS meses (
    pessoa_id       INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    ano             INTEGER NOT NULL,
    mes             INTEGER NOT NULL,
    renda_planejada REAL,
    PRIMARY KEY (pessoa_id, ano, mes)
);

CREATE TABLE IF NOT EXISTS metas (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id   INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    nome        TEXT NOT NULL,
    valor_total REAL NOT NULL DEFAULT 0,
    valor_inicial REAL NOT NULL DEFAULT 0,
    cor         TEXT NOT NULL DEFAULT '#0fa3a3',
    ordem       INTEGER NOT NULL DEFAULT 0,
    ativa       INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS lancamentos (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id    INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    ano          INTEGER NOT NULL,
    mes          INTEGER NOT NULL,
    dia          INTEGER NOT NULL DEFAULT 1,
    descricao    TEXT NOT NULL DEFAULT '',
    tipo         TEXT NOT NULL DEFAULT 'Necessidades',
    valor        REAL NOT NULL DEFAULT 0,
    categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
    forma        TEXT NOT NULL DEFAULT 'pix',
    cartao_id    INTEGER REFERENCES cartoes(id) ON DELETE SET NULL,
    pago         INTEGER NOT NULL DEFAULT 0,
    observacao   TEXT NOT NULL DEFAULT '',
    fixa_id      INTEGER REFERENCES fixas(id) ON DELETE SET NULL,
    editado      INTEGER NOT NULL DEFAULT 0,
    meta_id      INTEGER REFERENCES metas(id) ON DELETE SET NULL,
    criado_em    TEXT NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS ix_lanc_mes ON lancamentos (pessoa_id, ano, mes);
CREATE UNIQUE INDEX IF NOT EXISTS ux_lanc_fixa
    ON lancamentos (pessoa_id, ano, mes, fixa_id) WHERE fixa_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS parcelamentos (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id     INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    descricao     TEXT NOT NULL,
    cartao_id     INTEGER REFERENCES cartoes(id) ON DELETE SET NULL,
    dia           INTEGER NOT NULL DEFAULT 1,
    valor_total   REAL NOT NULL DEFAULT 0,
    parcelas      INTEGER NOT NULL DEFAULT 1,
    valor_parcela REAL NOT NULL DEFAULT 0,
    inicio        TEXT NOT NULL,     -- 'AAAA-MM' da 1ª parcela
    categoria_id  INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
    observacao    TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS objetivos_ano (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    ano       INTEGER NOT NULL,
    texto     TEXT NOT NULL,
    feito     INTEGER NOT NULL DEFAULT 0,
    ordem     INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS patrimonio (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id     INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    secao         TEXT NOT NULL,     -- guardado | investimento | veiculo | imovel | bem
    nome          TEXT NOT NULL DEFAULT '',
    valor         REAL NOT NULL DEFAULT 0,
    atualizado_em TEXT,
    dados         TEXT NOT NULL DEFAULT '{}',
    ordem         INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS ix_patr ON patrimonio (pessoa_id, secao);
"""


def pasta_dados_padrao() -> Path:
    """Pasta `dados/` ao lado do projeto (ou GESTAO_DADOS, se definida)."""
    env = os.environ.get("GESTAO_DADOS")
    if env:
        return Path(env).expanduser()
    return Path(__file__).resolve().parent.parent / "dados"


def conectar(caminho: str | os.PathLike) -> sqlite3.Connection:
    caminho = Path(caminho)
    if str(caminho) != ":memory:":
        caminho.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(str(caminho), timeout=15)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA foreign_keys = ON")
    if str(caminho) != ":memory:":
        con.execute("PRAGMA journal_mode = WAL")
    migrar(con)
    return con


def migrar(con: sqlite3.Connection) -> None:
    atual = con.execute("PRAGMA user_version").fetchone()[0]
    if atual < 1:
        con.executescript(ESQUEMA)
    con.execute(f"PRAGMA user_version = {VERSAO_ESQUEMA}")
    con.commit()


def backup_diario(caminho_db: Path, manter: int = 14) -> Path | None:
    """Copia o banco para dados/backups/ uma vez por dia (mantém os últimos N)."""
    if not caminho_db.exists():
        return None
    pasta = caminho_db.parent / "backups"
    pasta.mkdir(exist_ok=True)
    destino = pasta / f"gestao-{_dt.date.today().isoformat()}.db"
    if destino.exists():
        return None
    origem = sqlite3.connect(str(caminho_db))
    try:
        dest = sqlite3.connect(str(destino))
        try:
            origem.backup(dest)
        finally:
            dest.close()
    finally:
        origem.close()
    antigos = sorted(pasta.glob("gestao-*.db"))
    for velho in antigos[:-manter]:
        velho.unlink(missing_ok=True)
    return destino
