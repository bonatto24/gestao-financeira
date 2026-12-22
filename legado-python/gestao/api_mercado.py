"""Rotas de Mercado (compras com itens, produtos, preços e lista de compras)."""
from __future__ import annotations

from . import mercado
from .api import ErroApi, Req, _checar_pessoa, rota

LIMITE_IMPORTACAO = 30 * 1024 * 1024


def _chamar(fn, *args, **kwargs):
    try:
        return fn(*args, **kwargs)
    except mercado.ErroMercado as e:
        raise ErroApi(str(e))


def _pid(r: Req, pid) -> int:
    _checar_pessoa(r.con, int(pid))
    return int(pid)


@rota("GET", r"/api/p/(\d+)/mercado/config")
def _r_config(r: Req, pid):
    return mercado.obter_config(r.con, _pid(r, pid))


@rota("PUT", r"/api/p/(\d+)/mercado/config")
def _r_config_put(r: Req, pid):
    return _chamar(mercado.atualizar_config, r.con, _pid(r, pid), (r.body or {}).get("orcamento", 0))


@rota("GET", r"/api/p/(\d+)/mercado/mes/(\d{4})/(\d{1,2})")
def _r_mes(r: Req, pid, ano, mes):
    if not 1 <= int(mes) <= 12:
        raise ErroApi("Mês inválido.")
    return mercado.resumo_mes(r.con, _pid(r, pid), int(ano), int(mes))


@rota("GET", r"/api/p/(\d+)/mercado/ano/(\d{4})")
def _r_ano(r: Req, pid, ano):
    return mercado.resumo_ano(r.con, _pid(r, pid), int(ano))


@rota("GET", r"/api/p/(\d+)/mercado/lojas")
def _r_lojas(r: Req, pid):
    return mercado.lojas(r.con, _pid(r, pid))


@rota("GET", r"/api/p/(\d+)/mercado/identificar")
def _r_identificar(r: Req, pid):
    return mercado.identificar(r.con, _pid(r, pid), r.query.get("nome", ""))


@rota("GET", r"/api/p/(\d+)/mercado/produtos")
def _r_produtos(r: Req, pid):
    return mercado.listar_produtos(r.con, _pid(r, pid), r.query.get("q", ""))


@rota("POST", r"/api/p/(\d+)/mercado/produtos")
def _r_produto_novo(r: Req, pid):
    b = r.body or {}
    novo = _chamar(mercado.criar_produto, r.con, _pid(r, pid), b.get("nome"), b.get("categoria"),
                   b.get("unidade") or "un")
    r.con.commit()
    return {"id": novo}


@rota("PUT", r"/api/p/(\d+)/mercado/produtos/(\d+)")
def _r_produto_edit(r: Req, pid, prod):
    return _chamar(mercado.editar_produto, r.con, _pid(r, pid), int(prod), r.body or {})


@rota("DELETE", r"/api/p/(\d+)/mercado/produtos/(\d+)")
def _r_produto_del(r: Req, pid, prod):
    _chamar(mercado.excluir_produto, r.con, _pid(r, pid), int(prod))
    return {"ok": True}


@rota("GET", r"/api/p/(\d+)/mercado/produtos/(\d+)/historico")
def _r_historico(r: Req, pid, prod):
    return _chamar(mercado.historico_produto, r.con, _pid(r, pid), int(prod))


@rota("POST", r"/api/p/(\d+)/mercado/unificar")
def _r_unificar(r: Req, pid):
    b = r.body or {}
    return _chamar(mercado.unificar, r.con, _pid(r, pid), int(b.get("de") or 0), int(b.get("para") or 0))


@rota("POST", r"/api/p/(\d+)/mercado/itens")
def _r_item_novo(r: Req, pid):
    return _chamar(mercado.adicionar_item, r.con, _pid(r, pid), r.body or {})


@rota("PUT", r"/api/p/(\d+)/mercado/itens/(\d+)")
def _r_item_edit(r: Req, pid, iid):
    return _chamar(mercado.editar_item, r.con, _pid(r, pid), int(iid), r.body or {})


@rota("DELETE", r"/api/p/(\d+)/mercado/itens/(\d+)")
def _r_item_del(r: Req, pid, iid):
    _chamar(mercado.excluir_item, r.con, _pid(r, pid), int(iid))
    return {"ok": True}


@rota("GET", r"/api/p/(\d+)/mercado/lancamento/(\d+)")
def _r_itens_lanc(r: Req, pid, lid):
    return _chamar(mercado.itens_do_lancamento, r.con, _pid(r, pid), int(lid))


@rota("POST", r"/api/p/(\d+)/mercado/compra")
def _r_compra(r: Req, pid):
    return _chamar(mercado.registrar_compra, r.con, _pid(r, pid), r.body or {})


@rota("POST", r"/api/p/(\d+)/mercado/compra/lancamento")
def _r_compra_lanc(r: Req, pid):
    return _chamar(mercado.lancamento_da_compra, r.con, _pid(r, pid), r.body or {})


@rota("GET", r"/api/p/(\d+)/mercado/lista")
def _r_lista(r: Req, pid):
    def n(nome):
        return int(r.query[nome]) if str(r.query.get(nome, "")).isdigit() else None
    return mercado.lista_compras(r.con, _pid(r, pid), n("ano"), n("mes"))


@rota("POST", r"/api/p/(\d+)/mercado/lista/limpar")
def _r_lista_limpar(r: Req, pid):
    mercado.limpar_ajustes_lista(r.con, _pid(r, pid))
    return {"ok": True}


@rota("PUT", r"/api/p/(\d+)/mercado/lista/(\d+)")
def _r_lista_gravar(r: Req, pid, prod):
    return _chamar(mercado.gravar_lista, r.con, _pid(r, pid), int(prod), r.body or {})


@rota("POST", r"/api/p/(\d+)/mercado/importar")
def _r_importar(r: Req, pid):
    from . import importar_mercado
    _pid(r, pid)
    if not r.bruto:
        raise ErroApi("Envie o arquivo (dados_iniciais.json ou mercado.db) no corpo da requisição.")
    if len(r.bruto) > LIMITE_IMPORTACAO:
        raise ErroApi("Arquivo grande demais.", 413)
    try:
        return importar_mercado.importar_bytes(r.con, int(pid), r.bruto)
    except importar_mercado.ErroImportacao as e:
        raise ErroApi(str(e))
