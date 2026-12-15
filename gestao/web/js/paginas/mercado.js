// Mercado: compras com itens, resumo por categoria e loja, comparação de preços e lista de compras.
import { $, MESES, MESES_ABREV, aviso, brl, confirmar, dataBR, esc, formulario, icone, num2, pct, lerNumero, lerValor, api, tentar } from "../util.js";
import { S, apiP } from "../estado.js";
import { barrasH, colunas, termometro } from "../graficos.js";
import { abrirCompra, abrirLigar, UNIDADES } from "../mercado_forms.js";

const ABAS = [["compras", "Compras"], ["resumo", "Resumo"], ["produtos", "Produtos e preços"], ["lista", "Lista de compras"], ["config", "Categorias e dados"]];
let raiz, ano, mes, aba = "compras", busca = "", dMes = null, dAno = null, produtos = null, lista = null, cats = null, pessoaAnterior = null;

export async function render(el, params) {
  raiz = el; ano = params.ano; mes = params.mes;
  if (pessoaAnterior !== S.pid) { pessoaAnterior = S.pid; busca = ""; aba = "compras"; }
  await carregar();
}

async function carregar() {
  if (aba === "compras" || aba === "resumo") dMes = await apiP("GET", `mercado/mes/${ano}/${mes}`);
  if (aba === "resumo") dAno = await apiP("GET", `mercado/ano/${ano}`);
  if (aba === "produtos") produtos = await apiP("GET", `mercado/produtos${busca ? `?q=${encodeURIComponent(busca)}` : ""}`);
  if (aba === "lista") lista = await apiP("GET", `mercado/lista?ano=${ano}&mes=${mes}`);
  if (aba === "config") cats = await apiP("GET", "mercado_categorias");
  pintar();
}

const nomePessoa = () => S.pessoas.find((p) => p.id === S.pid)?.nome || "";
const irMes = (delta) => {
  let m = mes + delta, a = ano;
  if (m < 1) { m = 12; a--; } else if (m > 12) { m = 1; a++; }
  location.hash = `#/mercado/${a}/${m}`;
};

function pintar() {
  const comMes = aba === "compras" || aba === "resumo" || aba === "lista";
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Mercado</h1><p class="sub">${esc(nomePessoa())} · o que entra no carrinho, onde é mais barato e quanto sobra do orçamento</p></div>
      <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
        ${comMes ? `<div class="periodo"><button class="btn icone" id="mm-ant" aria-label="Mês anterior">${icone("esq")}</button><span class="atual">${MESES[mes - 1]} ${ano}</span>
          <button class="btn icone" id="mm-prox" aria-label="Próximo mês">${icone("dir")}</button></div>` : ""}
        <button class="btn primario" id="nova-compra">${icone("mais")}Nova compra</button></div></header>
    <nav class="abas" aria-label="Seções do mercado">${ABAS.map(([k, r]) => `<button data-aba="${k}" aria-pressed="${k === aba}">${r}</button>`).join("")}</nav>
    <div id="corpo">${{ compras, resumo, produtos: telaProdutos, lista: telaLista, config: telaConfig }[aba]()}</div>`;
  $("#mm-ant", raiz)?.addEventListener("click", () => irMes(-1));
  $("#mm-prox", raiz)?.addEventListener("click", () => irMes(1));
  $("#nova-compra", raiz).onclick = () => abrirCompra({ aoSalvar: carregar });
  raiz.onclick = onClick;
  raiz.onchange = onChange;
  raiz.querySelectorAll("[data-aba]").forEach((b) => b.addEventListener("click", () => { aba = b.dataset.aba; tentar(carregar); }));
  ligarCorpo();
}

// ----------------------------------------------------------------- compras
function compras() {
  const m = dMes;
  const usoOrc = m.orcamento > 0 ? m.uso_orcamento : null;
  const dif = m.itens_sem_lancamento;
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(170px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Gasto em ${MESES[mes - 1]}</div><div class="v">${brl(m.total)}</div><div class="p">${m.mes_anterior ? `mês anterior: ${brl(m.mes_anterior)}` : "sem mês anterior para comparar"}</div></div>
      <div style="--cor:var(--des)"><div class="l">Idas ao mercado</div><div class="v">${m.n_compras}</div><div class="p">${m.n_itens} itens · ticket médio ${brl(m.ticket_medio)}</div></div>
      <div style="--cor:var(--poup)"><div class="l">Orçamento</div><div class="v">${m.orcamento > 0 ? brl(m.orcamento) : "não definido"}</div><div class="p">${usoOrc !== null ? `${pct(usoOrc, 0)} usado` : "defina em Categorias e dados"}</div></div>
      <div style="--cor:var(--nec)"><div class="l">Lançado no painel</div><div class="v">${brl(m.lancado_no_painel)}</div><div class="p">${dif > 0 ? `${brl(dif)} ainda não ligados` : "tudo ligado ao painel"}</div></div>
    </div>
    ${usoOrc !== null ? `<div class="painel" style="margin-top:14px">${termometro(usoOrc)}<p class="pequeno mudo">Uso do orçamento de mercado do mês.</p></div>` : ""}
    ${dif > 0 ? `<div class="faixa atencao" style="margin-top:14px">${brl(dif)} em compras deste mês estão só aqui e não entram nas contas do painel. Use <strong>Ligar ao painel</strong> em cada compra para somar ao lançamento de Mercado.</div>` : ""}
    <div class="secao">${m.compras.length ? m.compras.map(cartaoCompra).join("") : `<div class="painel vazio"><strong>Nenhuma compra em ${MESES[mes - 1]}</strong>Registre uma ida ao mercado com os itens da nota. Os produtos ficam guardados e você passa a comparar preços entre lojas.</div>`}</div>`;
}

