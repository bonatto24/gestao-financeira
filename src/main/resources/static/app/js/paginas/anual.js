// Balanço anual: termômetro do ano, tabela mês a mês, gráficos, cartões e objetivos.
import { $, MESES, MESES_ABREV, aviso, brl, esc, icone, pct, tentar } from "../util.js";
import { S, apiP } from "../estado.js";
import { area, barrasH, colunas, termometro } from "../graficos.js";

let ano, d, raiz;

export async function render(el, params) {
  raiz = el; ano = params.ano;
  d = await apiP("GET", `ano/${ano}`);
  pintar();
}

function pintar() {
  const t = d.totais, tm = d.termometro;
  const nomePessoa = S.pessoas.find((p) => p.id === S.pid)?.nome || "";
  const resumo = [
    ["Entradas", t.entradas, "var(--renda)"], ["Saídas", t.saidas, "var(--nec)"], ["Poupado", t.poupado, "var(--poup)"],
    ["Parcelas no cartão", t.parcelas, "var(--parc)"], ["Total gasto", t.gasto_total, "var(--ink)"], ["Saldo do ano", t.saldo, t.saldo < 0 ? "var(--vermelho)" : "var(--verde)"],
  ];
  const temCartao = d.cartoes.length > 0;
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Balanço de ${ano}</h1><p class="sub">${esc(nomePessoa)} · soma dos 12 meses</p></div>
      <div class="periodo"><button class="btn icone" id="a-ant" aria-label="Ano anterior">${icone("esq")}</button><span class="atual">${ano}</span>
      <button class="btn icone" id="a-prox" aria-label="Próximo ano">${icone("dir")}</button></div></header>

    <section class="termo ${tm.nivel}"><div><div class="nivel"><span class="grande">${pct(tm.pct)}</span><span class="rot">${esc(tm.rotulo)}</span></div>
      <p class="msg">${esc(tm.mensagem)}</p></div>
      <div class="saldo"><div class="l">Total gasto nos cartões</div><div class="v">${brl(d.total_cartoes)}</div>
        <div class="l">${d.cartoes.filter((c) => c.total > 0).map((c) => `${esc(c.nome)} ${brl(c.total)}`).join(" · ") || "sem uso de cartão"}</div></div>
      <div class="escala">${termometro(tm.pct, tm.limite_verde)}</div></section>

    <div class="resumo" role="list">${resumo.map(([l, v, c]) => `<div role="listitem" style="--cor:${c}"><div class="l">${l}</div><div class="v">${brl(v)}</div></div>`).join("")}</div>

    <div class="grade c2 secao">
      <div class="painel"><h3>Receitas mês a mês</h3>${area(d.meses.map((m) => ({ x: m.nome, y: m.entradas })), { cor: "var(--renda)", marcarZero: true })}</div>
      <div class="painel"><h3>Despesas mês a mês</h3>${area(d.meses.map((m) => ({ x: m.nome, y: m.gasto_total })), { cor: "var(--vermelho)", marcarZero: true })}
        <p class="pequeno mudo">Necessidades, desejos, poupança e parcelas.</p></div>
    </div>

    <section class="secao"><header><div><h2>Mês a mês</h2><p class="sub">Valores realizados (pagos/recebidos). Clique no mês para abrir.</p></div></header>
      <div class="tabela-wrap"><table style="min-width:${720 + d.cartoes.length * 110}px"><thead><tr><th>Mês</th><th class="num">Entradas</th><th class="num">Saídas</th><th class="num">Poupado</th><th class="num">Parcelas</th>
        <th class="num">Saldo</th><th class="num">% da renda</th>${d.cartoes.map((c) => `<th class="num">${esc(c.nome)}</th>`).join("")}<th class="num">Saldo previsto</th></tr></thead><tbody>
      ${d.meses.map((m) => `<tr><td style="padding:9px 8px"><a href="#/painel/${ano}/${m.mes}">${MESES[m.mes - 1]}</a>${m.gerado ? "" : ' <span class="mudo pequeno">(não aberto)</span>'}</td>
        <td class="num">${brl(m.entradas)}</td><td class="num">${brl(m.saidas)}</td><td class="num">${brl(m.poupado)}</td><td class="num">${brl(m.parcelas)}</td>
        <td class="num" style="${m.saldo < 0 ? "color:var(--vermelho)" : ""};font-weight:600">${brl(m.saldo)}</td>
        <td class="num">${m.entradas > 0 ? pct(m.pct) : "—"}</td>${d.cartoes.map((c) => `<td class="num">${brl(m.cartoes[c.id] || 0)}</td>`).join("")}
        <td class="num mudo">${brl(m.previsto.saldo)}</td></tr>`).join("")}
      <tr class="total"><td>Total</td><td class="num">${brl(t.entradas)}</td><td class="num">${brl(t.saidas)}</td><td class="num">${brl(t.poupado)}</td><td class="num">${brl(t.parcelas)}</td>
        <td class="num">${brl(t.saldo)}</td><td class="num">${t.entradas > 0 ? pct(tm.pct) : "—"}</td>${d.cartoes.map((c) => `<td class="num">${brl(c.total)}</td>`).join("")}<td></td></tr>
      </tbody></table></div></section>

    <div class="grade c2 secao">
      <div class="painel"><h3>Entradas × saídas</h3>${colunas(MESES_ABREV, [
        { nome: "Entradas", cor: "var(--renda)", valores: d.meses.map((m) => m.entradas) },
        { nome: "Total gasto", cor: "var(--vermelho)", valores: d.meses.map((m) => m.gasto_total) }])}</div>
      <div class="painel"><h3>Para onde meu dinheiro foi</h3>${barrasH(d.por_categoria.slice(0, 12).map((c) => ({ rotulo: `${c.emoji} ${c.nome}`, valor: c.total })))}</div>
    </div>

    <section class="secao"><header><div><h2>Objetivos de ${ano}</h2><p class="sub">Sua lista do ano, com check.</p></div></header>
      <div class="painel"><ul class="lista-checks" id="objetivos">${d.objetivos.map((o) => `
        <li class="${o.feito ? "feito" : ""}" data-id="${o.id}"><input type="checkbox" class="chk" ${o.feito ? "checked" : ""} aria-label="Concluído"><span class="texto">${esc(o.texto)}</span>
        <button class="btn pequeno icone" data-del aria-label="Remover objetivo">${icone("lixo")}</button></li>`).join("") || '<li class="mudo">Nenhum objetivo ainda.</li>'}</ul>
        <form id="novo-obj" style="display:flex;gap:8px;margin-top:12px"><input class="campo" style="flex:1;border:1px solid var(--line);border-radius:9px;padding:9px 11px;background:var(--surface)" placeholder="Ex.: Quitar o cartão até junho" aria-label="Novo objetivo" required>
        <button class="btn primario" type="submit">Adicionar</button></form></div></section>`;

  $("#a-ant", raiz).onclick = () => { location.hash = `#/anual/${ano - 1}`; };
  $("#a-prox", raiz).onclick = () => { location.hash = `#/anual/${ano + 1}`; };
  $("#novo-obj", raiz).onsubmit = async (e) => {
    e.preventDefault();
    const inp = e.target.querySelector("input");
    await tentar(() => apiP("POST", "objetivos", { ano, texto: inp.value }));
    d = await apiP("GET", `ano/${ano}`); pintar();
  };
  $("#objetivos", raiz).onclick = async (e) => {
    const li = e.target.closest("li[data-id]");
    if (!li) return;
    if (e.target.closest("[data-del]")) await tentar(() => apiP("DELETE", `objetivos/${li.dataset.id}`));
    else if (e.target.matches("input[type=checkbox]")) await tentar(() => apiP("PUT", `objetivos/${li.dataset.id}`, { feito: e.target.checked }));
    else return;
    d = await apiP("GET", `ano/${ano}`); pintar();
  };
}

