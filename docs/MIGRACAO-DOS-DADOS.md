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

**O jeito mais simples: pelo próprio app.** Suba o app em produção como no README (sem `APP_LEGACY_IMPORT_FILE`), entre como administrador (`pedro.bonatto`) e vá em **Configurações → Importar backup**:

1. Escolha o arquivo `backup-para-importar-no-java.json`.
2. Confira o dia em que o ciclo do mercado começa (20 = do dia 20 ao dia 19 do mês seguinte; 1 = mês de calendário).
3. Clique em **Importar backup** e confirme. A tela mostra quantas pessoas, lançamentos e itens de mercado entraram.

Regras de segurança do botão: só o administrador vê e pode usar; só funciona numa conta **sem dados** (nenhum lançamento, cartão, meta, patrimônio, investimento ou item de mercado), então nunca duplica nem apaga o que você já tem; a pessoa em branco, as categorias e a regra do orçamento que o app cria sozinho na primeira subida são substituídas pelas do arquivo; se algo falhar no meio, nada é gravado. O arquivo pode ter até 5 MB. Cada importação fica registrada na auditoria.

**Alternativa sem tela (variável de ambiente):** defina `APP_LEGACY_IMPORT_FILE` com o caminho do JSON no servidor (na Railway, um *Volume* montado em `/data` e `APP_LEGACY_IMPORT_FILE=/data/backup-para-importar-no-java.json`) e reinicie. A importação roda na subida, também só se a conta do administrador estiver sem dados, e usa `APP_LEGACY_IMPORT_FILE` + `APP_LEGACY_MERCADO_CICLO_DIA` (padrão 20). Depois de importar, **remova** a variável e apague o arquivo do servidor.

Para repetir uma importação é preciso uma conta sem dados (banco novo ou outra conta de administrador); o app não apaga dados existentes para importar por cima.

## Conferência rápida depois de importar

| Onde | O que conferir |
| --- | --- |
| Todas as pessoas → ano | Saldo de cada mês igual ao da versão Python |
| Mercado → Resumo | Total de 2026 = soma dos itens; cada compra com o pagador certo |
| Mercado → Ciclo e categorias | Início do ciclo = 20 e “nome pelo mês em que termina”, para o ciclo de dezembro ir de 20/11 a 19/12 |
| Patrimônio | Valores iguais; a carteira aparece como R$ 0,00 até você lançar operações |

## Backup e restauração

`GET /api/backup` (botão em Configurações → Backup) baixa um JSON de **toda a conta**. O mesmo arquivo pode ser lido de volta pelo administrador em **Configurações → Importar backup**, mas só numa conta sem dados. A restauração por cima de uma conta que já tem dados (substituir ou mesclar) ainda não existe (veja o [ROADMAP](ROADMAP.md)).
