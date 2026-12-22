#!/usr/bin/env bash
# Inicia o Gestão Financeira (Linux/macOS). Seus dados ficam na pasta "dados/" ao lado deste arquivo.
cd "$(dirname "$0")" || exit 1
if command -v python3 >/dev/null 2>&1; then PY=python3; elif command -v python >/dev/null 2>&1; then PY=python; else
  echo "Python não encontrado. Instale o Python 3.10 ou mais novo em https://www.python.org/downloads/"; exit 1; fi
exec "$PY" -m gestao abrir "$@"