function cartaoCompra(c) {
  return `<div class="cartao-compra"><header><div><strong>${esc(c.loja || "Sem loja")}</strong> <span class="mudo">· ${dataBR(c.data)} · ${c.n} item(ns)</span></div>
      <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap"><strong>${brl(c.total)}</strong>
        ${c.lancamento_id ? `<span class="etiqueta verde" title="Faz parte de um lançamento do painel">no painel</span>`
          : `<button class="btn pequeno" data-ligar='${esc(JSON.stringify({ data: c.data, loja: c.loja, total: c.total, n: c.n }))}'>Ligar ao painel</button>`}</div></header>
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
    valores: { ...item, data: item.data },
    campos: [
      { nome: "data", rotulo: "Data (AAAA-MM-DD)", tipo: "texto", grupo: "a" },
      { nome: "loja", rotulo: "Loja", tipo: "texto", grupo: "a" },
      { nome: "qtd", rotulo: "Quantidade", tipo: "numero", grupo: "b" },
      { nome: "unidade", rotulo: "Unidade", tipo: "select", opcoes: UNIDADES, grupo: "b" },
      { nome: "valor", rotulo: "Valor (R$)", tipo: "dinheiro", grupo: "b" },
      { nome: "marca", rotulo: "Marca", tipo: "texto", grupo: "c" },
      { nome: "tamanho", rotulo: "Tamanho", tipo: "texto", grupo: "c" },
    ],
    onSalvar: async (v) => {
      await apiP("PUT", `mercado/itens/${item.id}`, v);
      aviso("Item atualizado.");
      await carregar();
    },
  });
}

// ------------------------------------------------------------------ resumo
function resumo() {
  const m = dMes, y = dAno;
  const cor = ["#2b3fd0", "#0fa3a3", "#c2417c", "#d9822b", "#6a4fd1", "#1f9d63", "#d4a017", "#4a6fa5", "#a05a2c", "#7a8b99", "#b34747", "#2e8b6e"];
  return `
    <div class="grade c2">
      <section class="painel"><h3>Por categoria em ${MESES[mes - 1]}</h3>
        ${barrasH(m.por_categoria.map((c, i) => ({ rotulo: `${c.emoji ? c.emoji + " " : ""}${c.nome}`, valor: c.valor, cor: cor[i % cor.length] })))}</section>
      <section class="painel"><h3>Por loja em ${MESES[mes - 1]}</h3>
        ${barrasH(m.por_loja.map((c, i) => ({ rotulo: c.nome || "Sem loja", valor: c.valor, cor: cor[(i + 3) % cor.length] })))}</section></div>
    ${m.fora_do_mercado.length ? `<div class="painel secao"><h3>O que não é comida</h3>
      <p class="pequeno mudo" style="margin-bottom:10px">Itens de categorias como saúde, beleza e pet que passam pelo caixa do mercado. Somam ao lançamento de Mercado, mas você pode olhar cada um à parte.</p>
      <dl class="kv">${m.fora_do_mercado.map((f) => `<dt>${esc(f.categoria)}</dt><dd>${brl(f.valor)}</dd>`).join("")}</dl></div>` : ""}
    <section class="secao"><header><div><h2>${ano}: mês a mês</h2><p class="sub">Total do ano: ${brl(y.total)}</p></div></header>
      <div class="painel">${colunas(MESES_ABREV, [{ nome: "Gasto em mercado", cor: "var(--des)", valores: y.meses.map((x) => x.total) }])}</div></section>
    <div class="grade c2 secao">
      <section class="painel"><h3>Mais gastos no ano (produtos)</h3>${barrasH(y.top_produtos.map((p) => ({ rotulo: p.nome, valor: p.valor })))}</section>
      <section class="painel"><h3>Por categoria no ano</h3>${barrasH(y.por_categoria.map((c, i) => ({ rotulo: c.nome, valor: c.valor, cor: cor[i % cor.length] })))}</section></div>`;
}

// ---------------------------------------------------------------- produtos
function telaProdutos() {
  return `<div class="barra-ferr"><label>Buscar produto<input id="q-prod" value="${esc(busca)}" placeholder="Ex.: leite" autocomplete="off"></label>
      <span class="pequeno mudo" style="margin-bottom:8px">${produtos.length} produto(s). O preço comparado é por unidade (kg, L, un), sempre na mesma unidade.</span></div>
    ${produtos.length ? `<div class="tabela-wrap rolagem-y" style="max-height:640px"><table class="compacta" style="min-width:860px"><thead><tr><th>Produto</th><th>Categoria</th><th class="num">Compras</th><th class="num">Último preço</th><th class="num">Menor preço</th><th>Onde</th><th class="num">Média</th><th></th></tr></thead><tbody>
      ${produtos.map((p) => `<tr><td style="padding:6px 10px"><strong>${esc(p.nome)}</strong></td><td class="mudo pequeno">${esc(p.categoria)}</td><td class="num">${p.n}</td>
        <td class="num">${p.ultimo_preco ? `${brl(p.ultimo_preco)}<span class="mudo pequeno">/${esc(p.unidade_preco)}</span>` : "—"}</td>
        <td class="num"><strong>${p.menor_preco ? brl(p.menor_preco) : "—"}</strong></td><td class="pequeno">${esc(p.menor_loja || "")}${p.menor_data ? `<div class="mudo">${dataBR(p.menor_data)}</div>` : ""}</td>
        <td class="num mudo">${p.media_preco ? brl(p.media_preco) : "—"}</td>
        <td><button class="btn pequeno" data-prod="${p.id}">Detalhes</button></td></tr>`).join("")}</tbody></table></div>`
      : `<div class="painel vazio"><strong>Nenhum produto${busca ? " com esse nome" : " ainda"}</strong>Eles aparecem conforme você registra compras.</div>`}`;
}

async function abrirProduto(id) {
  const h = await apiP("GET", `mercado/produtos/${id}/historico`);
  const p = produtos.find((x) => x.id === id) || h.produto;
  const dlg = $("#dialogo");
  dlg.classList.add("larga");
  dlg.innerHTML = `<form class="dlg" method="dialog"><div><h2>${esc(h.produto.nome)}</h2><p class="mudo" style="margin-top:4px">${esc(h.produto.categoria)} · ${h.itens.length} compra(s)</p></div>
    ${(p.lojas || []).length ? `<div><h3 style="margin-bottom:6px">Menor preço por loja</h3>${barrasH(p.lojas.map((l) => ({ rotulo: l.loja || "Sem loja", valor: l.menor })), { formatar: (v) => `${brl(v)}/${esc(p.unidade_preco || p.unidade)}` })}</div>` : ""}
    <div class="tabela-wrap" style="max-height:260px;overflow:auto"><table style="min-width:520px"><thead><tr><th>Data</th><th>Loja</th><th class="num">Qtd.</th><th class="num">Preço un.</th><th class="num">Valor</th></tr></thead><tbody>
      ${h.itens.map((i) => `<tr><td style="padding:6px 8px">${dataBR(i.data)}</td><td>${esc(i.loja || "")}</td><td class="num">${esc(String(i.qtd).replace(".", ","))} ${esc(i.unidade)}</td><td class="num">${i.preco_unit ? brl(i.preco_unit) : "—"}</td><td class="num">${brl(i.valor)}</td></tr>`).join("")}</tbody></table></div>
    ${h.nomes_usados.length > 1 ? `<p class="pequeno mudo">Nomes na nota: ${h.nomes_usados.map((n) => esc(n.nome)).join(" · ")}</p>` : ""}
    <div class="faixa atencao" id="erro-dlg" hidden></div>
    <div class="acoes-dlg"><button type="button" class="btn perigo" id="pd-del" style="margin-right:auto">Excluir</button><button type="button" class="btn" id="pd-uni">Unir com outro…</button><button type="button" class="btn" id="pd-edit">Editar</button><button type="button" class="btn primario" id="pd-fechar">Fechar</button></div></form>`;
  $("#pd-fechar", dlg).onclick = () => dlg.close();
  $("#pd-edit", dlg).onclick = () => { dlg.close(); formProduto(h.produto); };
  $("#pd-uni", dlg).onclick = () => { dlg.close(); formUnir(h.produto); };
  $("#pd-del", dlg).onclick = async () => {
    try { await apiP("DELETE", `mercado/produtos/${id}`); dlg.close(); aviso("Produto excluído."); await carregar(); }
    catch (e) { const er = $("#erro-dlg", dlg); er.hidden = false; er.textContent = e.message; }
  };
  dlg.showModal();
}

async function formProduto(prod) {
  const cs = await apiP("GET", "mercado_categorias");
  formulario({
    titulo: "Editar produto",
    valores: prod,
    campos: [
      { nome: "nome", rotulo: "Nome do produto", tipo: "texto", obrigatorio: true },
      { nome: "categoria", rotulo: "Categoria", tipo: "select", opcoes: cs.map((c) => [c.nome, `${c.emoji ? c.emoji + " " : ""}${c.nome}`]), grupo: "a" },
      { nome: "unidade", rotulo: "Unidade padrão", tipo: "select", opcoes: UNIDADES, grupo: "a" },
    ],
    onSalvar: async (v) => { await apiP("PUT", `mercado/produtos/${prod.id}`, v); aviso("Produto atualizado."); await carregar(); },
  });
}

async function formUnir(prod) {
  const todos = await apiP("GET", "mercado/produtos");
  formulario({
    titulo: `Unir “${prod.nome}” com outro produto`,
    descricao: "Todas as compras deste produto passam para o produto escolhido, e este é removido. Use quando o mesmo item foi cadastrado com dois nomes.",
    campos: [{ nome: "para", rotulo: "Manter este produto", tipo: "select", opcoes: todos.filter((p) => p.id !== prod.id).map((p) => [p.id, `${p.nome} (${p.categoria})`]) }],
    salvar: "Unir",
    onSalvar: async (v) => { await apiP("POST", "mercado/unificar", { de: prod.id, para: Number(v.para) }); aviso("Produtos unidos."); await carregar(); },
  });
}

// ------------------------------------------------------------------- lista
function telaLista() {
  const l = lista;
  return `<div class="painel" style="margin-bottom:16px"><p class="pequeno mudo">A lista parte do que você comprou em <strong>${MESES[mes - 1]} de ${ano}</strong> (mude o mês acima), tira o que já há em casa e usa o menor preço do histórico para estimar o custo. Marque produtos extras e ajuste as quantidades.</p></div>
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
  return `<form class="painel" id="form-orc"><h3>Orçamento mensal de mercado</h3>
      <div class="barra-ferr" style="margin:0"><label>Valor (R$)<input id="orc" inputmode="decimal" value="${num2(dMes?.orcamento ?? lista?.orcamento ?? 0)}"></label><button class="btn primario" type="submit">Salvar</button></div>
      <p class="pequeno mudo" style="margin-top:8px">Usado no termômetro da aba Compras e na lista de compras.</p></form>
    <section class="secao"><header><div><h2>Categorias de produtos</h2><p class="sub">Dentro do mercado você separa comida, limpeza, saúde, beleza… Categorias ligadas a uma categoria geral aparecem no relatório “O que não é comida”.</p></div>
      <button class="btn" id="b-cat">${icone("mais")}Categoria</button></header>
      <div class="tabela-wrap"><table style="min-width:520px"><thead><tr><th>Categoria</th><th>Categoria geral</th><th></th></tr></thead><tbody>
      ${cats.map((c) => `<tr><td style="padding:8px">${esc(c.emoji || "")} ${esc(c.nome)}</td><td class="mudo">${esc(S.categorias.find((x) => x.id === c.categoria_id)?.nome || "—")}</td>
        <td style="width:90px"><button class="btn pequeno icone" data-cat="${c.id}" aria-label="Editar ${esc(c.nome)}">${icone("editar")}</button></td></tr>`).join("")}</tbody></table></div></section>
    <section class="secao"><header><div><h2>Importar do controle-mercado</h2><p class="sub">Traz produtos, apelidos de nomes, compras e a lista do seu projeto controle-mercado.</p></div></header>
      <div class="painel"><div class="barra-ferr" style="margin:0"><label>Arquivo (.json ou .db)<input type="file" id="arq-mercado" accept=".json,.db,.sqlite"></label><button class="btn primario" id="b-import-mer">Importar</button></div>
        <div id="res-import-mer" style="margin-top:12px"></div>
        <p class="pequeno mudo" style="margin-top:10px">Use <code>dados_iniciais.json</code> ou o <code>mercado.db</code> do seu computador (dados mais recentes). Importar de novo não duplica compras já trazidas. Os itens entram sem lançamento: depois, em Compras, use “Ligar ao painel”.</p></div></section>`;
}

