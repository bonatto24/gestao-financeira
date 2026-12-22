# Configuração (todas as variáveis)

Leitura em `application.properties` (padrões entre parênteses). Em produção, defina como variáveis de ambiente. Marcadas com ⚠ são obrigatórias com `SPRING_PROFILES_ACTIVE=prod`.

## Núcleo

| Variável | Padrão | Descrição |
| --- | --- | --- |
| ⚠ `SPRING_PROFILES_ACTIVE` | `dev` | `prod` liga PostgreSQL, cookie `Secure`, `forward-headers` e o validador de produção |
| ⚠ `APP_BASE_URL` | `http://localhost:8080` | URL pública (`https://…`, sem barra). Usada em links de e-mail, retorno do pagamento e sitemap |
| ⚠ `APP_ENCRYPTION_KEY` | chave de desenvolvimento | 32+ caracteres. `openssl rand -base64 32`. **Trocar a chave torna ilegíveis os campos já cifrados** |
| ⚠ `PGHOST` `PGPORT` `PGDATABASE` `PGUSER` `PGPASSWORD` | — | PostgreSQL (na Railway, referencie as variáveis do serviço do banco, ex.: `${{Postgres.PGHOST}}`). Alternativa: `JDBC_DATABASE_URL`, `JDBC_DATABASE_USERNAME`, `JDBC_DATABASE_PASSWORD` |
| ⚠ `TRUSTED_PROXY_HOPS` | `1` | Proxies confiáveis na frente do app (Railway = 1; Railway + Cloudflare = 2) |
| `PORT` | `8080` | Porta HTTP |
| `APP_ZONE` (propriedade `app.zone`) | `America/Sao_Paulo` | Fuso do app e da JVM |

## Administrador (você)

| Variável | Padrão | Descrição |
| --- | --- | --- |
| ⚠ `APP_ADMIN_PASSWORD` | — | **Senha do administrador, definida por você.** Lida só enquanto o administrador não existe. Depois, troque pela tela Conta → Senha. 12+ caracteres, letras e números |
| `APP_ADMIN_USERNAME` | `pedro.bonatto` | Login |
| `APP_ADMIN_ALIAS` | `admin` | Segundo login que também entra |
| `APP_ADMIN_NAME` | `Pedro Bonatto` | Nome exibido |
| `APP_ADMIN_EMAIL` | vazio | E-mail da conta (recuperação de senha e Mercado Pago) |
| `APP_LEGACY_IMPORT_FILE` | vazio | Caminho do `backup-para-importar-no-java.json` no servidor. Lido na subida, só se a conta do administrador estiver sem dados (alternativa ao botão Configurações → Importar backup); remova depois |
| `APP_LEGACY_MERCADO_CICLO_DIA` | `20` | Dia em que começa o ciclo do mercado da conta importada (20 = do dia 20 ao 19; 1 = mês de calendário). Depois da importação, mude em Mercado → Ciclo e categorias |

## Planos e cobrança

| Variável | Padrão | Descrição |
| --- | --- | --- |
| `PLANO_PLUS_PRECO` | `14.90` | R$/mês |
| `PLANO_FAMILIA_PRECO` | `24.90` | R$/mês |
| `PLANO_TESTE_DIAS` | `14` | Dias de Plus grátis no cadastro |
| `MP_ACCESS_TOKEN` | vazio | Access Token do Mercado Pago. Vazio = cobrança desligada (botão “Assinar” avisa que não está ativo) |
| ⚠ `MP_WEBHOOK_SECRET` | vazio | Obrigatório se `MP_ACCESS_TOKEN` estiver definido |

## E-mail

`SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` (587), `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true`, `MAIL_FROM`. `MAIL_LOG_LINKS=true` (só em desenvolvimento) escreve no log os links de recuperação em vez de enviar.

## Cotações e índices

| Variável | Padrão | Descrição |
| --- | --- | --- |
| `BRAPI_TOKEN` | vazio | Token da brapi.dev (aumenta o limite) |
| `APP_COTACOES_AGENDADOR` | `false` | Atualiza todas as carteiras (planos com cotações) nos dias úteis |
| `APP_COTACOES_CRON` | `0 30 18 * * MON-FRI` | Horário do agendador (fuso do app) |
| `app.cotacoes.brapi-url`, `app.cotacoes.bcb-url`, `app.cotacoes.lote`, `app.cotacoes.timeout-segundos` | brapi.dev, api.bcb.gov.br, 10, 10 | Ajustes finos (propriedades, não variáveis) |

## Imposto (DARF)

`DARF_ALIQUOTA_COMUM` (0.15), `DARF_ALIQUOTA_DAYTRADE` (0.20), `DARF_ALIQUOTA_FII` (0.20), `DARF_MINIMO` (10), `DARF_ABATER_IRRF` (true). A isenção de R$ 20.000/mês em vendas de ações e o limite de R$ 35.000/mês de cripto ficam na configuração de cada carteira (Investimentos → Premissas). **Confirme as regras com um contador antes de decidir qualquer coisa com base no cálculo.**

## Site e documentos legais

`EMPRESA_NOME` (Pedro Bonatto), `EMPRESA_DOCUMENTO`, `EMPRESA_EMAIL`.
