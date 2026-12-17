// Investimentos: carteira por classe, rebalanceamento com aporte, operações, projeções e premissas.
import { $, aviso, brl, confirmar, dataBR, esc, fmtQtd, formulario, icone, api, lerNumero, lerValor, num2, pct, tentar } from "../util.js";
import { S, apiP } from "../estado.js";
import { area, faixaEmpilhada, linhas } from "../graficos.js";
import * as novas from "./invest_novas.js";

const ABAS = [["geral", "Visão geral"], ["rebalancear", "Rebalancear"], ["ativos", "Ativos"], ["ops", "Operações"],
  ["posicoes", "Posições"], ["imposto", "Imposto (DARF)"], ["proventos", "Proventos"], ["comparar", "CDI e Ibovespa"],
  ["projecoes", "Projeções"], ["premissas", "Premissas e dados"]];
const NOVAS = ["imposto", "proventos", "comparar", "posicoes"];
// abas que funcionam só com o diário de operações, mesmo sem nenhum ativo cadastrado
const DA_OPERACAO = ["ops", "posicoes", "imposto", "proventos", "premissas"];
const STATUS = [["carteira", "Na carteira"], ["observar", "Observar"], ["sair", "Sair"], ["descartada", "Descartada"]];
const NIVEL = { aviso: "atencao", info: "info", erro: "falta" };
const HORIZONTES = [1, 3, 5, 10, 15, 20, 30];

let raiz, aba = "geral", d = null, aporteTexto = "", filtroStatus = "carteira";
let extra = {}, proj = null, projParams = { anos: 30, aporte: null }, mc = null, evol = null, impostos = null, ops = null, anoImp = null;

let pessoaAnterior = null;

export async function render(el, params) {
  raiz = el;
  if (pessoaAnterior !== S.pid) {
    pessoaAnterior = S.pid;
    aporteTexto = ""; proj = null; mc = null; evol = null; impostos = null; ops = null; filtroStatus = "carteira";
    projParams = { anos: 30, aporte: null };
  }
  aba = ABAS.some(([k]) => k === params.aba) ? params.aba : "geral";
  anoImp = anoImp || S.hoje.getFullYear();
  await carregar();
}

async function carregar(aporte) {
  const q = aporte !== undefined && aporte !== null ? `?aporte=${encodeURIComponent(aporte)}` : "";
  d = await apiP("GET", `invest/resumo${q}`);
  if (!aporteTexto) aporteTexto = num2(d.config.aporte);
  if (aba === "projecoes") { await carregarProj(); }
  if (aba === "ops") { ops = await apiP("GET", "invest/ops"); impostos = await apiP("GET", `invest/impostos/${anoImp}`); }
  if (aba === "geral") evol = await apiP("GET", "invest/evolucao");
  if (NOVAS.includes(aba)) extra = await novas.carregarAba(aba, ctxNovas());
  pintar();
}

const ctxNovas = () => ({
  pid: S.pid, ano: anoImp, hoje: S.hoje, config: d.config, csv: !!S.plano?.exportar_csv, apiP, opcoesAtivos,
  recarregar: () => carregar(), mudarAno: (a) => { anoImp = a; return carregar(); },
});

const nomePessoa = () => S.pessoas.find((p) => p.id === S.pid)?.nome || "";
const sinal = (n) => (n > 0 ? "pos" : n < 0 ? "neg" : "");
const mais = (n, f = brl) => `${n > 0 ? "+" : ""}${f(n)}`;

function pintar() {
  const vazio = !d.classes.some((c) => c.ativos.length);
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Investimentos</h1><p class="sub">${esc(nomePessoa())} · carteira, rebalanceamento e projeções</p></div>
      <div style="display:flex;gap:10px;flex-wrap:wrap">
        <button class="btn" id="b-precos">Atualizar cotações</button>
        <button class="btn" id="b-op">${icone("mais")}Operação</button>
        <button class="btn primario" id="b-ativo">${icone("mais")}Ativo</button></div></header>
    <nav class="abas" aria-label="Seções de investimentos">${ABAS.map(([k, r]) =>
      `<a href="#/invest/${k}" ${k === aba ? 'aria-current="page"' : ""}>${r}</a>`).join("")}</nav>
    <div id="corpo">${vazio && !DA_OPERACAO.includes(aba) ? telaVazia() : { geral, rebalancear, ativos, ops: operacoes, projecoes, premissas,
      imposto: () => novas.imposto(extra, ctxNovas()), proventos: () => novas.proventos(extra, ctxNovas()),
      comparar: () => novas.comparar(extra, ctxNovas()), posicoes: () => novas.posicoes(extra, ctxNovas()) }[aba]()}</div>`;
  $("#b-precos", raiz).onclick = formPrecos;
  $("#b-op", raiz).onclick = () => formOp();
  $("#b-ativo", raiz).onclick = () => formAtivo();
  ligar();
  const ctx = ctxNovas();
  if (aba === "imposto" && !extra.bloqueado) novas.ligarImposto(raiz, ctx);
  if (aba === "proventos" && !extra.bloqueado) novas.ligarProventos(raiz, ctx);
  if (aba === "comparar" && !extra.bloqueado) novas.ligarComparar(raiz, ctx);
  if (aba === "posicoes") novas.ligarPosicoes(raiz, ctx);
}

function telaVazia() {
  return `<div class="painel vazio"><strong>Nenhum ativo cadastrado</strong>
    Cadastre seus ativos um a um, ou registre as operações (compras e vendas) e depois use <strong>Posições</strong> para reconstruir quantidade e preço médio. Se a corretora exporta um CSV, importe em Premissas e dados.
    <p style="margin-top:14px"><a class="btn primario" href="#/invest/premissas">Importar operações</a></p></div>`;
}

// ------------------------------------------------------------- visão geral
function geral() {
  const t = d.totais;
  const resultado = t.resultado !== null && t.cobertura_custo_pct > 0
    ? `<span class="${sinal(t.resultado)}">${mais(t.resultado)} (${pct(t.resultado_pct, 1)})</span>` : "sem preço médio";
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(170px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Patrimônio investido</div><div class="v">${brl(t.patrimonio)}</div><div class="p">${resultado}</div></div>
      <div style="--cor:var(--poup)"><div class="l">Renda estimada</div><div class="v">${brl(t.renda_estimada_mensal)}<small>/mês</small></div><div class="p">${t.dy_carteira ? `${pct(t.dy_carteira, 1)} ao ano sobre a carteira` : "informe proventos ou dividendos"}</div></div>
      <div style="--cor:var(--des)"><div class="l">Retorno esperado</div><div class="v">${pct(t.retorno_esperado, 1)}</div><div class="p">volatilidade ${pct(t.volatilidade, 0)} ao ano</div></div>
      <div style="--cor:var(--nec)"><div class="l">Caixa nas corretoras</div><div class="v">${brl(t.caixa_total)}</div><div class="p">${t.movimentos_pendentes ? `${brl(t.movimentos_pendentes)} em transferências pendentes` : "nenhuma transferência pendente"}</div></div>
      <div style="--cor:var(--renda)"><div class="l">Maior posição</div><div class="v">${esc(d.concentracao.maior?.ticker || "—")}</div><div class="p">${d.concentracao.maior ? `${pct(d.concentracao.maior.pct, 1)} do patrimônio` : ""}</div></div>
    </div>
    ${d.alertas.length ? `<section class="secao"><div class="painel alertas-compactas"><h3>Pontos de atenção <span class="etiqueta">${d.alertas.length}</span></h3>
      <ul>${d.alertas.map((a) => `<li class="${NIVEL[a.nivel] || "info"}">${esc(a.texto)}</li>`).join("")}</ul></div></section>` : ""}
    <div class="grade c2 estreita secao">
      <section class="painel"><h3>Alocação: onde você está × onde quer chegar</h3>
        <p class="pequeno mudo" style="margin-bottom:12px">A barra é o que você tem hoje; o traço preto é a meta da classe.</p>
        <div class="aloc">${d.classes.filter((c) => c.pct_ideal > 0 || c.valor > 0).map(linhaAloc).join("")}</div></section>
      <section class="painel"><h3>Concentração</h3>
        <dl class="kv"><dt>Ativos "efetivos"</dt><dd>${num2(d.concentracao.ativos_efetivos)}</dd>
          <dt>5 maiores posições</dt><dd>${pct(d.concentracao.top5_pct, 1)}</dd>
          <dt>Índice HHI</dt><dd>${num2(d.concentracao.hhi)}</dd>
          <dt>Limite por ativo</dt><dd>${pct(d.config.limite_ativo, 0)}</dd></dl>
        <p class="pequeno mudo" style="margin-top:10px">Ativos efetivos mostram quantos ativos de mesmo tamanho dariam a mesma diversificação. Quanto mais perto do número real de ativos, melhor distribuída a carteira.</p>
        <div style="margin-top:14px">${faixaEmpilhada(d.classes.filter((c) => c.valor > 0).map((c) => ({ rotulo: c.nome, valor: c.valor, cor: c.cor })))}</div></section>
    </div>
    <section class="secao"><header><div><h2>Evolução do patrimônio</h2><p class="sub">Cada "foto" guarda o total e a divisão por classe naquele dia.</p></div>
      <button class="btn" id="b-foto">Registrar foto de hoje</button></header>
      <div class="painel">${evol && evol.length >= 2 ? area(evol.map((e) => ({ x: dataBR(e.data).slice(0, 5), y: e.total, titulo: dataBR(e.data) })), { cor: "var(--brand)", largura: 1120, altura: 220 })
        : `<p class="mudo">${evol?.length === 1 ? `Há uma foto (${dataBR(evol[0].data)}).` : "Nenhuma foto ainda."} Registre uma por mês para ver o gráfico de evolução.</p>`}</div></section>
    ${d.vender.length ? `<section class="secao"><header><div><h2>Candidatos a vender</h2><p class="sub">Ativos marcados para sair, descartados ou sem nota na carteira.</p></div></header>
      <div class="tabela-wrap"><table style="min-width:520px"><thead><tr><th>Ativo</th><th>Classe</th><th>Motivo</th><th class="num">Valor</th></tr></thead><tbody>
      ${d.vender.map((v) => `<tr><td style="padding:8px"><strong>${esc(v.ticker)}</strong></td><td>${esc(v.classe)}</td><td>${esc(v.motivo)}</td><td class="num">${brl(v.valor)}</td></tr>`).join("")}
      </tbody></table></div></section>` : ""}`;
}

