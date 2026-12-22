# Gestão Financeira

Finanças da casa em um só lugar: **cada pessoa com seus lançamentos, o mercado dividido entre quem mora junto, investimentos com imposto e comparação com o CDI, e a visão geral de todo mundo**. Versão web (Java + Spring Boot + PostgreSQL), com contas de usuário e planos de assinatura.

> A versão que roda 100% no seu computador (Python + SQLite) continua na pasta [`legado-python/`](legado-python/README.md). Os dados dela entram na versão web por importação (veja [Migração dos seus dados](docs/MIGRACAO-DOS-DADOS.md)).

## Em duas linhas

- **Para você (Pedro):** entre como `pedro.bonatto` ou `admin` com a senha que você definir em `APP_ADMIN_PASSWORD`; seus dados anteriores entram na primeira subida.
- **Para outras pessoas:** cadastro com 14 dias de teste do plano Plus, depois plano Grátis ou assinatura (Plus e Família) pelo Mercado Pago.

## O que tem

| Área | O que faz |
| --- | --- |
| Painel do mês e balanço anual | Termômetro de gastos, regra 50/30/20, cartões, parcelas, entradas fixas, metas, balanço de 12 meses |
| **Mercado da casa** | Compras item a item; **cada pessoa paga o seu** (vai para as finanças de quem pagou) e **projeção, lista de compras e orçamento são da casa**; categorias de produto (saúde, beleza, pet…); menor preço por loja; **ciclo configurável** (ex.: dia 20 ao dia 19) |
| **Investimentos** | Carteira por classe, rebalanceamento com aporte, operações, preço médio, projeções de 1 a 30 anos e Monte Carlo; **cotações automáticas pela internet**; **DARF** (ações, day trade, FIIs, ETFs, cripto) com vencimento e “marcar como pago”; **calendário de proventos**; **comparação com CDI e Ibovespa**; **posições reconstruídas a partir das operações**; importação de operações em CSV |
| **Patrimônio** | Dinheiro guardado, investimentos, veículos, imóveis e bens; **a carteira de investimentos entra sozinha no total** (com opção de desligar e de marcar itens lançados à mão que já estão na carteira) |
| **Exportação** | CSV de lançamentos, itens do mercado, ativos, operações, proventos e DARF (planos Plus e Família), com proteção contra injeção de fórmulas no Excel |
| **Conta** | Planos, assinatura, troca de senha, exclusão da conta e de todos os dados (LGPD); área do administrador |
| **Site** | Página de divulgação, preços, termos, privacidade, SEO (robots, sitemap, dados estruturados) |

## Planos

| | Grátis | Plus | Família |
| --- | --- | --- | --- |
| Preço (padrão, configurável) | R$ 0 | R$ 14,90/mês | R$ 24,90/mês |
| Pessoas na conta | 1 | 3 | 6 |
| Ativos na carteira | 10 | sem limite | sem limite |
| Cotações automáticas, projeções, DARF, proventos, CDI/Ibovespa | — | ✔ | ✔ |
| Ciclo do mercado personalizado (20→19) | — | ✔ | ✔ |
| Visão de todas as pessoas, exportação CSV | — | ✔ | ✔ |

Todo cadastro novo ganha **14 dias de Plus sem cartão**. Os preços e o prazo mudam por variável de ambiente (`PLANO_PLUS_PRECO`, `PLANO_FAMILIA_PRECO`, `PLANO_TESTE_DIAS`). Detalhes em [docs/PLANOS-E-COBRANCA.md](docs/PLANOS-E-COBRANCA.md).

## Rodar no seu computador (desenvolvimento)

Precisa de Java 21 e Maven 3.9.

```bash
export APP_ADMIN_PASSWORD='uma-senha-forte-com-12-ou-mais-caracteres-1'   # só no primeiro acesso
mvn spring-boot:run
# abre http://localhost:8080  → entrar com pedro.bonatto (ou admin)
```

Sem `SPRING_PROFILES_ACTIVE=prod` o app usa um banco H2 em arquivo (`./data/`, ignorado pelo git) e uma chave de criptografia de desenvolvimento. **Nunca use esse modo com dados de outras pessoas.**

Testes: `mvn verify` (veja [docs/PLANO-DE-TESTES.md](docs/PLANO-DE-TESTES.md)).

---

# O que você precisa configurar

Este é o checklist para colocar no ar. Ele está na ordem em que deve ser feito. Todos os valores abaixo são **variáveis de ambiente** (na Railway: *Variables*). Nada disso vai para o git; o arquivo [`.env.example`](.env.example) tem só os nomes.

## 1. Banco de dados (obrigatório)

Crie um PostgreSQL (na Railway: *New → Database → PostgreSQL*) no mesmo projeto do app. **A Railway não copia as variáveis do banco para o serviço do app sozinha**: no serviço do app, em *Variables*, crie cinco variáveis que apontam para o serviço do banco (troque `Postgres` pelo nome exato do serviço de banco no seu projeto):

