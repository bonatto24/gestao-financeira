# Segurança

Os controles abaixo vieram do projeto `impulsoshop` (mesmos padrões e, quando possível, o mesmo código adaptado) e foram ampliados para um sistema financeiro multiusuário. Para cada controle: onde está no código e como é testado.

## O que existe

| Controle | Como funciona | Onde | Teste |
| --- | --- | --- | --- |
| Senhas | BCrypt custo 12. Usuários: mínimo 8 caracteres, letras e números, fora de uma lista de senhas comuns, sem conter o e-mail ou o nome. Administrador: mínimo 12. Máximo 72 (limite do BCrypt) | `security/PasswordPolicy`, `AppConfig` | `PasswordPolicyTest`, `FluxoLoginTest` |
| Bloqueio de conta | 5 falhas seguidas bloqueiam por 15 minutos, mesmo com a senha certa. A resposta não diz se o usuário existe | `UsuarioService.registrarFalha`, `Usuario.isAccountNonLocked` | `FluxoLoginTest.cincoErros…` |
| Limite por IP | Bucket4j em memória: login 10/min, cadastro 5/min, recuperar senha 5/min, API escrita 240/min, API leitura 600/min, webhook 120/min. Responde 429 | `security/RateLimitFilter` | `RateLimitFilterTest` |
| IP do cliente | Conta os proxies confiáveis da direita para a esquerda (`TRUSTED_PROXY_HOPS`); o primeiro valor de `X-Forwarded-For`, que o cliente forja, é ignorado | `security/ClientIpResolver` | `ClientIpResolverTest` |
| CSRF | Token em cookie `XSRF-TOKEN`, enviado no cabeçalho `X-XSRF-TOKEN` pelo JavaScript. Só o webhook é isento (ele tem assinatura própria) | `SecurityConfig`, `static/app/js/util.js` | `ApiSegurancaTest.escritaSemTokenCsrf…`, `FluxoLoginTest.loginSemCsrf…` |
| Cabeçalhos | CSP (`default-src 'self'`, `script-src 'self'`, sem scripts inline, `frame-ancestors 'none'`, `object-src 'none'`), HSTS de 1 ano, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy` | `SecurityConfig.securityHeaders` | `PaginasPublicasTest.cabecalhos…` |
| Sessão | Cookie `HttpOnly`, `SameSite=Lax`, `Secure` em produção, expira em 4 h, invalidada no logout | `application*.properties` | `FluxoLoginTest.sairEncerra…` |
| Isolamento entre contas | Toda rota da API recebe a conta do usuário autenticado e confere `pessoa.conta_id` antes de qualquer consulta; o resto das tabelas é filtrado por `pessoa_id` ou `conta_id`. Erro é sempre 404 (não revela que o registro existe) | `api/Req.checarPessoa`, `Rotas` | `ApiSegurancaTest.contaNaoEnxerga…`, `ApiFinanceiroFluxoTest.outraConta…`, `backupSoTrazOs…` |
| SQL | Só parâmetros (`?`). Nomes de tabela e coluna dos CRUDs genéricos vêm de uma lista fixa e passam por `validarIdentificador` | `fin/Db`, `api/Recurso` | `CoerceTest`, `ApiFinanceiroFluxoTest` |
| Validação de entrada | Todo campo passa por um conversor (número em formato brasileiro, data, mês, cor, lista fixa, chave estrangeira); corpo máximo 5 MB; JSON inválido vira 400 | `api/Coerce`, `ApiController` | `CoerceTest` |
| CSV seguro | Células que começam com `=`, `+`, `-`, `@`, tab ou CR ganham `'` na frente (o Excel não executa como fórmula) | `api/Csv` | `CsvTest`, `ApiFinanceiroFluxoTest.csvExportado…` |
| Cifra de campos | AES-256-GCM com chave derivada de `APP_ENCRYPTION_KEY` e IV aleatório por valor. Hoje cifra o identificador da assinatura no Mercado Pago | `security/FieldCipher` | `FieldCipherTest` |
| Webhook | Assinatura HMAC-SHA256 (`x-signature`) conferida em tempo constante; **sem segredo configurado, recusa tudo com 503**; o corpo da notificação só diz *qual* assinatura mudou, o estado verdadeiro é consultado na API do Mercado Pago; referência desconhecida é ignorada | `billing/MpSignatureValidator`, `MpWebhookController`, `AssinaturaService` | `MpSignatureValidatorTest`, `WebhookAssinaturaTest` |
| Configuração de produção | O app não sobe com chave padrão/curta, URL sem `https`, senha de administrador fraca ou Mercado Pago sem segredo de webhook | `config/ProductionConfigValidator` | `ProductionConfigValidatorTest` |
| Auditoria | Tabela `auditoria` com login, falha, bloqueio, assinatura, exclusão de conta, troca de senha (usuário, IP, data) | `conta/AuditService` | `ApiFinanceiroFluxoTest` |
| Recuperação de senha | Token aleatório de 256 bits, válido por 1 hora e de uso único (é apagado ao redefinir); só o **hash** SHA-256 fica no banco; a resposta é igual exista ou não o e-mail; redefinir também desbloqueia a conta | `UsuarioService` | — (ver lacunas) |
| LGPD | Exclusão da conta com confirmação de senha apaga todos os dados em cascata (`ON DELETE CASCADE`); backup JSON de todos os dados da conta; aceite dos Termos registrado | `ContaController`, `Backup` | `ApiFinanceiroFluxoTest.excluirConta…` |
| Cadastro | Campo-armadilha escondido (`website`) para robôs; e-mail e nome validados | `PaginasController` | `FluxoLoginTest.campoEscondido…` |
| Actuator | Só `health`, sem detalhes | `application.properties` | `PaginasPublicasTest.healthCheck…` |
| Contêiner | Imagem multi-estágio, usuário sem privilégios, `HEALTHCHECK` | `Dockerfile` | build no CI |

