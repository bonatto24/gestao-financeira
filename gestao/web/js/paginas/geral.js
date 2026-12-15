// Todas as pessoas: soma do mês, do ano e do patrimônio, com cada pessoa separada nas tabelas.
import { $, MESES, api, brl, esc, icone, pct } from "../util.js";
import { S, escolherPessoa } from "../estado.js";
import { barrasH, colunas, faixaEmpilhada, termometro } from "../graficos.js";

const deslocar = (ano, mes, delta) => {
  const i = ano * 12 + (mes - 1) + delta;
  return [Math.floor(i / 12), (i % 12) + 1];
};
const SECOES = [["guardado", "Dinheiro guardado", "#0b8f8f"], ["investimento", "Investimentos", "#2b3fd0"],
  ["veiculo", "Veículos", "#d0772a"], ["imovel", "Imóveis", "#b0479f"], ["bem", "Bens de valor", "#6a4fd1"]];
const ponto = (p) => `<span class="avatar" style="background:${esc(p.cor)};width:20px;height:20px;font-size:.7rem;display:inline-grid;vertical-align:middle;margin-right:8px">${esc(p.nome.trim()[0]?.toUpperCase() || "?")}</span>`;

export async function render(el, { ano, mes }) {
  const [m, a, pt, inv] = await Promise.all([
    api("GET", `/api/geral/mes/${ano}/${mes}`), api("GET", `/api/geral/ano/${ano}`), api("GET", "/api/geral/patrimonio"),
    api("GET", "/api/geral/invest")]);
  const nomes = m.por_pessoa.map((p) => p.nome);
  const ehHoje = S.hoje.getFullYear() === ano && S.hoje.getMonth() + 1 === mes;
  const [aa, am] = deslocar(ano, mes, -1), [pa, pm] = deslocar(ano, mes, 1);
  const t = m.totais, p = t.previsto, tm = m.termometro;
  const itens = [["Receitas", t.renda, p.renda, "var(--renda)"], ["Necessidades", t.necessidades, p.necessidades, "var(--nec)"],
    ["Desejos", t.desejos, p.desejos, "var(--des)"], ["Poupança", t.poupanca, p.poupanca, "var(--poup)"],
    ["Parcelas no cartão", t.parcelas, p.parcelas, "var(--parc)"], ["Total gasto", t.gasto_total, p.gasto_total, "var(--ink)"]];

  el.innerHTML = `
    <header class="cabeca">
      <div><h1>Todas as pessoas</h1><p class="sub">${esc(nomes.join(" + "))} · tudo somado, cada pessoa continua com seus próprios dados</p></div>
      <div class="periodo">
        <button class="btn icone" data-ir="${aa}/${am}" aria-label="Mês anterior">${icone("esq")}</button>
        <span class="atual">${MESES[mes - 1].slice(0, 3)} ${ano}</span>
        <button class="btn icone" data-ir="${pa}/${pm}" aria-label="Próximo mês">${icone("dir")}</button>
        ${ehHoje ? "" : `<button class="btn" data-ir="${S.hoje.getFullYear()}/${S.hoje.getMonth() + 1}">Ir para hoje</button>`}
      </div>
    </header>

    <section class="termo ${tm.nivel}" aria-label="Termômetro de todas as pessoas">
      <div><div class="nivel"><span class="grande">${pct(tm.pct)}</span><span class="rot">${esc(tm.rotulo)}</span></div>
        <p class="msg">${esc(tm.mensagem)}</p>
        <p class="pequeno mudo" style="margin-top:8px">${m.base_renda > 0 ? `Base de cálculo: receitas somadas de ${brl(m.base_renda)}.` : "Nenhuma receita marcada como recebida neste mês."}</p></div>
      <div class="saldo"><div class="l">Saldo somado do mês</div><div class="v ${t.saldo < 0 ? "neg" : ""}">${brl(t.saldo)}</div><div class="l">Previsto: ${brl(p.saldo)}</div></div>
      <div class="escala">${termometro(tm.pct, tm.limite_verde)}</div>
    </section>

    <div class="resumo" role="list">${itens.map(([l, v, pv, c]) => `<div role="listitem" style="--cor:${c}"><div class="l">${l}</div>
      <div class="v">${brl(v)}</div><div class="p">Previsto ${brl(pv)}</div></div>`).join("")}</div>

    <section class="secao"><header><div><h2>${MESES[mes - 1]}: cada pessoa</h2><p class="sub">Clique no nome para abrir o painel individual.</p></div></header>
      <div class="tabela-wrap"><table style="min-width:860px"><thead><tr><th>Pessoa</th><th class="num">Receitas</th><th class="num">Necessidades</th><th class="num">Desejos</th>
        <th class="num">Poupança</th><th class="num">Parcelas</th><th class="num">Saldo</th><th style="min-width:150px">Uso da renda</th></tr></thead><tbody>
        ${m.por_pessoa.map((x) => `<tr><td style="padding:10px 8px;white-space:nowrap"><a href="#/painel/${ano}/${mes}" data-pessoa="${x.id}" style="color:inherit;font-weight:600">${ponto(x)}${esc(x.nome)}</a></td>
          <td class="num">${brl(x.totais.renda)}</td><td class="num">${brl(x.totais.necessidades)}</td><td class="num">${brl(x.totais.desejos)}</td>
          <td class="num">${brl(x.totais.poupanca)}</td><td class="num">${brl(x.totais.parcelas)}</td>
          <td class="num" style="${x.totais.saldo < 0 ? "color:var(--vermelho)" : ""}">${brl(x.totais.saldo)}</td>
          <td><div style="display:flex;align-items:center;gap:8px"><div class="barra-linha" style="display:block;flex:1"><div class="trilho"><i style="width:${Math.min(x.pct, 100)}%;background:var(--${x.nivel === "vermelho" ? "vermelho" : x.nivel === "limite" ? "limite" : "verde"})"></i></div></div><span class="pequeno mudo" style="min-width:42px;text-align:right">${pct(x.pct)}</span></div></td></tr>`).join("")}
        <tr class="total"><td>Todas as pessoas</td><td class="num">${brl(t.renda)}</td><td class="num">${brl(t.necessidades)}</td><td class="num">${brl(t.desejos)}</td>
          <td class="num">${brl(t.poupanca)}</td><td class="num">${brl(t.parcelas)}</td><td class="num">${brl(t.saldo)}</td><td>${pct(tm.pct)}</td></tr></tbody></table></div></section>

    <section class="secao"><div class="painel"><h3>Para onde o dinheiro foi em ${MESES[mes - 1]} (todas as pessoas)</h3>
      ${barrasH(m.por_categoria.slice(0, 12).map((c) => ({ rotulo: `${c.emoji} ${c.nome}`, valor: c.total })))}</div></section>

    <section class="secao"><header><div><h2>Ano de ${ano}: todas as pessoas</h2>
      <p class="sub">Entradas ${brl(a.totais.entradas)} · gasto total ${brl(a.totais.gasto_total)} · saldo ${brl(a.totais.saldo)} · ${pct(a.termometro.pct)} da renda usada</p></div></header>
      <div class="painel">${colunas(a.meses.map((x) => x.nome), [
        { nome: "Entradas", cor: "var(--renda)", valores: a.meses.map((x) => x.entradas) },
        { nome: "Total gasto", cor: "var(--vermelho)", valores: a.meses.map((x) => x.gasto_total) }])}</div>
      <div class="tabela-wrap" style="margin-top:14px"><table style="min-width:${640 + nomes.length * 120}px"><thead><tr><th>Mês</th><th class="num">Entradas</th><th class="num">Saídas</th>
        <th class="num">Poupado</th><th class="num">Parcelas</th><th class="num">Saldo geral</th>${a.por_pessoa.map((x) => `<th class="num">Saldo ${esc(x.nome)}</th>`).join("")}</tr></thead><tbody>
        ${a.meses.map((x, i) => `<tr><td style="padding:8px"><a href="#/geral/${ano}/${x.mes}" style="color:inherit">${MESES[i]}</a></td><td class="num">${brl(x.entradas)}</td><td class="num">${brl(x.saidas)}</td>
          <td class="num">${brl(x.poupado)}</td><td class="num">${brl(x.parcelas)}</td><td class="num"><strong>${brl(x.saldo)}</strong></td>
          ${a.por_pessoa.map((pp) => `<td class="num">${brl(pp.meses[i].saldo)}</td>`).join("")}</tr>`).join("")}
        <tr class="total"><td>Ano ${ano}</td><td class="num">${brl(a.totais.entradas)}</td><td class="num">${brl(a.totais.saidas)}</td><td class="num">${brl(a.totais.poupado)}</td>
          <td class="num">${brl(a.totais.parcelas)}</td><td class="num">${brl(a.totais.saldo)}</td>${a.por_pessoa.map((pp) => `<td class="num">${brl(pp.totais.saldo)}</td>`).join("")}</tr></tbody></table></div></section>

    <section class="secao"><header><div><h2>Patrimônio de todas as pessoas</h2><p class="sub">Total geral ${brl(pt.total_geral)}</p></div></header>
      <div class="painel">${faixaEmpilhada(SECOES.map(([k, r, c]) => ({ rotulo: r, valor: pt.totais[k], cor: c })))}</div>
      <div class="tabela-wrap" style="margin-top:14px"><table style="min-width:820px"><thead><tr><th>Pessoa</th>${SECOES.map(([, r]) => `<th class="num">${r}</th>`).join("")}<th class="num">Total</th></tr></thead><tbody>
        ${pt.por_pessoa.map((x) => `<tr><td style="padding:10px 8px;white-space:nowrap">${ponto(x)}${esc(x.nome)}</td>${SECOES.map(([k]) => `<td class="num">${brl(x.totais[k])}</td>`).join("")}<td class="num"><strong>${brl(x.total_geral)}</strong></td></tr>`).join("")}
        <tr class="total"><td>Todas as pessoas</td>${SECOES.map(([k]) => `<td class="num">${brl(pt.totais[k])}</td>`).join("")}<td class="num">${brl(pt.total_geral)}</td></tr></tbody></table></div></section>
    ${inv.total > 0 ? `<section class="secao"><header><div><h2>Carteira de investimentos</h2>
      <p class="sub">Total ${brl(inv.total)} · vem da aba Investimentos de cada pessoa (ativos, cotações e quantidades). Não entra na soma do patrimônio acima, que usa os valores lançados à mão.</p></div></header>
      <div class="painel">${faixaEmpilhada(inv.classes.filter((c) => c.valor > 0).map((c) => ({ rotulo: c.nome, valor: c.valor, cor: c.cor })))}</div>
      <div class="tabela-wrap" style="margin-top:14px"><table style="min-width:560px"><thead><tr><th>Pessoa</th><th class="num">Carteira</th><th class="num">Resultado sobre o custo</th></tr></thead><tbody>
        ${inv.por_pessoa.map((x) => `<tr><td style="padding:10px 8px;white-space:nowrap">${ponto(x)}${esc(x.nome)}</td><td class="num">${brl(x.patrimonio)}</td>
          <td class="num ${x.resultado < 0 ? "neg" : ""}">${x.resultado == null ? "—" : brl(x.resultado)}</td></tr>`).join("")}
        <tr class="total"><td>Todas as pessoas</td><td class="num">${brl(inv.total)}</td><td></td></tr></tbody></table></div></section>` : ""}`;

  el.onclick = (e) => {
    const ir = e.target.closest("[data-ir]");
    if (ir) { location.hash = `#/geral/${ir.dataset.ir}`; return; }
    const l = e.target.closest("[data-pessoa]");
    if (l) escolherPessoa(Number(l.dataset.pessoa));
  };
}
