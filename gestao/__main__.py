"""Linha de comando:  python -m gestao  [abrir | importar | demo]"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

from . import db, server


def main(argv=None) -> int:
    p = argparse.ArgumentParser(
        prog="gestao", description="Gestão Financeira — app local, dados na sua máquina.")
    p.add_argument("--dados", help="pasta onde ficam os dados (padrão: ./dados)")
    sub = p.add_subparsers(dest="cmd")

    a = sub.add_parser("abrir", help="inicia o app e abre o navegador (padrão)")
    a.add_argument("--porta", type=int, default=8765)
    a.add_argument("--sem-navegador", action="store_true")

    i = sub.add_parser("importar", help="importa uma planilha .xlsx de gestão")
    i.add_argument("arquivo")
    i.add_argument("--pessoa", required=True, help="nome da pessoa dona da planilha")
    i.add_argument("--ano", type=int, required=True, help="ano principal da planilha")

    d = sub.add_parser("demo", help="cria uma pessoa de exemplo com dados fictícios")
    d.add_argument("--ano", type=int)

    args = p.parse_args(argv)
    pasta = Path(args.dados).expanduser() if args.dados else db.pasta_dados_padrao()

    if args.cmd == "importar":
        try:
            from . import importar_xlsx
        except ImportError:
            print("Instale o openpyxl primeiro:  pip install openpyxl")
            return 1
        con = db.conectar(pasta / "gestao.db")
        try:
            rel = importar_xlsx.importar_arquivo(con, args.arquivo, args.pessoa, args.ano)
        except importar_xlsx.ErroImportacao as e:
            print("Erro:", e)
            return 1
        print(importar_xlsx.formatar_relatorio(rel))
        return 0

    if args.cmd == "demo":
        from . import demo
        con = db.conectar(pasta / "gestao.db")
        pid = demo.criar_demo(con, args.ano)
        print(f"Pessoa de exemplo criada (id {pid}).")
        return 0

    porta = getattr(args, "porta", 8765)
    sem_nav = getattr(args, "sem_navegador", False)
    server.servir(pasta, porta=porta, abrir_navegador=not sem_nav)
    return 0


if __name__ == "__main__":
    sys.exit(main())
