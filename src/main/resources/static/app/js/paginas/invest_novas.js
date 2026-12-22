// Telas novas de Investimentos: imposto (DARF), calendário de proventos, comparação com CDI e Ibovespa e posições reconstruídas.
import { MESES_ABREV, aviso, brl, confirmar, dataBR, esc, fmtQtd, formulario, pct, api, tentar } from "../util.js";
import { linhas } from "../graficos.js";

const mesAno = (comp) => { const [a, m] = comp.split("-"); return `${MESES_ABREV[Number(m) - 1]}/${a}`; };
const sinal = (n) => (n > 0 ? "pos" : n < 0 ? "neg" : "");
const mais = (n, f = brl) => `${n > 0 ? "+" : ""}${f(n)}`;

function bloqueio(e, recurso) {
  return `<div class="painel vazio"><strong>${esc(recurso)} faz parte dos planos Plus e Família</strong>${esc(e.message)}<p style="margin-top:14px"><a class="btn primario" href="/conta">Ver planos</a></p></div>`;
}

/** Busca os dados da aba; se o plano não incluir, devolve o aviso no lugar. */
export async function carregarAba(aba, ctx) {
  try {
    if (aba === "imposto") return { dados: await ctx.apiP("GET", `invest/darf/${ctx.ano}`) };
    if (aba === "proventos") return { dados: await ctx.apiP("GET", "invest/proventos/calendario?meses=12") };
    if (aba === "comparar") return { dados: await ctx.apiP("GET", "invest/benchmark") };
    if (aba === "posicoes") return { dados: await ctx.apiP("GET", "invest/posicoes") };
  } catch (e) {
    if (e.status === 402) return { bloqueado: e };
    throw e;
  }
  return {};
}

// ----------------------------------------------------------------- DARF
export function imposto(r, ctx) {
  if (r.bloqueado) return bloqueio(r.bloqueado, "O cálculo do DARF");
  const d = r.dados;
  const anos = [-2, -1, 0, 1].map((k) => ctx.hoje.getFullYear() + k);
  return `
    <div class="faixa atencao">${esc(d.aviso)}</div>
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(190px,1fr));margin-top:14px">
      <div style="--cor:var(--des)"><div class="l">DARF a pagar em ${d.ano}</div><div class="v">${brl(d.total_ano)}</div><div class="p">código ${esc(d.codigo)} · soma dos meses</div></div>
      <div style="--cor:${d.pendente > 0 ? "var(--vermelho)" : "var(--nec)"}"><div class="l">Ainda não pago</div><div class="v">${brl(d.pendente)}</div><div class="p">marque como pago depois de recolher</div></div>
      <div style="--cor:var(--brand)"><div class="l">Isenção de ações</div><div class="v">${brl(ctx.config.isencao_acoes)}</div><div class="p">em vendas de ações no mês (swing trade)</div></div>
    </div>
    <div style="display:flex;justify-content:space-between;align-items:center;margin:16px 0 8px;flex-wrap:wrap;gap:8px">
      <h2 style="margin:0">Mês a mês</h2>
      <div style="display:flex;gap:10px;align-items:center"><label class="barra-ferr" style="margin:0"><span class="pequeno mudo">Ano</span><select id="sel-ano-darf">${anos.map((a) => `<option ${a === d.ano ? "selected" : ""}>${a}</option>`).join("")}</select></label>
        ${ctx.csv ? `<a class="btn" href="/api/p/${ctx.pid}/invest/export/darf/${d.ano}" download>Exportar CSV</a>` : ""}</div></div>
    ${d.meses.length ? d.meses.map((m) => cartaoMes(m)).join("") : `<div class="painel vazio"><strong>Nenhuma venda em ${d.ano}</strong>O DARF nasce das vendas registradas em Operações. Registre as compras e vendas (ou importe o CSV da corretora) para apurar.</div>`}
    ${d.avisos?.length ? `<div class="faixa atencao" style="margin-top:14px"><strong>Avisos do cálculo</strong><ul style="margin:6px 0 0 18px">${d.avisos.map((a) => `<li>${esc(a)}</li>`).join("")}</ul></div>` : ""}
    ${d.classes_fora_do_calculo?.length ? `<p class="pequeno mudo" style="margin-top:12px">Classes fora do cálculo mensal: ${d.classes_fora_do_calculo.map(esc).join(", ")}.</p>` : ""}
    <p class="pequeno mudo" style="margin-top:8px">${esc(d.exterior)}</p>
    <details class="painel" style="margin-top:14px"><summary><strong>Regras usadas</strong></summary>
      <ul style="margin:8px 0 0 18px"><li>Ações (swing trade): ${pct(d.regras.aliquota_comum * 100, 0)}, isentas quando as vendas de ações no mês não passam de ${brl(ctx.config.isencao_acoes)}.</li>
        <li>Day trade: ${pct(d.regras.aliquota_daytrade * 100, 0)}, sem isenção; prejuízo de day trade só compensa day trade.</li>
        <li>FIIs: ${pct(d.regras.aliquota_fii * 100, 0)} sobre o ganho, sem isenção. ETFs: ${pct(d.regras.aliquota_comum * 100, 0)}, sem isenção.</li>
        <li>Prejuízos do mesmo tipo são levados para os meses seguintes. DARF abaixo de ${brl(d.regras.darf_minimo)} acumula para o mês seguinte.</li>
        <li>O imposto retido na fonte (“dedo-duro”) é descontado${d.regras.abater_irrf ? "" : " (desligado nesta instalação)"}. Vencimento: último dia útil do mês seguinte.</li></ul></details>`;
}

