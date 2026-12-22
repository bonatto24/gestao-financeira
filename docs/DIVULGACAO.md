# Divulgação e lançamento

O site já tem: página inicial com a proposta (“Cada um paga o seu. A casa enxerga tudo.”), preços, perguntas frequentes com dados estruturados (JSON-LD), Termos, Privacidade, `robots.txt`, `sitemap.xml`, favicon e imagem de compartilhamento (`/img/og.png`, 1200×630). O que falta é fazer as pessoas chegarem.

## 1. Antes de qualquer anúncio

- Domínio próprio com HTTPS e `APP_BASE_URL` igual a ele (o sitemap e as imagens de compartilhamento usam esse endereço).
- **Google Search Console**: verifique o domínio e envie `https://SEU-DOMINIO/sitemap.xml`. Faça o mesmo no Bing Webmaster.
- **Medição sem cookies** (Plausible, Umami ou similar auto-hospedado): conta visitas e cadastros sem precisar de banner de consentimento. Se usar Google Analytics, será preciso aviso de cookies e atualizar a Política de Privacidade.
- Preencher `EMPRESA_*`, revisar Termos/Privacidade com um advogado e ter um e-mail de suporte que responda.
- Teste de cobrança concluído ([PLANOS-E-COBRANCA](PLANOS-E-COBRANCA.md)).

## 2. Para quem é (e como falar com cada grupo)

| Público | Dor | Mensagem |
| --- | --- | --- |
| Casais e famílias que dividem o mercado | Cada um paga no seu cartão e ninguém sabe quanto a casa gasta nem o que falta comprar | “Cada um paga o seu. A casa enxerga tudo.” — lista, projeção e orçamento compartilhados |
| Quem vive de ciclo (fatura que fecha dia 20, salário dia 5) | O “mês” do calendário não bate com a vida | “Seu mês começa quando você quiser.” — ciclo configurável |
| Investidor pessoa física | DARF, isenção de R$ 20 mil, preço médio, comparar com o CDI | “Seu imposto de ações calculado, com vencimento e lembrete.” |
| Quem sai de planilha | Planilha quebra, não tem celular, não soma pessoas | “Sua planilha, sem a planilha.” — importação de operações e exportação para CSV |

## 3. Canais, do mais barato ao mais caro

1. **Conteúdo que ranqueia** (o melhor retorno): artigos curtos e honestos, cada um com chamada para o teste grátis. Sugestões: “Como dividir as despesas de mercado entre moradores”, “Como calcular o DARF de ações (com exemplo)”, “Isenção de R$ 20 mil em ações: como funciona”, “Planilha de gastos vs. aplicativo”, “Ciclo do cartão: por que seu mês não é o do calendário”. Uma **calculadora pública de DARF** (sem login) atrai busca e prova o produto.
2. **Comunidades** onde você já participa (investimentos, finanças pessoais, casais/república): conte o problema que resolveu, ofereça o teste, aceite crítica. Evite spam.
3. **Vídeo curto** mostrando o “recibo dividido” e o ciclo 20→19 funcionando (30–45 segundos).
4. **Indicação**: um mês de Plus para quem indica e para quem entra (exige código de indicação: ver ROADMAP).
5. **Parcerias** com criadores de conteúdo de finanças: ofereça Família grátis em troca de uma avaliação honesta.
6. **Anúncios pagos** só depois de saber seu custo por cadastro e a conversão do teste para o pago.

## 4. Roteiro de lançamento em 4 etapas

1. **Beta fechado (2–3 semanas):** 10 a 20 pessoas próximas, planos grátis, canal direto para feedback; meta: 5 usando toda semana.
2. **Beta aberto:** cadastro liberado, teste de 14 dias, cobrança em modo de teste do Mercado Pago, depois produção.
3. **Lançamento:** artigo principal + vídeo + postagem nas comunidades no mesmo dia; responda tudo em até 24 h.
4. **Rotina:** um artigo por semana, e-mails de teste (dia 1: “crie sua primeira pessoa e lance o mercado”; dia 7: “veja a projeção do mês”; dia 12: “seu teste acaba em 2 dias”), revisão mensal de métricas.

## 5. Números que você deve acompanhar

Visitantes → cadastros → **ativados** (≥ 10 lançamentos na primeira semana) → pagantes; cancelamentos; receita recorrente; recurso mais usado. Uma conversão de teste para pago entre 3% e 8% é um bom começo para um produto financeiro de nicho; abaixo disso, o problema costuma estar na ativação, não no preço.

## 6. Cuidados com promessas

O app **calcula** imposto com as regras vigentes, mas não substitui contador; não dá recomendação de investimento; “projeções” são cenários, não promessa. Mantenha essa linguagem nos anúncios e nas páginas (já está assim no site).