function formCategoria(c = null) {
  formulario({
    titulo: c ? "Editar categoria" : "Nova categoria de produtos",
    valores: c || {},
    campos: [
      { nome: "nome", rotulo: "Nome", tipo: "texto", obrigatorio: true, grupo: "a" },
      { nome: "emoji", rotulo: "Emoji", tipo: "texto", grupo: "a" },
      { nome: "categoria_id", rotulo: "Categoria geral (opcional)", tipo: "select", opcoes: [["", "— nenhuma —"], ...S.categorias.filter((x) => x.ativa).map((x) => [x.id, x.nome])], dica: "Ex.: Saúde, Beleza, Pet. Aparece em “O que não é comida”." },
    ],
    onSalvar: async (v) => {
      const corpo = { ...v, categoria_id: v.categoria_id ? Number(v.categoria_id) : null };
      if (c) await apiP("PUT", `mercado_categorias/${c.id}`, corpo); else await apiP("POST", "mercado_categorias", corpo);
      await carregar();
    },
    excluir: c ? async () => { await apiP("DELETE", `mercado_categorias/${c.id}`); await carregar(); } : null,
  });
}

// ------------------------------------------------------------------ eventos
function ligarCorpo() {
  $("#q-prod", raiz)?.addEventListener("input", debounce((e) => { busca = e.target.value; tentar(async () => { produtos = await apiP("GET", `mercado/produtos${busca ? `?q=${encodeURIComponent(busca)}` : ""}`); const foco = e.target.selectionStart; $("#corpo", raiz).innerHTML = telaProdutos(); const n = $("#q-prod", raiz); n.focus(); n.setSelectionRange(foco, foco); ligarCorpo(); }); }, 250));
  $("#l-limpar", raiz)?.addEventListener("click", () => tentar(async () => { await apiP("POST", "mercado/lista/limpar", {}); await carregar(); }));
  $("#l-copiar", raiz)?.addEventListener("click", () => {
    const texto = lista.linhas.filter((x) => x.comprar > 0).map((x) => `- ${x.produto}: ${String(x.comprar).replace(".", ",")} ${x.unidade}${x.loja ? ` (${x.loja})` : ""}`).join("\n");
    navigator.clipboard?.writeText(texto).then(() => aviso("Lista copiada."), () => aviso("Não consegui copiar.", true));
  });
  $("#form-orc", raiz)?.addEventListener("submit", (e) => { e.preventDefault(); tentar(async () => { await apiP("PUT", "mercado/config", { orcamento: lerValor($("#orc", raiz).value) }); dMes = null; aviso("Orçamento salvo."); await carregar(); }); });
  $("#b-cat", raiz)?.addEventListener("click", () => formCategoria());
  $("#b-import-mer", raiz)?.addEventListener("click", () => tentar(async () => {
    const arq = $("#arq-mercado", raiz).files[0];
    if (!arq) throw new Error("Escolha o arquivo primeiro.");
    const r = await api("POST", `/api/p/${S.pid}/mercado/importar`, await arq.arrayBuffer());
    $("#res-import-mer", raiz).innerHTML = `<div class="faixa ok">Importado: ${r.itens} compra(s) de itens (${brl(r.total)}), ${r.produtos_novos} produto(s) novo(s)${r.itens_repetidos ? `, ${r.itens_repetidos} já existiam` : ""}.</div>${r.aviso ? `<div class="faixa atencao" style="margin-top:8px">${esc(r.aviso)}</div>` : ""}`;
  }));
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
    await tentar(() => apiP("DELETE", `mercado/itens/${b.dataset.delItem}`));
    return carregar();
  }
  if (b.dataset.prod) return abrirProduto(Number(b.dataset.prod));
  if (b.dataset.cat) return formCategoria(cats.find((c) => c.id === Number(b.dataset.cat)));
}

async function onChange(e) {
  const el = e.target, tr = el.closest("tr[data-lprod]");
  if (!tr || !el.dataset.lcampo) return;
  const campo = el.dataset.lcampo;
  const corpo = { [campo]: campo === "incluir" ? el.checked : (el.value === "" ? null : lerNumero(el.value)) };
  await tentar(() => apiP("PUT", `mercado/lista/${tr.dataset.lprod}`, corpo));
  lista = await apiP("GET", `mercado/lista?ano=${ano}&mes=${mes}`);
  pintar();
}
