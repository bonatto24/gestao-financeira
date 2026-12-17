// Diálogos do Mercado usados pela página Mercado e pelo Painel do mês:
// registrar uma compra (vários itens, dizendo quem pagou), ver/editar os itens de um lançamento e ligar compras soltas ao painel.
// O mercado é da casa (conta): produtos, lista e projeção são compartilhados; cada compra é paga por uma pessoa.
import { $, $$, aviso, brl, esc, icone, lerNumero, lerValor, num2, api } from "./util.js";
import { S, opcoesPagamento, nomeCartao, pagamentoParaCampos } from "./estado.js";

export const UNIDADES = [["un", "un"], ["kg", "kg"], ["g", "g"], ["L", "L"], ["ml", "ml"]];
const hojeISO = () => S.hoje.toISOString().slice(0, 10);

const opcoes = (lista, atual) => lista.map(([v, r]) => `<option value="${esc(v)}" ${String(v) === String(atual) ? "selected" : ""}>${esc(r)}</option>`).join("");

async function carregarApoio() {
  const [produtos, lojas, cats] = await Promise.all([
    api("GET", "/api/mercado/produtos"), api("GET", "/api/mercado/lojas"), api("GET", "/api/mercado/categorias")]);
  return { produtos, lojas, cats };
}

/** Quem participa do mercado (e, se houver, quem não participa mas já pagou algo continua selecionável pelo painel). */
export const pagadores = () => {
  const dosMercado = S.pessoas.filter((p) => p.mercado);
  return dosMercado.length ? dosMercado : S.pessoas;
};

/** Formas de pagamento de uma pessoa (os cartões são de cada pessoa). */
async function opcoesPagamentoDe(pid) {
  if (pid === S.pid) return opcoesPagamento();
  const cartoes = await api("GET", `/api/p/${pid}/cartoes`);
  return [...cartoes.filter((c) => c.ativo).map((c) => [`cartao:${c.id}`, nomeCartao(c)]), ["pix", "Pix"], ["dinheiro", "Dinheiro"], ["debito", "Débito"]];
}

/** Lançamentos do mês, da pessoa, que aceitam itens (para "ligar a um lançamento existente"). */
async function lancamentosComItens(pid, ano, mes) {
  const cats = pid === S.pid ? S.categorias : await api("GET", `/api/p/${pid}/categorias`);
  const idsCat = new Set(cats.filter((c) => c.itens).map((c) => c.id));
  const lista = await api("GET", `/api/p/${pid}/lancamentos?ano=${ano}&mes=${mes}`);
  return lista.filter((l) => idsCat.has(l.categoria_id));
}

function fecharComSucesso(dlg, aoSalvar) {
  dlg.close();
  return aoSalvar?.();
}

// ------------------------------------------------------------------ compra
/**
 * Registra uma ida ao mercado.
 * ctx: { data?, loja?, lancamento?: {id, ano, mes, dia, descricao} (fixa o vínculo), aoSalvar }
 */