function linhaAloc(c) {
  const max = Math.max(c.pct_ideal, c.pct_atual, 1) * 1.1;
  const x = (v) => `${Math.min(100, (v / max) * 100)}%`;
  const etq = c.fora_banda ? `<span class="etiqueta ${c.desvio_pp < 0 ? "amarela" : "vermelha"}">${c.desvio_pp < 0 ? "abaixo" : "acima"}</span>` : `<span class="etiqueta verde">ok</span>`;
  return `<div class="aloc-linha"><div><strong>${esc(c.nome)}</strong><div class="pequeno mudo">${brl(c.valor)}</div></div>
    <div class="aloc-trilho" style="--cor:${esc(c.cor)}" role="img" aria-label="${esc(c.nome)}: ${pct(c.pct_atual, 1)} de ${pct(c.pct_ideal, 1)}"><i style="width:${x(c.pct_atual)}"></i><b style="left:${x(c.pct_ideal)}"></b></div>
    <div class="aloc-num">${pct(c.pct_atual, 1)} <span class="mudo">/ ${pct(c.pct_ideal, 1)}</span> ${etq}</div></div>`;
}

// ------------------------------------------------------------- rebalancear
function rebalancear() {
  const t = d.totais, comAporte = t.aporte > 0;
  const compras = d.classes.flatMap((c) => c.ativos.filter((a) => a.comprar_valor > 0).map((a) => ({ ...a, classe: c })));
  return `
    <div class="painel" style="margin-bottom:18px"><div class="barra-ferr" style="margin:0">
      <label>Aporte disponível (R$)<input id="in-aporte" inputmode="decimal" value="${esc(aporteTexto)}"></label>
      <button class="btn primario" id="b-calc">Calcular compras</button>
      <button class="btn" id="b-salvar-aporte" title="Guarda este valor como aporte padrão">Guardar como padrão</button></div>
      <p class="pequeno mudo" style="margin-top:10px">O cálculo só sugere <strong>compras</strong>: o aporte vai para as classes mais abaixo da meta e, dentro de cada uma, para os ativos com mais nota e menos peso. Nada é vendido sozinho.</p></div>
    ${d.alertas.filter((a) => /aporte|ideais/.test(a.texto)).map((a) => `<div class="faixa ${NIVEL[a.nivel] || "info"}" style="margin-bottom:10px">${esc(a.texto)}</div>`).join("")}
    ${comAporte ? `
    <section class="secao" style="margin-top:8px"><header><div><h2>Por classe</h2><p class="sub">Patrimônio com o aporte: ${brl(t.patrimonio_com_aporte)}</p></div></header>
      <div class="tabela-wrap"><table style="min-width:640px"><thead><tr><th>Classe</th><th class="num">Hoje</th><th class="num">Meta</th><th class="num">Falta para a meta</th><th class="num">Aporte sugerido</th></tr></thead><tbody>
      ${d.classes.filter((c) => c.pct_ideal > 0 || c.aporte_sugerido > 0).map((c) => `<tr><td style="padding:8px">${esc(c.nome)}</td>
        <td class="num">${pct(c.pct_atual, 1)}</td><td class="num">${pct(c.pct_ideal, 1)}</td>
        <td class="num ${c.falta > 0 ? "" : "mudo"}">${c.falta > 0 ? brl(c.falta) : "—"}</td>
        <td class="num"><strong>${c.aporte_sugerido > 0 ? brl(c.aporte_sugerido) : "—"}</strong></td></tr>`).join("")}
      <tr class="total"><td style="padding:8px"><strong>Total</strong></td><td colspan="3"></td><td class="num"><strong>${brl(d.classes.reduce((a, c) => a + c.aporte_sugerido, 0))}</strong></td></tr>
      </tbody></table></div></section>
    <section class="secao"><header><div><h2>Compras sugeridas</h2><p class="sub">${compras.length ? `${compras.length} ativo(s). Sobra em caixa: ${brl(t.aporte_nao_usado)}.` : "Nenhuma compra possível com esse valor."}</p></div></header>
      ${compras.length ? `<div class="tabela-wrap"><table style="min-width:680px"><thead><tr><th>Ativo</th><th>Classe</th><th class="num">Preço</th><th class="num">Quantidade</th><th class="num">Valor</th><th></th></tr></thead><tbody>
      ${compras.map((a) => `<tr><td style="padding:8px"><strong>${esc(a.ticker)}</strong>${a.nome && a.nome !== a.ticker ? `<div class="pequeno mudo">${esc(a.nome)}</div>` : ""}</td><td>${esc(a.classe.nome)}</td>
        <td class="num">${a.por_valor ? "—" : brl(a.preco_brl)}</td><td class="num">${a.por_valor ? "—" : fmtQtd(a.comprar_qtd)}</td>
        <td class="num"><strong>${brl(a.comprar_valor)}</strong></td>
        <td><button class="btn pequeno" data-lancar="${a.id}">Lançar compra</button></td></tr>`).join("")}</tbody></table></div>` : ""}</section>` : `<div class="painel vazio"><strong>Informe um aporte</strong>Digite quanto você vai investir neste mês e clique em Calcular compras.</div>`}
    ${rebCaixa()}`;
}