function cartaoMes(m) {
  const status = m.pago ? `<span class="etiqueta verde">pago${m.pago_em ? ` em ${dataBR(m.pago_em)}` : ""}</span>`
    : m.darf_a_pagar > 0 ? (m.atrasado ? '<span class="etiqueta vermelha">vencido</span>' : '<span class="etiqueta">a pagar</span>') : m.acumulou_para_depois ? '<span class="etiqueta">acumula para o mês seguinte</span>' : '<span class="etiqueta verde">nada a pagar</span>';
  return `<div class="painel" style="margin-bottom:12px"><header style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px">
      <div><strong style="font-size:1.05rem">${mesAno(m.competencia)}</strong> ${status}</div>
      <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap"><span>DARF <strong>${brl(m.darf_a_pagar)}</strong>${m.darf_a_pagar > 0 ? ` · vence ${dataBR(m.vencimento)}` : ""}</span>
        ${m.darf_a_pagar > 0 ? `<button class="btn pequeno" data-darf-pagar="${esc(m.competencia)}" data-darf-valor="${m.darf_a_pagar}" data-darf-pago="${m.pago ? 1 : 0}">${m.pago ? "Desfazer pago" : "Marcar como pago"}</button>` : ""}</div></header>
    <div class="tabela-wrap" style="border:0"><table class="compacta" style="min-width:680px"><thead><tr><th>Tipo</th><th class="num">Vendas</th><th class="num">Resultado</th><th class="num">Isento</th><th class="num">Prejuízo usado</th><th class="num">Base</th><th class="num">Imposto</th></tr></thead><tbody>
      ${m.linhas.map((l) => `<tr><td style="padding:6px 8px">${esc(l.rotulo)}${l.observacao ? `<div class="pequeno mudo">${esc(l.observacao)}</div>` : ""}</td><td class="num">${brl(l.vendas)}</td><td class="num ${sinal(l.resultado)}">${mais(l.resultado)}</td>
        <td class="num">${l.ganho_isento ? brl(l.ganho_isento) : "—"}</td><td class="num">${l.prejuizo_usado ? brl(l.prejuizo_usado) : "—"}</td><td class="num">${brl(l.base_calculo)}</td><td class="num">${brl(l.imposto)}</td></tr>`).join("")}</tbody></table></div>
    <p class="pequeno mudo" style="margin-top:6px">Imposto bruto ${brl(m.imposto_bruto)} − IR retido ${brl(m.irrf)}${m.acumulado_de_meses_anteriores ? ` + acumulado de meses anteriores ${brl(m.acumulado_de_meses_anteriores)}` : ""}${m.darf_cripto ? ` · cripto: ${brl(m.darf_cripto)} (confirme o código do DARF)` : ""}.</p></div>`;
}

