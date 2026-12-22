# Plano de testes

Dois níveis: **automático** (roda sozinho a cada push, no GitHub Actions e no seu `mvn verify`) e **manual guiado** (o que só um navegador mostra).

## 1. Automático

Dados 100% sintéticos; banco H2 em memória (modo PostgreSQL) e as migrações Flyway reais.

| Grupo | Classes | O que garante |
| --- | --- | --- |
| Mercado — domínio | `CicloTest`, `NomesTest`, `ProjecaoMercadoTest` | Ciclo 20→19 (dezembro = 20/11 a 19/12), virada de ano, meses curtos; reconhecimento do mesmo produto escrito de formas diferentes; projeção de fechamento e tendência |
| Mercado — serviço | `MercadoServiceTest` | Compra paga por uma pessoa vira lançamento **nas finanças dela**; projeção e lista **da casa**; plano grátis não muda o ciclo; compras de outra conta invisíveis |
| Investimentos — domínio | `DarfTest`, `PrecoMedioTest`, `ProventosTest`, `BenchmarkTest` | Imposto: isenção de R$ 20 mil, day trade, FIIs, ETFs, compensação de prejuízo, IRRF, DARF mínimo; preço médio e resultado realizado; calendário de proventos; rentabilidade × CDI/Ibovespa |
| Investimentos — API | `InvestOperacoesApiTest`, `ClasseDoTickerTest` | Operações importadas por CSV sem ativo cadastrado: classe deduzida do código, DARF enxerga as vendas (e cada mês traz `darf_a_pagar`), CSV do DARF com valores, reconstrução cadastra os ativos do diário respeitando o limite do plano |
| Importação | `ImportadorLegadoTest` | Backup da versão Python entra na conta (tabelas de chave composta, referências, mercado da casa com produtos unificados e pagador preservado), investimentos ignorados, arquivo inválido recusado, importação atômica |
| Conta e planos | `PlanoTest`, `WebhookAssinaturaTest`, `ContaPaginasTest` | Limites de cada plano; assinatura só muda pelo estado consultado na API; troca de senha, exclusão e cancelamento |
| Segurança | `PasswordPolicyTest`, `FieldCipherTest`, `RateLimitFilterTest`, `ClientIpResolverTest`, `ProductionConfigValidatorTest`, `MpSignatureValidatorTest`, `FluxoLoginTest`, `ApiSegurancaTest` | Política de senha, cifra, limite por IP, IP real, trava de produção, HMAC do webhook, login/bloqueio/CSRF/sessão, isolamento entre contas, 402 por plano, erros em JSON |
| API financeira | `ApiFinanceiroFluxoTest`, `CoerceTest`, `CsvTest` | Lançar/editar/excluir, backup só da conta, CSV sem injeção de fórmula, exclusão de conta (LGPD), validação de entrada |
| Site | `PaginasPublicasTest`, `ContextoIntegracaoTest` | Páginas públicas renderizam, cabeçalhos de segurança, robots/sitemap, área logada exige login, administrador criado |

Interface em navegador real: com o app rodando, `UI_PASS=... python scripts/ui/smoke.py` (ver [scripts/ui/README.md](../scripts/ui/README.md)).

Rodar tudo: `mvn verify`. Um grupo: `mvn -Dtest=DarfTest test`.

### O que os testes automáticos NÃO cobrem

- A **aparência** da interface em outros navegadores e no celular. As telas foram percorridas em um Chrome automatizado pelo `scripts/ui/smoke.py` (erros de JavaScript, HTTP 4xx/5xx e telas vazias), mas isso não avalia o visual.
- **Mercado Pago, brapi e Banco Central reais** (só respostas simuladas).
- **E-mail** de recuperação de senha de ponta a ponta.
- PostgreSQL de verdade nos testes de integração (usam H2 em modo PostgreSQL; o SQL das migrações foi validado à parte num PostgreSQL 16).
- Carga e desempenho.

## 2. Manual guiado (30–40 minutos)

Faça com uma conta nova e depois com a do administrador. Marque ✔/✘.

**Cadastro e entrada**
1. Abrir `/`, `/precos`, `/termos`, `/privacidade` (celular e computador): textos legíveis, sem erro, imagem de compartilhamento correta.
2. Cadastrar com e-mail novo (sem aceitar os termos: deve recusar; senha fraca: deve recusar). Entrar. Conta mostra “teste de 14 dias”.
3. Errar a senha 5 vezes: a 6ª, com a senha certa, deve mostrar “bloqueado”. Esperar 15 min ou ver `/admin`.
4. “Esqueci a senha” (com e-mail configurado): chega o link, vale 1 vez, vale 1 hora.

**Finanças**
5. Criar lançamentos (receita, necessidade, desejo, poupança, cartão, pix), editar e excluir. Conferir termômetro, 50/30/20 e balanço anual.
6. Entradas fixas e parcelas aparecem nos meses certos. Marcar pago/recebido.
7. Patrimônio: cadastrar um item em Investimentos e marcar “Já está na carteira”; criar operações e ver a **carteira entrando sozinha** no total.

**Mercado da casa** (duas pessoas)
8. Em Configurações marque as duas como “divide o mercado”.
9. Mercado → Ciclo e categorias: início 20, “nome pelo mês em que termina”. O cabeçalho mostra “20/11 a 19/12” em dezembro.
10. Nova compra paga pela pessoa A e outra pela B. Cada uma aparece como lançamento nas finanças de quem pagou; o filtro por pessoa muda o resumo.
11. Aba Projeção: gasto, fechamento esperado, próximo ciclo e divisão prevista por pessoa. Aba Lista da casa: igual para as duas.
12. Criar categoria “Saúde” ligada à categoria geral Saúde: itens dela aparecem em “O que não é comida”.

**Investimentos**
13. Cadastrar ativos e classes; calculadora de aporte; Projeções 1/3/5/10 anos.
14. **Atualizar cotações → Buscar na internet** (plano Plus/Família). Se a fonte falhar, deve mostrar o aviso e deixar colar à mão.
15. Importar operações em CSV (3 linhas), Posições → conferir → Aplicar.
16. Imposto (DARF): venda de ações abaixo de R$ 20 mil no mês = isento; acima = DARF com vencimento no último dia útil do mês seguinte; “Marcar como pago” e desfazer.
17. Proventos: cadastrar um provento futuro e ver no calendário. CDI e Ibovespa: **Atualizar índices**, registrar o patrimônio de hoje.

**Plano e cobrança**
18. Conta no Grátis (encerre o teste pelo painel de administração): 402 e botão “Ver planos” nas telas pagas; segunda pessoa recusada.
19. Roteiro de cobrança de [PLANOS-E-COBRANCA.md](PLANOS-E-COBRANCA.md).
20. Excluir a conta: pede senha, apaga tudo, volta à página inicial.

**Administrador**
21. `/admin`: listar contas, estender teste, desativar. Conta comum não entra em `/admin` (403).

## 3. Quando algo falhar

O CI publica as últimas linhas do log e os relatórios das classes que falharam na branch `ci-logs`. Para reproduzir localmente: `mvn -Dtest=NomeDaClasse test`.
