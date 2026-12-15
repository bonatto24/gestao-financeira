// Metas: progresso de cada meta, aportes por mês e vínculo dos aportes com as metas.
import { $, MESES_ABREV, MESES, aviso, brl, esc, icone, pct, tentar } from "../util.js";
import { S, apiP } from "../estado.js";
import { anel, area } from "../graficos.js";
import { formMeta } from "../forms.js";

let ano, d, raiz;

export async function render(el, params) {
  raiz = el; ano = params.ano;
  await carregar();
}

async function carregar() {
  d = await apiP("GET", `metas-resumo/${ano}`);
  pintar();
}

function pintar() {
  const metas = d.metas.filter((m) => m.ativa);
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Metas</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · o que você está guardando e para quê</p></div>
      <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
        <div class="periodo"><button class="btn icone" id="m-ant" aria-label="Ano anterior">${icone("esq")}</button><span class="atual">${ano}</span>
        <button class="btn icone" id="m-prox" aria-label="Próximo ano">${icone("dir")}</button></div>
        <button class="btn primario" id="nova-meta">${icone("mais")}Nova meta</button></div></header>

    ${metas.length ? `<div class="grade c2">${metas.map((m) => `
      <div class="painel meta-card">${anel({ valor: m.poupado, total: m.valor_total, cor: m.cor, tamanho: 104, rotulo: "concluído" })}
        <div><div style="display:flex;justify-content:space-between;gap:8px"><h3>${esc(m.nome)}</h3>
          <button class="btn pequeno icone" data-editar="${m.id}" aria-label="Editar ${esc(m.nome)}">${icone("editar")}</button></div>
          <dl class="kv"><dt>Valor da meta</dt><dd>${brl(m.valor_total)}</dd><dt>Já guardado</dt><dd>${brl(m.poupado)}</dd>
          <dt>Falta</dt><dd>${brl(m.restante)}</dd><dt>Guardado em ${ano}</dt><dd>${brl(m.poupado_ano)}</dd></dl></div></div>`).join("")}</div>`
      : `<div class="painel vazio"><strong>Nenhuma meta ainda</strong>Crie uma meta (viagem, reserva, casa…) e ligue seus aportes de poupança a ela.</div>`}

    <div class="secao">
      <div class="painel"><h3>Poupança mês a mês em ${ano}</h3>${area(d.poupanca_por_mes.map((v, i) => ({ x: MESES_ABREV[i], y: v })), { cor: "var(--poup)", marcarZero: true, largura: 1120, altura: 200 })}
        <p class="pequeno mudo">Total no ano: ${brl(d.total_ano)}</p></div>
      </div>
    <div class="painel secao"><h3>Aportes por meta</h3>${metas.length ? `<div class="tabela-wrap" style="border:0"><table style="min-width:760px"><thead><tr><th>Meta</th>${MESES_ABREV.map((m) => `<th class="num">${m}</th>`).join("")}</tr></thead><tbody>
        ${metas.map((m) => `<tr><td style="padding:8px"><i style="display:inline-block;width:9px;height:9px;border-radius:3px;background:${esc(m.cor)};margin-right:6px"></i>${esc(m.nome)}</td>${m.por_mes.map((v) => `<td class="num ${v ? "" : "mudo"}">${v ? Math.round(v).toLocaleString("pt-BR") : "·"}</td>`).join("")}</tr>`).join("")}</tbody></table></div>` : '<p class="mudo">Crie uma meta para ver os aportes.</p>'}</div>

    <section class="secao"><header><div><h2>Aportes de poupança em ${ano}</h2>
      <p class="sub">Lançamentos do tipo Poupança. Escolha a meta de cada um — só os já pagos contam.</p></div></header>
      <div class="tabela-wrap">${d.aportes.length ? `<table style="min-width:560px"><thead><tr><th>Mês</th><th>Dia</th><th>Descrição</th><th class="num">Valor</th><th>Pago</th><th>Meta</th></tr></thead><tbody>
        ${d.aportes.map((a) => `<tr data-id="${a.id}" class="${a.pago ? "" : "nao-pago"}"><td style="padding:8px"><a href="#/painel/${a.ano}/${a.mes}">${MESES[a.mes - 1]}</a></td><td>${a.dia}</td><td>${esc(a.descricao)}</td>
          <td class="num">${brl(a.valor)}</td><td>${a.pago ? "Sim" : "Não"}</td>
          <td><select data-meta aria-label="Meta do aporte"><option value="">Nenhuma</option>${metas.map((m) => `<option value="${m.id}" ${a.meta_id === m.id ? "selected" : ""}>${esc(m.nome)}</option>`).join("")}</select></td></tr>`).join("")}</tbody></table>`
        : `<div class="vazio"><strong>Nenhum aporte em ${ano}</strong>Lance uma despesa do tipo <em>Poupança</em> no painel do mês e ela aparece aqui.</div>`}</div></section>`;

  $("#m-ant", raiz).onclick = () => { location.hash = `#/metas/${ano - 1}`; };
  $("#m-prox", raiz).onclick = () => { location.hash = `#/metas/${ano + 1}`; };
  $("#nova-meta", raiz).onclick = () => formMeta({ onSalvar: async () => { await carregarCad(); } });
  raiz.onclick = (e) => {
    const b = e.target.closest("[data-editar]");
    if (!b) return;
    const m = d.metas.find((x) => x.id === Number(b.dataset.editar));
    formMeta({ id: m.id, valores: m, onSalvar: carregarCad, onExcluir: carregarCad });
  };
  raiz.onchange = async (e) => {
    if (!e.target.matches("[data-meta]")) return;
    const id = e.target.closest("tr").dataset.id;
    await tentar(() => apiP("PUT", `lancamentos/${id}`, { meta_id: e.target.value || null }));
    await carregar();
  };
}

async function carregarCad() {
  S.metas = await apiP("GET", "metas");
  await carregar();
}
