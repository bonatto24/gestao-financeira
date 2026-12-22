// Mercado da casa: compras de quem paga, divisão por pessoa, ciclo configurável (ex.: dia 20 ao 19),
// projeção e lista de compras compartilhadas, preços por loja e categorias de produtos.
import { $, MESES, MESES_ABREV, aviso, brl, confirmar, dataBR, esc, formulario, icone, num2, pct, lerNumero, lerValor, api, tentar } from "../util.js";
import { S } from "../estado.js";
import { barrasH, colunas, termometro } from "../graficos.js";
import { abrirCompra, abrirLigar, pagadores, UNIDADES } from "../mercado_forms.js";

const ABAS = [["compras", "Compras"], ["projecao", "Projeção"], ["lista", "Lista da casa"], ["resumo", "Resumo"], ["produtos", "Produtos e preços"], ["config", "Ciclo e categorias"]];
const COR = ["#2b3fd0", "#0fa3a3", "#c2417c", "#d9822b", "#6a4fd1", "#1f9d63", "#d4a017", "#4a6fa5", "#a05a2c", "#7a8b99", "#b34747", "#2e8b6e"];
let raiz, ano, mes, aba = "compras", busca = "", filtro = null;
let dMes = null, dAno = null, dProj = null, produtos = null, lista = null, cats = null, cfg = null;

export async function render(el, params) {
  raiz = el; ano = params.ano; mes = params.mes;
  await carregar();
}

const qPessoa = () => (filtro ? `?pessoa=${filtro}` : "");

async function carregar() {
  cfg = await api("GET", "/api/mercado/config");
  if (aba === "compras" || aba === "resumo") dMes = await api("GET", `/api/mercado/resumo/${ano}/${mes}${qPessoa()}`);
  if (aba === "resumo") dAno = await api("GET", `/api/mercado/ano/${ano}${qPessoa()}`);
  if (aba === "projecao") dProj = await api("GET", `/api/mercado/projecao/${ano}/${mes}${qPessoa()}`);
  if (aba === "produtos") produtos = await api("GET", `/api/mercado/produtos${busca ? `?busca=${encodeURIComponent(busca)}` : ""}`);
  if (aba === "lista") lista = await api("GET", `/api/mercado/lista/${ano}/${mes}`);
  if (aba === "config") cats = await api("GET", "/api/mercado/categorias");
  pintar();
}

const irMes = (delta) => {
  let m = mes + delta, a = ano;
  if (m < 1) { m = 12; a--; } else if (m > 12) { m = 1; a++; }
  location.hash = `#/mercado/${a}/${m}`;
};

const corPessoa = (id) => S.pessoas.find((p) => p.id === id)?.cor || "#7a8b99";
const inicial = (n) => esc((n || "?").trim()[0]?.toUpperCase() || "?");
const chip = (nome, cor) => `<span class="chip-pessoa"><span class="avatar" style="background:${esc(cor)}">${inicial(nome)}</span>${esc(nome)}</span>`;
const rotuloCiclo = () => cfg.ciclo_dia_inicio === 1 ? "" : cfg.ciclo_atual && cfg.ciclo_atual.ano === ano && cfg.ciclo_atual.mes === mes ? cfg.ciclo_atual.rotulo : "";
const cicloDoPeriodo = () => (aba === "compras" || aba === "resumo") && dMes ? dMes.ciclo.rotulo : dProj ? dProj.ciclo.rotulo : rotuloCiclo();

