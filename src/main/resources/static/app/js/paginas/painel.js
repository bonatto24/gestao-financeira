// Painel do mês: termômetro, resumo 50/30/20, cartões, gráficos e as três tabelas.
import { $, MESES, aviso, brl, confirmar, esc, icone, lerValor, num2, pct, tentar, CLASSE_TIPO } from "../util.js";
import { S, apiP, pagamentoParaCampos, valorPagamento } from "../estado.js";
import { anel, area, barrasH, termometro } from "../graficos.js";
import { inputDia, inputTexto, inputValor, selectCategoria, selectPagamento, selectTipo } from "../campos.js";
import { formCopiarMes, formParcelamento, formRendaPlanejada, mesAtualTexto } from "../forms.js";
import { abrirCompra, abrirItens } from "../mercado_forms.js";

let d = null;            // dados do mês
let ctx = null;          // {ano, mes}
let raiz = null;
let novo = { dia: "", tipo: "Desejos", categoria_id: "", pagamento: "pix", pago: true };

const irPara = (ano, mes) => { location.hash = `#/painel/${ano}/${mes}`; };
const deslocar = (ano, mes, delta) => {
  const i = ano * 12 + (mes - 1) + delta;
  return [Math.floor(i / 12), (i % 12) + 1];
};

export async function render(el, { ano, mes }) {
  raiz = el; ctx = { ano, mes };
  d = await apiP("GET", `mes/${ano}/${mes}`);
  const ehHoje = S.hoje.getFullYear() === ano && S.hoje.getMonth() + 1 === mes;
  novo.dia = ehHoje ? String(S.hoje.getDate()) : "";
  const [aa, am] = deslocar(ano, mes, -1), [pa, pm] = deslocar(ano, mes, 1);
  el.innerHTML = `
    <header class="cabeca">
      <div><h1>${MESES[mes - 1]} de ${ano}</h1>
        <p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")}</p></div>
      <div class="periodo">
        <button class="btn icone" id="mes-ant" aria-label="Mês anterior">${icone("esq")}</button>
        <span class="atual">${MESES[mes - 1].slice(0, 3)} ${ano}</span>
        <button class="btn icone" id="mes-prox" aria-label="Próximo mês">${icone("dir")}</button>
        ${ehHoje ? "" : `<button class="btn" id="mes-hoje">Ir para hoje</button>`}
      </div>
    </header>
    <div id="bloco-resumo"></div>
    <div id="bloco-tabelas"></div>`;
  $("#mes-ant", el).onclick = () => irPara(aa, am);
  $("#mes-prox", el).onclick = () => irPara(pa, pm);
  $("#mes-hoje", el)?.addEventListener("click", () => irPara(S.hoje.getFullYear(), S.hoje.getMonth() + 1));
  pintarResumo();
  pintarTabelas();
}

async function recarregar() {
  d = await apiP("GET", `mes/${ctx.ano}/${ctx.mes}`);
  pintarResumo();
}

