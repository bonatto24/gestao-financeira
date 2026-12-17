"""Banco de dados local (SQLite): esquema, conexão e backups automáticos."""
from __future__ import annotations

import datetime as _dt
import os
import sqlite3
from pathlib import Path

VERSAO_ESQUEMA = 2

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


# ---------------------------------------------------------------------------
# Versão 2: investimentos (rebalanceamento) e itens de mercado
# ---------------------------------------------------------------------------
ESQUEMA_V2 = """
CREATE TABLE IF NOT EXISTS invest_config (
    pessoa_id      INTEGER PRIMARY KEY REFERENCES pessoas(id) ON DELETE CASCADE,
    aporte         REAL NOT NULL DEFAULT 0,    -- disponível para aportar agora
    aporte_mensal  REAL NOT NULL DEFAULT 0,    -- aporte recorrente (projeções)
    reajuste_aporte REAL NOT NULL DEFAULT 4.5, -- % ao ano
    inflacao       REAL NOT NULL DEFAULT 4.5,  -- % ao ano (longo prazo)
    cambio         REAL NOT NULL DEFAULT 5.5,  -- USD/BRL para ativos em dólar
    banda_pp       REAL NOT NULL DEFAULT 5,    -- tolerância de desvio por classe (pontos percentuais)
    limite_ativo   REAL NOT NULL DEFAULT 10,   -- % máximo de um ativo no patrimônio
    renda_meta     REAL NOT NULL DEFAULT 0,    -- renda mensal desejada, em R$ de hoje
    taxa_retirada  REAL NOT NULL DEFAULT 4,    -- % ao ano (regra dos 4%)
    horizonte      INTEGER NOT NULL DEFAULT 20, -- anos, para "quanto aportar"
    delta_cenario  REAL NOT NULL DEFAULT 3,    -- pontos percentuais dos cenários pessimista/otimista
    correlacao     REAL NOT NULL DEFAULT 0.5,  -- correlação média entre classes (Monte Carlo)
    dy_alvo        REAL NOT NULL DEFAULT 6,    -- % para o preço teto de Bazin
    isencao_acoes  REAL NOT NULL DEFAULT 20000,
    isencao_cripto REAL NOT NULL DEFAULT 35000
);

CREATE TABLE IF NOT EXISTS invest_classes (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id    INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    chave        TEXT NOT NULL DEFAULT '',
    nome         TEXT NOT NULL,
    pct_ideal    REAL NOT NULL DEFAULT 0,
    retorno      REAL NOT NULL DEFAULT 10,     -- % ao ano esperado (nominal)
    volatilidade REAL NOT NULL DEFAULT 15,     -- % ao ano
    modo         TEXT NOT NULL DEFAULT 'nota', -- nota | percentual
    por_valor    INTEGER NOT NULL DEFAULT 0,   -- 1 = informa só o valor (renda fixa, fundos)
    fracionavel  INTEGER NOT NULL DEFAULT 0,   -- 1 = aceita quantidade fracionada (cripto)
    cor          TEXT NOT NULL DEFAULT '#2b3fd0',
    ordem        INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS invest_ativos (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id      INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    classe_id      INTEGER NOT NULL REFERENCES invest_classes(id) ON DELETE CASCADE,
    ticker         TEXT NOT NULL,
    nome           TEXT NOT NULL DEFAULT '',
    setor          TEXT NOT NULL DEFAULT '',
    nota           REAL NOT NULL DEFAULT 0,
    pct_alvo       REAL NOT NULL DEFAULT 0,      -- % da classe (modo percentual)
    quantidade     REAL NOT NULL DEFAULT 0,
    preco_medio    REAL NOT NULL DEFAULT 0,
    preco_atual    REAL NOT NULL DEFAULT 0,
    moeda          TEXT NOT NULL DEFAULT 'BRL',
    preco_em       TEXT,
    status         TEXT NOT NULL DEFAULT 'carteira', -- carteira | sair | observar | descartada
    dividendo_12m  REAL NOT NULL DEFAULT 0,      -- proventos por unidade nos últimos 12 meses
    lpa            REAL NOT NULL DEFAULT 0,
    vpa            REAL NOT NULL DEFAULT 0,
    obs            TEXT NOT NULL DEFAULT '',
    ordem          INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS ix_inv_ativos ON invest_ativos (pessoa_id, classe_id);

CREATE TABLE IF NOT EXISTS invest_ops (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id  INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    ativo_id   INTEGER REFERENCES invest_ativos(id) ON DELETE SET NULL,
    ticker     TEXT NOT NULL DEFAULT '',
    classe     TEXT NOT NULL DEFAULT '',          -- chave da classe (preservada se o ativo for excluído)
    data       TEXT NOT NULL,
    tipo       TEXT NOT NULL DEFAULT 'compra',    -- compra | venda | provento
    quantidade REAL NOT NULL DEFAULT 0,
    preco      REAL NOT NULL DEFAULT 0,
    total      REAL NOT NULL DEFAULT 0,
    taxas      REAL NOT NULL DEFAULT 0,
    resultado  REAL,                              -- lucro/prejuízo realizado (vendas)
    aplicado   INTEGER NOT NULL DEFAULT 0,        -- 1 = já alterou a posição do ativo
    obs        TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS ix_inv_ops ON invest_ops (pessoa_id, data);

CREATE TABLE IF NOT EXISTS invest_caixa (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id   INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    instituicao TEXT NOT NULL,
    valor       REAL NOT NULL DEFAULT 0,
    obs         TEXT NOT NULL DEFAULT '',
    ordem       INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS invest_movs (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    origem    TEXT NOT NULL DEFAULT '',
    destino   TEXT NOT NULL DEFAULT '',
    valor     REAL NOT NULL DEFAULT 0,
    obs       TEXT NOT NULL DEFAULT '',
    feito     INTEGER NOT NULL DEFAULT 0,
    ordem     INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS invest_notas (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    texto     TEXT NOT NULL,
    feito     INTEGER NOT NULL DEFAULT 0,
    ordem     INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS invest_snapshots (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    data      TEXT NOT NULL,
    total     REAL NOT NULL DEFAULT 0,
    dados     TEXT NOT NULL DEFAULT '{}',
    UNIQUE (pessoa_id, data)
);

CREATE TABLE IF NOT EXISTS mercado_config (
    pessoa_id INTEGER PRIMARY KEY REFERENCES pessoas(id) ON DELETE CASCADE,
    orcamento REAL NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS mercado_categorias (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id    INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    nome         TEXT NOT NULL,
    emoji        TEXT NOT NULL DEFAULT '',
    categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL, -- categoria geral equivalente
    ordem        INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS mercado_produtos (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    nome      TEXT NOT NULL,
    categoria TEXT NOT NULL DEFAULT 'Outros',
    unidade   TEXT NOT NULL DEFAULT 'un'
);
CREATE INDEX IF NOT EXISTS ix_merc_prod ON mercado_produtos (pessoa_id);

CREATE TABLE IF NOT EXISTS mercado_apelidos (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id  INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    chave      TEXT NOT NULL,
    nome       TEXT NOT NULL,
    produto_id INTEGER NOT NULL REFERENCES mercado_produtos(id) ON DELETE CASCADE,
    marca      TEXT NOT NULL DEFAULT '',
    tamanho    TEXT NOT NULL DEFAULT '',
    UNIQUE (pessoa_id, chave)
);

CREATE TABLE IF NOT EXISTS mercado_itens (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    pessoa_id     INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    lancamento_id INTEGER REFERENCES lancamentos(id) ON DELETE SET NULL,
    data          TEXT NOT NULL,
    loja          TEXT NOT NULL DEFAULT '',
    produto_id    INTEGER NOT NULL REFERENCES mercado_produtos(id) ON DELETE CASCADE,
    nome_original TEXT NOT NULL DEFAULT '',
    qtd           REAL NOT NULL DEFAULT 1,
    unidade       TEXT NOT NULL DEFAULT 'un',
    valor         REAL NOT NULL DEFAULT 0,
    marca         TEXT NOT NULL DEFAULT '',
    tamanho       TEXT NOT NULL DEFAULT '',
    obs           TEXT NOT NULL DEFAULT '',
    origem        TEXT NOT NULL DEFAULT 'app'
);
CREATE INDEX IF NOT EXISTS ix_merc_itens ON mercado_itens (pessoa_id, data);
CREATE INDEX IF NOT EXISTS ix_merc_itens_l ON mercado_itens (lancamento_id);

CREATE TABLE IF NOT EXISTS mercado_lista (
    pessoa_id  INTEGER NOT NULL REFERENCES pessoas(id) ON DELETE CASCADE,
    produto_id INTEGER NOT NULL REFERENCES mercado_produtos(id) ON DELETE CASCADE,
    incluir    INTEGER,          -- 1 inclui, 0 tira, vazio = automático (comprado no mês-base)
    qtd        REAL,
    estoque    REAL,
    PRIMARY KEY (pessoa_id, produto_id)
);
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
    if atual < 2:
        _migrar_v2(con)
    con.execute(f"PRAGMA user_version = {VERSAO_ESQUEMA}")
    con.commit()


def _migrar_v2(con: sqlite3.Connection) -> None:
    """Acrescenta investimentos e itens de mercado sem tocar nos dados existentes."""
    con.executescript(ESQUEMA_V2)
    colunas = {r[1] for r in con.execute("PRAGMA table_info(categorias)")}
    if "itens" not in colunas:
        con.execute("ALTER TABLE categorias ADD COLUMN itens INTEGER NOT NULL DEFAULT 0")
    # a categoria "Mercado" passa a aceitar itens (produtos) por padrão
    con.execute("UPDATE categorias SET itens = 1 WHERE nome = 'Mercado'")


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