## Bug de segurança encontrado pelos testes

O bloqueio de login comparava um horário gravado no fuso de Brasília com `LocalDateTime.now()` no fuso da máquina. Em um servidor em UTC o bloqueio expirava na hora e o limite de 5 tentativas não valia. Corrigido (o app agora fixa o fuso padrão da JVM em `app.zone`) e coberto por `FluxoLoginTest.cincoErrosBloqueiam…`. Em produção a Railway já usa `TZ=America/Sao_Paulo`, mas o código não depende mais disso.

## Lacunas conhecidas (por ordem de importância)

1. **Limite por IP e sessões ficam na memória do processo.** Vale para uma instância. Para mais de uma, use Redis (Bucket4j + Spring Session).
2. **Sem verificação de e-mail e sem 2FA.** Qualquer e-mail pode abrir conta e a senha é o único fator. Para um sistema financeiro, 2FA (TOTP) deve entrar antes de crescer.
3. **O webhook não confere a data (`ts`) da assinatura.** O estado da assinatura é sempre consultado na API, então um replay não muda nada, mas vale limitar a janela de tempo.
4. **Os dados financeiros não são cifrados por campo no banco** (só o identificador de assinatura é). O PostgreSQL da Railway cifra o disco; se o seu modelo de ameaça inclui acesso ao banco, cifre também descrições e valores sensíveis.
5. **Sem varredura automática de dependências.** Ative Dependabot e CodeQL no GitHub (instruções no [ROADMAP](ROADMAP.md)).
6. **Sem política de retenção da auditoria** (a tabela cresce sem limite).
7. **A recuperação de senha não tem teste automático ponta a ponta** (depende de e-mail). Teste manualmente com `MAIL_LOG_LINKS=true` em desenvolvimento.
8. **CSP com `style-src 'unsafe-inline'`** porque a interface usa atributos `style=`. Trocar por classes permitiria remover isso.

## Como reportar uma falha

Abra uma *security advisory* privada no repositório do GitHub (Security → Report a vulnerability) ou escreva para o e-mail em `EMPRESA_EMAIL`.