// ----------------------------------------------------------------- resumo
function pintarResumo() {
  const t = d.totais, p = t.previsto, tm = d.termometro, b = d.baldes;
  const usaPlanejada = t.renda <= 0 && d.base_renda > 0;
  const itens = [
    ["Receitas", t.renda, p.renda, "var(--renda)"],
    ["Necessidades", t.necessidades, p.necessidades, "var(--nec)"],
    ["Desejos", t.desejos, p.desejos, "var(--des)"],
    ["Poupança", t.poupanca, p.poupanca, "var(--poup)"],
    ["Parcelas no cartão", t.parcelas, p.parcelas, "var(--parc)"],
    ["Total gasto", t.gasto_total, p.gasto_total, "var(--ink)"],
  ];
  const nomeBalde = { necessidades: ["Necessidades", "var(--nec)"], desejos: ["Desejos", "var(--des)"], poupanca: ["Poupança", "var(--poup)"] };
  const ativos = d.cartoes.filter((c) => c.ativo);

  $("#bloco-resumo", raiz).innerHTML = `
    <section class="termo ${tm.nivel}" aria-label="Termômetro financeiro">
      <div>
        <div class="nivel"><span class="grande">${pct(tm.pct)}</span><span class="rot">${esc(tm.rotulo)}</span></div>
        <p class="msg">${esc(tm.mensagem)}</p>
        <p class="pequeno mudo" style="margin-top:8px">
          ${d.base_renda > 0 ? `Base de cálculo: ${usaPlanejada ? "renda planejada" : "receitas recebidas"} de ${brl(d.base_renda)}.` : "Nenhuma receita marcada como recebida neste mês."}
          <button class="btn pequeno" id="renda-plan" style="margin-left:6px">Definir renda planejada</button></p>
      </div>
      <div class="saldo"><div class="l">Saldo do mês</div>
        <div class="v ${t.saldo < 0 ? "neg" : ""}">${brl(t.saldo)}</div>
        <div class="l">Previsto: ${brl(p.saldo)}</div></div>
      <div class="escala">${termometro(tm.pct, tm.limite_verde)}</div>
    </section>

    <div class="resumo" role="list">
      ${itens.map(([l, v, pv, c]) => `<div role="listitem" style="--cor:${c}"><div class="l">${l}</div>
        <div class="v">${brl(v)}</div><div class="p">Previsto ${brl(pv)}</div></div>`).join("")}
    </div>

    <section class="secao"><header><div><h2>Regra ${d.config.pct_necessidades}/${d.config.pct_desejos}/${d.config.pct_poupanca}</h2>
      <p class="sub">Quanto de cada fatia da renda ainda pode ser usado.</p></div></header>
      <div class="grade c3">
      ${Object.entries(b).map(([k, v]) => {
        const [nome, cor] = nomeBalde[k];
        const sobra = v.restante;
        return `<div class="painel balde">${anel({ valor: v.gasto, total: v.meta, cor, rotulo: "usado" })}
          <div class="info"><div class="t">${nome} · ${v.pct_meta}%</div>
          <div class="r ${sobra < 0 ? "neg" : ""}">${sobra < 0 ? "Passou " + brl(-sobra) : "Restam " + brl(sobra)}</div>
          <div class="m">Gasto ${brl(v.gasto)} de ${brl(v.meta)}</div></div></div>`;
      }).join("")}</div></section>

    <section class="secao"><header><div><h2>Cartões</h2><p class="sub">Fatura do mês: compras pagas no cartão mais parcelas.</p></div></header>
      ${ativos.length ? `<div class="grade-cartoes">${ativos.map((c) => `
        <div class="cartao-card" style="--cor:${esc(c.cor)}">
          <div><div class="n">${esc(c.nome)}</div><div class="b">${esc(c.banco || "&nbsp;")}</div></div>
          <div><div class="u">${brl(c.usado)}</div>
            <div class="barra"><i style="width:${Math.min(c.pct_usado, 100)}%"></i></div>
            <div class="meta"><span>Disponível ${brl(c.disponivel)}</span><span>${c.limite ? "de " + brl(c.limite) : "sem limite"}</span></div>
            ${c.dia_fechamento ? `<div class="meta" style="margin-top:2px"><span>Fecha dia ${c.dia_fechamento}</span><span>Parcelas ${brl(c.parcelas)}</span></div>` : ""}
          </div></div>`).join("")}</div>`
        : `<div class="painel vazio"><strong>Nenhum cartão cadastrado</strong>Cadastre seus cartões em <a href="#/cartoes">Cartões</a> para acompanhar limite e fatura.</div>`}
    </section>

    <div class="grade c2 secao">
      <div class="painel"><h3>Para onde o dinheiro está indo</h3>
        ${barrasH(d.por_categoria.slice(0, 10).map((c) => ({ rotulo: `${c.emoji} ${c.nome}`, valor: c.total })))}</div>
      <div class="painel"><h3>Gastos por dia</h3>
        ${area(d.por_dia.map((x) => ({ x: x.dia, y: x.total, titulo: `Dia ${x.dia}` })), { cor: "var(--des)", marcarZero: false })}
        <p class="pequeno mudo">Necessidades, desejos e parcelas pagos em cada dia.${d.assinaturas ? ` Assinaturas no mês: ${brl(d.assinaturas)}.` : ""}</p></div>
    </div>`;
  $("#renda-plan", raiz).onclick = () => formRendaPlanejada({
    ano: ctx.ano, mes: ctx.mes, atual: d.renda_planejada || null, padrao: d.config.renda_planejada, onSalvar: recarregar });
}