function rebCaixa() {
  const caixa = d.caixa, movs = d.movimentos;
  return `<div class="grade c2 secao">
    <section class="painel"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><h3 style="margin:0">Caixa por corretora</h3>
      <button class="btn pequeno" id="b-caixa">${icone("mais")}Adicionar</button></div>
      ${caixa.length ? `<table style="min-width:0"><tbody>${caixa.map((c) => `<tr><td style="padding:6px 4px">${esc(c.instituicao)}</td><td class="num">${brl(c.valor)}</td>
        <td style="width:40px"><button class="btn pequeno icone" data-caixa="${c.id}" aria-label="Editar ${esc(c.instituicao)}">${icone("editar")}</button></td></tr>`).join("")}
        <tr class="total"><td style="padding:6px 4px"><strong>Total</strong></td><td class="num"><strong>${brl(d.totais.caixa_total)}</strong></td><td></td></tr></tbody></table>`
        : `<p class="mudo">Nenhum saldo registrado.</p>`}</section>
    <section class="painel"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><h3 style="margin:0">Transferências planejadas</h3>
      <button class="btn pequeno" id="b-mov">${icone("mais")}Adicionar</button></div>
      ${movs.length ? `<table style="min-width:0"><tbody>${movs.map((m) => `<tr class="${m.feito ? "nao-pago" : ""}"><td style="padding:6px 4px"><input type="checkbox" data-mov-feito="${m.id}" ${m.feito ? "checked" : ""} aria-label="Marcar como feita"></td>
        <td>${esc(m.origem ? `${m.origem} → ` : "")}${esc(m.destino)}${m.obs ? `<div class="pequeno mudo">${esc(m.obs)}</div>` : ""}</td><td class="num">${brl(m.valor)}</td>
        <td style="width:40px"><button class="btn pequeno icone" data-mov="${m.id}" aria-label="Editar transferência">${icone("editar")}</button></td></tr>`).join("")}</tbody></table>`
        : `<p class="mudo">Nenhuma transferência planejada.</p>`}</section></div>`;
}

// ------------------------------------------------------------------ ativos
function ativos() {
  const grupos = d.classes.map((c) => ({ c, lista: c.ativos.filter((a) => filtroStatus === "todos" || a.status === filtroStatus) }))
    .filter((g) => g.lista.length || filtroStatus === "carteira");
  return `<div class="barra-ferr"><label>Mostrar<select id="f-status"><option value="carteira" ${filtroStatus === "carteira" ? "selected" : ""}>Na carteira</option>
      ${STATUS.slice(1).map(([v, r]) => `<option value="${v}" ${filtroStatus === v ? "selected" : ""}>${r}</option>`).join("")}<option value="todos" ${filtroStatus === "todos" ? "selected" : ""}>Todos</option></select></label>
      <p class="pequeno mudo" style="margin:0 0 6px">Edite direto nas células. Nota 0 em um ativo da carteira significa "não comprar mais".</p></div>
    ${grupos.map(({ c, lista }) => blocoClasse(c, lista)).join("")}`;
}

function blocoClasse(c, lista) {
  const pv = !!c.por_valor, pc = c.modo === "percentual";
  const cab = pv ? `<th class="num">${pc ? "% da classe (alvo)" : "Nota"}</th><th class="num">Valor</th>`
    : `<th class="num">${pc ? "% alvo" : "Nota"}</th><th class="num">Qtd.</th><th class="num">Preço médio</th><th class="num">Cotação</th><th class="num">Valor</th><th class="num">Resultado</th><th class="num">DY</th>`;
  const campoNota = pc ? "pct_alvo" : "nota";
  return `<details class="classe" ${lista.length ? "open" : ""} style="--cor:${esc(c.cor)}"><summary><i class="bola"></i><strong>${esc(c.nome)}</strong>
      <span class="mudo">${brl(c.valor)} · ${pct(c.pct_atual, 1)} (meta ${pct(c.pct_ideal, 1)})</span><span class="mudo">${c.ativos.length} ativo(s)</span></summary>
    <div class="tabela-wrap rolagem-y"><table class="compacta"><thead><tr><th>Ativo</th>${cab}<th>Situação</th><th></th></tr></thead><tbody>
    ${lista.length ? lista.map((a) => `<tr data-id="${a.id}" class="${a.status !== "carteira" ? "nao-pago" : ""}">
      <td style="padding:6px 8px;min-width:150px"><strong>${esc(a.ticker)}</strong>${a.nome && a.nome !== a.ticker ? `<div class="pequeno mudo">${esc(a.nome)}</div>` : ""}
        ${a.sem_preco ? '<span class="etiqueta vermelha">sem cotação</span>' : a.preco_velho ? '<span class="etiqueta amarela">cotação antiga</span>' : ""}${a.acima_limite ? ' <span class="etiqueta amarela">acima do limite</span>' : ""}</td>
      <td><input type="text" inputmode="decimal" class="num" data-campo="${campoNota}" value="${esc(String(a[campoNota]).replace(".", ","))}" aria-label="${pc ? "Percentual alvo" : "Nota"} de ${esc(a.ticker)}"></td>
      ${pv ? `<td><input type="text" inputmode="decimal" class="num" data-campo="preco_atual" value="${num2(a.preco_atual)}" aria-label="Valor de ${esc(a.ticker)}"></td>`
        : `<td><input type="text" inputmode="decimal" class="num" data-campo="quantidade" value="${esc(fmtQtd(a.quantidade))}" aria-label="Quantidade de ${esc(a.ticker)}"></td>
           <td><input type="text" inputmode="decimal" class="num" data-campo="preco_medio" value="${a.preco_medio ? esc(String(a.preco_medio).replace(".", ",")) : ""}" placeholder="—" aria-label="Preço médio de ${esc(a.ticker)}"></td>
           <td><input type="text" inputmode="decimal" class="num" data-campo="preco_atual" value="${a.preco_atual ? esc(String(a.preco_atual).replace(".", ",")) : ""}" placeholder="—" aria-label="Cotação de ${esc(a.ticker)}"></td>
           <td class="num">${brl(a.valor)}</td>
           <td class="num ${sinal(a.resultado_pct)}">${a.resultado_pct === null ? "—" : pct(a.resultado_pct, 1)}</td>
           <td class="num">${a.dy === null ? "—" : pct(a.dy, 1)}</td>`}
      <td><select data-campo="status" aria-label="Situação de ${esc(a.ticker)}">${STATUS.map(([v, r]) => `<option value="${v}" ${a.status === v ? "selected" : ""}>${r}</option>`).join("")}</select></td>
      <td style="white-space:nowrap"><button class="btn pequeno icone" data-ativo="${a.id}" aria-label="Detalhes de ${esc(a.ticker)}">${icone("editar")}</button></td></tr>`).join("")
      : `<tr><td colspan="9" class="vazio" style="padding:18px">Nada nesta situação.</td></tr>`}
    </tbody></table></div></details>`;
}