function pintar() {
  const comMes = ["compras", "resumo", "lista", "projecao"].includes(aba);
  const ciclo = cfg.ciclo_dia_inicio === 1 ? "mês de calendário" : `ciclo ${cicloDoPeriodo() || `dia ${cfg.ciclo_dia_inicio}`}`;
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Mercado da casa</h1><p class="sub">Cada um paga o seu; a lista e a projeção são de todos · ${esc(ciclo)}</p></div>
      <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
        ${comMes ? `<div class="periodo"><button class="btn icone" id="mm-ant" aria-label="Ciclo anterior">${icone("esq")}</button><span class="atual">${MESES[mes - 1]} ${ano}</span>
          <button class="btn icone" id="mm-prox" aria-label="Próximo ciclo">${icone("dir")}</button></div>` : ""}
        <button class="btn primario" id="nova-compra">${icone("mais")}Nova compra</button></div></header>
    <nav class="abas" aria-label="Seções do mercado">${ABAS.map(([k, r]) => `<button data-aba="${k}" aria-pressed="${k === aba}">${r}</button>`).join("")}</nav>
    ${["compras", "resumo", "projecao"].includes(aba) && S.pessoas.length > 1 ? seletorPessoa() : ""}
    <div id="corpo">${{ compras, projecao, lista: telaLista, resumo, produtos: telaProdutos, config: telaConfig }[aba]()}</div>`;
  $("#mm-ant", raiz)?.addEventListener("click", () => irMes(-1));
  $("#mm-prox", raiz)?.addEventListener("click", () => irMes(1));
  $("#nova-compra", raiz).onclick = () => abrirCompra({ aoSalvar: carregar });
  raiz.onclick = onClick;
  raiz.onchange = onChange;
  raiz.querySelectorAll("[data-aba]").forEach((b) => b.addEventListener("click", () => { aba = b.dataset.aba; tentar(carregar); }));
  raiz.querySelectorAll("[data-filtro]").forEach((b) => b.addEventListener("click", () => { filtro = b.dataset.filtro ? Number(b.dataset.filtro) : null; tentar(carregar); }));
  ligarCorpo();
}

function seletorPessoa() {
  return `<div class="abas" role="group" aria-label="Filtrar por quem pagou" style="margin-top:-6px"><span class="mudo pequeno" style="align-self:center;margin-right:6px">Pagamentos de:</span>
    <button data-filtro="" aria-pressed="${filtro === null}">Todos</button>
    ${S.pessoas.map((p) => `<button data-filtro="${p.id}" aria-pressed="${filtro === p.id}">${esc(p.nome)}</button>`).join("")}</div>`;
}

// ------------------------------------------------------------ divisão por pessoa
function divisao(porPessoa, total) {
  const ativos = porPessoa.filter((p) => p.total > 0);
  const barra = ativos.length ? `<div class="barra-div" role="img" aria-label="Divisão do gasto entre as pessoas">${ativos.map((p) => `<span style="width:${(p.total / total * 100).toFixed(2)}%;background:${esc(p.cor)}"></span>`).join("")}</div>` : "";
  return `<div class="painel"><h3 style="margin-bottom:10px">Quem pagou neste ciclo</h3>${barra}
    <dl class="kv" style="margin-top:12px">${porPessoa.map((p) => `<dt>${chip(p.nome, p.cor)}${p.participa ? "" : ' <span class="mudo pequeno">(fora do mercado)</span>'}</dt><dd>${brl(p.total)} <span class="mudo pequeno">· ${p.n_compras} ida(s) · ${pct(p.pct, 0)}</span></dd>`).join("")}</dl>
    <p class="pequeno mudo" style="margin-top:8px">Cada valor entra nas finanças de quem pagou. Para dividir uma conta entre as pessoas, registre a compra no nome de quem passou o cartão.</p></div>`;
}

// ----------------------------------------------------------------- compras
function compras() {
  const m = dMes;
  const usoOrc = m.orcamento > 0 ? m.uso_orcamento : null;
  const dif = m.itens_sem_lancamento;
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(170px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Gasto no ciclo</div><div class="v">${brl(m.total)}</div><div class="p">${m.mes_anterior ? `ciclo anterior: ${brl(m.mes_anterior)}` : "sem ciclo anterior para comparar"}</div></div>
      <div style="--cor:var(--des)"><div class="l">Idas ao mercado</div><div class="v">${m.n_compras}</div><div class="p">${m.n_itens} itens · ticket médio ${brl(m.ticket_medio)}</div></div>
      <div style="--cor:var(--poup)"><div class="l">Orçamento da casa</div><div class="v">${m.orcamento > 0 ? brl(m.orcamento) : "não definido"}</div><div class="p">${usoOrc !== null ? `${pct(usoOrc, 0)} usado` : "defina em Ciclo e categorias"}</div></div>
      <div style="--cor:var(--nec)"><div class="l">Lançado nas finanças</div><div class="v">${brl(m.lancado_no_painel)}</div><div class="p">${dif > 0 ? `${brl(dif)} ainda não ligados` : "tudo ligado às finanças"}</div></div>
    </div>
    <div class="grade c2" style="margin-top:14px">${divisao(m.por_pessoa, m.total)}
      ${usoOrc !== null ? `<div class="painel"><div class="escala" style="grid-column:auto">${termometro(usoOrc)}</div><p class="pequeno mudo">Uso do orçamento de mercado da casa neste ciclo.</p></div>` : `<div class="painel vazio"><strong>Sem orçamento definido</strong>Defina o orçamento do mercado em Ciclo e categorias para ver o termômetro.</div>`}</div>
    ${dif > 0 ? `<div class="faixa atencao" style="margin-top:14px">${brl(dif)} em compras deste ciclo estão só aqui e não entram nas finanças de ninguém. Use <strong>Ligar às finanças</strong> em cada compra.</div>` : ""}
    <div class="secao">${m.compras.length ? m.compras.map(cartaoCompra).join("") : `<div class="painel vazio"><strong>Nenhuma compra neste ciclo</strong>Registre uma ida ao mercado com os itens da nota, dizendo quem pagou. Os produtos ficam guardados e você passa a comparar preços entre lojas.</div>`}</div>`;
}