// ---------------------------------------------------------------- tabelas
const eFixa = (l) => l.fixa_id != null;

function linhaHtml(l) {
  return `<tr data-id="${l.id}" class="${l.pago ? "" : "nao-pago"}">
    <td style="width:34px;text-align:center"><input type="checkbox" class="chk" data-campo="pago" ${l.pago ? "checked" : ""} aria-label="${l.tipo === "Renda" ? "Recebido" : "Pago"}"></td>
    <td style="width:60px">${inputDia(l.dia)}</td>
    <td style="min-width:200px">${inputTexto(l.descricao, "descricao", "Descrição")}${l.editado ? '<span class="editado" title="Valor alterado só neste mês"></span>' : ""}</td>
    <td style="width:140px">${selectTipo(l.tipo)}</td>
    <td style="min-width:150px">${selectCategoria(l.categoria_id)}</td>
    <td style="min-width:185px">${selectPagamento(valorPagamento(l))}</td>
    <td style="width:120px">${l.n_itens ? `<input type="text" class="num" value="${num2(l.valor)}" readonly title="Soma dos ${l.n_itens} itens. Para mudar, edite os itens." aria-label="Valor (soma dos itens)">` : inputValor(l.valor)}</td>
    <td style="min-width:140px">${inputTexto(l.observacao, "observacao", "Observações")}</td>
    <td class="acoes">${l.categoria_itens || l.n_itens ? `<button class="btn pequeno" data-acao="itens" title="Produtos desta compra">${l.n_itens ? `${l.n_itens} itens` : "Itens"}</button> ` : ""}<button class="btn pequeno icone" data-acao="excluir" aria-label="Excluir lançamento">${icone("lixo")}</button></td></tr>`;
}

const cabecalho = `<thead><tr><th></th><th>Dia</th><th>Descrição</th><th>Tipo</th><th>Categoria</th><th>Pagamento</th><th class="num">Valor</th><th>Observações</th><th></th></tr></thead>`;

function linhaNova() {
  return `<tr class="nova" id="linha-nova">
    <td style="text-align:center"><input type="checkbox" class="chk" data-nova="pago" ${novo.pago ? "checked" : ""} aria-label="Já pago"></td>
    <td><input type="text" inputmode="numeric" class="num" data-nova="dia" value="${esc(novo.dia)}" placeholder="dia" maxlength="2" aria-label="Dia" style="max-width:52px"></td>
    <td><input type="text" data-nova="descricao" placeholder="Nova despesa ou receita…" aria-label="Descrição"></td>
    <td>${selectTipo(novo.tipo, "tipo")}</td>
    <td>${selectCategoria(novo.categoria_id)}</td>
    <td>${selectPagamento(novo.pagamento)}</td>
    <td><input type="text" inputmode="decimal" class="num" data-nova="valor" placeholder="0,00" aria-label="Valor"></td>
    <td><input type="text" data-nova="observacao" placeholder="Observações" aria-label="Observações"></td>
    <td class="acoes"><button class="btn primario pequeno" data-acao="adicionar">${icone("mais")}Adicionar</button></td></tr>`;
}

