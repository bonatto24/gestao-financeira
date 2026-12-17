# Próximos passos e melhorias

Organizado por **quando** fazer. Cada item diz por que importa. O que já foi feito nas rodadas anteriores está no [README](../README.md).

## A. Antes de divulgar (bloqueia o lançamento)

| # | O quê | Por quê |
| --- | --- | --- |
| A1 | **Abrir o app no navegador e passar o roteiro manual** ([PLANO-DE-TESTES](PLANO-DE-TESTES.md), seção 2) | O JavaScript foi só checado em sintaxe; as telas novas (Mercado da casa, DARF, proventos, CDI, posições, patrimônio) nunca foram vistas rodando |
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
| B1 | **Tela de restaurar backup** (hoje só existe o download) | Hoje um erro seu na conta só se desfaz pelo importador de linha de comando |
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
- A carteira agora **soma ao Patrimônio automaticamente**, com proteção contra contar duas vezes o que você lançou à mão.
- O mercado deixou de ser “por pessoa”: produtos, lista e projeção são da casa; cada compra fica nas finanças de quem pagou.

**Observado e deixado como está (por decisão ou por falta de verificação possível)**

- Webhook sem janela de tempo (B6) e limite por IP em memória (B5): documentados.
- Regras fiscais: swing trade 15% com isenção de R$ 20 mil em vendas de ações no mês, day trade 20%, FIIs 20%, ETFs 15% sem isenção, DARF código 6015, vencimento no último dia útil do mês seguinte, DARF abaixo de R$ 10 acumula — conferidas em fontes públicas em dezembro/2026. Cripto (código 4600) e investimentos no exterior (apuração anual, Lei 14.754/2023) ficaram sinalizados na tela.
- O cálculo de DARF só vê as operações lançadas no app; operações antigas fora do diário geram resultado errado. A tela avisa e a aba **Posições** mostra o que o diário reconstrói.
- A brapi/BCB/Mercado Pago não puderam ser chamadas do ambiente de desenvolvimento (A2, A3).