export function ligarImposto(raiz, ctx) {
  raiz.querySelector("#sel-ano-darf")?.addEventListener("change", (e) => ctx.mudarAno(Number(e.target.value)));
  raiz.querySelectorAll("[data-darf-pagar]").forEach((b) => b.addEventListener("click", () => {
    const comp = b.dataset.darfPagar;
    if (b.dataset.darfPago === "1") {
      tentar(async () => { await ctx.apiP("PUT", `invest/darf/${comp}`, { pago_em: "" }); aviso("Marcação desfeita."); await ctx.recarregar(); });
      return;
    }
    formulario({
      titulo: `Marcar DARF de ${mesAno(comp)} como pago`,
      valores: { pago_em: ctx.hoje.toISOString().slice(0, 10), valor: b.dataset.darfValor },
      campos: [{ nome: "pago_em", rotulo: "Data do pagamento (AAAA-MM-DD)", tipo: "texto", obrigatorio: true, grupo: "a" }, { nome: "valor", rotulo: "Valor pago", tipo: "dinheiro", grupo: "a" }],
      onSalvar: async (v) => { await ctx.apiP("PUT", `invest/darf/${comp}`, { pago_em: v.pago_em, valor: Number(v.valor) || 0 }); aviso("DARF marcado como pago."); await ctx.recarregar(); },
    });
  }));
}

