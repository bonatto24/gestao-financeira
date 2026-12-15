// Guia rápido de uso.
export async function render(el) {
  el.innerHTML = `
    <header class="cabeca"><div><h1>Como usar</h1><p class="sub">Um minuto para entender o programa</p></div></header>
    <article class="prosa">
      <h2>1. Cadastre o que se repete</h2>
      <p>Em <a href="#/fixas">Entradas fixas</a>, registre salário, aluguel, plano de saúde, assinaturas e tudo que acontece todo mês. Elas aparecem sozinhas em todos os meses, de qualquer ano. Se um valor mudar a partir de certo mês, use “a partir de” e “até”.</p>
      <p>Em <a href="#/cartoes">Cartões</a>, informe limite e dia de fechamento. Em <a href="#/parcelas">Parcelas</a>, cadastre cada compra parcelada uma vez: as parcelas entram sozinhas até a última.</p>
      <h2>2. Lance o dia a dia no painel do mês</h2>
      <p>Abra o <a href="#/painel">Painel do mês</a>, preencha a última linha de “Lançamentos do mês” e aperte <kbd>Enter</kbd>. Cada lançamento tem um <strong>tipo</strong>: Renda, Necessidades, Desejos ou Poupança. Marque a caixinha quando o valor for realmente pago ou recebido — só o que está marcado entra nos totais.</p>
      <h2>3. Entenda o termômetro</h2>
      <p>O termômetro mostra quanto da renda do mês já foi usado: <strong>verde</strong> até 80%, <strong>amarelo</strong> até 100% e <strong>vermelho</strong> acima disso. O total gasto soma necessidades, desejos, poupança e parcelas do cartão. Você pode mudar o limite do verde em <a href="#/config">Configurações</a>.</p>
      <h2>4. Regra 50/30/20</h2>
      <p>Por padrão, 50% da renda vai para necessidades, 20% para desejos e 30% para poupança. Ajuste em <a href="#/config">Configurações</a>; os três campos precisam somar 100%. Os anéis do painel mostram quanto de cada fatia ainda resta.</p>
      <h2>5. Metas, balanço e patrimônio</h2>
      <p>Em <a href="#/metas">Metas</a>, crie objetivos (viagem, reserva…) e ligue cada aporte de poupança a uma meta. O <a href="#/anual">Balanço anual</a> soma os 12 meses; troque o ano nas setas, sem criar nada novo. Em <a href="#/patrimonio">Patrimônio</a> fica o que você tem: reservas, investimentos, veículos, imóveis e bens.</p>
      <h2>6. Mais de uma pessoa</h2>
      <p>Use “Adicionar pessoa” no menu. Cada pessoa tem dados separados dentro do mesmo programa — não precisa de outro arquivo. Em <a href="#/geral">Todas as pessoas</a> você vê tudo somado: mês, ano e patrimônio, com cada pessoa lado a lado.</p>
      <h2>7. Investimentos</h2>
      <p>Em <a href="#/invest">Investimentos</a> fica a carteira de cada pessoa. Defina o percentual ideal de cada classe em “Premissas e dados”, cadastre os ativos com uma nota (quanto maior, maior a fatia do aporte da classe) e, em “Rebalancear”, digite quanto vai aportar: o programa mostra o que comprar (só compras, em lotes inteiros). Registre as compras em “Operações” e veja em “Projeções” quanto a carteira pode valer em 1, 3, 5, 10 anos ou mais. São estimativas com premissas que você pode mudar, não garantias.</p>
      <h2>8. Mercado</h2>
      <p>Em <a href="#/mercado">Mercado</a>, use “Nova compra” e digite os itens. A compra vira um lançamento na categoria Mercado do painel, com o valor igual à soma dos itens. Cada produto tem sua categoria (mercearia, saúde, beleza…), e o programa mostra o menor preço que você já pagou. No painel, o botão “Itens” abre a lista da compra.</p>
      <h2>9. Seus dados</h2>
      <p>Tudo fica gravado no seu computador, na pasta <code>dados/</code>, e nada é enviado pela internet. O programa guarda uma cópia por dia em <code>dados/backups/</code>. Em <a href="#/config">Configurações</a> você baixa um backup completo ou importa uma planilha antiga.</p>
    </article>`;
}