// -------------------------------------------------------------- operações
function operacoes() {
  const m = impostos;
  return `<section><header style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;flex-wrap:wrap;gap:8px">
      <div><h2>Histórico de operações</h2><p class="sub mudo">Compras, vendas e proventos. As marcadas como "só histórico" não alteram a posição atual.</p></div>
      <button class="btn primario" id="b-op2">${icone("mais")}Nova operação</button></header>
    <div class="tabela-wrap rolagem-y">${ops.length ? `<table class="compacta" style="min-width:820px"><thead><tr><th>Data</th><th>Ativo</th><th>Tipo</th><th class="num">Qtd.</th><th class="num">Preço</th><th class="num">Total</th><th class="num">Resultado</th><th>Posição</th><th></th></tr></thead><tbody>
      ${ops.map((o) => `<tr><td style="padding:6px 8px">${dataBR(o.data)}</td><td><strong>${esc(o.ticker)}</strong></td>
        <td><span class="etiqueta ${o.tipo === "compra" ? "verde" : o.tipo === "venda" ? "vermelha" : ""}">${o.tipo}</span></td>
        <td class="num">${o.quantidade ? esc(fmtQtd(o.quantidade)) : "—"}</td><td class="num">${o.preco ? brl(o.preco) : "—"}</td><td class="num">${brl(o.total)}</td>
        <td class="num ${sinal(o.resultado)}">${o.resultado === null ? "—" : mais(o.resultado)}</td>
        <td>${o.aplicado ? '<span class="etiqueta verde">atualizou</span>' : '<span class="etiqueta">só histórico</span>'}</td>
        <td><button class="btn pequeno icone" data-op-del="${o.id}" aria-label="Excluir operação">${icone("lixo")}</button></td></tr>`).join("")}</tbody></table>`
      : `<div class="vazio"><strong>Nenhuma operação</strong>Registre uma compra, venda ou provento.</div>`}</div></section>
    <section class="secao"><header style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px"><div><h2>Vendas no mês × isenção</h2>
      <p class="sub mudo">${esc(m.aviso)}</p></div>
      <label class="barra-ferr" style="margin:0"><span class="pequeno mudo">Ano</span><select id="sel-ano-imp">${[-2, -1, 0, 1].map((k) => { const a = S.hoje.getFullYear() + k; return `<option ${a === m.ano ? "selected" : ""}>${a}</option>`; }).join("")}</select></label></header>
      <div class="tabela-wrap"><table style="min-width:620px"><thead><tr><th>Mês</th><th class="num">Vendas de ações</th><th class="num">Limite (${brl(d.config.isencao_acoes)})</th><th class="num">Vendas de cripto</th><th class="num">Limite (${brl(d.config.isencao_cripto)})</th></tr></thead><tbody>
      ${m.meses.map((x) => `<tr><td style="padding:6px 8px">${["Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez"][x.mes - 1]}</td>
        <td class="num">${x.acoes_vendas ? brl(x.acoes_vendas) : "—"}</td><td class="num">${x.acoes_acima_isencao ? '<span class="etiqueta vermelha">acima</span>' : x.acoes_vendas ? '<span class="etiqueta verde">dentro</span>' : ""}</td>
        <td class="num">${x.cripto_vendas ? brl(x.cripto_vendas) : "—"}</td><td class="num">${x.cripto_acima_isencao ? '<span class="etiqueta vermelha">acima</span>' : x.cripto_vendas ? '<span class="etiqueta verde">dentro</span>' : ""}</td></tr>`).join("")}
      </tbody></table></div>
      <p class="pequeno mudo" style="margin-top:8px">Resultado realizado em vendas aplicadas no ano: <strong class="${sinal(m.resultado_ano)}">${brl(m.resultado_ano)}</strong>. Os limites dependem da legislação vigente: confirme com um contador antes de decidir.</p></section>`;
}

// ---------------------------------------------------------------- projeções
async function carregarProj() {
  const apm = projParams.aporte ?? d.config.aporte_mensal;
  projParams.aporte = apm;
  proj = await apiP("GET", `invest/projecao?anos=${projParams.anos}&aporte_mensal=${apm}`);
}

