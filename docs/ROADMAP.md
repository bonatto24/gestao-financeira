# Próximos passos e melhorias

Organizado por **quando** fazer. Cada item diz por que importa. O que já foi feito nas rodadas anteriores está no [README](../README.md).

## A. Antes de divulgar (bloqueia o lançamento)

| # | O quê | Por quê |
| --- | --- | --- |
| A1 | **Passar o roteiro manual no navegador, no celular também** ([PLANO-DE-TESTES](PLANO-DE-TESTES.md), seção 2) | As telas já foram percorridas por um Chrome automatizado (`scripts/ui/smoke.py`) com seus dados e sem erros, mas ninguém avaliou o visual, o toque no celular nem outros navegadores |
| A2 | **Assinatura de teste ponta a ponta no Mercado Pago** ([PLANOS-E-COBRANCA](PLANOS-E-COBRANCA.md)) | A integração só foi testada com respostas simuladas |
| A3 | **Confirmar brapi.dev e Banco Central** ao vivo (Investimentos → Atualizar cotações e CDI/Ibovespa) | Idem: formatos de resposta escritos a partir da documentação, sem acesso ao serviço |
| A4 | **Revisão jurídica** de Termos e Privacidade; preencher `EMPRESA_*`; definir canal do titular de dados (LGPD) | São modelos. Cobrar de terceiros sem isso é risco real |
| A5 | **E-mail configurado** e testado (recuperação de senha) | Sem ele, quem esquecer a senha fica sem saída |
| A6 | **Backup automático do PostgreSQL** e um teste de restauração | Dados financeiros de terceiros; a Railway tem backup em planos pagos, confirme o seu |
| A7 | **Confirmar o código de DARF de cripto (4600)** e a regra de R$ 35 mil/mês com um contador | Está marcado “confirme” na tela; foi a única regra fiscal que não consegui validar em fonte oficial |
| A8 | Trocar a senha do administrador (Conta → Senha) depois do primeiro acesso e guardar `APP_ENCRYPTION_KEY` fora da Railway | Se a chave se perder, o identificador de assinatura cifrado não abre |

## B. Primeiras semanas depois de abrir

| # | O quê | Por quê |
| --- | --- | --- |
| B1 | **Restaurar backup sobre uma conta que já tem dados** (substituir ou mesclar) | O botão Importar backup (Configurações) já restaura o arquivo, mas só numa conta sem dados; um erro numa conta em uso ainda não se desfaz por tela |
| B2 | **Verificação de e-mail** no cadastro | Evita contas com e-mail de terceiros e reduz abuso do teste grátis |
| B3 | **2FA (TOTP)**, ao menos opcional | Sistema financeiro só com senha é o maior risco restante |
| B4 | **Dependabot + CodeQL** (`.github/dependabot.yml`; *Settings → Code security*) | Varredura de dependências e de código sem esforço |
| B5 | **Limite por IP e sessão em Redis** | Hoje em memória: serve para 1 instância e zera a cada deploy |
| B6 | **Janela de tempo no `ts` do webhook** e idempotência por `x-request-id` | Fecha a única lacuna de replay (hoje inofensiva, pois o estado é reconsultado) |
| B7 | **Testes de interface** (Playwright) rodando no CI contra o app com H2 | É o que falta para mexer na tela sem medo |
| B8 | **PostgreSQL de verdade nos testes** (serviço do GitHub Actions ou Testcontainers) | Hoje os testes usam H2 em modo PostgreSQL |
| B9 | Logs estruturados + alerta de erro (Sentry, Better Stack) | Você precisa saber que algo quebrou antes do usuário avisar |
| B10 | Política de retenção da tabela `auditoria` | Cresce sem limite |
| B11 | **E-mail ao usuário quando a cobrança falha** (assinatura pausada/cancelada pelo Mercado Pago) e período de carência | Hoje a conta só volta ao Grátis, sem aviso |

## C. Produto (ordem sugerida pelo valor para o seu caso)