function cartaoCompra(c) {
  const alvo = { data: c.data, loja: c.loja, total: c.total, n: c.n, pessoa_id: c.pessoa_id, pessoa: c.pessoa };
  return `<div class="cartao-compra"><header><div>${chip(c.pessoa, c.pessoa_cor)} <strong>${esc(c.loja || "Sem loja")}</strong> <span class="mudo">· ${dataBR(c.data)} · ${c.n} item(ns)</span></div>
      <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap"><strong>${brl(c.total)}</strong>
        ${c.lancamento_id ? `<span class="etiqueta verde" title="Faz parte de um lançamento das finanças de ${esc(c.pessoa)}">nas finanças de ${esc(c.pessoa)}</span>`
          : `<button class="btn pequeno" data-ligar='${esc(JSON.stringify(alvo))}'>Ligar às finanças</button>`}</div></header>
    <div class="tabela-wrap" style="border:0;border-radius:0 0 var(--raio) var(--raio)"><table class="compacta" style="min-width:560px"><tbody>
    ${c.itens.map((i) => `<tr data-item="${i.id}"><td style="padding:6px 10px"><strong>${esc(i.produto)}</strong>${i.nome_original && i.nome_original !== i.produto ? `<div class="pequeno mudo">${esc(i.nome_original)}</div>` : ""}</td>
      <td class="mudo pequeno">${esc(i.categoria)}</td><td class="num">${esc(String(i.qtd).replace(".", ","))} ${esc(i.unidade)}</td>
      <td class="num mudo">${i.preco_unit ? `${brl(i.preco_unit)}/${esc(i.unidade)}` : ""}</td><td class="num"><strong>${brl(i.valor)}</strong></td>
      <td style="white-space:nowrap;width:76px"><button class="btn pequeno icone" data-editar-item="${i.id}" aria-label="Editar ${esc(i.produto)}">${icone("editar")}</button>
        <button class="btn pequeno icone" data-del-item="${i.id}" aria-label="Remover ${esc(i.produto)}">${icone("lixo")}</button></td></tr>`).join("")}
    </tbody></table></div></div>`;
}

function formItem(item) {
  formulario({
    titulo: `Editar ${item.produto}`,
    valores: { ...item },
    campos: [
      { nome: "data", rotulo: "Data (AAAA-MM-DD)", tipo: "texto", grupo: "a" },
      { nome: "loja", rotulo: "Loja", tipo: "texto", grupo: "a" },
      { nome: "qtd", rotulo: "Quantidade", tipo: "numero", grupo: "b" },
      { nome: "unidade", rotulo: "Unidade", tipo: "select", opcoes: UNIDADES, grupo: "b" },
      { nome: "valor", rotulo: "Valor (R$)", tipo: "dinheiro", grupo: "b" },
      { nome: "marca", rotulo: "Marca", tipo: "texto", grupo: "c" },
      { nome: "tamanho", rotulo: "Tamanho", tipo: "texto", grupo: "c" },
      { nome: "pessoa_id", rotulo: "Quem pagou", tipo: "select", opcoes: pagadores().map((p) => [p.id, p.nome]), dica: "Só pode mudar enquanto o item não estiver ligado a um lançamento." },
    ],
    onSalvar: async (v) => {
      await api("PUT", `/api/mercado/itens/${item.id}`, { ...v, pessoa_id: Number(v.pessoa_id) });
      aviso("Item atualizado.");
      await carregar();
    },
  });
}