| Variável do app | Valor (referência) |
|---|---|
| `PGHOST` | `${{Postgres.PGHOST}}` |
| `PGPORT` | `${{Postgres.PGPORT}}` |
| `PGDATABASE` | `${{Postgres.PGDATABASE}}` |
| `PGUSER` | `${{Postgres.PGUSER}}` |
| `PGPASSWORD` | `${{Postgres.PGPASSWORD}}` |

O perfil `prod` já lê essas cinco. O Flyway cria as 30 tabelas na primeira subida.

## 2. Variáveis obrigatórias em produção

| Variável | Para quê | Como gerar |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE=prod` | Liga PostgreSQL, cookie seguro e as travas de produção | — |
| `APP_BASE_URL` | URL pública, com `https://`, sem barra no final | ex.: `https://gestao.seudominio.com.br` |
| `APP_ENCRYPTION_KEY` | Chave AES-256-GCM dos campos sensíveis | `openssl rand -base64 32` — **guarde fora do banco; se perder, os campos cifrados não abrem** |
| `APP_ADMIN_PASSWORD` | **Senha do `pedro.bonatto`/`admin`** (você define; 12+ caracteres, letras e números). Só é lida quando o administrador ainda não existe | escolha uma senha forte |
| `TRUSTED_PROXY_HOPS` | Quantos proxies existem na frente do app (Railway = 1; Railway atrás do Cloudflare = 2). Errar isso quebra o limite por IP | — |

O app **se recusa a subir em produção** se faltar chave, se a URL não for `https`, se a senha do administrador for fraca ou se o Mercado Pago estiver ligado sem segredo do webhook (`ProductionConfigValidator`).

## 3. Seus dados anteriores (opcional, só na primeira subida)

Veja [docs/MIGRACAO-DOS-DADOS.md](docs/MIGRACAO-DOS-DADOS.md). Resumo: depois de subir o app, entre como administrador e use **Configurações → Importar backup** para enviar o arquivo `backup-para-importar-no-java.json` (que você recebe fora do git). Só funciona numa conta ainda sem dados. Alternativa: apontar `APP_LEGACY_IMPORT_FILE` para o arquivo no servidor. **Os dados de investimento antigos não são importados**, como você pediu: a carteira começa vazia e você relança as operações (ou importa o CSV da corretora).

## 4. Cobrança com Mercado Pago (para vender assinaturas)

1. Crie uma aplicação em *Mercado Pago → Suas integrações* e copie o **Access Token de produção** para `MP_ACCESS_TOKEN` (use o de teste, que começa com `TEST-`, para ensaiar sem cobrar).
2. Cadastre o webhook `https://SEU-DOMINIO/webhook/mp/subscription` com o evento de **Planos e assinaturas** e copie a **assinatura secreta** para `MP_WEBHOOK_SECRET`.
3. Ajuste `PLANO_PLUS_PRECO`, `PLANO_FAMILIA_PRECO` e `PLANO_TESTE_DIAS` se quiser outros valores.

> **Não foi possível testar esta integração contra o Mercado Pago de verdade** (o ambiente de desenvolvimento não alcança a API). O código está coberto por testes com o Mercado Pago simulado, mas faça uma assinatura de teste ponta a ponta antes de divulgar. Roteiro em [docs/PLANOS-E-COBRANCA.md](docs/PLANOS-E-COBRANCA.md).

## 5. E-mail (recuperação de senha)

Defina `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` e `MAIL_FROM` (qualquer SMTP: Brevo, Mailgun, Amazon SES, Gmail com senha de app). Sem isso, “esqueci a senha” não envia nada.

## 6. Dados da empresa nos Termos e na Privacidade

`EMPRESA_NOME`, `EMPRESA_DOCUMENTO` (CPF/CNPJ) e `EMPRESA_EMAIL` (contato do titular de dados, exigido pela LGPD). **Os textos de Termos e Privacidade são modelos: peça a revisão de um advogado antes de cobrar de terceiros.**

## 7. Cotações (opcional)

- Sem configurar nada, o botão **Atualizar cotações** funciona nos planos Plus e Família usando as APIs públicas (brapi.dev e Banco Central).
- `BRAPI_TOKEN` aumenta o limite da brapi (recomendado se tiver muitos usuários).
- `APP_COTACOES_AGENDADOR=true` atualiza todas as carteiras sozinho nos dias úteis às 18h30 (`APP_COTACOES_CRON` muda o horário). **Ligue em uma única instância.**

## 8. Domínio, HTTPS e divulgação

Aponte o domínio para a Railway (HTTPS é automático), confira `APP_BASE_URL`, e siga [docs/DIVULGACAO.md](docs/DIVULGACAO.md): Search Console, sitemap, imagem de compartilhamento, páginas de comparação e roteiro de lançamento.

## Outras variáveis (opcionais)