1. **Importar a nota fiscal do mercado (QR code da NFC-e)**: lê itens e preços sem digitar, já passando pelo reconhecimento de nomes (`Nomes`). É o maior ganho de tempo do Mercado da casa.
2. **Lista de compras no celular** com “marcar no carrinho”, compartilhada em tempo real entre as pessoas da casa.
3. **Acerto da casa (opcional)**: quanto cada pessoa pagou × quanto “deveria” pagar (divisão igual ou proporcional à renda). Hoje cada um paga o seu e ninguém acerta.
4. **Alertas por e-mail/WhatsApp**: vencimento de DARF, fatura do cartão, orçamento do mercado em 80%.
5. **Importar extrato/fatura** (CSV/OFX) com regras de categoria que aprendem.
6. **Informe para o Imposto de Renda**: “Bens e Direitos” e rendimentos a partir da carteira e das operações do ano.
7. **PWA** (instalável no celular, funciona offline para lançar gastos).
8. **Metas compartilhadas** e **orçamento por pessoa** no Família.
9. Importação de **nota de corretagem** (PDF) para preencher as operações.
10. Carteira multimoeda (hoje o dólar é um único câmbio por carteira).

## D. Plataforma

- Migrar para **Spring Boot 4.x** (hoje 3.5) quando as bibliotecas estiverem estáveis.
- Separar o front (SPA) do Thymeleaf se for criar app nativo; hoje a API é a mesma para os dois.
- Trocar `style="…"` inline por classes para tirar `unsafe-inline` da CSP.
- Paginação nas listas longas (lançamentos de anos inteiros, itens do mercado).
- Medir: tempo de resposta por rota e consultas lentas.

## E. Segunda rodada de validação (o que esta rodada encontrou)

**Corrigido**

- **Bloqueio de login expirava na hora em servidores fora do fuso de Brasília** (achado pelo teste `cincoErrosBloqueiam…`). O app agora fixa o fuso da JVM.
- Importação de planilha `.xlsx` do investimento foi **substituída** por importação de operações em CSV (e a rota devolve 501 com mensagem clara), porque a leitura de `.xlsx` no servidor ampliaria a superfície de ataque e os dados antigos estavam incorretos.
- **Teste em navegador real com os seus dados** (Chrome automatizado, `scripts/ui/smoke.py`, mais conferência contra o cálculo da versão Python) achou e corrigiu:
  - a importação do seu backup falhava ao gravar tabelas de chave composta (configuração e meses): nunca tinha rodado com um banco real; agora há `ImportadorLegadoTest`;
  - a tela **Configurações** não abria (crase duplicada no JavaScript);
  - o termômetro do orçamento do mercado aparecia sem estilo;
  - as abas **Posições, Imposto e Proventos** ficavam escondidas quando ainda não havia ativo cadastrado, justamente o caso de quem começa pelo CSV;
  - o **DARF ignorava vendas de ativos sem cadastro** (a classe vinha vazia): agora a classe é deduzida do código (PETR4 ação, XPML11 FII, AAPL34 BDR, lista de ETFs e Units conhecidos), a 7ª coluna do CSV permite informar a classe, há aviso quando não dá para saber, e **Reconstruir posições cadastra os ativos do diário** (respeitando o limite do plano);
  - cada mês do DARF aparecia como “R$ 0,00 / nada a pagar” por uma chave de JSON com outro nome (o total do ano estava certo), e o CSV do DARF saía sem valores.
- A carteira agora **soma ao Patrimônio automaticamente**, com proteção contra contar duas vezes o que você lançou à mão.
- O mercado deixou de ser “por pessoa”: produtos, lista e projeção são da casa; cada compra fica nas finanças de quem pagou.

**Observado e deixado como está (por decisão ou por falta de verificação possível)**

- Webhook sem janela de tempo (B6) e limite por IP em memória (B5): documentados.
- Regras fiscais: swing trade 15% com isenção de R$ 20 mil em vendas de ações no mês, day trade 20%, FIIs 20%, ETFs 15% sem isenção, DARF código 6015, vencimento no último dia útil do mês seguinte, DARF abaixo de R$ 10 acumula — conferidas em fontes públicas em dezembro/2026. Cripto (código 4600) e investimentos no exterior (apuração anual, Lei 14.754/2023) ficaram sinalizados na tela.
- O cálculo de DARF só vê as operações lançadas no app; operações antigas fora do diário geram resultado errado. A tela avisa e a aba **Posições** mostra o que o diário reconstrói.
- A dedução de classe pelo código é um palpite: ETFs e Units que terminam em 11 e não estão na lista embutida são tratados como FII (a importação avisa). Cadastrar o ativo na classe certa, ou informar a classe no CSV, sempre vale mais. Uma tabela de ativos da B3 atualizada seria o próximo passo.
- A brapi/BCB/Mercado Pago não puderam ser chamadas do ambiente de desenvolvimento (A2, A3).