export async function abrirCompra(ctx = {}) {
  const apoio = await carregarApoio();
  const dlg = $("#dialogo");
  dlg.classList.add("larga");
  const fixo = ctx.lancamento || null;
  const data = ctx.data || (fixo ? `${fixo.ano}-${String(fixo.mes).padStart(2, "0")}-${String(fixo.dia).padStart(2, "0")}` : hojeISO());
  let proxId = 0;
  const catOpcoes = apoio.cats.map((c) => [c.nome, `${c.emoji ? c.emoji + " " : ""}${c.nome}`]);
  const linha = () => {
    const id = ++proxId;
    return `<div class="item-compra" data-i="${id}" style="border-bottom:1px solid var(--line-2);padding:8px 0">
      <div style="display:grid;grid-template-columns:minmax(0,2.4fr) 72px 70px 100px 34px;gap:8px;align-items:center">
        <input type="text" data-f="nome" list="dl-produtos" placeholder="Produto (como está na nota)" aria-label="Produto" autocomplete="off">
        <input type="text" inputmode="decimal" data-f="qtd" value="1" aria-label="Quantidade" style="text-align:right">
        <select data-f="unidade" aria-label="Unidade">${opcoes(UNIDADES, "un")}</select>
        <input type="text" inputmode="decimal" data-f="valor" placeholder="Valor" aria-label="Valor do item" style="text-align:right">
        <button type="button" class="btn pequeno icone" data-remover aria-label="Remover item">${icone("lixo")}</button></div>
      <div class="pequeno mudo" data-ident style="min-height:1.2em;margin-top:3px"></div></div>`;
  };
  dlg.innerHTML = `<form class="dlg" method="dialog">
    <div><h2>${fixo ? "Adicionar itens ao lançamento" : "Nova compra de mercado"}</h2>
      <p class="mudo" style="margin-top:6px">${fixo ? esc(fixo.descricao || "Mercado") + ": o valor do lançamento passa a ser a soma dos itens." : "Digite os itens da nota. O programa reconhece produtos que você já comprou e sugere o preço mais barato do histórico."}</p></div>
    <div class="linha-campos">
      <div class="campo"><label for="mc-data">Data</label><input id="mc-data" type="date" value="${esc(data)}"></div>
      <div class="campo"><label for="mc-loja">Loja</label><input id="mc-loja" type="text" list="dl-lojas" value="${esc(ctx.loja || "")}" placeholder="Ex.: Zaffari" autocomplete="off"></div></div>
    ${fixo ? "" : `<div class="linha-campos">
      <div class="campo"><label for="mc-quem">Quem pagou</label><select id="mc-quem">${pagadores().map((p) => `<option value="${p.id}" ${p.id === S.pid ? "selected" : ""}>${esc(p.nome)}</option>`).join("")}</select>
        <span class="dica">O valor entra nas finanças de quem pagou.</span></div>
      <div class="campo"><label for="mc-lanc">No painel do mês</label><select id="mc-lanc"><option value="criar">Criar lançamento no painel</option><option value="vincular">Somar a um lançamento</option><option value="nenhum">Só registrar os itens</option></select></div>
      <div class="campo" id="mc-pag-box"><label for="mc-pag">Pagamento</label><select id="mc-pag">${opcoes(opcoesPagamento(), "pix")}</select></div>
      <div class="campo" id="mc-exist-box" hidden><label for="mc-exist">Lançamento</label><select id="mc-exist"></select></div></div>`}
    <div><div class="pequeno mudo" style="display:grid;grid-template-columns:minmax(0,2.4fr) 72px 70px 100px 34px;gap:8px;padding-bottom:4px"><span>Produto</span><span style="text-align:right">Qtd.</span><span>Un.</span><span style="text-align:right">Valor</span><span></span></div>
      <div id="mc-itens">${linha()}${linha()}${linha()}</div>
      <button type="button" class="btn pequeno" id="mc-add" style="margin-top:10px">${icone("mais")}Mais um item</button></div>
    <datalist id="dl-produtos">${apoio.produtos.map((p) => `<option value="${esc(p.nome)}">`).join("")}</datalist>
    <datalist id="dl-lojas">${apoio.lojas.map((l) => `<option value="${esc(l)}">`).join("")}</datalist>
    <div style="display:flex;justify-content:space-between;align-items:center"><strong>Total</strong><strong id="mc-total" style="font-size:1.2rem">${brl(0)}</strong></div>
    <div class="faixa atencao" id="erro-dlg" hidden></div>
    <div class="acoes-dlg"><button type="button" class="btn" id="mc-cancelar">Cancelar</button><button type="submit" class="btn primario">Salvar compra</button></div></form>`;
  const form = $("form", dlg), erro = $("#erro-dlg", dlg);
  const caixa = $("#mc-itens", dlg);
  const novos = new Map(); // i -> true se produto novo (precisa de categoria)

  const total = () => {
    const t = $$(".item-compra", dlg).reduce((a, el) => a + lerValor($('[data-f="valor"]', el).value), 0);
    $("#mc-total", dlg).textContent = brl(t);
  };
  const identificar = async (el) => {
    const nome = $('[data-f="nome"]', el).value.trim();
    const alvo = $("[data-ident]", el);
    if (!nome) { alvo.textContent = ""; novos.delete(el.dataset.i); return; }
    try {
      const r = await api("POST", "/api/mercado/identificar", { nome });
      if (r.produto_id) {
        novos.delete(el.dataset.i);
        alvo.innerHTML = `Produto: <strong>${esc(r.produto)}</strong> · ${esc(r.categoria)}${r.marca ? ` · ${esc(r.marca)}` : ""}${r.tamanho ? ` ${esc(r.tamanho)}` : ""}`;
        el.dataset.produto = r.produto_id;
        const prod = apoio.produtos.find((p) => p.id === r.produto_id);
        if (prod?.menor_preco) alvo.innerHTML += ` · menor preço já pago: ${brl(prod.menor_preco)}/${esc(prod.unidade_preco || prod.unidade)} (${esc(prod.menor_loja || "")})`;
        const un = $('[data-f="unidade"]', el);
        if (prod && un.value === "un" && prod.unidade) un.value = prod.unidade;
      } else {
        novos.set(el.dataset.i, true);
        delete el.dataset.produto;
        const sug = (r.sugestoes || []).slice(0, 3);
        alvo.innerHTML = `Produto novo. Categoria: <select data-f="categoria" aria-label="Categoria do produto novo" style="padding:2px 6px">${opcoes(catOpcoes, "Outros")}</select>
          ${sug.length ? `<span class="sugestoes">É parecido com: ${sug.map((s) => `<button type="button" data-usar="${s.produto_id}" data-usar-nome="${esc(s.nome)}">${esc(s.nome)}</button>`).join("")}</span>` : ""}`;
      }
    } catch { alvo.textContent = ""; }
  };

  caixa.addEventListener("change", (e) => {
    const el = e.target.closest(".item-compra");
    if (!el) return;
    if (e.target.dataset.f === "nome") identificar(el);
    if (e.target.dataset.f === "valor") { e.target.value = e.target.value ? num2(lerValor(e.target.value)) : ""; total(); }
  });
  caixa.addEventListener("input", (e) => { if (e.target.dataset.f === "valor") total(); });
  caixa.addEventListener("click", (e) => {
    const rem = e.target.closest("[data-remover]");
    if (rem) { rem.closest(".item-compra").remove(); total(); return; }
    const usar = e.target.closest("[data-usar]");
    if (usar) {
      const el = usar.closest(".item-compra");
      $('[data-f="nome"]', el).value = usar.dataset.usarNome;
      identificar(el);
    }
  });
  $("#mc-add", dlg).onclick = () => { caixa.insertAdjacentHTML("beforeend", linha()); caixa.lastElementChild.querySelector("input").focus(); };
  $("#mc-cancelar", dlg).onclick = () => dlg.close();

  const lancSel = $("#mc-lanc", dlg);
  const quemSel = $("#mc-quem", dlg);
  if (lancSel) {
    const pessoaEscolhida = () => Number(quemSel.value);
    const atualizarPagamento = async () => {
      $("#mc-pag", dlg).innerHTML = opcoes(await opcoesPagamentoDe(pessoaEscolhida()), "pix");
    };
    const atualizarModo = async () => {
      $("#mc-pag-box", dlg).hidden = lancSel.value !== "criar";
      $("#mc-exist-box", dlg).hidden = lancSel.value !== "vincular";
      if (lancSel.value === "vincular") {
        const [a, m] = $("#mc-data", dlg).value.split("-").map(Number);
        const lista = await lancamentosComItens(pessoaEscolhida(), a, m);
        $("#mc-exist", dlg).innerHTML = lista.length
          ? lista.map((l) => `<option value="${l.id}">${String(l.dia).padStart(2, "0")}/${String(m).padStart(2, "0")} · ${esc(l.descricao || "Mercado")} · ${brl(l.valor)}</option>`).join("")
          : '<option value="">Nenhum lançamento de Mercado neste mês</option>';
      }
    };
    lancSel.onchange = atualizarModo;
    $("#mc-data", dlg).onchange = atualizarModo;
    quemSel.onchange = async () => { await atualizarPagamento(); await atualizarModo(); };
    if (pessoaEscolhida() !== S.pid) await atualizarPagamento();
  }

  form.onsubmit = async (ev) => {
    ev.preventDefault();
    const itens = [];
    for (const el of $$(".item-compra", dlg)) {
      const nome = $('[data-f="nome"]', el).value.trim(), valorTxt = $('[data-f="valor"]', el).value.trim();
      if (!nome && !valorTxt) continue;
      if (!nome) { erro.hidden = false; erro.textContent = "Há um item com valor e sem nome de produto."; return; }
      const it = { nome, qtd: lerNumero($('[data-f="qtd"]', el).value) || 1, unidade: $('[data-f="unidade"]', el).value, valor: lerValor(valorTxt) };
      if (el.dataset.produto && !novos.get(el.dataset.i)) it.produto_id = Number(el.dataset.produto);
      const cat = $('[data-f="categoria"]', el);
      if (cat) it.categoria = cat.value;
      itens.push(it);
    }
    const corpo = { data: $("#mc-data", dlg).value, loja: $("#mc-loja", dlg).value, itens };
    try {
      if (fixo) {
        for (const it of itens) await api("POST", "/api/mercado/itens", { ...it, ...corpo, lancamento_id: fixo.id });
      } else {
        corpo.lancamento = lancSel.value;
        corpo.pessoa_id = Number(quemSel.value);
        if (corpo.lancamento === "criar") Object.assign(corpo, pagamentoParaCampos($("#mc-pag", dlg).value));
        if (corpo.lancamento === "vincular") corpo.lancamento_id = Number($("#mc-exist", dlg).value) || null;
        await api("POST", "/api/mercado/compras", corpo);
      }
      aviso(`${itens.length} item(ns) registrado(s).`);
      await fecharComSucesso(dlg, ctx.aoSalvar);
    } catch (e) { erro.hidden = false; erro.textContent = e.message; }
  };
  dlg.showModal();
  $('[data-f="nome"]', dlg).focus();
}

