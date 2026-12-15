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
| **Investimentos** | Carteira por classe (renda fixa, ações, FIIs, ações e FIIs dos EUA, cripto, fundos) com percentual ideal, nota por ativo, **calculadora de aporte** (diz o que comprar, em lotes inteiros, sem vender nada), lista de venda, concentração, DY, preço-teto de Bazin e valor de Graham, caixa por corretora, operações com preço médio, aviso de isenção de IR e **projeções de 1, 3, 5, 10, 15, 20 e 30 anos** em três cenários, com meta de renda e simulação de Monte Carlo |
| **Mercado** | Compras do mercado item por item: cada compra vira um lançamento na categoria Mercado (o valor é a soma dos itens). Produtos com categoria própria (mercearia, saúde, beleza, pet…), histórico e menor preço por loja, resumo do mês e do ano, orçamento e lista de compras |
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

### Investimentos

Cada pessoa tem a própria carteira. Os passos:

1. Defina o percentual ideal de cada classe em **Premissas e dados** (a soma deve ser 100%). Em cada ativo, dê uma nota; ela decide quanto do aporte da classe vai para ele.
2. Em **Rebalancear**, informe o valor que vai aportar: o programa distribui entre as classes mais abaixo do ideal e sugere quantidades inteiras de cada ativo. Ele só indica compras; ativos marcados para sair ou sem nota aparecem em “Candidatos a vender”.
3. Registre cada compra em **Operações**: a quantidade e o preço médio são atualizados. Proventos recebidos alimentam o DY e o *yield on cost*.
4. Em **Projeções**, veja quanto a carteira pode valer em 1, 3, 5, 10 anos ou mais, com aportes mensais que crescem a cada ano, em valores nominais e descontada a inflação. O cenário base usa o retorno esperado de cada classe; os cenários pessimista e otimista variam para baixo e para cima. A simulação de Monte Carlo mostra a faixa provável (P10, P50, P90).

As premissas (retorno, volatilidade, inflação, taxa de retirada) são **estimativas editáveis, não promessas**. Se uma classe domina a carteira (por exemplo, cripto com 60%), a projeção de longo prazo é quase só a premissa dela: o programa avisa. Os limites de isenção de imposto são indicativos; confirme com um contador.

Para trazer uma carteira existente da planilha de rebalanceamento 3.0 (.xlsx):

```bash
python3 -m gestao importar-invest "Planilha de rebalanceamento.xlsx" --pessoa "Maria"
```

ou em **Investimentos → Premissas e dados → Importar planilha**. O importador lê os valores salvos no arquivo e confere o total de cada classe com o da planilha. Cotações com `#N/A` (as funções do Google Finanças não rodam fora do Google Planilhas) entram como “sem cotação”: cole os preços em **Atualizar cotações**.

### Mercado

Em **Mercado → Nova compra**, digite a loja e os itens; o programa reconhece o produto mesmo com abreviações e erros de digitação, lembra o nome que veio na nota e sugere o menor preço já pago. A compra vira um lançamento na categoria **Mercado** do painel, e o valor dele passa a ser a soma dos itens. Isso vale para qualquer categoria marcada como “Permite itens” em **Categorias**.

Dentro da compra, cada produto tem a própria categoria (mercearia, higiene, saúde, beleza, pet…). No resumo do mês, o que não é comida aparece separado em “fora do mercado”, ligado às categorias gerais correspondentes.

Para trazer o histórico do projeto [controle-mercado](https://github.com/bonatto24/controle-mercado):

```bash
python3 -m gestao importar-mercado dados_iniciais.json --pessoa "Maria"
```

Também aceita o `mercado.db` desse projeto, e pode ser feito em **Mercado → Categorias e dados**. Os itens entram **sem lançamento**, para não mexer nos totais já lançados no painel; use “Ligar ao painel” em cada compra quando quiser. Importar duas vezes não duplica nada.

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

Os testes usam só dados inventados e cobrem as regras de cálculo, a API, os importadores, o backup, a migração de bancos antigos, a robustez contra entradas inválidas e a interface no navegador. Os de navegador usam [Playwright](https://playwright.dev/python/) (`pip install playwright && playwright install chromium`) e são pulados se ele não estiver instalado.

- `gestao/db.py`: esquema SQLite · `gestao/calc.py`: regras (meses, parcelas, termômetro, metas) · `gestao/api.py`: API JSON · `gestao/server.py`: servidor local
- `gestao/invest.py`, `gestao/api_invest.py`: carteira, rebalanceamento e projeções · `gestao/mercado.py`, `gestao/api_mercado.py`, `gestao/mercado_nomes.py`: itens de mercado e reconhecimento de produtos
- `gestao/importar_xlsx.py`, `importar_invest.py`, `importar_mercado.py`: importadores · `gestao/web/`: interface (HTML, CSS e JavaScript puro, sem dependências nem CDN)

## Licença

[MIT](LICENSE)