function projecoes() {
  if (!proj) return '<p class="mudo">Carregando…</p>';
  const ano0 = S.hoje.getFullYear();
  const rot = proj.series.base.nominal.map((_, i) => String(ano0 + i));
  const s = proj.series;
  const linhasHor = HORIZONTES.filter((h) => h <= proj.anos).map((h) => {
    const get = (c) => proj.cenarios[c].find((x) => x.anos === h);
    const b = get("base");
    return `<tr><td style="padding:8px"><strong>${h} ${h === 1 ? "ano" : "anos"}</strong> <span class="mudo">(${ano0 + h})</span></td>
      <td class="num">${brl(b.aportado)}</td><td class="num">${brl(get("pessimista").nominal)}</td><td class="num"><strong>${brl(b.nominal)}</strong></td><td class="num">${brl(get("otimista").nominal)}</td>
      <td class="num">${brl(b.real)}</td><td class="num">${brl(b.renda_mensal_real)}</td></tr>`;
  }).join("");
  const meta = proj.meta;
  const dominante = d.classes.filter((c) => c.pct_atual >= 50)[0];
  return `
    ${dominante ? `<div class="faixa atencao" style="margin-bottom:14px">${esc(dominante.nome)} são ${pct(dominante.pct_atual, 0)} da carteira e rendem ${pct(dominante.retorno, 1)} ao ano nas premissas (volatilidade de ${pct(dominante.volatilidade, 0)}). Os números de longo prazo dependem quase só dessa hipótese: revise-a em <a href="#/invest/premissas">Premissas</a>.</div>` : ""}
    <div class="painel" style="margin-bottom:18px"><div class="barra-ferr" style="margin:0">
      <label>Aporte mensal (R$)<input id="p-aporte" inputmode="decimal" value="${num2(projParams.aporte)}"></label>
      <label>Anos<select id="p-anos">${[10, 20, 30, 40].map((a) => `<option ${a === projParams.anos ? "selected" : ""}>${a}</option>`).join("")}</select></label>
      <button class="btn primario" id="p-calc">Atualizar</button></div>
      <p class="pequeno mudo" style="margin-top:10px">Simulação mês a mês: cada classe rende o retorno esperado das <a href="#/invest/premissas">premissas</a>; o aporte segue a meta de alocação e cresce ${pct(proj.premissas.reajuste_aporte, 1)} ao ano. Os cenários variam o retorno em ±${num2(proj.premissas.delta_cenario)} pontos. É uma estimativa baseada nas suas premissas, não uma previsão.</p></div>
    <section class="painel"><h3>Patrimônio projetado</h3>
      ${linhas(rot, [{ nome: "Base (nominal)", cor: "var(--brand)", valores: s.base.nominal }, { nome: "Base (em valores de hoje)", cor: "var(--poup)", valores: s.base.real, tracejado: true },
        { nome: "Total aportado", cor: "var(--ink-3)", valores: s.base.aportado, tracejado: true }],
        { banda: { nome: "Entre pessimista e otimista", cor: "#2b3fd0", inferior: s.pessimista.nominal, superior: s.otimista.nominal }, largura: 1120, altura: 300 })}</section>
    <section class="secao"><header><div><h2>Por horizonte</h2><p class="sub">Patrimônio de hoje: ${brl(proj.patrimonio_atual)} · retorno esperado da carteira ${pct(proj.retorno_esperado, 1)} ao ano</p></div></header>
      <div class="tabela-wrap"><table style="min-width:760px"><thead><tr><th>Horizonte</th><th class="num">Total aportado</th><th class="num">Pessimista</th><th class="num">Base</th><th class="num">Otimista</th><th class="num">Base em valores de hoje</th><th class="num">Renda mensal*</th></tr></thead><tbody>${linhasHor}</tbody></table></div>
      <p class="pequeno mudo" style="margin-top:8px">* Renda mensal que o patrimônio da coluna "Base em valores de hoje" sustentaria retirando ${pct(proj.premissas.taxa_retirada, 1)} ao ano.</p></section>
    <section class="secao"><header><div><h2>Meta de renda</h2><p class="sub">Quanto precisa juntar para viver de renda, com retirada de ${pct(proj.premissas.taxa_retirada, 1)} ao ano.</p></div></header>
      ${meta ? `<div class="grade c3">
        <div class="painel"><div class="mudo pequeno">Patrimônio necessário</div><div style="font-size:1.4rem;font-weight:700">${brl(meta.patrimonio_necessario)}</div><div class="pequeno mudo">para ${brl(d.config.renda_meta)}/mês em valores de hoje (corrigido pela inflação)</div></div>
        <div class="painel"><div class="mudo pequeno">Quando chega lá</div>${["pessimista", "base", "otimista"].map((c) => `<div style="display:flex;justify-content:space-between"><span>${c[0].toUpperCase() + c.slice(1)}</span><strong>${meta.cenarios[c].anos === null ? "além de 60 anos" : `${num2(meta.cenarios[c].anos)} anos`}</strong></div>`).join("")}</div>
        <div class="painel"><div class="mudo pequeno">Aporte para chegar em ${meta.horizonte} anos (cenário base)</div><div style="font-size:1.4rem;font-weight:700">${meta.aporte_necessario === null ? "inviável" : brl(meta.aporte_necessario)}<small>/mês</small></div></div></div>`
        : `<div class="painel vazio"><strong>Defina uma renda mensal desejada</strong>Em <a href="#/invest/premissas">Premissas</a>, informe quanto você quer receber por mês para ver o patrimônio necessário e o aporte ideal.</div>`}</section>
    <section class="secao"><header><div><h2>Chance de dar certo (Monte Carlo)</h2><p class="sub">Sorteia retornos aleatórios com a volatilidade de cada classe e mostra uma faixa de resultados possíveis.</p></div>
      <button class="btn" id="b-mc">${mc ? "Simular de novo" : "Simular"}</button></header>${mc ? blocoMc(ano0) : `<div class="painel vazio">Clique em Simular. Leva poucos segundos.</div>`}</section>
    <section class="secao"><header><div><h2>Premissas por classe</h2></div></header>
      <div class="tabela-wrap"><table style="min-width:520px"><thead><tr><th>Classe</th><th class="num">Retorno ao ano</th><th class="num">Volatilidade</th><th class="num">Parte do aporte</th></tr></thead><tbody>
      ${proj.premissas.classes.map((c) => `<tr><td style="padding:6px 8px">${esc(c.nome)}</td><td class="num">${pct(c.retorno, 1)}</td><td class="num">${pct(c.volatilidade, 0)}</td><td class="num">${pct(c.peso_aporte, 1)}</td></tr>`).join("")}</tbody></table></div>
      <p class="pequeno mudo" style="margin-top:8px">Retornos nominais (antes da inflação) e antes de impostos. Os valores iniciais são hipóteses para você ajustar: o desempenho passado não garante o futuro.</p></section>`;
}

function blocoMc(ano0) {
  const s = mc.series, rot = s.p50.map((_, i) => String(ano0 + i));
  return `<div class="painel">${linhas(rot, [{ nome: "Mediana (P50)", cor: "var(--brand)", valores: s.p50 }],
    { banda: { nome: "Faixa P10 a P90", cor: "#2b3fd0", inferior: s.p10, superior: s.p90 }, largura: 1120, altura: 260 })}
    <div class="tabela-wrap" style="margin-top:12px"><table style="min-width:560px"><thead><tr><th>Horizonte</th><th class="num">Ruim (P10)</th><th class="num">Mediano (P50)</th><th class="num">Bom (P90)</th></tr></thead><tbody>
    ${mc.horizontes.map((h) => `<tr><td style="padding:6px 8px">${h.anos} ${h.anos === 1 ? "ano" : "anos"}</td><td class="num">${brl(h.p10)}</td><td class="num"><strong>${brl(h.p50)}</strong></td><td class="num">${brl(h.p90)}</td></tr>`).join("")}</tbody></table></div>
    <p class="pequeno mudo" style="margin-top:8px">${mc.caminhos} simulações. "Ruim" significa que 10% dos caminhos terminaram abaixo desse valor.
    ${mc.prob_meta !== null ? ` Probabilidade de alcançar a meta de renda em ${mc.horizonte_meta} anos: <strong>${pct(mc.prob_meta, 0)}</strong>.` : ""}</p></div>`;
}