// --------------------------------------------------------- itens de um lançamento
export async function abrirItens(lid, aoFechar) {
  const dlg = $("#dialogo");
  dlg.classList.add("larga");
  const r = await api("GET", `/api/mercado/lancamentos/${lid}/itens`);
  const l = r.lancamento;
  const pintar = (r) => {
    dlg.innerHTML = `<form class="dlg" method="dialog">
      <div><h2>Itens de ${esc(l.descricao || "Mercado")}</h2>
        <p class="mudo" style="margin-top:6px">O valor do lançamento é a soma dos itens: ${brl(r.total)}.</p></div>
      ${r.itens.length ? `<div class="tabela-wrap" style="max-height:340px;overflow:auto"><table style="min-width:520px"><thead><tr><th>Produto</th><th class="num">Qtd.</th><th class="num">Preço un.</th><th class="num">Valor</th><th></th></tr></thead><tbody>
        ${r.itens.map((i) => `<tr><td style="padding:6px 8px">${esc(i.produto)}<div class="pequeno mudo">${esc(i.categoria)}</div></td><td class="num">${esc(String(i.qtd).replace(".", ","))} ${esc(i.unidade)}</td>
          <td class="num">${i.preco_unit ? brl(i.preco_unit) : "—"}</td><td class="num">${brl(i.valor)}</td>
          <td><button type="button" class="btn pequeno icone" data-del="${i.id}" aria-label="Remover ${esc(i.produto)}">${icone("lixo")}</button></td></tr>`).join("")}</tbody></table></div>`
        : '<p class="mudo">Nenhum item ainda.</p>'}
      <div class="faixa atencao" id="erro-dlg" hidden></div>
      <div class="acoes-dlg"><button type="button" class="btn" id="it-add">${icone("mais")}Adicionar itens</button><button type="button" class="btn primario" id="it-fechar">Fechar</button></div></form>`;
    $("#it-fechar", dlg).onclick = () => dlg.close();
    $("#it-add", dlg).onclick = () => { dlg.close(); abrirCompra({ lancamento: l, aoSalvar: () => abrirItens(lid, aoFechar) }); };
    $$("[data-del]", dlg).forEach((b) => b.onclick = async () => {
      try { await api("DELETE", `/api/mercado/itens/${b.dataset.del}`); pintar(await api("GET", `/api/mercado/lancamentos/${lid}/itens`)); }
      catch (e) { const er = $("#erro-dlg", dlg); er.hidden = false; er.textContent = e.message; }
    });
  };
  pintar(r);
  dlg.addEventListener("close", () => aoFechar?.(), { once: true });
  dlg.showModal();
}

