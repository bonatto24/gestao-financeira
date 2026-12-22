// Casca do app: menu lateral, seleção de pessoa e rotas (#/painel/2026/12 etc.).
import { $, aviso, esc, formulario, icone, api, tentar } from "./util.js";
import { S, carregarBase, carregarCadastros, escolherPessoa } from "./estado.js";

const PAGINAS = {
  geral: { rotulo: "Todas as pessoas", icone: "pessoas", mod: () => import("./paginas/geral.js") },
  painel: { rotulo: "Painel do mês", icone: "painel", mod: () => import("./paginas/painel.js") },
  anual: { rotulo: "Balanço anual", icone: "anual", mod: () => import("./paginas/anual.js") },
  metas: { rotulo: "Metas", icone: "metas", mod: () => import("./paginas/metas.js") },
  patrimonio: { rotulo: "Patrimônio", icone: "patrimonio", mod: () => import("./paginas/patrimonio.js") },
  invest: { rotulo: "Investimentos", icone: "invest", mod: () => import("./paginas/invest.js") },
  mercado: { rotulo: "Mercado", icone: "mercado", mod: () => import("./paginas/mercado.js") },
  fixas: { rotulo: "Entradas fixas", icone: "fixas", mod: () => import("./paginas/fixas.js"), grupo: 2 },
  parcelas: { rotulo: "Parcelas", icone: "parcelas", mod: () => import("./paginas/parcelas.js"), grupo: 2 },
  cartoes: { rotulo: "Cartões", icone: "cartoes", mod: () => import("./paginas/cartoes.js"), grupo: 2 },
  categorias: { rotulo: "Categorias", icone: "categorias", mod: () => import("./paginas/categorias.js"), grupo: 2 },
  config: { rotulo: "Configurações", icone: "config", mod: () => import("./paginas/config.js"), grupo: 3 },
  ajuda: { rotulo: "Como usar", icone: "ajuda", mod: () => import("./paginas/ajuda.js"), grupo: 3 },
};

const periodo = { ano: null, mes: null };

function lerHash() {
  const [, nome = "painel", a, b] = location.hash.replace(/^#/, "").split("/");
  const pagina = PAGINAS[nome] ? nome : "painel";
  const hoje = S.hoje;
  const ano = Number(a) || periodo.ano || hoje.getFullYear();
  const mes = Number(b) || (["painel", "geral", "mercado"].includes(pagina) ? periodo.mes || hoje.getMonth() + 1 : 1);
  return { pagina, ano, mes: Math.min(Math.max(mes, 1), 12), aba: a || "" };
}

export function menu(atual) {
  const ano = periodo.ano || S.hoje.getFullYear(), mes = periodo.mes || S.hoje.getMonth() + 1;
  const href = (k) => (k === "painel" || k === "geral" || k === "mercado") ? `#/${k}/${ano}/${mes}` : (k === "anual" || k === "metas") ? `#/${k}/${ano}` : `#/${k}`;
  let ultimoGrupo = 0;
  const itens = Object.entries(PAGINAS).map(([k, p]) => {
    const sep = (p.grupo || 0) !== ultimoGrupo ? '<div class="sep"></div>' : "";
    ultimoGrupo = p.grupo || 0;
    return `${sep}<a href="${href(k)}" ${k === atual ? 'aria-current="page"' : ""}>${icone(p.icone)}${p.rotulo}</a>`;
  }).join("");
  const pessoas = S.pessoas.map((p) => `
    <button class="pessoa" data-pessoa="${p.id}" aria-pressed="${p.id === S.pid}">
      <span class="avatar" style="background:${esc(p.cor)}">${esc(p.nome.trim()[0]?.toUpperCase() || "?")}</span>${esc(p.nome)}</button>`).join("");
  $("#lateral").innerHTML = `
    <div class="marca"><span class="marca-logo"><svg width="18" height="18" viewBox="0 0 32 32" aria-hidden="true"><path d="M7 22l6-7 4 3 8-10" fill="none" stroke="#fff" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/></svg></span>Gestão Financeira</div>
    <div class="pessoas"><div class="rotulo">Quem está usando</div>${pessoas}
      <button class="pessoa" id="nova-pessoa" style="color:var(--ink-3)"><span class="avatar" style="background:var(--line);color:var(--ink-2)">+</span>Adicionar pessoa</button></div>
    <nav class="nav" aria-label="Páginas">${itens}</nav>
    <div class="conta-lateral">
      <div class="conta-nome">${esc(S.usuario?.nome || "")}<span class="selo-plano">${esc(S.plano?.rotulo || "")}${S.usuario?.em_teste ? " (teste)" : ""}</span></div>
      <a href="/conta">Conta e plano</a>
      ${S.usuario?.admin ? '<a href="/admin">Administração</a>' : ""}
      <button type="button" class="sair" id="sair">Sair</button>
    </div>`;
  $("#lateral").onclick = async (e) => {
    if (e.target.closest("#sair")) {
      await fetch("/sair", { method: "POST", credentials: "same-origin", headers: { "X-XSRF-TOKEN": decodeURIComponent((document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/) || [])[1] || "") } });
      location.href = "/";
      return;
    }
    const b = e.target.closest("[data-pessoa]");
    if (b) { escolherPessoa(Number(b.dataset.pessoa)); rotear(); }
    if (e.target.closest("#nova-pessoa")) formNovaPessoa();
  };
}