function pintarTabelas() {
  const fixas = d.lancamentos.filter(eFixa), vari = d.lancamentos.filter((l) => !eFixa(l));
  const somaFixas = (f) => brl(d.lancamentos.filter(f).reduce((a, l) => a + l.valor, 0));
  $("#bloco-tabelas", raiz).innerHTML = `
    <section class="secao" id="sec-fixas"><header>
      <div><h2>Entradas fixas</h2><p class="sub">Vêm do cadastro e se repetem todo mês. Marque o que já foi pago ou recebido.</p></div>
      <div style="display:flex;gap:8px;flex-wrap:wrap">
        <button class="btn pequeno" data-acao="marcar-fixas" data-pago="1">Marcar todas como pagas</button>
        <button class="btn pequeno" data-acao="marcar-fixas" data-pago="0">Desmarcar todas</button>
        <a class="btn pequeno" href="#/fixas">Editar cadastro</a></div></header>
      <div class="tabela-wrap">${fixas.length ? `<table style="min-width:1150px">${cabecalho}<tbody>${fixas.map(linhaHtml).join("")}</tbody></table>`
        : `<div class="vazio"><strong>Sem entradas fixas neste mês</strong>Cadastre salário, aluguel, assinaturas e outras entradas em <a href="#/fixas">Entradas fixas</a>: elas aparecem em todos os meses.</div>`}</div>
    </section>

    <section class="secao" id="sec-variaveis"><header>
      <div><h2>Lançamentos do mês</h2><p class="sub">Gastos e receitas do dia a dia. Preencha a última linha e aperte <kbd>Enter</kbd>.</p></div>
      <button class="btn pequeno" data-acao="copiar-mes">Copiar de outro mês…</button></header>
      <div class="tabela-wrap"><table style="min-width:1150px">${cabecalho}<tbody id="corpo-variaveis">${vari.map(linhaHtml).join("")}${linhaNova()}</tbody></table></div>
    </section>

    <section class="secao" id="sec-parcelas"><header>
      <div><h2>Compras parceladas no cartão</h2><p class="sub">Calculadas a partir do cadastro de parcelas: nada para digitar todo mês.</p></div>
      <div style="display:flex;gap:8px"><a class="btn pequeno" href="#/parcelas">Gerenciar parcelas</a>
      <button class="btn primario pequeno" data-acao="nova-parcela">${icone("mais")}Nova compra parcelada</button></div></header>
      <div class="tabela-wrap">${d.parcelas.length ? `<table style="min-width:620px"><thead><tr><th>Compra</th><th>Cartão</th><th>Dia</th><th>Parcela</th><th class="num">Valor total</th><th class="num">Valor da parcela</th></tr></thead>
        <tbody>${d.parcelas.map((p) => `<tr><td style="padding:9px 8px">${esc(p.descricao)}</td><td>${esc(p.cartao_nome || "—")}</td><td>${p.dia}</td>
          <td>${p.parcela_atual} de ${p.parcelas}</td><td class="num">${brl(p.valor_total)}</td><td class="num"><strong>${brl(p.valor)}</strong></td></tr>`).join("")}
          <tr class="total"><td colspan="5">Total de parcelas no mês</td><td class="num">${brl(d.totais.parcelas)}</td></tr></tbody></table>`
        : `<div class="vazio"><strong>Nenhuma parcela neste mês</strong>Use “Nova compra parcelada” quando parcelar algo no cartão.</div>`}</div>
    </section>`;
  ligarEventos();
}

function ligarEventos() {
  const alvo = $("#bloco-tabelas", raiz);
  alvo.onchange = onChange;
  alvo.onclick = onClick;
  alvo.onkeydown = (e) => {
    if (e.key === "Enter" && e.target.closest("#linha-nova") && e.target.tagName === "INPUT" && e.target.type !== "checkbox") {
      e.preventDefault();
      adicionar();
    }
  };
}

const porId = (id) => d.lancamentos.find((l) => l.id === Number(id));

async function onChange(e) {
  const el = e.target;
  if (el.dataset.nova) { lerNovo(el); return; }
  const campo = el.dataset.campo;
  const tr = el.closest("tr[data-id]");
  if (!campo) return;
  if (!tr) { lerNovoSelect(el, campo); return; }
  const id = tr.dataset.id;
  let corpo;
  if (campo === "pago") corpo = { pago: el.checked };
  else if (campo === "valor") corpo = { valor: lerValor(el.value) };
  else if (campo === "dia") corpo = { dia: parseInt(el.value, 10) || 1 };
  else if (campo === "pagamento") corpo = pagamentoParaCampos(el.value);
  else if (campo === "categoria_id") corpo = { categoria_id: el.value || null };
  else corpo = { [campo]: el.value };
  const novoL = await tentar(() => apiP("PUT", `lancamentos/${id}`, corpo));
  if (!novoL) return recarregarTabelas();
  Object.assign(porId(id), novoL);
  // atualiza só o necessário na linha, sem tirar o foco
  tr.classList.toggle("nao-pago", !novoL.pago);
  if (campo === "valor") el.value = num2(novoL.valor);
  if (campo === "dia") el.value = novoL.dia;
  if (campo === "tipo") { tr.outerHTML = linhaHtml(porId(id)); }
  if (novoL.editado && !tr.querySelector(".editado") && campo !== "pago" && eFixa(novoL)) {
    tr.querySelector("[data-campo=descricao]")?.insertAdjacentHTML("afterend", '<span class="editado" title="Valor alterado só neste mês"></span>');
  }
  await recarregar();
}

