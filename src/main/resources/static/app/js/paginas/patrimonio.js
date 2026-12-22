// Patrimônio: dinheiro guardado, investimentos, veículos, imóveis e bens de valor.
import { $, aviso, brl, confirmar, esc, icone, lerValor, num2, tentar } from "../util.js";
import { S, apiP } from "../estado.js";
import { faixaEmpilhada } from "../graficos.js";

// Cada coluna: k = campo; onde = "raiz" (nome/valor/atualizado_em) ou "dados" (JSON); tipo = texto | valor | data | select | check
const SECOES = {
  guardado: {
    titulo: "Dinheiro guardado", cor: "#0b8f8f", novo: "Adicionar reserva", vazio: "Reservas, poupança e dinheiro parado em conta.",
    colunas: [
      { k: "nome", r: "Descrição", onde: "raiz" }, { k: "objetivo", r: "Objetivo", onde: "dados" }, { k: "banco", r: "Banco", onde: "dados" },
      { k: "valor", r: "Valor", onde: "raiz", tipo: "valor" }, { k: "atualizado_em", r: "Atualizado em", onde: "raiz", tipo: "data" },
      { k: "liquidez", r: "Liquidez", onde: "dados" }, { k: "pode_mexer", r: "Pode mexer?", onde: "dados", tipo: "select", opcoes: ["", "Sim", "Não"] }],
  },
  investimento: {
    titulo: "Investimentos", cor: "#2b3fd0", novo: "Adicionar investimento", vazio: "Renda fixa, ações, fundos, cripto e previdência.",
    colunas: [
      { k: "nome", r: "Tipo", onde: "raiz" }, { k: "valor", r: "Valor atual", onde: "raiz", tipo: "valor" }, { k: "corretora", r: "Corretora", onde: "dados" },
      { k: "atualizado_em", r: "Atualizado em", onde: "raiz", tipo: "data" },
      { k: "categoria", r: "Categoria", onde: "dados", tipo: "select", opcoes: ["", "Renda Fixa", "Renda Variável", "Internacional", "Cripto", "Previdência"] },
      { k: "objetivo", r: "Objetivo", onde: "dados" },
      { k: "duplica_carteira", r: "Já está na carteira?", onde: "raiz", tipo: "check" }],
  },
  veiculo: {
    titulo: "Veículos", cor: "#d0772a", novo: "Adicionar veículo", vazio: "Carros, motos e outros veículos (valor pela tabela FIPE).",
    colunas: [
      { k: "categoria", r: "Categoria", onde: "dados" }, { k: "marca", r: "Marca", onde: "dados" }, { k: "modelo", r: "Modelo", onde: "dados" },
      { k: "valor", r: "Tabela FIPE", onde: "raiz", tipo: "valor" }, { k: "seguro", r: "Seguro (ano)", onde: "dados", tipo: "valor" },
      { k: "ipva", r: "IPVA (ano)", onde: "dados", tipo: "valor" }, { k: "custo_anual", r: "Custo anual", calculada: true }],
  },
  imovel: {
    titulo: "Imóveis", cor: "#b0479f", novo: "Adicionar imóvel", vazio: "Casas, apartamentos e terrenos (valor de mercado).",
    colunas: [
      { k: "nome", r: "Tipo", onde: "raiz" }, { k: "valor_pago", r: "Valor pago", onde: "dados", tipo: "valor" }, { k: "valor", r: "Valor de mercado", onde: "raiz", tipo: "valor" },
      { k: "estado", r: "Estado", onde: "dados" }, { k: "condominio", r: "Condomínio (ano)", onde: "dados", tipo: "valor" },
      { k: "iptu", r: "IPTU (ano)", onde: "dados", tipo: "valor" }, { k: "custo_anual", r: "Custo anual", calculada: true }],
  },
  bem: {
    titulo: "Bens de valor", cor: "#6a4fd1", novo: "Adicionar bem", vazio: "Eletrônicos, instrumentos, equipamentos e outros bens.",
    colunas: [
      { k: "nome", r: "Bem", onde: "raiz" }, { k: "finalidade", r: "Finalidade", onde: "dados" }, { k: "categoria", r: "Categoria", onde: "dados" },
      { k: "valor", r: "Valor atual", onde: "raiz", tipo: "valor" }, { k: "atualizado_em", r: "Atualizado em", onde: "raiz", tipo: "data" },
      { k: "condicao", r: "Condição", onde: "dados", tipo: "select", opcoes: ["", "Novo", "Semi-novo", "Usado", "Muito Usado"] },
      { k: "observacao", r: "Observação", onde: "dados" }],
  },
};