// --------------------------------------------------- ligar compra solta ao painel
export async function abrirLigar(compra, aoSalvar) {
  const dlg = $("#dialogo");
  dlg.classList.remove("larga");
  const [a, m] = compra.data.split("-").map(Number);
  const existentes = await lancamentosComItens(compra.pessoa_id, a, m);
  const formas = await opcoesPagamentoDe(compra.pessoa_id);
  dlg.innerHTML = `<form class="dlg" method="dialog">
    <div><h2>Ligar compra ao painel</h2><p class="mudo" style="margin-top:6px">${esc(compra.loja || "Sem loja")} · ${compra.data.split("-").reverse().join("/")} · ${esc(compra.pessoa || "")} · ${brl(compra.total)} em ${compra.n} item(ns). Hoje esses itens não entram nas contas do mês.</p></div>
    <div class="campo"><label for="lg-modo">O que fazer</label><select id="lg-modo"><option value="criar">Criar um lançamento de Mercado com esse total</option>
      ${existentes.length ? '<option value="somar">Somar a um lançamento existente</option>' : ""}</select></div>
    <div class="campo" id="lg-pag-box"><label for="lg-pag">Pagamento</label><select id="lg-pag">${opcoes(formas, "pix")}</select></div>
    <div class="campo" id="lg-ex-box" hidden><label for="lg-ex">Lançamento</label><select id="lg-ex">${existentes.map((l) => `<option value="${l.id}">${String(l.dia).padStart(2, "0")}/${String(m).padStart(2, "0")} · ${esc(l.descricao || "Mercado")} · ${brl(l.valor)}</option>`).join("")}</select>
      <span class="dica">O valor do lançamento escolhido vira a soma de todos os itens ligados a ele, inclusive estes.</span></div>
    <div class="faixa atencao" id="erro-dlg" hidden></div>
    <div class="acoes-dlg"><button type="button" class="btn" id="lg-cancelar">Cancelar</button><button type="submit" class="btn primario">Ligar</button></div></form>`;
  const modo = $("#lg-modo", dlg);
  modo.onchange = () => { $("#lg-pag-box", dlg).hidden = modo.value !== "criar"; $("#lg-ex-box", dlg).hidden = modo.value !== "somar"; };
  $("#lg-cancelar", dlg).onclick = () => dlg.close();
  $("form", dlg).onsubmit = async (ev) => {
    ev.preventDefault();
    const corpo = { data: compra.data, loja: compra.loja, pessoa_id: compra.pessoa_id };
    if (modo.value === "somar") corpo.lancamento_id = Number($("#lg-ex", dlg).value);
    else Object.assign(corpo, pagamentoParaCampos($("#lg-pag", dlg).value));
    try { await api("POST", "/api/mercado/compras/lancamento", corpo); aviso("Compra ligada ao painel."); await fecharComSucesso(dlg, aoSalvar); }
    catch (e) { const er = $("#erro-dlg", dlg); er.hidden = false; er.textContent = e.message; }
  };
  dlg.showModal();
}

export { api };
