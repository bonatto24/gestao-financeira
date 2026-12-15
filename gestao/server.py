"""Servidor HTTP local (somente 127.0.0.1) que serve a interface e a API."""
from __future__ import annotations

import json
import mimetypes
import socket
import sys
import threading
import traceback
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qsl, unquote, urlsplit

from . import api, db

WEB = Path(__file__).resolve().parent / "web"
LIMITE_CORPO = 40 * 1024 * 1024   # planilhas .xlsx podem passar de 3 MB


def criar_handler(caminho_db: Path):
    class Handler(BaseHTTPRequestHandler):
        server_version = "GestaoFinanceira/1.0"
        protocol_version = "HTTP/1.1"

        # --- segurança: só aceita Host local e exige cabeçalho próprio em escritas
        def _host_ok(self) -> bool:
            host = (self.headers.get("Host") or "").split(":")[0].lower()
            return host in ("127.0.0.1", "localhost", "[::1]")

        def _origem_ok(self) -> bool:
            origem = self.headers.get("Origin")
            if not origem:
                return True
            return urlsplit(origem).hostname in ("127.0.0.1", "localhost", "::1")

        def _enviar(self, status: int, corpo: bytes, tipo: str, extra: dict | None = None):
            self.send_response(status)
            self.send_header("Content-Type", tipo)
            self.send_header("Content-Length", str(len(corpo)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            for k, v in (extra or {}).items():
                self.send_header(k, v)
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(corpo)

        def _json(self, status: int, obj):
            corpo = json.dumps(obj, ensure_ascii=False, default=str).encode("utf-8")
            self._enviar(status, corpo, "application/json; charset=utf-8")

        def _estatico(self, caminho: str):
            rel = unquote(caminho).lstrip("/") or "index.html"
            alvo = (WEB / rel).resolve()
            if WEB not in alvo.parents and alvo != WEB:
                return self._json(404, {"erro": "Não encontrado."})
            if not alvo.is_file():
                alvo = WEB / "index.html"      # rotas do app (hash) caem no index
            if not alvo.is_file():
                return self._json(404, {"erro": "Interface não encontrada."})
            tipo = mimetypes.guess_type(str(alvo))[0] or "application/octet-stream"
            if tipo.startswith("text/") or tipo in ("application/javascript", "application/json"):
                tipo += "; charset=utf-8"
            self._enviar(200, alvo.read_bytes(), tipo)

        def _tratar(self):
            if not self._host_ok() or not self._origem_ok():
                return self._json(403, {"erro": "Acesso negado."})
            partes = urlsplit(self.path)
            if not partes.path.startswith("/api/"):
                if self.command not in ("GET", "HEAD"):
                    return self._json(405, {"erro": "Método não permitido."})
                return self._estatico(partes.path)

            bruto = b""
            if self.command in ("POST", "PUT", "DELETE"):
                if self.headers.get("X-Gestao-App") != "1":
                    return self._json(403, {"erro": "Requisição não autorizada."})
                tamanho = int(self.headers.get("Content-Length") or 0)
                if tamanho > LIMITE_CORPO:
                    return self._json(413, {"erro": "Arquivo muito grande."})
                bruto = self.rfile.read(tamanho) if tamanho else b""

            corpo = None
            tipo = (self.headers.get("Content-Type") or "").split(";")[0].strip()
            if bruto and tipo == "application/json":
                try:
                    corpo = json.loads(bruto.decode("utf-8"))
                except ValueError:
                    return self._json(400, {"erro": "JSON inválido."})

            con = db.conectar(caminho_db)
            try:
                req = api.Req(con, self.command, partes.path, dict(parse_qsl(partes.query)),
                              corpo, bruto)
                resultado = api.despachar(req)
                self._json(200, resultado)
            except api.ErroApi as e:
                con.rollback()
                self._json(e.status, {"erro": str(e)})
            except Exception as e:    # erro inesperado: não derruba o servidor
                con.rollback()
                traceback.print_exc()
                self._json(500, {"erro": f"Erro interno: {e}"})
            finally:
                con.close()

        do_GET = do_POST = do_PUT = do_DELETE = do_HEAD = _tratar

        def log_message(self, fmt, *args):   # silencioso; erros já vão pro console
            if "--verbose" in sys.argv:
                super().log_message(fmt, *args)

    return Handler


def porta_livre(preferida: int) -> int:
    for porta in range(preferida, preferida + 50):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            if s.connect_ex(("127.0.0.1", porta)) != 0:
                return porta
    raise RuntimeError("Nenhuma porta livre encontrada.")


def servir(pasta_dados: Path, porta: int = 8765, abrir_navegador: bool = True) -> None:
    pasta_dados.mkdir(parents=True, exist_ok=True)
    caminho_db = pasta_dados / "gestao.db"
    existia = caminho_db.exists()
    db.conectar(caminho_db).close()          # cria/migra
    if existia:
        try:
            db.backup_diario(caminho_db)
        except Exception as e:                # backup nunca impede de abrir
            print(f"Aviso: não foi possível fazer o backup diário ({e}).")
    porta = porta_livre(porta)
    httpd = ThreadingHTTPServer(("127.0.0.1", porta), criar_handler(caminho_db))
    url = f"http://127.0.0.1:{porta}/"
    print("\n  Gestão Financeira rodando em", url)
    print("  Seus dados ficam em:", pasta_dados.resolve())
    print("  Para encerrar, feche esta janela ou pressione Ctrl+C.\n")
    if abrir_navegador:
        threading.Timer(0.6, lambda: webbrowser.open(url)).start()
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n  Até logo!")
    finally:
        httpd.server_close()
