# Teste de interface em navegador real

`smoke.py` abre o app num Chrome automatizado (Playwright), entra com o usuário que você informar e percorre todas as telas
(painel, balanço, metas, patrimônio, investimentos e suas abas, mercado e suas abas, configurações, conta, preços). Ele falha
se encontrar erro de JavaScript, resposta HTTP 4xx/5xx ou tela vazia.

```bash
pip install playwright && playwright install chromium
UI_USER=admin UI_PASS='sua-senha' BASE=http://127.0.0.1:8080 python scripts/ui/smoke.py
```

As capturas de tela vão para `./ui-shots` (ignorada pelo git). Se o app estiver com dados reais, **não publique as capturas**.

Este roteiro achou, na primeira execução com os dados reais, quatro defeitos que os testes automáticos não pegaram
(tela Configurações quebrada por uma crase duplicada, termômetro do mercado sem estilo, abas de investimento escondidas sem
ativo cadastrado e chave do DARF mensal com outro nome). Rode-o depois de mexer em qualquer arquivo de `static/app`.