// --------------------------------------------------------------- projeção
function projecao() {
  const p = dProj;
  const orc = p.orcamento;
  const folga = p.folga_orcamento;
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(180px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Gasto até agora</div><div class="v">${brl(p.gasto_atual)}</div><div class="p">dia ${p.dias_decorridos} de ${p.dias_do_ciclo} do ciclo</div></div>
      <div style="--cor:var(--des)"><div class="l">Deve fechar em</div><div class="v">${brl(p.fechamento_esperado)}</div><div class="p">ritmo atual e média dos ciclos anteriores (${brl(p.media_ciclos_anteriores)})</div></div>
      <div style="--cor:var(--poup)"><div class="l">Próximo ciclo</div><div class="v">${brl(p.proximo_ciclo_tendencia)}</div><div class="p">tendência · média dos últimos 3: ${brl(p.proximo_ciclo_media_3)}</div></div>
      <div style="--cor:${folga !== null && folga < 0 ? "var(--vermelho)" : "var(--nec)"}"><div class="l">${folga !== null && folga < 0 ? "Passa do orçamento em" : "Folga no orçamento"}</div><div class="v">${orc > 0 ? brl(Math.abs(folga)) : "—"}</div><div class="p">${orc > 0 ? `orçamento ${brl(orc)}` : "defina o orçamento em Ciclo e categorias"}</div></div></div>
    <section class="secao"><div class="painel"><h3>Últimos 6 ciclos</h3>${colunas(p.historico.map((h) => MESES_ABREV[h.mes - 1]), [{ nome: "Gasto em mercado", cor: "var(--des)", valores: p.historico.map((h) => h.total) }])}</div></section>
    <section class="secao"><div class="painel"><h3>Como a casa deve se dividir</h3>
      <div class="tabela-wrap" style="border:0"><table class="compacta" style="min-width:560px"><thead><tr><th>Pessoa</th><th class="num">Gasto até agora</th><th class="num">Parte nos ciclos anteriores</th><th class="num">Fecha em (previsto)</th><th class="num">Próximo ciclo (previsto)</th></tr></thead><tbody>
      ${p.por_pessoa.map((x) => `<tr><td style="padding:8px">${chip(x.nome, x.cor)}</td><td class="num">${brl(x.gasto_atual)}</td><td class="num">${pct(x.parte_historica_pct, 0)}</td><td class="num"><strong>${brl(x.previsto_fechamento)}</strong></td><td class="num">${brl(x.previsto_proximo)}</td></tr>`).join("")}</tbody></table></div>
      <p class="pequeno mudo" style="margin-top:8px">A divisão prevista segue quanto cada pessoa pagou nos ciclos anteriores. Os pagamentos são individuais; a projeção é da casa.</p></div></section>
    <section class="secao"><div class="painel"><h3>Lista de compras da casa</h3><p>${p.lista_itens} item(ns) para comprar, custo estimado de <strong>${brl(p.lista_estimado)}</strong>. <a href="#" data-ir-lista>Abrir a lista</a></p></div></section>
    <p class="pequeno mudo">${esc(p.nota)}</p>`;
}

// ------------------------------------------------------------------ resumo
function resumo() {
  const m = dMes, y = dAno;
  return `
    <div class="grade c2">
      <section class="painel"><h3>Por categoria neste ciclo</h3>
        ${barrasH(m.por_categoria.map((c, i) => ({ rotulo: `${c.emoji ? c.emoji + " " : ""}${c.nome}`, valor: c.valor, cor: COR[i % COR.length] })))}</section>
      <section class="painel"><h3>Por loja neste ciclo</h3>
        ${barrasH(m.por_loja.map((c, i) => ({ rotulo: c.nome || "Sem loja", valor: c.valor, cor: COR[(i + 3) % COR.length] })))}</section></div>
    ${m.fora_do_mercado.length ? `<div class="painel secao"><h3>O que não é comida</h3>
      <p class="pequeno mudo" style="margin-bottom:10px">Itens de categorias como saúde, beleza e pet que passam pelo caixa do mercado. Somam ao lançamento de Mercado, mas você pode olhar cada um à parte.</p>
      <dl class="kv">${m.fora_do_mercado.map((f) => `<dt>${esc(f.categoria)}</dt><dd>${brl(f.valor)}</dd>`).join("")}</dl></div>` : ""}
    <section class="secao"><header><div><h2>${ano}: ciclo a ciclo</h2><p class="sub">Total do ano: ${brl(y.total)}</p></div></header>
      <div class="painel">${colunas(MESES_ABREV, S.pessoas.length > 1 && !filtro
        ? S.pessoas.map((p) => ({ nome: p.nome, cor: p.cor, valores: y.meses.map((x) => x.por_pessoa[String(p.id)] || 0) }))
        : [{ nome: "Gasto em mercado", cor: "var(--des)", valores: y.meses.map((x) => x.total) }])}</div></section>
    <div class="grade c2 secao">
      <section class="painel"><h3>Mais gastos no ano (produtos)</h3>${barrasH(y.top_produtos.map((p) => ({ rotulo: p.nome, valor: p.valor })))}</section>
      <section class="painel"><h3>Por categoria no ano</h3>${barrasH(y.por_categoria.map((c, i) => ({ rotulo: c.nome, valor: c.valor, cor: COR[i % COR.length] })))}</section></div>
    ${y.por_pessoa.length > 1 ? `<section class="painel secao"><h3>Quem pagou no ano</h3>${barrasH(y.por_pessoa.map((p) => ({ rotulo: p.nome, valor: p.valor, cor: corPessoa(S.pessoas.find((x) => x.nome === p.nome)?.id) })))}</section>` : ""}`;
}

// ---------------------------------------------------------------- produtos
function telaProdutos() {
  return `<div class="barra-ferr"><label>Buscar produto<input id="q-prod" value="${esc(busca)}" placeholder="Ex.: leite" autocomplete="off"></label>
      <span class="pequeno mudo" style="margin-bottom:8px">${produtos.length} produto(s). O preço comparado é por unidade (kg, L, un), sempre na mesma unidade.</span>
      ${S.plano?.exportar_csv ? `<a class="btn" href="/api/mercado/export/itens?ano=${ano}&mes=${mes}${filtro ? `&pessoa=${filtro}` : ""}" download>Exportar ciclo (CSV)</a>` : ""}</div>
    ${produtos.length ? `<div class="tabela-wrap rolagem-y" style="max-height:640px"><table class="compacta" style="min-width:860px"><thead><tr><th>Produto</th><th>Categoria</th><th class="num">Compras</th><th class="num">Último preço</th><th class="num">Menor preço</th><th>Onde</th><th class="num">Média</th><th></th></tr></thead><tbody>
      ${produtos.map((p) => `<tr><td style="padding:6px 10px"><strong>${esc(p.nome)}</strong></td><td class="mudo pequeno">${esc(p.categoria)}</td><td class="num">${p.n}</td>
        <td class="num">${p.ultimo_preco ? `${brl(p.ultimo_preco)}<span class="mudo pequeno">/${esc(p.unidade_preco)}</span>` : "—"}</td>
        <td class="num"><strong>${p.menor_preco ? brl(p.menor_preco) : "—"}</strong></td><td class="pequeno">${esc(p.menor_loja || "")}${p.menor_data ? `<div class="mudo">${dataBR(p.menor_data)}</div>` : ""}</td>
        <td class="num mudo">${p.media_preco ? brl(p.media_preco) : "—"}</td>
        <td><button class="btn pequeno" data-prod="${p.id}">Detalhes</button></td></tr>`).join("")}</tbody></table></div>`
      : `<div class="painel vazio"><strong>Nenhum produto${busca ? " com esse nome" : " ainda"}</strong>Eles aparecem conforme você registra compras.</div>`}`;
}

async function abrirProduto(id) {
  const h = await api("GET", `/api/mercado/produtos/${id}/historico`);
  const p = produtos.find((x) => x.id === id) || h.produto;
  const dlg = $("#dialogo");
  dlg.classList.add("larga");
  dlg.innerHTML = `<form class="dlg" method="dialog"><div><h2>${esc(h.produto.nome)}</h2><p class="mudo" style="margin-top:4px">${esc(h.produto.categoria)} · ${h.itens.length} compra(s)</p></div>
    ${(p.lojas || []).length ? `<div><h3 style="margin-bottom:6px">Menor preço por loja</h3>${barrasH(p.lojas.map((l) => ({ rotulo: l.loja || "Sem loja", valor: l.menor })), { formatar: (v) => `${brl(v)}/${esc(p.unidade_preco || p.unidade)}` })}</div>` : ""}
    <div class="tabela-wrap" style="max-height:260px;overflow:auto"><table style="min-width:560px"><thead><tr><th>Data</th><th>Loja</th><th>Pagou</th><th class="num">Qtd.</th><th class="num">Preço un.</th><th class="num">Valor</th></tr></thead><tbody>
      ${h.itens.map((i) => `<tr><td style="padding:6px 8px">${dataBR(i.data)}</td><td>${esc(i.loja || "")}</td><td>${esc(i.pessoa || "")}</td><td class="num">${esc(String(i.qtd).replace(".", ","))} ${esc(i.unidade)}</td><td class="num">${i.preco_unit ? brl(i.preco_unit) : "—"}</td><td class="num">${brl(i.valor)}</td></tr>`).join("")}</tbody></table></div>
    ${h.nomes_usados.length > 1 ? `<p class="pequeno mudo">Nomes na nota: ${h.nomes_usados.map((n) => esc(n.nome)).join(" · ")}</p>` : ""}
    <div class="faixa atencao" id="erro-dlg" hidden></div>
    <div class="acoes-dlg"><button type="button" class="btn perigo" id="pd-del" style="margin-right:auto">Excluir</button><button type="button" class="btn" id="pd-uni">Unir com outro…</button><button type="button" class="btn" id="pd-edit">Editar</button><button type="button" class="btn primario" id="pd-fechar">Fechar</button></div></form>`;
  $("#pd-fechar", dlg).onclick = () => dlg.close();
  $("#pd-edit", dlg).onclick = () => { dlg.close(); formProduto(h.produto); };
  $("#pd-uni", dlg).onclick = () => { dlg.close(); formUnir(h.produto); };
  $("#pd-del", dlg).onclick = async () => {
    try { await api("DELETE", `/api/mercado/produtos/${id}`); dlg.close(); aviso("Produto excluído."); await carregar(); }
    catch (e) { const er = $("#erro-dlg", dlg); er.hidden = false; er.textContent = e.message; }
  };
  dlg.showModal();
}

async function formProduto(prod) {
  const cs = await api("GET", "/api/mercado/categorias");
  formulario({
    titulo: "Editar produto",
    valores: prod,
    campos: [
      { nome: "nome", rotulo: "Nome do produto", tipo: "texto", obrigatorio: true },
      { nome: "categoria", rotulo: "Categoria", tipo: "select", opcoes: cs.map((c) => [c.nome, `${c.emoji ? c.emoji + " " : ""}${c.nome}`]), grupo: "a" },
      { nome: "unidade", rotulo: "Unidade padrão", tipo: "select", opcoes: UNIDADES, grupo: "a" },
    ],
    onSalvar: async (v) => { await api("PUT", `/api/mercado/produtos/${prod.id}`, v); aviso("Produto atualizado."); await carregar(); },
  });
}

async function formUnir(prod) {
  const todos = await api("GET", "/api/mercado/produtos");
  formulario({
    titulo: `Unir “${prod.nome}” com outro produto`,
    descricao: "Todas as compras deste produto passam para o produto escolhido, e este é removido. Use quando o mesmo item foi cadastrado com dois nomes.",
    campos: [{ nome: "para", rotulo: "Manter este produto", tipo: "select", opcoes: todos.filter((p) => p.id !== prod.id).map((p) => [p.id, `${p.nome} (${p.categoria})`]) }],
    salvar: "Unir",
    onSalvar: async (v) => { await api("POST", "/api/mercado/produtos/unificar", { de: prod.id, para: Number(v.para) }); aviso("Produtos unidos."); await carregar(); },
  });
}

// ------------------------------------------------------------------- lista
function telaLista() {
  const l = lista;
  return `<div class="painel" style="margin-bottom:16px"><p class="pequeno mudo">Esta lista é <strong>da casa</strong>: todas as pessoas veem e editam a mesma. Ela parte do que foi comprado no ciclo de <strong>${MESES[mes - 1]} de ${ano}</strong> (mude o período acima), tira o que já há em casa e usa o menor preço do histórico para estimar o custo.</p></div>
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(170px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Itens a comprar</div><div class="v">${l.n_comprar}</div></div>
      <div style="--cor:var(--des)"><div class="l">Custo estimado</div><div class="v">${brl(l.estimado)}</div></div>
      <div style="--cor:var(--poup)"><div class="l">Orçamento</div><div class="v">${l.orcamento > 0 ? brl(l.orcamento) : "—"}</div></div>
      <div style="--cor:${l.saldo < 0 ? "var(--vermelho)" : "var(--nec)"}"><div class="l">${l.saldo < 0 ? "Passa do orçamento" : "Sobra"}</div><div class="v">${l.orcamento > 0 ? brl(Math.abs(l.saldo)) : "—"}</div></div></div>
    <div style="display:flex;gap:10px;margin:14px 0"><button class="btn" id="l-limpar">Limpar ajustes</button><button class="btn" id="l-copiar">Copiar lista</button></div>
    ${l.linhas.length ? `<div class="tabela-wrap rolagem-y" style="max-height:640px"><table class="compacta" style="min-width:820px"><thead><tr><th style="width:44px">Incluir</th><th>Produto</th><th class="num">Quantidade</th><th class="num">Em casa</th><th class="num">Comprar</th><th>Onde (mais barato)</th><th class="num">Estimado</th></tr></thead><tbody>
      ${l.linhas.map((x) => `<tr data-lprod="${x.produto_id}" class="${x.comprar > 0 ? "" : "nao-pago"}"><td style="text-align:center"><input type="checkbox" class="chk" data-lcampo="incluir" ${x.incluir ? "checked" : ""} aria-label="Incluir ${esc(x.produto)}"></td>
        <td style="padding:6px 8px"><strong>${esc(x.produto)}</strong><div class="pequeno mudo">${esc(x.categoria)}</div></td>
        <td><input type="text" inputmode="decimal" class="num" data-lcampo="qtd" value="${x.qtd === null ? "" : esc(String(x.qtd).replace(".", ","))}" aria-label="Quantidade de ${esc(x.produto)}"></td>
        <td><input type="text" inputmode="decimal" class="num" data-lcampo="estoque" value="${x.estoque === null ? "" : esc(String(x.estoque).replace(".", ","))}" placeholder="0" aria-label="Em casa: ${esc(x.produto)}"></td>
        <td class="num"><strong>${esc(String(x.comprar).replace(".", ","))}</strong> <span class="mudo pequeno">${esc(x.unidade)}</span></td>
        <td class="pequeno">${esc(x.loja || "—")}${x.preco_unit ? `<div class="mudo">${brl(x.preco_unit)}/${esc(x.unidade)}</div>` : ""}</td>
        <td class="num">${x.estimado ? brl(x.estimado) : "—"}</td></tr>`).join("")}</tbody></table></div>`
      : `<div class="painel vazio"><strong>Nada para listar</strong>Registre compras primeiro: a lista nasce do seu histórico.</div>`}`;
}

// -------------------------------------------------------------------- config
function telaConfig() {
  const liberado = S.plano?.mercado_ciclo;
  const c = cfg;
  return `<form class="painel" id="form-ciclo"><h3>Ciclo do mercado</h3>
      <p class="pequeno mudo" style="margin:4px 0 12px">O “mês” do mercado pode começar em qualquer dia. Com início no dia 20, o ciclo de dezembro vai de 20/11 a 19/12. Com início no dia 1, vale o mês de calendário.</p>
      ${liberado ? "" : `<div class="faixa atencao" style="margin-bottom:12px">O ciclo personalizado faz parte dos planos Plus e Família. <a href="/conta">Ver planos</a></div>`}
      <div class="linha-campos">
        <div class="campo"><label for="ci-dia">Dia em que o ciclo começa</label><input id="ci-dia" type="number" min="1" max="28" value="${c.ciclo_dia_inicio}" ${liberado ? "" : "disabled"}><span class="dica">De 1 a 28.</span></div>
        <div class="campo"><label for="ci-nome">O ciclo recebe o nome do mês em que…</label><select id="ci-nome" ${liberado ? "" : "disabled"}><option value="1" ${c.ciclo_nome_pelo_fim ? "selected" : ""}>termina (20/11 a 19/12 = dezembro)</option><option value="0" ${c.ciclo_nome_pelo_fim ? "" : "selected"}>começa (20/11 a 19/12 = novembro)</option></select></div></div>
      <label style="display:flex;gap:8px;align-items:flex-start;margin:12px 0"><input type="checkbox" id="ci-lancar" ${c.lancar_no_ciclo ? "checked" : ""} ${liberado ? "" : "disabled"} style="margin-top:4px"><span>Lançar a compra no mês do ciclo nas finanças de quem pagou<span class="dica" style="display:block">Ex.: uma compra de 25/11, no ciclo de dezembro, entra no mês de dezembro do orçamento. Desligado, a compra entra no mês em que aconteceu.</span></span></label>
      <div class="barra-ferr" style="margin:0"><label>Orçamento de mercado da casa (R$ por ciclo)<input id="orc" inputmode="decimal" value="${num2(c.orcamento)}"></label><button class="btn primario" type="submit">Salvar</button></div>
      <p class="pequeno mudo" style="margin-top:8px">Ciclo atual: <strong>${esc(c.ciclo_atual.rotulo)}</strong>. O orçamento aparece no termômetro, na projeção e na lista de compras.</p></form>
    <section class="secao"><header><div><h2>Categorias de produtos</h2><p class="sub">Dentro do mercado você separa comida, limpeza, saúde, beleza… Categorias ligadas a uma categoria geral aparecem no relatório “O que não é comida”.</p></div>
      <button class="btn" id="b-cat">${icone("mais")}Categoria</button></header>
      <div class="tabela-wrap"><table style="min-width:520px"><thead><tr><th>Categoria</th><th>Categoria geral</th><th></th></tr></thead><tbody>
      ${cats.map((x) => `<tr><td style="padding:8px">${esc(x.emoji || "")} ${esc(x.nome)}</td><td class="mudo">${esc(x.categoria_nome || "—")}</td>
        <td style="width:90px"><button class="btn pequeno icone" data-cat="${x.id}" aria-label="Editar ${esc(x.nome)}">${icone("editar")}</button></td></tr>`).join("")}</tbody></table></div></section>
    <section class="secao"><header><div><h2>Quem divide o mercado</h2><p class="sub">Marque, em Configurações, quais pessoas da conta fazem compras do mercado.</p></div><a class="btn" href="#/config">Abrir Configurações</a></header></section>`;
}

function formCategoria(c = null) {
  formulario({
    titulo: c ? "Editar categoria" : "Nova categoria de produtos",
    valores: c || {},
    campos: [
      { nome: "nome", rotulo: "Nome", tipo: "texto", obrigatorio: true, grupo: "a" },
      { nome: "emoji", rotulo: "Emoji", tipo: "texto", grupo: "a" },
      { nome: "categoria_nome", rotulo: "Categoria geral (opcional)", tipo: "select", opcoes: [["", "— nenhuma —"], ...S.categorias.filter((x) => x.ativa).map((x) => [x.nome, x.nome])], dica: "Ex.: Saúde, Beleza, Pet. Aparece em “O que não é comida”." },
    ],
    onSalvar: async (v) => {
      if (c) await api("PUT", `/api/mercado/categorias/${c.id}`, v); else await api("POST", "/api/mercado/categorias", v);
      await carregar();
    },
    excluir: c ? async () => { await api("DELETE", `/api/mercado/categorias/${c.id}`); await carregar(); } : null,
  });
}

// ------------------------------------------------------------------ eventos
function ligarCorpo() {
  $("#q-prod", raiz)?.addEventListener("input", debounce((e) => {
    busca = e.target.value;
    tentar(async () => {
      produtos = await api("GET", `/api/mercado/produtos${busca ? `?busca=${encodeURIComponent(busca)}` : ""}`);
      const foco = e.target.selectionStart;
      $("#corpo", raiz).innerHTML = telaProdutos();
      const n = $("#q-prod", raiz); n.focus(); n.setSelectionRange(foco, foco);
      ligarCorpo();
    });
  }, 250));
  $("#l-limpar", raiz)?.addEventListener("click", () => tentar(async () => { await api("DELETE", "/api/mercado/lista"); await carregar(); }));
  $("#l-copiar", raiz)?.addEventListener("click", () => {
    const texto = lista.linhas.filter((x) => x.comprar > 0).map((x) => `- ${x.produto}: ${String(x.comprar).replace(".", ",")} ${x.unidade}${x.loja ? ` (${x.loja})` : ""}`).join("\n");
    navigator.clipboard?.writeText(texto).then(() => aviso("Lista copiada."), () => aviso("Não consegui copiar.", true));
  });
  $("#form-ciclo", raiz)?.addEventListener("submit", (e) => {
    e.preventDefault();
    tentar(async () => {
      const corpo = { orcamento: lerValor($("#orc", raiz).value) };
      if (S.plano?.mercado_ciclo) {
        corpo.ciclo_dia_inicio = Number($("#ci-dia", raiz).value);
        corpo.ciclo_nome_pelo_fim = Number($("#ci-nome", raiz).value);
        corpo.lancar_no_ciclo = $("#ci-lancar", raiz).checked ? 1 : 0;
      }
      await api("PUT", "/api/mercado/config", corpo);
      aviso("Configuração salva.");
      await carregar();
    });
  });
  $("#b-cat", raiz)?.addEventListener("click", () => formCategoria());
  raiz.querySelector("[data-ir-lista]")?.addEventListener("click", (e) => { e.preventDefault(); aba = "lista"; tentar(carregar); });
}
const debounce = (fn, ms) => { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };

async function onClick(e) {
  const b = e.target.closest("button");
  if (!b) return;
  if (b.dataset.ligar) return abrirLigar(JSON.parse(b.dataset.ligar), carregar);
  if (b.dataset.editarItem) {
    const item = dMes.compras.flatMap((c) => c.itens).find((i) => i.id === Number(b.dataset.editarItem));
    return formItem(item);
  }
  if (b.dataset.delItem) {
    if (!(await confirmar("Remover item?", "Se a compra estiver ligada a um lançamento, o valor dele é recalculado.", "Remover"))) return;
    await tentar(() => api("DELETE", `/api/mercado/itens/${b.dataset.delItem}`));
    return carregar();
  }
  if (b.dataset.prod) return abrirProduto(Number(b.dataset.prod));
  if (b.dataset.cat) return formCategoria(cats.find((c) => c.id === Number(b.dataset.cat)));
}

async function onChange(e) {
  const el = e.target, tr = el.closest("tr[data-lprod]");
  if (!tr || !el.dataset.lcampo) return;
  const campo = el.dataset.lcampo;
  const corpo = { [campo]: campo === "incluir" ? (el.checked ? 1 : 0) : (el.value === "" ? null : lerNumero(el.value)) };
  await tentar(() => api("PUT", `/api/mercado/lista/${tr.dataset.lprod}`, corpo));
  lista = await api("GET", `/api/mercado/lista/${ano}/${mes}`);
  pintar();
}
