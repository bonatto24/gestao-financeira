#!/usr/bin/env python3
"""
Teste de fumaça da interface em um Chrome real (Playwright): entra, abre todas as telas e coleta erros de JavaScript,
respostas HTTP 4xx/5xx e telas vazias. Sai com código 1 se achar problema.

Uso (com o app rodando, por exemplo em http://127.0.0.1:8080):
    pip install playwright && playwright install chromium
    UI_USER=admin UI_PASS='sua-senha' BASE=http://127.0.0.1:8080 python scripts/ui/smoke.py

Variáveis: BASE (padrão http://127.0.0.1:8080), UI_USER, UI_PASS (obrigatória), UI_SHOTS (pasta das capturas,
padrão ./ui-shots, ignorada pelo git), CHROME (caminho do Chrome, se não quiser o do Playwright).
Capturas de tela podem conter dados reais: não as publique.
"""
import datetime as dt
import os
import sys

from playwright.sync_api import sync_playwright

BASE = os.environ.get("BASE", "http://127.0.0.1:8080")
USER = os.environ.get("UI_USER", "admin")
PASS = os.environ["UI_PASS"]
SHOTS = os.environ.get("UI_SHOTS", "ui-shots")
CHROME = os.environ.get("CHROME")
os.makedirs(SHOTS, exist_ok=True)

hoje = dt.date.today()
ROTAS = [
    ("painel", f"#/painel/{hoje.year}/{hoje.month}"), ("geral", f"#/geral/{hoje.year}/{hoje.month}"),
    ("anual", f"#/anual/{hoje.year}"), ("metas", f"#/metas/{hoje.year}"), ("patrimonio", "#/patrimonio"),
    ("fixas", "#/fixas"), ("parcelas", "#/parcelas"), ("cartoes", "#/cartoes"), ("categorias", "#/categorias"),
    ("config", "#/config"), ("ajuda", "#/ajuda"), ("invest", "#/invest"),
]
ABAS_MERCADO = ["compras", "projecao", "lista", "resumo", "produtos", "config"]
ABAS_INVEST = ["rebalancear", "ativos", "ops", "posicoes", "imposto", "proventos", "comparar", "projecoes", "premissas"]
PAGINAS_SERVIDOR = ["/conta", "/precos", "/"]

problemas, atual = [], {"v": "inicio"}


def registrar(tipo, detalhe):
    problemas.append((atual["v"], tipo, detalhe))


with sync_playwright() as pw:
    navegador = pw.chromium.launch(**({"executable_path": CHROME} if CHROME else {}), headless=True, args=["--no-sandbox"])
    pg = navegador.new_context(viewport={"width": 1366, "height": 900}, locale="pt-BR").new_page()
    pg.on("console", lambda m: registrar("console.error", m.text[:200]) if m.type == "error" else None)
    pg.on("pageerror", lambda e: registrar("pageerror", str(e)[:200]))
    pg.on("response", lambda r: registrar(f"http{r.status}", r.url[-110:]) if r.status >= 400 else None)

    atual["v"] = "login"
    pg.goto(BASE + "/entrar")
    pg.fill("input[name=login]", USER)
    pg.fill("input[name=senha]", PASS)
    pg.click("button[type=submit]")
    pg.wait_for_load_state("networkidle")
    if "/entrar" in pg.url:
        print("Login recusado: confira UI_USER e UI_PASS.")
        sys.exit(2)
    pg.goto(BASE + "/app")
    pg.wait_for_load_state("networkidle")

    def olhar(nome):
        pg.wait_for_timeout(900)
        pg.wait_for_load_state("networkidle")
        texto = pg.inner_text("main") if pg.query_selector("main") else pg.inner_text("body")
        if len(texto.strip()) < 20 or "Algo deu errado" in texto:
            registrar("tela-vazia-ou-erro", texto[:120].replace("\n", " "))
        pg.screenshot(path=f"{SHOTS}/{nome}.png", full_page=True)
        print(f"{nome:22s} {len(texto):6d} caracteres")

    for nome, h in ROTAS:
        atual["v"] = nome
        pg.evaluate("h => { location.hash = h }", h)
        olhar(nome)
    atual["v"] = "mercado"
    pg.evaluate("h => { location.hash = h }", f"#/mercado/{hoje.year}/{hoje.month}")
    olhar("mercado")
    for aba in ABAS_MERCADO:
        atual["v"] = f"mercado-{aba}"
        pg.click(f'nav[aria-label="Seções do mercado"] button[data-aba="{aba}"]')
        olhar(f"mercado-{aba}")
    for aba in ABAS_INVEST:
        atual["v"] = f"invest-{aba}"
        pg.evaluate("h => { location.hash = h }", f"#/invest/{aba}")
        olhar(f"invest-{aba}")
    for caminho in PAGINAS_SERVIDOR:
        atual["v"] = caminho
        pg.goto(BASE + caminho)
        pg.wait_for_load_state("networkidle")
        pg.screenshot(path=f"{SHOTS}/servidor-{caminho.strip('/') or 'inicio'}.png", full_page=True)
        print(f"{caminho:22s} {pg.title()!r}")
    navegador.close()

unicos = list(dict.fromkeys(problemas))
print(f"\nProblemas: {len(unicos)}")
for p in unicos:
    print(" ", p)
sys.exit(1 if unicos else 0)