let d, raiz;

export async function render(el) {
  raiz = el;
  d = await apiP("GET", "patrimonio-resumo");
  pintar();
}

function celula(sec, col, it) {
  if (col.calculada) return `<td class="num" data-custo="${it.id}" style="padding:0 10px"><strong>${brl(it.custo_anual || 0)}</strong></td>`;
  const v = col.onde === "raiz" ? it[col.k] : it.dados[col.k];
  const attrs = `data-col="${col.k}" data-onde="${col.onde}" aria-label="${esc(col.r)}"`;
  if (col.tipo === "valor") return `<td style="min-width:110px"><input type="text" inputmode="decimal" class="num" ${attrs} value="${num2(v || 0)}"></td>`;
  if (col.tipo === "check") return `<td style="text-align:center"><input type="checkbox" class="chk" ${attrs} ${v ? "checked" : ""} title="Marque se este item já está lançado na carteira de Investimentos, para não contar duas vezes"></td>`;
  if (col.tipo === "data") return `<td style="min-width:130px"><input type="date" ${attrs} value="${esc(v || "")}"></td>`;
  if (col.tipo === "select") return `<td style="min-width:120px"><select ${attrs}>${col.opcoes.map((o) => `<option ${o === (v || "") ? "selected" : ""}>${esc(o)}</option>`).join("")}</select></td>`;
  return `<td style="min-width:120px"><input type="text" ${attrs} value="${esc(v || "")}"></td>`;
}

function tabelaSecao(chave) {
  const sec = SECOES[chave], itens = d.secoes[chave];
  return `<section class="secao" id="sec-${chave}"><header><div><h2>${sec.titulo}</h2><p class="sub">${sec.vazio}</p></div>
    <div style="display:flex;align-items:center;gap:14px"><strong class="total-sec" style="font-size:1.1rem">${brl(d.totais[chave])}</strong>
    <button class="btn pequeno primario" data-novo="${chave}">${icone("mais")}${sec.novo}</button></div></header>
    <div class="tabela-wrap">${itens.length ? `<table style="min-width:${sec.colunas.length * 120}px"><thead><tr>${sec.colunas.map((c) => `<th ${c.tipo === "valor" || c.calculada ? 'class="num"' : ""}>${c.r}</th>`).join("")}<th></th></tr></thead>
      <tbody>${itens.map((it) => `<tr data-id="${it.id}" data-secao="${chave}">${sec.colunas.map((c) => celula(sec, c, it)).join("")}
        <td class="acoes"><button class="btn pequeno icone" data-excluir aria-label="Excluir item">${icone("lixo")}</button></td></tr>`).join("")}</tbody></table>`
      : `<div class="vazio"><strong>Nada aqui ainda</strong>${sec.vazio}</div>`}</div></section>`;
}

function blocoCarteira() {
  const c = d.carteira;
  if (!c || (!c.valor_calculado && !c.incluida)) return "";
  if (c.incluida) {
    return `<div class="faixa info" style="margin-bottom:14px;display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;align-items:center">
      <span>Sua carteira em <a href="#/invest">Investimentos</a> soma <strong>${brl(c.total)}</strong> (ativos ${brl(c.ativos)} + caixa ${brl(c.caixa)}) e entra no patrimônio <strong>automaticamente</strong>.
      ${c.itens_ignorados > 0 ? `${brl(c.itens_ignorados)} em itens marcados como “já está na carteira” ficam de fora para não contar duas vezes.` : "Itens que você lançar à mão e que já estão na carteira podem ser marcados na coluna “Já está na carteira?”."}</span>
      <button class="btn pequeno" id="carteira-alternar">Não somar a carteira</button></div>`;
  }
  return `<div class="faixa atencao" style="margin-bottom:14px;display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;align-items:center">
    <span>Sua carteira em <a href="#/invest">Investimentos</a> soma <strong>${brl(c.valor_calculado)}</strong>, mas não está no patrimônio.</span>
    <button class="btn pequeno primario" id="carteira-alternar">Somar a carteira automaticamente</button></div>`;
}