export function formNovaPessoa(aoCriar) {
  formulario({
    titulo: "Adicionar pessoa",
    descricao: "Cada pessoa tem seus próprios lançamentos, cartões, metas e patrimônio, na mesma conta. O mercado e a lista de compras são da casa toda.",
    campos: [
      { nome: "nome", rotulo: "Nome", tipo: "texto", obrigatorio: true, placeholder: "Ex.: Maria" },
      { nome: "cor", rotulo: "Cor", tipo: "cor", valor: ["#2b3fd0", "#0fa3a3", "#c2417c", "#d9822b", "#6a4fd1", "#1f9d63"][S.pessoas.length % 6] },
    ],
    salvar: "Adicionar",
    onSalvar: async (v) => {
      const p = await api("POST", "/api/pessoas", v);
      await carregarBase();
      escolherPessoa(p.id);
      aviso(`${p.nome} adicionada.`);
      if (aoCriar) await aoCriar(p); else await rotear();
    },
  });
}

function boasVindas() {
  $("#lateral").innerHTML = `<div class="marca"><span class="marca-logo"><svg width="18" height="18" viewBox="0 0 32 32"><path d="M7 22l6-7 4 3 8-10" fill="none" stroke="#fff" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/></svg></span>Gestão Financeira</div>`;
  $("#conteudo").innerHTML = `
    <header class="cabeca"><div><h1>Bem-vindo</h1><p class="sub">Finanças pessoais, mercado da casa e investimentos.</p></div></header>
    <section class="painel" style="max-width:520px"><h2 style="margin-bottom:6px">Comece criando a primeira pessoa</h2>
      <p class="mudo" style="margin-bottom:14px">Cada pessoa tem o próprio caderno de finanças. Você pode adicionar outras (a família, por exemplo) depois, na mesma conta.</p>
      <form id="form-inicio" class="campo" style="gap:10px"><label for="nome-inicio">Nome</label>
        <input id="nome-inicio" required placeholder="Ex.: Maria" autocomplete="off">
        <button class="btn primario" type="submit">Criar e começar</button></form></section>`;
  $("#form-inicio").onsubmit = async (e) => {
    e.preventDefault();
    await tentar(async () => {
      const p = await api("POST", "/api/pessoas", { nome: $("#nome-inicio").value });
      await carregarBase();
      escolherPessoa(p.id);
      await rotear();
    });
  };
}

export async function rotear() {
  const { pagina, ano, mes, aba } = lerHash();
  if (["painel", "geral", "anual", "metas", "mercado"].includes(pagina)) { periodo.ano = ano; if (["painel", "geral", "mercado"].includes(pagina)) periodo.mes = mes; }
  const el = $("#conteudo");
  await tentar(() => carregarBase());
  if (!S.pid) {
    return boasVindas();
  } else {
    menu(pagina);
    await tentar(() => carregarCadastros());
  }
  document.title = `${PAGINAS[pagina].rotulo} · Gestão Financeira`;
  try {
    const mod = await PAGINAS[pagina].mod();
    el.innerHTML = '<p class="mudo">Carregando…</p>';
    await mod.render(el, { ano, mes, aba });
    window.scrollTo({ top: 0 });
  } catch (e) {
    console.error(e);
    el.innerHTML = `<div class="painel"><h2>Algo deu errado</h2><p class="mudo" style="margin-top:8px">${esc(e.message)}</p>
      <p style="margin-top:12px"><a class="btn" href="#/painel">Voltar ao painel</a></p></div>`;
  }
}

window.addEventListener("hashchange", rotear);
if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", rotear);
else rotear();
