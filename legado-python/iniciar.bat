@echo off
cd /d "%~dp0"
where py >nul 2>nul && (py -3 -m gestao abrir %* & goto :fim)
where python >nul 2>nul && (python -m gestao abrir %* & goto :fim)
echo Python nao encontrado. Instale o Python 3.10 ou mais novo em https://www.python.org/downloads/
:fim
pause