function pintar() {
  const partes = Object.entries(SECOES).map(([k, s]) => ({ rotulo: s.titulo, valor: d.totais[k], cor: s.cor }));
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Patrimônio</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · tudo o que você tem, num lugar só</p></div></header>
    <section class="painel" id="resumo-patr"></section>
    ${blocoCarteira()}
    ${Object.keys(SECOES).map(tabelaSecao).join("")}`;
  pintarResumo();
  raiz.onchange = onChange;
  raiz.onclick = onClick;
  $("#carteira-alternar", raiz)?.addEventListener("click", () => tentar(async () => {
    await apiP("PUT", "config", { carteira_no_patrimonio: d.carteira.incluida ? 0 : 1 });
    d = await apiP("GET", "patrimonio-resumo");
    pintar();
  }));
}

function pintarResumo() {
  const partes = Object.entries(SECOES).map(([k, s]) => ({ rotulo: s.titulo, valor: d.totais[k], cor: s.cor }));
  $("#resumo-patr", raiz).innerHTML = `<div class="mudo pequeno">Patrimônio total</div><div class="total-geral">${brl(d.total_geral)}</div>${faixaEmpilhada(partes)}
    <div class="grade c4" style="margin-top:14px">${partes.map((p) => `<div><div class="mudo pequeno">${p.rotulo}</div><strong>${brl(p.valor)}</strong></div>`).join("")}</div>`;
  for (const k of Object.keys(SECOES)) $(`#sec-${k} .total-sec`, raiz).textContent = brl(d.totais[k]);
}

async function onChange(e) {
  const el = e.target, tr = el.closest("tr[data-id]");
  if (!tr || !el.dataset.col) return;
  const chave = tr.dataset.secao, id = Number(tr.dataset.id);
  const it = d.secoes[chave].find((x) => x.id === id);
  const col = SECOES[chave].colunas.find((c) => c.k === el.dataset.col);
  const valor = col.tipo === "valor" ? lerValor(el.value) : col.tipo === "check" ? (el.checked ? 1 : 0) : el.value;
  const corpo = {};
  if (col.onde === "raiz") corpo[col.k] = valor;
  else corpo.dados = { ...it.dados, [col.k]: valor };
  if (chave === "veiculo" && ["marca", "modelo", "categoria"].includes(col.k)) {
    const dd = { ...it.dados, [col.k]: valor };
    corpo.nome = [dd.marca, dd.modelo].filter(Boolean).join(" ") || dd.categoria || "";
  }
  const novo = await tentar(() => apiP("PUT", `patrimonio/${id}`, corpo));
  if (!novo) return;
  Object.assign(it, novo);
  if (col.tipo === "valor") el.value = num2(valor);
  d = await apiP("GET", "patrimonio-resumo");
  pintarResumo();
  if (col.tipo === "check") pintar();
  const custo = $(`[data-custo="${id}"]`, raiz);
  const atual = d.secoes[chave].find((x) => x.id === id);
  if (custo && atual) custo.innerHTML = `<strong>${brl(atual.custo_anual || 0)}</strong>`;
}

async function onClick(e) {
  const novo = e.target.closest("[data-novo]");
  if (novo) {
    const chave = novo.dataset.novo;
    await tentar(() => apiP("POST", "patrimonio", { secao: chave, nome: "", valor: 0, atualizado_em: S.hoje.toISOString().slice(0, 10), dados: {} }));
    d = await apiP("GET", "patrimonio-resumo");
    pintar();
    $(`#sec-${chave} tbody tr:last-child input`, raiz)?.focus();
    return;
  }
  if (e.target.closest("[data-excluir]")) {
    const tr = e.target.closest("tr");
    if (!(await confirmar("Excluir item?", "Ele sai do seu patrimônio."))) return;
    await tentar(() => apiP("DELETE", `patrimonio/${tr.dataset.id}`));
    d = await apiP("GET", "patrimonio-resumo");
    pintar();
  }
}
