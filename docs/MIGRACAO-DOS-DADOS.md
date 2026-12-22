# Migração dos seus dados para a versão web

## O que você recebe

Um arquivo `Gestao-Financeira-dados-AAAA-MM-DD.zip`, **enviado a você diretamente** (nunca pelo git, porque o repositório é público), com:

- `dados/backup-para-importar-no-java.json`: lançamentos, categorias, cartões, entradas fixas, parcelas, metas, patrimônio e **mercado** (produtos, itens e lista) de todas as pessoas, no formato que a versão web importa;
- `dados/gestao.db`: o banco SQLite da versão Python (para guardar como cópia de segurança);
- `LEIA-ME.txt`: resumo do que foi feito.

**Os dados de investimento foram removidos**, como você pediu (“não estão corretos”): nem o banco nem o JSON os contêm, e o importador ignora qualquer tabela `invest_*`. A carteira começa vazia; relance as operações (Investimentos → Operações, ou **Importar operações (CSV)** em Premissas e dados) e use **Posições** para reconstruir quantidade e preço médio.

As quantidades de cada tabela do seu arquivo estão no `LEIA-ME.txt` do zip (não ficam neste documento porque o repositório é público).

## Como o mercado foi importado

Na versão Python o mercado era por pessoa. Na versão web ele é **da casa**: os produtos de todas as pessoas são unificados pelo nome, cada item continua ligado a **quem pagou** (e ao lançamento dessa pessoa), e a lista de compras e a projeção passam a ser únicas. Nada de valores muda nas finanças de cada um.

**Ciclo do mercado:** na importação o ciclo da conta é definido como **do dia 20 ao 19** (variável `APP_LEGACY_MERCADO_CICLO_DIA`, padrão 20; use 1 para mês de calendário). O ciclo de dezembro, por exemplo, vai de 20/11 a 19/12 e leva o nome do mês em que termina. Você pode mudar depois em Mercado → Ciclo e categorias. Os itens ficam no ciclo pela **data da compra**; o lançamento nas finanças continua no mês em que você o registrou (a opção “lançar no mês do ciclo” só vale para compras novas).

**Conferência feita com estes dados:** depois da importação, o resumo mensal, anual e geral de cada pessoa foi comparado com o cálculo da versão Python (77 comparações, nenhuma diferença) e o total de cada ciclo do mercado foi conferido contra a soma direta dos itens do banco original.

## Como importar (uma vez)

1. Suba o app em produção como no README, **sem** `APP_LEGACY_IMPORT_FILE`, e confirme que o login funciona (`/entrar`, usuário `pedro.bonatto`).
   *Se já entrou e a conta tem uma pessoa vazia criada automaticamente, vá para o passo 3 antes de lançar qualquer coisa.*
2. Escolha **uma** das formas:
   - **A. Volume na Railway (mais simples):** crie um *Volume* montado em `/data`, envie o JSON para `/data/backup-para-importar-no-java.json` (ex.: `railway run` / shell do serviço) e defina `APP_LEGACY_IMPORT_FILE=/data/backup-para-importar-no-java.json`.
   - **B. Importar pelo seu computador:** com Java 21 e Maven, rode o app localmente apontando para o banco de produção (use a *URL pública/TCP proxy* do PostgreSQL da Railway em `JDBC_DATABASE_URL`, `JDBC_DATABASE_USERNAME`, `JDBC_DATABASE_PASSWORD`), com `APP_LEGACY_IMPORT_FILE` apontando para o arquivo no seu computador e `APP_ADMIN_PASSWORD` igual à de produção. Pare o app assim que o log mostrar “Importação legada concluída”.
3. Para refazer a importação: a importação só roda quando a conta do administrador **não tem nenhuma pessoa**. Se precisar repetir, apague as pessoas do administrador pela tela de Configurações (ou use um banco novo) e reinicie.
4. Depois de importar, **remova** `APP_LEGACY_IMPORT_FILE` e apague o arquivo do servidor.

## Conferência rápida depois de importar

| Onde | O que conferir |
| --- | --- |
| Todas as pessoas → ano | Saldo de cada mês igual ao da versão Python |
| Mercado → Resumo | Total de 2026 = soma dos itens; cada compra com o pagador certo |
| Mercado → Ciclo e categorias | Início do ciclo = 20 e “nome pelo mês em que termina”, para o ciclo de dezembro ir de 20/11 a 19/12 |
| Patrimônio | Valores iguais; a carteira aparece como R$ 0,00 até você lançar operações |

## Backup e restauração

`GET /api/backup` (botão em Configurações → Backup) baixa um JSON de **toda a conta**. A tela de restauração ainda não existe (está no [ROADMAP](ROADMAP.md)); por enquanto o arquivo serve para guardar e para o importador acima.
