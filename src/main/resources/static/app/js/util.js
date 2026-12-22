// Utilidades: formatação, chamadas à API, avisos e diálogos de formulário.

export const $ = (sel, el = document) => el.querySelector(sel);
export const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];

export const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => (
  { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

const fmtBRL = new Intl.NumberFormat("pt-BR", { style: "currency", currency: "BRL" });
const fmtNum = new Intl.NumberFormat("pt-BR", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const fmtCompacto = new Intl.NumberFormat("pt-BR", { notation: "compact", maximumFractionDigits: 1 });

export const brl = (n) => fmtBRL.format(Number(n) || 0).replace(/ /g, " ");
export const num2 = (n) => fmtNum.format(Number(n) || 0);
export const compacto = (n) => fmtCompacto.format(Number(n) || 0);
export const pct = (n, casas = 0) => `${(Number(n) || 0).toFixed(casas).replace(".", ",")}%`;

/** Aceita "1.234,56", "1234.56", "R$ 10" e devolve número. */
export function lerValor(texto) {
  if (typeof texto === "number") return texto;
  let s = String(texto ?? "").replace(/[^\d,.\-]/g, "");
  if (!s) return 0;
  if (s.includes(",")) s = s.replace(/\./g, "").replace(",", ".");
  const n = parseFloat(s);
  return Number.isFinite(n) ? Math.round(n * 100) / 100 : 0;
}

/** Como lerValor, mas sem arredondar (quantidades de cripto têm até 8 casas). */
export function lerNumero(texto) {
  if (typeof texto === "number") return texto;
  let s = String(texto ?? "").replace(/[^\d,.\-]/g, "");
  if (!s) return 0;
  if (s.includes(",")) s = s.replace(/\./g, "").replace(",", ".");
  const n = parseFloat(s);
  return Number.isFinite(n) ? n : 0;
}
export const fmtQtd = (n) => (Number(n) || 0).toLocaleString("pt-BR", { maximumFractionDigits: 8 });
export const dataBR = (iso) => (iso ? iso.slice(0, 10).split("-").reverse().join("/") : "");

export const MESES = ["Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho",
  "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"];
export const MESES_ABREV = ["Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez"];
export const TIPOS = ["Renda", "Necessidades", "Desejos", "Poupança"];
export const FORMAS = { cartao: "Cartão", pix: "Pix", dinheiro: "Dinheiro", debito: "Débito" };
export const CLASSE_TIPO = { Renda: "renda", Necessidades: "nec", Desejos: "des", "Poupança": "poup" };
export const COR_TIPO = { Renda: "var(--renda)", Necessidades: "var(--nec)", Desejos: "var(--des)", "Poupança": "var(--poup)" };

// ------------------------------------------------------------------ API
/** Token CSRF: o servidor grava o cookie XSRF-TOKEN e exige o mesmo valor no cabeçalho X-XSRF-TOKEN em escritas. */
function tokenCsrf() {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : "";
}

export async function api(metodo, caminho, corpo) {
  const opcoes = { method: metodo, credentials: "same-origin", headers: { "X-XSRF-TOKEN": tokenCsrf() } };
  if (corpo !== undefined) {
    if (corpo instanceof Blob || corpo instanceof ArrayBuffer) {
      opcoes.body = corpo;
      opcoes.headers["Content-Type"] = "application/octet-stream";
    } else {
      opcoes.body = JSON.stringify(corpo);
      opcoes.headers["Content-Type"] = "application/json";
    }
  }
  let resp;
  try {
    resp = await fetch(caminho, opcoes);
  } catch {
    throw new Error("Não consegui falar com o servidor. Confira sua conexão e tente de novo.");
  }
  if (resp.status === 401) {
    location.href = "/entrar";
    throw new Error("Sua sessão expirou. Entre novamente.");
  }
  const dados = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    const erro = new Error(dados.erro || `Erro ${resp.status}`);
    erro.status = resp.status;
    throw erro;
  }
  return dados;
}

// -------------------------------------------------------------- avisos
export function aviso(mensagem, erro = false, link = null) {
  const el = document.createElement("div");
  el.className = "aviso" + (erro ? " erro" : "");
  el.textContent = mensagem;
  if (link) {
    const a = document.createElement("a");
    a.href = link.href;
    a.textContent = ` ${link.texto}`;
    a.style.color = "inherit";
    a.style.fontWeight = "700";
    el.append(a);
  }
  $("#avisos").append(el);
  setTimeout(() => el.remove(), link ? 12000 : erro ? 6500 : 3200);
}

export async function tentar(fn) {
  try {
    return await fn();
  } catch (e) {
    aviso(e.message, true, e.status === 402 ? { href: "/conta", texto: "Ver planos" } : null);
    return undefined;
  }
}

// ------------------------------------------------------------ diálogos
function campoHtml(c, valor) {
  const id = `f_${c.nome}`;
  const v = valor ?? c.valor ?? "";
  const dica = c.dica ? `<span class="dica">${esc(c.dica)}</span>` : "";
  let ctl;
  if (c.tipo === "select") {
    ctl = `<select id="${id}" name="${c.nome}">${c.opcoes.map(([val, rot]) =>
      `<option value="${esc(val)}" ${String(val) === String(v) ? "selected" : ""}>${esc(rot)}</option>`).join("")}</select>`;
  } else if (c.tipo === "textarea") {
    ctl = `<textarea id="${id}" name="${c.nome}" rows="3">${esc(v)}</textarea>`;
  } else if (c.tipo === "dinheiro") {
    ctl = `<input id="${id}" name="${c.nome}" type="text" inputmode="decimal" value="${v === "" ? "" : num2(v)}" placeholder="0,00">`;
  } else if (c.tipo === "numero") {
    ctl = `<input id="${id}" name="${c.nome}" type="text" inputmode="decimal" value="${v === "" || v === null ? "" : String(v).replace(".", ",")}" placeholder="${esc(c.placeholder || "0")}">`;
  } else if (c.tipo === "cor") {
    ctl = `<input id="${id}" name="${c.nome}" type="color" value="${esc(v || "#2b3fd0")}" style="height:40px;padding:3px">`;
  } else if (c.tipo === "mes") {
    ctl = `<input id="${id}" name="${c.nome}" type="month" value="${esc(v)}">`;
  } else if (c.tipo === "inteiro") {
    ctl = `<input id="${id}" name="${c.nome}" type="number" step="1" min="${c.min ?? 0}" ${c.max ? `max="${c.max}"` : ""} value="${esc(v)}">`;
  } else {
    ctl = `<input id="${id}" name="${c.nome}" type="text" value="${esc(v)}" ${c.placeholder ? `placeholder="${esc(c.placeholder)}"` : ""} ${c.obrigatorio ? "required" : ""}>`;
  }
  return `<div class="campo"><label for="${id}">${esc(c.rotulo)}</label>${ctl}${dica}</div>`;
}

/**
 * Abre um formulário em diálogo.
 * campos: [{nome, rotulo, tipo, valor, opcoes, dica, grupo}] — campos com o mesmo `grupo` ficam lado a lado.
 */
export function formulario({ titulo, descricao = "", campos, salvar = "Salvar", valores = {}, onSalvar, excluir, extras = [] }) {
  const dlg = $("#dialogo");
  dlg.classList.remove("larga");
  const grupos = [];
  for (const c of campos) {
    const ultimo = grupos[grupos.length - 1];
    if (c.grupo && ultimo && ultimo.grupo === c.grupo) ultimo.itens.push(c);
    else grupos.push({ grupo: c.grupo, itens: [c] });
  }
  dlg.innerHTML = `<form class="dlg" method="dialog">
    <div><h2>${esc(titulo)}</h2>${descricao ? `<p class="mudo" style="margin-top:6px">${esc(descricao)}</p>` : ""}</div>
    ${grupos.map((g) => g.grupo
      ? `<div class="linha-campos">${g.itens.map((c) => campoHtml(c, valores[c.nome])).join("")}</div>`
      : campoHtml(g.itens[0], valores[g.itens[0].nome])).join("")}
    <div class="faixa atencao" id="erro-dlg" hidden></div>
    <div class="acoes-dlg">
      ${excluir ? `<button type="button" class="btn perigo" id="dlg-excluir" style="margin-right:auto">Excluir</button>` : ""}
      <button type="button" class="btn" id="dlg-cancelar">Cancelar</button>
      ${extras.map((x, i) => `<button type="button" class="btn ${esc(x.classe || "")}" data-extra="${i}">${esc(x.rotulo)}</button>`).join("")}
      <button type="submit" class="btn ${extras.some((x) => x.classe === "primario") ? "" : "primario"}">${esc(salvar)}</button>
    </div></form>`;
  const form = $("form", dlg);
  const erro = $("#erro-dlg", dlg);
  $("#dlg-cancelar", dlg).onclick = () => dlg.close();
  if (excluir) {
    $("#dlg-excluir", dlg).onclick = async () => {
      try { await excluir(); dlg.close(); } catch (e) { erro.hidden = false; erro.textContent = e.message; }
    };
  }
  form.querySelectorAll("[data-extra]").forEach((b) => {
    b.onclick = async () => {
      try { await extras[Number(b.dataset.extra)].onClick(() => dlg.close()); } catch (e) { erro.hidden = false; erro.textContent = e.message; }
    };
  });
  form.onsubmit = async (ev) => {
    ev.preventDefault();
    const dados = {};
    for (const c of campos) {
      const el = form.elements[c.nome];
      let v = el.value;
      if (c.tipo === "dinheiro") v = lerValor(v);
      else if (c.tipo === "numero") v = lerNumero(v);
      else if (c.tipo === "inteiro") v = v === "" ? 0 : parseInt(v, 10);
      dados[c.nome] = v;
    }
    try {
      await onSalvar(dados);
      dlg.close();
    } catch (e) {
      erro.hidden = false;
      erro.textContent = e.message;
    }
  };
  dlg.showModal();
  const primeiro = form.querySelector("input:not([type=color]), select, textarea");
  primeiro?.focus();
  primeiro?.select?.();
}

export function confirmar(titulo, texto, rotulo = "Excluir") {
  return new Promise((resolve) => {
    const dlg = $("#dialogo");
    dlg.classList.remove("larga");
    dlg.innerHTML = `<form class="dlg" method="dialog">
      <div><h2>${esc(titulo)}</h2><p class="mudo" style="margin-top:6px">${esc(texto)}</p></div>
      <div class="acoes-dlg"><button type="button" class="btn" id="c-nao">Cancelar</button>
      <button type="button" class="btn primario" id="c-sim">${esc(rotulo)}</button></div></form>`;
    $("#c-nao", dlg).onclick = () => { dlg.close(); resolve(false); };
    $("#c-sim", dlg).onclick = () => { dlg.close(); resolve(true); };
    dlg.addEventListener("close", () => resolve(false), { once: true });
    dlg.showModal();
    $("#c-nao", dlg).focus();
  });
}

// Ícones de linha (24×24)
export const ICONE = {
  pessoas: '<circle cx="9" cy="8" r="3.2"/><path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6"/><circle cx="17.5" cy="9" r="2.4"/><path d="M17 14.2c2.4.3 4 2.2 4 4.8"/>',
  painel: '<path d="M4 20V10m6 10V4m6 16v-7m4 7H2"/>',
  anual: '<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4m8-4v4"/>',
  metas: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="4.5"/><circle cx="12" cy="12" r=".8"/>',
  patrimonio: '<path d="M3 21h18M5 21V9l7-5 7 5v12M9 21v-6h6v6"/>',
  fixas: '<path d="M4 7h16M4 12h16M4 17h10"/><path d="m17 15 2 2 3-4" />',
  parcelas: '<rect x="3" y="6" width="18" height="12" rx="2"/><path d="M3 10h18M7 15h4"/>',
  cartoes: '<rect x="2.5" y="5" width="19" height="14" rx="2.5"/><path d="M2.5 10h19"/>',
  categorias: '<path d="M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"/>',
  config: '<circle cx="12" cy="12" r="3"/><path d="M19 12a7 7 0 0 0-.1-1.2l2-1.5-2-3.4-2.3 1a7 7 0 0 0-2-1.2L14 3h-4l-.6 2.7a7 7 0 0 0-2 1.2l-2.3-1-2 3.4 2 1.5A7 7 0 0 0 5 12c0 .4 0 .8.1 1.2l-2 1.5 2 3.4 2.3-1a7 7 0 0 0 2 1.2L10 21h4l.6-2.7a7 7 0 0 0 2-1.2l2.3 1 2-3.4-2-1.5c.1-.4.1-.8.1-1.2z"/>',
  ajuda: '<circle cx="12" cy="12" r="9"/><path d="M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.4-1 1-1 1.7M12 17h.01"/>',
  mais: '<path d="M12 5v14M5 12h14"/>',
  esq: '<path d="m15 18-6-6 6-6"/>', dir: '<path d="m9 18 6-6-6-6"/>',
  lixo: '<path d="M4 7h16M10 11v6m4-6v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',
  baixar: '<path d="M12 4v11m-4-4 4 4 4-4M5 20h14"/>',
  editar: '<path d="M4 20h4L19 9l-4-4L4 16z"/>',
  invest: '<path d="M3 17l5-5 4 3 8-9"/><path d="M15 6h5v5"/><path d="M3 21h18"/>',
  mercado: '<path d="M3 4h2l2.4 11.2a1 1 0 0 0 1 .8h8.2a1 1 0 0 0 1-.8L19 8H6"/><circle cx="9.5" cy="20" r="1.3"/><circle cx="16.5" cy="20" r="1.3"/>',
};
export const icone = (nome) => `<svg viewBox="0 0 24 24" aria-hidden="true">${ICONE[nome] || ""}</svg>`;
