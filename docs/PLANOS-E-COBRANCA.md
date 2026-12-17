# Planos, assinatura e cobrança

## Estratégia

Modelo *freemium* com teste: **todo cadastro novo ganha 14 dias do plano Plus sem informar cartão** (a pessoa sente o valor das cotações automáticas, do DARF e do mercado com ciclo antes de decidir). Terminado o teste, a conta cai para o **Grátis**, mantém todos os dados e continua usando o essencial. Assinar libera os recursos de novo.

| | Grátis | Plus | Família |
| --- | --- | --- | --- |
| Preço sugerido | R$ 0 | R$ 14,90/mês | R$ 24,90/mês |
| Pessoas | 1 | 3 | 6 |
| Ativos na carteira | 10 | ilimitado | ilimitado |
| Cotações automáticas, projeções, Monte Carlo, DARF, proventos, CDI/Ibovespa | — | ✔ | ✔ |
| Ciclo do mercado personalizado | — | ✔ | ✔ |
| Visão de todas as pessoas, exportação CSV | — | ✔ | ✔ |

Por que assim: o Grátis precisa ser útil o bastante para a pessoa ficar (substitui a planilha de gastos); o **Plus** vende o que dá trabalho (imposto, cotações, ciclo do mercado); o **Família** vende a casa inteira (várias pessoas dividindo o mercado). Os preços são hipóteses: comece abaixo da concorrência e ajuste olhando a conversão do teste para o pago (variáveis `PLANO_*`).

Regras no código (`conta/Plano`, `Usuario.planoEfetivo`): administrador = Família; assinatura ativa (ou com pagamento atrasado) vale o plano contratado; senão, teste vigente = Plus; senão, Grátis. Recursos bloqueados respondem **402** com a mensagem “faz parte dos planos Plus e Família”, e a interface mostra o botão “Ver planos”.

## Como a cobrança funciona

1. Em **Conta → Assinar**, o app cria uma *assinatura recorrente mensal* (preapproval) no Mercado Pago com a referência `USER-<id>-PLAN-<PLUS|FAMILIA>` e leva a pessoa ao checkout do Mercado Pago (o cartão nunca passa pelo seu servidor).
2. O Mercado Pago avisa `POST /webhook/mp/subscription`. O app confere a assinatura HMAC, **consulta a API** para saber o estado verdadeiro da assinatura e só então muda o plano.
3. Estados: `authorized` → ativa; `paused` → suspensa e `cancelled` → cancelada (nos dois casos a conta volta ao Grátis e mantém os dados); `pending` e estados desconhecidos não mudam nada. O estado `PAST_DUE` (tolerância de pagamento atrasado) existe no código, mas hoje nenhum evento do Mercado Pago o define: um cartão recusado aparece como `paused`/`cancelled` quando o Mercado Pago desistir de cobrar. Avisar o usuário por e-mail quando isso acontece está no [ROADMAP](ROADMAP.md).
4. **Cancelar** (Conta → Cancelar) cancela no Mercado Pago e na hora na conta.

## Roteiro para validar a cobrança (faça antes de divulgar)

Não consegui testar contra o Mercado Pago real; faça este roteiro com credenciais de **teste** (`TEST-…`):

1. Defina `MP_ACCESS_TOKEN` (teste), `MP_WEBHOOK_SECRET`, `APP_BASE_URL` (HTTPS público) e cadastre o webhook no painel do Mercado Pago.
2. Crie uma conta nova, vá em Conta → Assinar → Plus. Deve abrir o checkout do Mercado Pago.
3. Pague com um cartão de teste e um usuário comprador de teste. Volte para `/conta`: o plano deve passar a Plus em segundos (log: `ASSINATURA_ACTIVE`).
4. Em Conta → Cancelar: o plano volta a Grátis. Confira em Administração → contas.
5. Reenvie a mesma notificação (painel do Mercado Pago → Webhooks → reenviar): nada deve mudar.
6. Mande uma chamada com assinatura errada (`curl -X POST https://…/webhook/mp/subscription`): deve responder 401.
7. Só depois troque para o token de produção.

Se o checkout não abrir, veja o log do serviço (`Falha ao criar assinatura no Mercado Pago`): o formato da resposta da API pode ter mudado e `billing/MercadoPagoApiHttp` precisa de ajuste.

## Impostos e obrigações de quem vende

Vender assinatura exige CNPJ (MEI serve para começar, confira o enquadramento e o limite de faturamento), nota fiscal de serviço conforme o município e o prazo de arrependimento de 7 dias do Código de Defesa do Consumidor para compras online (reembolso). **Converse com um contador.** Termos e Privacidade do site são modelos e precisam de revisão jurídica.

## Métricas para acompanhar

Cadastros, ativações (primeira pessoa com lançamentos), conversão do teste para o pago, cancelamentos, receita recorrente mensal, e quantos usam cada recurso pago. A tabela `usuarios` e a `auditoria` já guardam o necessário para o começo (Administração → contas).