// ---------------------------------------------------------------- premissas
const CAMPOS_CONFIG = [
  ["aporte", "Aporte do mês (R$)", "Valor padrão usado em Rebalancear."],
  ["aporte_mensal", "Aporte mensal para projeções (R$)", "Quanto você pretende investir por mês nos próximos anos."],
  ["reajuste_aporte", "Reajuste anual do aporte (%)", "Quanto o aporte cresce a cada ano."],
  ["inflacao", "Inflação esperada (% ao ano)", "Usada para trazer valores futuros a valores de hoje."],
  ["cambio", "Dólar (R$)", "Para ativos cotados em dólar."],
  ["banda_pp", "Tolerância por classe (pontos %)", "Acima disso a classe é marcada como fora da meta."],
  ["limite_ativo", "Limite por ativo (% do patrimônio)", "Avisa quando uma posição passa disso."],
  ["renda_meta", "Renda mensal desejada (R$)", "Em valores de hoje; 0 desliga a meta."],
  ["taxa_retirada", "Taxa de retirada (% ao ano)", "Quanto do patrimônio você retira por ano na aposentadoria."],
  ["horizonte", "Prazo da meta (anos)", "Para calcular o aporte necessário."],
  ["delta_cenario", "Distância dos cenários (± pontos %)", "Pessimista e otimista variam o retorno em torno do base."],
  ["correlacao", "Correlação entre classes (0 a 0,99)", "Usada no Monte Carlo: quanto as classes caem juntas."],
  ["dy_alvo", "Dividend yield desejado (% ao ano)", "Define o preço-teto (método Bazin)."],
  ["isencao_acoes", "Limite mensal de isenção em ações (R$)", "Referência; confirme a regra vigente."],
  ["isencao_cripto", "Limite mensal de isenção em cripto (R$)", "Referência; confirme a regra vigente."],
];

function premissas() {
  const notas = d.notas ?? [];
  return `
    <form class="painel" id="form-config"><h3>Premissas gerais</h3>
      <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:14px">
      ${CAMPOS_CONFIG.map(([k, r, dica]) => `<div class="campo"><label for="cfg-${k}">${r}</label><input id="cfg-${k}" name="${k}" inputmode="decimal" value="${esc(String(d.config[k]).replace(".", ","))}"><span class="dica">${dica}</span></div>`).join("")}</div>
      <p style="margin-top:14px"><button class="btn primario" type="submit">Salvar premissas</button></p></form>
    <section class="secao"><header><div><h2>Classes de ativos</h2><p class="sub">Meta de alocação e expectativa de retorno de cada classe.</p></div></header>
      <div class="tabela-wrap"><table style="min-width:760px"><thead><tr><th>Classe</th><th class="num">Meta (%)</th><th class="num">Retorno (% a.a.)</th><th class="num">Volatilidade (%)</th><th>Como pontua</th></tr></thead><tbody>
      ${d.classes.map((c) => `<tr data-classe="${c.id}"><td style="padding:6px 8px"><i style="display:inline-block;width:9px;height:9px;border-radius:3px;background:${esc(c.cor)};margin-right:6px"></i>${esc(c.nome)}</td>
        <td><input type="text" inputmode="decimal" class="num" data-cl="pct_ideal" value="${esc(String(c.pct_ideal).replace(".", ","))}"></td>
        <td><input type="text" inputmode="decimal" class="num" data-cl="retorno" value="${esc(String(c.retorno).replace(".", ","))}"></td>
        <td><input type="text" inputmode="decimal" class="num" data-cl="volatilidade" value="${esc(String(c.volatilidade).replace(".", ","))}"></td>
        <td><select data-cl="modo"><option value="nota" ${c.modo === "nota" ? "selected" : ""}>Nota de cada ativo</option><option value="percentual" ${c.modo === "percentual" ? "selected" : ""}>% fixo por ativo</option></select></td></tr>`).join("")}
      <tr class="total"><td style="padding:6px 8px"><strong>Soma das metas</strong></td><td class="num ${Math.abs(d.totais.soma_pct_ideal - 100) > 0.01 ? "neg" : ""}"><strong>${pct(d.totais.soma_pct_ideal, 1)}</strong></td><td colspan="3" class="pequeno mudo">Deve fechar em 100%.</td></tr>
      </tbody></table></div></section>
    <section class="secao"><header><div><h2>Anotações</h2><p class="sub">Dicas e lembretes da carteira.</p></div><button class="btn" id="b-nota">${icone("mais")}Anotação</button></header>
      <div class="painel">${notas.length ? notas.map((n) => `<div class="compra-item"><label style="display:flex;gap:8px;align-items:start"><input type="checkbox" data-nota-feito="${n.id}" ${n.feito ? "checked" : ""}><span class="${n.feito ? "mudo" : ""}" style="${n.feito ? "text-decoration:line-through" : ""}">${esc(n.texto)}</span></label>
        <button class="btn pequeno icone" data-nota-del="${n.id}" aria-label="Excluir anotação">${icone("lixo")}</button></div>`).join("") : '<p class="mudo">Nenhuma anotação.</p>'}</div></section>
    <section class="secao"><header><div><h2>Importar operações (CSV)</h2><p class="sub">Cole as linhas exportadas da corretora ou de uma planilha. Duplicadas são ignoradas.</p></div></header>
      <div class="painel"><div class="campo"><label for="txt-ops">Uma operação por linha</label>
        <textarea id="txt-ops" rows="6" placeholder="data;ticker;tipo;quantidade;preço;taxas;classe&#10;15/03/2026;PETR4;compra;100;38,52;4,90;acoes" style="width:100%;font-family:ui-monospace,monospace"></textarea>
        <span class="dica">Colunas: data (dd/mm/aaaa ou aaaa-mm-dd), ticker, tipo (compra, venda, provento), quantidade, preço, taxas e, se quiser, a classe (acoes, fiis, etf, bdr, cripto). Separador “;” ou tabulação; decimais com vírgula ou ponto. Sem a classe, ela é deduzida do código (ex.: PETR4 é ação).</span></div>
        <p style="margin-top:10px"><button class="btn primario" id="b-import-ops">Importar operações</button></p>
        <div id="res-import" style="margin-top:12px"></div></div></section>
    <section class="secao"><header><div><h2>Seus dados</h2><p class="sub">Exporte tudo desta carteira quando quiser.</p></div></header>
      <div class="painel" style="display:flex;gap:10px;flex-wrap:wrap">${S.plano?.exportar_csv ? `<a class="btn" href="/api/p/${S.pid}/invest/export/ativos" download>Ativos (CSV)</a><a class="btn" href="/api/p/${S.pid}/invest/export/ops" download>Operações (CSV)</a><a class="btn" href="/api/p/${S.pid}/invest/export/proventos" download>Proventos (CSV)</a>` : '<span class="mudo">A exportação em CSV faz parte dos planos Plus e Família. <a href="/conta">Ver planos</a></span>'}</div></section>`;
}