function lerNovo(el) {
  const k = el.dataset.nova;
  if (k === "pago") novo.pago = el.checked;
  if (k === "dia") novo.dia = el.value;
  if (k === "valor") el.value = el.value ? num2(lerValor(el.value)) : "";
}

function lerNovoSelect(el, campo) {
  if (campo === "tipo") { novo.tipo = el.value; el.closest("div").className = `tipo-${CLASSE_TIPO[el.value]}`; }
  if (campo === "categoria_id") novo.categoria_id = el.value;
  if (campo === "pagamento") novo.pagamento = el.value;
}

async function adicionar() {
  const linha = $("#linha-nova", raiz);
  const val = (k) => linha.querySelector(`[data-nova="${k}"]`).value;
  const valor = lerValor(val("valor"));
  const descricao = val("descricao").trim();
  if (!descricao && !valor) { aviso("Preencha ao menos a descrição ou o valor.", true); return; }
  const dia = parseInt(val("dia"), 10) || (S.hoje.getFullYear() === ctx.ano && S.hoje.getMonth() + 1 === ctx.mes ? S.hoje.getDate() : 1);
  const corpo = {
    ano: ctx.ano, mes: ctx.mes, dia, descricao, tipo: novo.tipo, valor,
    categoria_id: novo.categoria_id || null, ...pagamentoParaCampos(novo.pagamento),
    pago: linha.querySelector('[data-nova="pago"]').checked, observacao: val("observacao"),
  };
  const l = await tentar(() => apiP("POST", "lancamentos", corpo));
  if (!l) return;
  await recarregarTabelas();
  $('#linha-nova [data-nova="descricao"]', raiz)?.focus();
}

async function recarregarTabelas() {
  d = await apiP("GET", `mes/${ctx.ano}/${ctx.mes}`);
  pintarResumo();
  pintarTabelas();
}

async function onClick(e) {
  const b = e.target.closest("[data-acao]");
  if (!b) return;
  const acao = b.dataset.acao;
  if (acao === "adicionar") return adicionar();
  if (acao === "excluir") {
    const id = b.closest("tr").dataset.id;
    const l = porId(id);
    if (!(await confirmar("Excluir lançamento?", `“${l.descricao || "Sem descrição"}” de ${brl(l.valor)} será removido.${eFixa(l) ? " Ele volta no mês seguinte se for uma entrada fixa; para parar de vez, edite o cadastro das fixas." : ""}`))) return;
    await tentar(() => apiP("DELETE", `lancamentos/${id}`));
    return recarregarTabelas();
  }
  if (acao === "itens") {
    const id = Number(b.closest("tr").dataset.id);
    const l = porId(id);
    if (l.n_itens) return abrirItens(id, recarregarTabelas);
    return abrirCompra({ lancamento: { id, ano: l.ano, mes: l.mes, dia: l.dia, descricao: l.descricao }, loja: "", aoSalvar: recarregarTabelas });
  }
  if (acao === "marcar-fixas") {
    const ids = d.lancamentos.filter(eFixa).map((l) => l.id);
    await tentar(() => apiP("POST", "lancamentos/marcar", { ids, pago: b.dataset.pago === "1" }));
    return recarregarTabelas();
  }
  if (acao === "copiar-mes") {
    return formCopiarMes({ ...ctx, onSalvar: async (n) => { aviso(`${n} lançamento(s) copiado(s).`); await recarregarTabelas(); } });
  }
  if (acao === "nova-parcela") {
    return formParcelamento({ inicioPadrao: mesAtualTexto(ctx.ano, ctx.mes), onSalvar: recarregarTabelas });
  }
}