// ------------------------------------------------------------- proventos
export function proventos(r, ctx) {
  if (r.bloqueado) return bloqueio(r.bloqueado, "O calendário de proventos");
  const d = r.dados;
  const meses = Object.entries(d.total_por_mes || {});
  const recebido = Object.entries(d.recebido_12m_por_mes || {});
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(190px,1fr))">
      <div style="--cor:var(--poup)"><div class="l">Previsto nos próximos 12 meses</div><div class="v">${brl(d.total)}</div><div class="p">cadastrados e estimados pelo histórico</div></div>
      <div style="--cor:var(--nec)"><div class="l">Recebido nos últimos 12 meses</div><div class="v">${brl(d.recebido_12m)}</div><div class="p">proventos marcados como pagos</div></div></div>
    ${meses.length ? `<section class="painel secao"><h3>Mês a mês</h3>
      <div class="tabela-wrap" style="border:0"><table class="compacta" style="min-width:420px"><tbody>${meses.map(([k, v]) => `<tr><td style="padding:6px 8px">${mesAno(k)}</td><td class="num"><strong>${brl(v)}</strong></td></tr>`).join("")}</tbody></table></div></section>` : ""}
    <section class="secao"><header style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px"><div><h2>Calendário</h2><p class="sub mudo">Pagamentos cadastrados e estimativas a partir do dividendo informado em cada ativo.</p></div>
      <div style="display:flex;gap:10px">${ctx.csv ? `<a class="btn" href="/api/p/${ctx.pid}/invest/export/proventos" download>Exportar CSV</a>` : ""}<button class="btn primario" id="b-provento">Novo provento</button></div></header>
      <div class="tabela-wrap">${d.itens.length ? `<table class="compacta" style="min-width:560px"><thead><tr><th>Pagamento</th><th>Ativo</th><th>Tipo</th><th class="num">Total</th><th>Origem</th></tr></thead><tbody>
        ${d.itens.map((i) => `<tr><td style="padding:6px 8px">${dataBR(i.data_pagamento)}</td><td><strong>${esc(i.ticker)}</strong></td><td>${esc(i.tipo)}</td><td class="num">${brl(i.total)}</td><td><span class="etiqueta ${i.origem === "cadastrado" ? "verde" : ""}">${i.origem === "cadastrado" ? "cadastrado" : "estimado"}</span></td></tr>`).join("")}</tbody></table>`
        : `<div class="vazio"><strong>Nada previsto</strong>Informe o dividendo de 12 meses dos ativos ou cadastre proventos anunciados.</div>`}</div></section>
    ${recebido.length ? `<section class="painel secao"><h3>Recebido por mês (últimos 12 meses)</h3><dl class="kv">${recebido.map(([k, v]) => `<dt>${mesAno(k)}</dt><dd>${brl(v)}</dd>`).join("")}</dl></section>` : ""}
    <p class="pequeno mudo" style="margin-top:12px">${esc(d.nota)}</p>`;
}

export function ligarProventos(raiz, ctx) {
  raiz.querySelector("#b-provento")?.addEventListener("click", () => formulario({
    titulo: "Novo provento",
    campos: [
      { nome: "ativo_id", rotulo: "Ativo", tipo: "select", opcoes: ctx.opcoesAtivos(), grupo: "a" },
      { nome: "tipo", rotulo: "Tipo", tipo: "select", opcoes: [["dividendo", "Dividendo"], ["jcp", "JCP"], ["rendimento", "Rendimento (FII)"]], grupo: "a" },
      { nome: "data_pagamento", rotulo: "Data de pagamento (AAAA-MM-DD)", tipo: "texto", obrigatorio: true, grupo: "b" },
      { nome: "valor_por_cota", rotulo: "Valor por cota", tipo: "numero", grupo: "b" },
      { nome: "quantidade", rotulo: "Quantidade", tipo: "numero", grupo: "b" },
      { nome: "status", rotulo: "Situação", tipo: "select", opcoes: [["previsto", "Previsto"], ["pago", "Pago"]], grupo: "c" },
    ],
    onSalvar: async (v) => {
      const lista = ctx.opcoesAtivos();
      const ticker = (lista.find(([id]) => String(id) === String(v.ativo_id)) || ["", ""])[1].split(" · ")[0];
      await ctx.apiP("POST", "invest_proventos", { ...v, ativo_id: Number(v.ativo_id), ticker, valor_por_cota: Number(String(v.valor_por_cota).replace(",", ".")) || 0, quantidade: Number(String(v.quantidade).replace(",", ".")) || 0 });
      aviso("Provento registrado.");
      await ctx.recarregar();
    },
  }));
}

// ------------------------------------------------------- CDI e Ibovespa
export function comparar(r, ctx) {
  if (r.bloqueado) return bloqueio(r.bloqueado, "A comparação com CDI e Ibovespa");
  const d = r.dados;
  const pts = d.pontos || [];
  return `
    <div class="resumo" style="grid-template-columns:repeat(auto-fit,minmax(190px,1fr))">
      <div style="--cor:var(--brand)"><div class="l">Sua carteira</div><div class="v">${pct(d.carteira_pct, 1)}</div><div class="p">rentabilidade no período, sem contar aportes</div></div>
      <div style="--cor:var(--poup)"><div class="l">CDI</div><div class="v">${d.tem_cdi ? pct(d.cdi_pct, 1) : "—"}</div><div class="p">${d.tem_cdi ? `carteira ${mais(d.carteira_vs_cdi, (x) => pct(x, 1))} frente ao CDI` : "atualize os índices"}</div></div>
      <div style="--cor:var(--des)"><div class="l">Ibovespa</div><div class="v">${d.tem_ibov && d.ibov_pct !== null ? pct(d.ibov_pct, 1) : "—"}</div><div class="p">${d.tem_ibov ? "no mesmo período" : "atualize os índices"}</div></div></div>
    <div style="display:flex;gap:10px;margin:14px 0;flex-wrap:wrap"><button class="btn" id="b-indices">Atualizar CDI e Ibovespa</button><button class="btn" id="b-foto2">Registrar o patrimônio de hoje</button></div>
    ${pts.length >= 2 ? `<div class="painel"><h3>Evolução acumulada (%)</h3>${linhas(pts.map((p) => dataBR(p.data)), [
      { nome: "Carteira", cor: "var(--brand)", valores: pts.map((p) => p.carteira_pct) },
      ...(d.tem_cdi ? [{ nome: "CDI", cor: "var(--poup)", valores: pts.map((p) => p.cdi_pct) }] : []),
      ...(d.tem_ibov ? [{ nome: "Ibovespa", cor: "var(--des)", valores: pts.map((p) => p.ibov_pct ?? 0) }] : []),
    ], { formatar: (v) => pct(v, 1) })}</div>` : `<div class="painel vazio"><strong>Poucos pontos para comparar</strong>A curva usa as “fotos” do patrimônio. Registre o patrimônio de hoje e volte em alguns dias.</div>`}
    ${d.aviso ? `<div class="faixa atencao" style="margin-top:14px">${esc(d.aviso)}</div>` : ""}
    <p class="pequeno mudo" style="margin-top:12px">${esc(d.nota)}</p>`;
}

export function ligarComparar(raiz, ctx) {
  raiz.querySelector("#b-indices")?.addEventListener("click", () => tentar(async () => {
    const r = await ctx.apiP("POST", "invest/indices/atualizar", {});
    aviso(r.novos_pontos ? `${r.novos_pontos} ponto(s) novo(s) de CDI e Ibovespa.` : "Índices já estão em dia.", false);
    if (r.erros?.length) aviso(r.erros.join(" · "), true);
    await ctx.recarregar();
  }));
  raiz.querySelector("#b-foto2")?.addEventListener("click", () => tentar(async () => { await ctx.apiP("POST", "invest/snapshot", {}); aviso("Foto do patrimônio registrada."); await ctx.recarregar(); }));
}

// --------------------------------------------------------------- posições
export function posicoes(r, ctx) {
  const d = r.dados;
  return `
    <div class="painel"><p>O diário de operações pode reconstruir a quantidade e o preço médio de cada ativo (método do preço médio). Compare com o que está cadastrado e aplique só se o diário estiver completo, desde a primeira compra.</p>
      <div style="display:flex;gap:10px;flex-wrap:wrap;margin-top:10px"><button class="btn" id="b-simular-pos" disabled>Simulação abaixo</button>
        <button class="btn primario" id="b-aplicar-pos" ${d.posicoes.some((p) => p.difere) || d.sem_cadastro?.some((p) => p.calculado_quantidade > 0 && p.classe) ? "" : "disabled"}>Aplicar posições do diário</button>
        ${ctx.csv ? `<a class="btn" href="/api/p/${ctx.pid}/invest/export/ativos" download>Exportar ativos (CSV)</a><a class="btn" href="/api/p/${ctx.pid}/invest/export/ops" download>Exportar operações (CSV)</a>` : ""}</div></div>
    <div class="tabela-wrap secao">${d.posicoes.length ? `<table class="compacta" style="min-width:780px"><thead><tr><th>Ativo</th><th class="num">Qtd. cadastrada</th><th class="num">Qtd. do diário</th><th class="num">PM cadastrado</th><th class="num">PM do diário</th><th class="num">Resultado realizado</th><th></th></tr></thead><tbody>
      ${d.posicoes.map((p) => `<tr><td style="padding:6px 8px"><strong>${esc(p.ticker)}</strong></td><td class="num">${esc(fmtQtd(p.cadastrado_quantidade))}</td><td class="num"><strong>${esc(fmtQtd(p.calculado_quantidade))}</strong></td>
        <td class="num">${brl(p.cadastrado_preco_medio)}</td><td class="num"><strong>${brl(p.calculado_preco_medio)}</strong></td><td class="num ${sinal(p.resultado_realizado)}">${mais(p.resultado_realizado)}</td>
        <td>${p.difere ? '<span class="etiqueta vermelha">difere</span>' : '<span class="etiqueta verde">confere</span>'}</td></tr>`).join("")}</tbody></table>`
      : `<div class="vazio"><strong>Sem operações</strong>Registre operações ou importe o CSV da corretora (aba Premissas e dados).</div>`}</div>
    ${d.sem_cadastro?.length ? `<div class="faixa atencao" style="margin-top:14px"><strong>Ativos do diário sem cadastro</strong><p class="pequeno" style="margin:4px 0 0">Ao aplicar, os que têm posição e classe reconhecida são cadastrados (a classe vem do código do ativo; revise depois).</p><ul style="margin:6px 0 0 18px">${d.sem_cadastro.map((p) => `<li>${esc(p.ticker)}: ${esc(fmtQtd(p.calculado_quantidade))} a ${brl(p.calculado_preco_medio)}${p.classe ? "" : " · classe não reconhecida"}</li>`).join("")}</ul></div>` : ""}
    ${d.avisos?.length ? `<div class="faixa atencao" style="margin-top:14px"><strong>Avisos</strong><ul style="margin:6px 0 0 18px">${d.avisos.map((a) => `<li>${esc(a)}</li>`).join("")}</ul></div>` : ""}
    <p class="pequeno mudo" style="margin-top:12px">${esc(d.nota)}</p>`;
}

export function ligarPosicoes(raiz, ctx) {
  raiz.querySelector("#b-aplicar-pos")?.addEventListener("click", () => tentar(async () => {
    if (!(await confirmar("Aplicar as posições do diário?", "A quantidade e o preço médio dos ativos que diferem serão substituídos pelos calculados a partir das operações, e os ativos que só existem no diário serão cadastrados.", "Aplicar"))) return;
    const r = await ctx.apiP("POST", "invest/posicoes/reconstruir", {});
    aviso(`${r.alterados} ativo(s) atualizado(s) e ${r.criados || 0} cadastrado(s).`);
    if (r.avisos?.length) aviso(r.avisos.join(" · "), true);
    await ctx.recarregar();
  }));
}