// ------------------------------------------------------------------ diálogos
function formPrecos() {
  formulario({
    titulo: "Atualizar cotações",
    descricao: S.plano?.cotacoes_automaticas
      ? "Cole uma cotação por linha (ex.: PETR4 38,52) ou use o botão de atualização automática pela internet."
      : "Cole uma cotação por linha: código e preço. Ex.: PETR4 38,52. A atualização automática pela internet faz parte dos planos Plus e Família.",
    campos: [{ nome: "texto", rotulo: "Cotações", tipo: "textarea" }],
    salvar: "Atualizar com o texto",
    extras: [{ rotulo: "Buscar na internet", classe: "primario", onClick: async (fechar) => {
      if (!S.plano?.cotacoes_automaticas) { aviso("A atualização automática faz parte dos planos Plus e Família.", true, { texto: "Ver planos", href: "/conta" }); return; }
      const r = await apiP("POST", "invest/cotacoes/atualizar", {});
      fechar();
      const faltou = r.nao_encontrados?.length ? ` Sem preço: ${r.nao_encontrados.slice(0, 6).join(", ")}${r.nao_encontrados.length > 6 ? "…" : ""}.` : "";
      aviso(`${r.atualizados} cotação(ões) atualizada(s) pela internet.${faltou}`);
      await carregar();
    } }],
    onSalvar: async (v) => {
      const r = await apiP("POST", "invest/precos", { texto: v.texto });
      aviso(`${r.atualizados} cotação(ões) atualizada(s).${r.nao_encontrados.length ? ` Não encontrei: ${r.nao_encontrados.slice(0, 6).join(", ")}${r.nao_encontrados.length > 6 ? "…" : ""}.` : ""}`);
      await carregar();
    },
  });
}

function opcoesAtivos() {
  return d.classes.flatMap((c) => c.ativos.map((a) => [a.id, `${a.ticker} · ${c.nome}`]));
}

function formOp(pre = {}) {
  const ativosOp = opcoesAtivos();
  if (!ativosOp.length) return aviso("Cadastre um ativo antes de registrar operações.", true);
  formulario({
    titulo: "Nova operação",
    descricao: "Informe a quantidade e o preço (ou só o total). Para compra e venda, você escolhe se isso já atualiza a posição.",
    valores: { tipo: "compra", data: S.hoje.toISOString().slice(0, 10), aplicar: "1", ...pre },
    campos: [
      { nome: "ativo_id", rotulo: "Ativo", tipo: "select", opcoes: ativosOp },
      { nome: "tipo", rotulo: "Tipo", tipo: "select", opcoes: [["compra", "Compra"], ["venda", "Venda"], ["provento", "Provento (dividendo, rendimento)"]], grupo: "a" },
      { nome: "data", rotulo: "Data", tipo: "texto", grupo: "a", dica: "Formato AAAA-MM-DD" },
      { nome: "quantidade", rotulo: "Quantidade", tipo: "numero", grupo: "b" },
      { nome: "preco", rotulo: "Preço unitário (R$)", tipo: "numero", grupo: "b" },
      { nome: "total", rotulo: "Total (R$)", tipo: "numero", grupo: "c", dica: "Deixe vazio para usar quantidade × preço." },
      { nome: "taxas", rotulo: "Taxas (R$)", tipo: "numero", grupo: "c" },
      { nome: "aplicar", rotulo: "Posição", tipo: "select", opcoes: [["1", "Atualizar quantidade e preço médio"], ["", "Só registrar no histórico"]] },
      { nome: "obs", rotulo: "Observação", tipo: "texto" },
    ],
    onSalvar: async (v) => {
      const r = await apiP("POST", "invest/ops", { ...v, ativo_id: Number(v.ativo_id), aplicar: v.aplicar === "1" });
      aviso(r.aviso || "Operação registrada.");
      await carregar();
    },
  });
}

function formAtivo(a = null) {
  const classes = d.classes.map((c) => [c.id, c.nome]);
  formulario({
    titulo: a ? `Ativo ${a.ticker}` : "Novo ativo",
    valores: a || { classe_id: classes[0][0], status: "carteira", moeda: "BRL", quantidade: 0 },
    campos: [
      { nome: "classe_id", rotulo: "Classe", tipo: "select", opcoes: classes, grupo: "a" },
      { nome: "ticker", rotulo: "Código", tipo: "texto", obrigatorio: true, placeholder: "Ex.: PETR4", grupo: "a" },
      { nome: "nome", rotulo: "Nome", tipo: "texto" },
      { nome: "setor", rotulo: "Setor", tipo: "texto", grupo: "b" },
      { nome: "status", rotulo: "Situação", tipo: "select", opcoes: STATUS, grupo: "b" },
      { nome: "nota", rotulo: "Nota (0 a 10)", tipo: "numero", grupo: "c" },
      { nome: "pct_alvo", rotulo: "% alvo (classes de % fixo)", tipo: "numero", grupo: "c" },
      { nome: "quantidade", rotulo: "Quantidade", tipo: "numero", grupo: "d" },
      { nome: "preco_medio", rotulo: "Preço médio", tipo: "numero", grupo: "d" },
      { nome: "preco_atual", rotulo: "Cotação atual", tipo: "numero", grupo: "d" },
      { nome: "moeda", rotulo: "Moeda da cotação", tipo: "select", opcoes: [["BRL", "Real (R$)"], ["USD", "Dólar (US$)"]], grupo: "e" },
      { nome: "dividendo_12m", rotulo: "Dividendo por cota/ação (12m)", tipo: "numero", grupo: "e", dica: "Para DY e preço-teto Bazin." },
      { nome: "lpa", rotulo: "Lucro por ação (LPA)", tipo: "numero", grupo: "f", dica: "Para preço justo de Graham." },
      { nome: "vpa", rotulo: "Valor patrimonial por ação (VPA)", tipo: "numero", grupo: "f" },
      { nome: "obs", rotulo: "Observações", tipo: "textarea" },
    ],
    onSalvar: async (v) => {
      const corpo = { ...v, classe_id: Number(v.classe_id) };
      if (a) await apiP("PUT", `invest_ativos/${a.id}`, corpo); else await apiP("POST", "invest_ativos", corpo);
      await carregar();
    },
    excluir: a ? async () => { await apiP("DELETE", `invest_ativos/${a.id}`); await carregar(); } : null,
  });
}

function formSimples({ titulo, recurso, campos, valores, id }) {
  formulario({
    titulo, valores, campos,
    onSalvar: async (v) => { if (id) await apiP("PUT", `${recurso}/${id}`, v); else await apiP("POST", recurso, v); await carregar(); },
    excluir: id ? async () => { await apiP("DELETE", `${recurso}/${id}`); await carregar(); } : null,
  });
}

// ----------------------------------------------------------------- eventos
function acharAtivo(id) { return d.classes.flatMap((c) => c.ativos).find((a) => a.id === Number(id)); }