`APP_ADMIN_USERNAME` (padrão `pedro.bonatto`), `APP_ADMIN_ALIAS` (`admin`), `APP_ADMIN_NAME`, `APP_ADMIN_EMAIL`, `DARF_*` (alíquotas e mínimo do imposto; padrão = lei vigente), `JDBC_DATABASE_URL/USERNAME/PASSWORD` (alternativa a `PG*`). Tabela completa em [docs/CONFIGURACAO.md](docs/CONFIGURACAO.md).

---

# Segurança

Os padrões foram trazidos do seu projeto `impulsoshop`: senhas com BCrypt (custo 12) e política mínima, bloqueio da conta após 5 falhas em 15 minutos, CSRF por cookie, CSP restrita (`script-src 'self'`, sem scripts inline), HSTS, `X-Frame-Options`, `nosniff`, `Referrer-Policy` e `Permissions-Policy`, limite de requisições por IP (login 10/min, cadastro 5/min, API 240 escritas e 600 leituras por minuto), IP real só com proxies confiáveis, criptografia AES-256-GCM de campos sensíveis, webhook com assinatura HMAC que **falha fechado** (sem segredo, recusa tudo), validação de configuração em produção, trilha de auditoria, isolamento total entre contas (toda consulta passa por conta → pessoa), SQL só com parâmetros e nomes de tabela/coluna validados, exclusão da conta com confirmação de senha (LGPD) e `actuator` só com `health`. Detalhes e o que ainda falta em [docs/SEGURANCA.md](docs/SEGURANCA.md).

# Qualidade e o que foi (e não foi) verificado

- **Testes automáticos** (JUnit + Spring + H2): domínio (ciclo, nomes de produtos, projeção, DARF, preço médio, proventos, benchmark, planos), segurança (senha, cifra, limite por IP, resolução de IP, validador de produção, assinatura do webhook), API por HTTP (isolamento entre contas, CSRF, limites de plano, erros em JSON, admin, login e bloqueio, cadastro, LGPD, CSV) e mercado da casa. Rodam a cada push no GitHub Actions.
- **O que não pôde ser verificado aqui:** (1) chamadas reais ao Mercado Pago, à brapi e ao Banco Central — o ambiente de desenvolvimento não alcança esses servidores, então só há testes com respostas simuladas; (2) a interface em outros navegadores, no celular e com o olhar de quem usa: as telas foram percorridas num Chrome automatizado (`scripts/ui/smoke.py`, sem erros de JavaScript nem de HTTP), mas isso não substitui uma conferência visual sua; (3) o regime de imposto de cripto (código de DARF 4600) está marcado “confirme”. Faça um teste manual guiado com o roteiro de [docs/PLANO-DE-TESTES.md](docs/PLANO-DE-TESTES.md).
- **Conferência com os seus dados (feita):** o app foi iniciado com a importação do seu backup e os resumos mensais, anual e geral (2 pessoas, 2025 a 2027) foram comparados com o cálculo da versão Python sobre o mesmo banco: 77 comparações, nenhuma diferença. O ciclo do mercado 20→19 foi conferido contra a soma direta dos itens, ciclo a ciclo, ao centavo. Esse teste também achou defeitos reais (importação, tela de Configurações, DARF), todos corrigidos e cobertos por testes novos.

# Próximos passos

Lista priorizada, com o que sugiro fazer antes de divulgar, em [docs/ROADMAP.md](docs/ROADMAP.md). Os mais importantes:

1. **Antes de cobrar:** assinatura de teste ponta a ponta no Mercado Pago; revisão jurídica dos Termos/Privacidade; passar pelo roteiro manual no navegador; configurar e-mail.
2. **Antes de crescer:** limite por IP e sessão em Redis (hoje em memória, vale para uma instância); verificação de e-mail e 2FA; Dependabot/SAST; backup automático do PostgreSQL com teste de restauração; tela de restauração de backup.
3. **Produto:** importar extrato da corretora (nota de corretagem), alertas de vencimento de DARF por e-mail, metas compartilhadas, app instalável (PWA).
4. **Plataforma:** migrar para Spring Boot 4.x quando a sua base de dependências estiver estável.

# Estrutura do repositório

```
src/main/java/...      aplicação (api/, fin/, invest/, mercado/, conta/, billing/, security/, web/, config/, importar/)
src/main/resources/    templates (site), static/app (SPA), db/migration (Flyway), application*.properties
src/test/java/...      testes automáticos
legado-python/         versão local (Python + SQLite) com seus próprios testes
docs/                  segurança, configuração, planos, testes, roadmap, divulgação, migração
Dockerfile, railway.json, .github/workflows/
```

Branches: `main` (versão Python original), `feature/gestao-financeira` (Python), `feature/java-saas` (**esta versão**), `dados` (backup antigo que você pediu para subir; contém dados pessoais, o repositório é público).

Licença: MIT — © 2026 Pedro Bonatto.
