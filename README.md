# Gestão Financeira

Programa local para organizar suas finanças: **várias pessoas no mesmo app, qualquer ano sem criar planilha nova, e tudo gravado no seu computador**. Substitui as planilhas mensais de gestão (painel do mês, balanço anual, metas e patrimônio) por um programa que roda no navegador, sem internet e sem conta.

- Nada é enviado para a internet. Os dados ficam num arquivo SQLite na pasta `dados/`.
- Não precisa instalar bibliotecas: só o Python 3.10 ou mais novo.
- Cada pessoa tem lançamentos, cartões, metas e patrimônio separados, e a tela **Todas as pessoas** mostra tudo somado.
- Os meses de qualquer ano aparecem sozinhos: é só navegar para frente ou para trás.

## Como começar

1. Instale o [Python 3.10+](https://www.python.org/downloads/) (no Windows, marque “Add Python to PATH”).
2. Baixe este repositório (`git clone` ou o botão **Code → Download ZIP**).
3. Abra o programa:
   - **Windows:** dê dois cliques em `iniciar.bat`
   - **macOS:** dê dois cliques em `iniciar.command` (na primeira vez: botão direito → Abrir; se reclamar de permissão, rode `chmod +x iniciar.command` no Terminal)
   - **Linux ou terminal:** `./iniciar.sh` ou `python3 -m gestao`

O navegador abre em `http://127.0.0.1:8765`. Para fechar, feche a janela do terminal ou pressione `Ctrl+C`.

Quer só conhecer? `python3 -m gestao demo` cria uma pessoa de exemplo com dados fictícios.

## O que o programa faz

| Tela | O que tem |
| --- | --- |
| **Todas as pessoas** | Soma de todo mundo: termômetro e totais do mês, tabela com cada pessoa lado a lado, categorias somadas, o ano mês a mês (saldo geral e o de cada pessoa) e o patrimônio somado. Os dados de cada pessoa continuam separados |
| **Painel do mês** | Termômetro de gastos (verde até 80%, amarelo até 100%, vermelho acima), receitas, necessidades, desejos, poupança, parcelas e saldo; regra 50/30/20 com quanto ainda resta de cada fatia; limite e fatura de cada cartão; para onde o dinheiro foi, por categoria; gastos por dia; entradas fixas e lançamentos do mês com “pago/recebido”; parcelas do mês |
| **Balanço anual** | Soma dos 12 meses, termômetro do ano, entradas × saídas, poupado, parcelas, total por cartão, receitas e despesas mês a mês, categorias e objetivos do ano com check |
| **Metas** | Metas com valor total, progresso, aportes mês a mês (acumulando entre os anos) e ligação de cada aporte de poupança a uma meta |
| **Patrimônio** | Dinheiro guardado, investimentos, veículos, imóveis e bens de valor, com totais, custo anual (seguro/IPVA, condomínio/IPTU) e composição |
| **Entradas fixas** | Salário, aluguel, assinaturas… cadastrados uma vez, com “a partir de/até” para valores que mudam |
| **Parcelas** | Compras parceladas cadastradas uma vez: as parcelas entram sozinhas em cada mês até a última |
| **Cartões e categorias** | Quantos cartões quiser (limite, fechamento, cor) e categorias editáveis com emoji |
| **Configurações** | Percentuais 50/30/20, renda planejada, pessoas, backup e importação de planilha |

### Como funciona o mês

- **Realizado** conta só o que está marcado como pago/recebido; **previsto** conta tudo.
- Ao abrir um mês pela primeira vez, as entradas fixas válidas nele são criadas. Meses passados nascem como pagos, o mês atual até o dia de hoje, e meses futuros como não pagos.
- Mudar uma entrada fixa vale para os meses que ainda não foram pagos nem alterados à mão. O que você editou num mês específico não é sobrescrito.
- O termômetro é `gasto ÷ receitas recebidas`, e o gasto soma necessidades, desejos, poupança e parcelas do cartão. Sem receita recebida, usa a renda planejada.
- Receitas lançadas no cartão não contam como uso do cartão.

## Seus dados

- Ficam em `dados/gestao.db`, ao lado do programa. Para guardar em outro lugar: `python3 -m gestao --dados /caminho/da/pasta` ou a variável `GESTAO_DADOS`.
- Uma cópia diária é salva em `dados/backups/` (as 14 mais recentes). Em **Configurações** você baixa um backup completo (.json) e restaura quando quiser.
- A pasta `dados/` e arquivos `.db`, `.xlsx` e `.csv` estão no `.gitignore`: **nunca versione seus dados**, principalmente num repositório público.

### Trazer suas planilhas antigas

Para importar uma planilha `.xlsx` de gestão (abas Jan–Dez, Despesas Fixas, Cartões, Metas, Patrimônio…):

```bash
pip install openpyxl
python3 -m gestao importar "Minha planilha.xlsx" --pessoa "Maria" --ano 2026
```

Ou em **Configurações → Importar planilha**. Cada planilha vira uma pessoa. O importador confere os totais de cada mês com os da planilha e lista as diferenças e avisos, por exemplo valores digitados como texto (que a planilha original não somava) ou compras parceladas que continuam em andamento mas não foram lançadas em algum mês.

## Segurança

O servidor só aceita conexões do próprio computador (`127.0.0.1`), confere o cabeçalho `Host` e a origem das requisições e exige um cabeçalho próprio em toda alteração, o que impede que outras páginas abertas no navegador mexam nos seus dados. Não há contas nem senhas: quem usa o seu computador acessa os dados.

## Para quem quer mexer no código

```bash
python3 -m unittest discover -s tests -t . -v
```

- `gestao/db.py`: esquema SQLite · `gestao/calc.py`: regras (meses, parcelas, termômetro, metas) · `gestao/api.py`: API JSON · `gestao/server.py`: servidor local
- `gestao/importar_xlsx.py`: importador · `gestao/web/`: interface (HTML, CSS e JavaScript puro, sem dependências nem CDN)

## Licença

[MIT](LICENSE)