function ligar() {
  $("#b-foto", raiz)?.addEventListener("click", () => tentar(async () => { await apiP("POST", "invest/snapshot", {}); aviso("Foto do patrimônio registrada."); await carregar(); }));
  $("#b-calc", raiz)?.addEventListener("click", () => tentar(async () => {
    aporteTexto = $("#in-aporte", raiz).value; await carregar(lerValor(aporteTexto));
  }));
  $("#in-aporte", raiz)?.addEventListener("keydown", (e) => { if (e.key === "Enter") $("#b-calc", raiz).click(); });
  $("#b-salvar-aporte", raiz)?.addEventListener("click", () => tentar(async () => {
    await apiP("PUT", "invest/config", { aporte: lerValor($("#in-aporte", raiz).value) }); aviso("Aporte padrão guardado.");
  }));
  $("#b-caixa", raiz)?.addEventListener("click", () => formSimples({ titulo: "Saldo em corretora", recurso: "invest_caixa", campos: [
    { nome: "instituicao", rotulo: "Corretora ou banco", tipo: "texto", obrigatorio: true }, { nome: "valor", rotulo: "Saldo", tipo: "dinheiro" }, { nome: "obs", rotulo: "Observação", tipo: "texto" }] }));
  $("#b-mov", raiz)?.addEventListener("click", () => formMov());
  $("#b-nota", raiz)?.addEventListener("click", () => formSimples({ titulo: "Anotação", recurso: "invest_notas", campos: [{ nome: "texto", rotulo: "Texto", tipo: "textarea" }] }));
  $("#b-op2", raiz)?.addEventListener("click", () => formOp());
  $("#b-mc", raiz)?.addEventListener("click", (e) => tentar(async () => {
    e.target.disabled = true; e.target.textContent = "Simulando…";
    mc = await apiP("GET", `invest/monte-carlo?anos=${projParams.anos}&caminhos=400&aporte_mensal=${projParams.aporte ?? 0}`);
    pintar();
  }));
  $("#p-calc", raiz)?.addEventListener("click", () => tentar(async () => {
    projParams = { anos: Number($("#p-anos", raiz).value), aporte: lerValor($("#p-aporte", raiz).value) };
    mc = null; await carregar();
  }));
  $("#f-status", raiz)?.addEventListener("change", (e) => { filtroStatus = e.target.value; pintar(); });
  $("#sel-ano-imp", raiz)?.addEventListener("change", (e) => tentar(async () => { anoImp = Number(e.target.value); await carregar(); }));

  $("#form-config", raiz)?.addEventListener("submit", (e) => {
    e.preventDefault();
    const corpo = {};
    for (const [k] of CAMPOS_CONFIG) corpo[k] = lerNumero(e.target.elements[k].value);
    tentar(async () => { await apiP("PUT", "invest/config", corpo); proj = null; mc = null; aporteTexto = ""; aviso("Premissas salvas."); await carregar(); });
  });
  $("#b-import-ops", raiz)?.addEventListener("click", () => tentar(async () => {
    const texto = $("#txt-ops", raiz).value;
    if (!texto.trim()) throw new Error("Cole as operações primeiro.");
    const r = await apiP("POST", "invest/ops/importar", { texto });
    await carregar();
    $("#res-import", raiz).innerHTML = `<div class="faixa ok">${r.importadas} operação(ões) importada(s)${r.duplicadas_ignoradas ? `, ${r.duplicadas_ignoradas} duplicada(s) ignorada(s)` : ""}. ${esc(r.proximo_passo || "")}</div>
      ${(r.avisos || []).slice(0, 8).map((a) => `<div class="faixa atencao" style="margin-top:8px">${esc(a)}</div>`).join("")}
      ${(r.erros || []).slice(0, 8).map((e) => `<div class="faixa atencao" style="margin-top:8px">Linha ${esc(String(e.linha))}: ${esc(e.erro)}</div>`).join("")}
      ${r.importadas ? '<p style="margin-top:10px"><a class="btn" href="#/invest/posicoes">Reconstruir posições</a> <a class="btn" href="#/invest/imposto">Ver DARF</a></p>' : ""}`;
  }));

  raiz.onclick = (e) => {
    const t = e.target.closest("button, a");
    if (!t) return;
    if (t.dataset.lancar) {
      const a = acharAtivo(t.dataset.lancar);
      formOp({ ativo_id: a.id, tipo: "compra", quantidade: a.comprar_qtd, preco: a.preco_brl, total: Math.round(a.comprar_valor * 100) / 100 });
    } else if (t.dataset.ativo) formAtivo(acharAtivo(t.dataset.ativo));
    else if (t.dataset.caixa) { const c = d.caixa.find((x) => x.id === Number(t.dataset.caixa));
      formSimples({ titulo: "Saldo em corretora", recurso: "invest_caixa", id: c.id, valores: c, campos: [{ nome: "instituicao", rotulo: "Corretora ou banco", tipo: "texto", obrigatorio: true }, { nome: "valor", rotulo: "Saldo", tipo: "dinheiro" }, { nome: "obs", rotulo: "Observação", tipo: "texto" }] }); }
    else if (t.dataset.mov) formMov(d.movimentos.find((x) => x.id === Number(t.dataset.mov)));
    else if (t.dataset.opDel) tentar(async () => {
      if (!(await confirmar("Excluir operação?", "A posição atual do ativo não muda. Ajuste a quantidade na aba Ativos se for preciso.", "Excluir"))) return;
      const r = await api("DELETE", `/api/p/${S.pid}/invest/ops/${t.dataset.opDel}`);
      if (r.aviso) aviso(r.aviso);
      await carregar();
    });
    else if (t.dataset.notaDel) tentar(async () => { await apiP("DELETE", `invest_notas/${t.dataset.notaDel}`); await carregar(); });
  };
  raiz.onchange = (e) => {
    const el = e.target;
    const tr = el.closest("tr[data-id]");
    if (tr && el.dataset.campo) {
      const campo = el.dataset.campo;
      const valor = campo === "status" ? el.value : lerNumero(el.value);
      tentar(async () => { await apiP("PUT", `invest_ativos/${tr.dataset.id}`, { [campo]: valor }); await carregar(); });
    } else if (el.dataset.cl) {
      const id = el.closest("tr").dataset.classe;
      tentar(async () => { await apiP("PUT", `invest_classes/${id}`, { [el.dataset.cl]: el.dataset.cl === "modo" ? el.value : lerNumero(el.value) }); proj = null; mc = null; await carregar(); });
    } else if (el.dataset.movFeito) tentar(async () => { await apiP("PUT", `invest_movs/${el.dataset.movFeito}`, { feito: el.checked }); await carregar(); });
    else if (el.dataset.notaFeito) tentar(async () => { await apiP("PUT", `invest_notas/${el.dataset.notaFeito}`, { feito: el.checked }); await carregar(); });
  };
}

function formMov(m = null) {
  formSimples({ titulo: "Transferência planejada", recurso: "invest_movs", id: m?.id, valores: m || {}, campos: [
    { nome: "origem", rotulo: "De (opcional)", tipo: "texto", grupo: "a" }, { nome: "destino", rotulo: "Para", tipo: "texto", obrigatorio: true, grupo: "a" },
    { nome: "valor", rotulo: "Valor", tipo: "dinheiro" }, { nome: "obs", rotulo: "Observação", tipo: "texto" }] });
}
