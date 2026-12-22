// Entradas fixas: cadastradas uma vez, aparecem automaticamente em todos os meses.
import { $, MESES, aviso, brl, confirmar, esc, icone, lerValor, num2, tentar, CLASSE_TIPO } from "../util.js";
import { S, apiP, pagamentoParaCampos, valorPagamento } from "../estado.js";
import { inputDia, inputTexto, inputValor, selectCategoria, selectPagamento, selectTipo } from "../campos.js";

let lista = [], raiz, novo = { tipo: "Necessidades", categoria_id: "", pagamento: "pix" };

export async function render(el) {
  raiz = el;
  lista = await apiP("GET", "fixas");
  pintar();
}

const mesInput = (v, campo, rotulo) => `<input type="month" data-campo="${campo}" value="${esc(v || "")}" aria-label="${rotulo}">`;

function linha(f) {
  return `<tr data-id="${f.id}"><td style="min-width:210px">${inputTexto(f.descricao, "descricao", "Descrição")}</td><td style="width:60px">${inputDia(f.dia)}</td>
    <td style="width:140px">${selectTipo(f.tipo)}</td><td style="width:120px">${inputValor(f.valor)}</td><td style="min-width:150px">${selectCategoria(f.categoria_id)}</td>
    <td style="min-width:185px">${selectPagamento(valorPagamento(f))}</td><td style="min-width:130px">${inputTexto(f.observacao, "observacao", "Observações")}</td>
    <td style="width:140px">${mesInput(f.inicio, "inicio", "Vale a partir de")}</td><td style="width:140px">${mesInput(f.fim, "fim", "Vale até")}</td>
    <td class="acoes"><button class="btn pequeno icone" data-excluir aria-label="Excluir">${icone("lixo")}</button></td></tr>`;
}

function pintar() {
  const rec = lista.filter((f) => f.tipo === "Renda" && !f.fim).reduce((a, f) => a + f.valor, 0);
  const desp = lista.filter((f) => f.tipo !== "Renda" && !f.fim).reduce((a, f) => a + f.valor, 0);
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Entradas fixas</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · salário, aluguel, assinaturas e tudo que se repete todo mês</p></div></header>
    <div class="faixa info" style="margin-bottom:14px">Cadastre uma vez: a entrada aparece em todos os meses, em qualquer ano. Mudanças valem para os meses que ainda não foram pagos nem alterados à mão. Use “a partir de” e “até” para valores que mudam ao longo do tempo.</div>
    <div class="resumo" style="grid-template-columns:repeat(3,minmax(0,1fr))"><div style="--cor:var(--renda)"><div class="l">Receitas fixas por mês</div><div class="v">${brl(rec)}</div></div>
      <div style="--cor:var(--nec)"><div class="l">Despesas fixas por mês</div><div class="v">${brl(desp)}</div></div>
      <div style="--cor:${rec - desp < 0 ? "var(--vermelho)" : "var(--verde)"}"><div class="l">Sobra fixa por mês</div><div class="v">${brl(rec - desp)}</div></div></div>
    <section class="secao"><div class="tabela-wrap"><table style="min-width:1500px"><thead><tr><th>Descrição</th><th>Dia</th><th>Tipo</th><th class="num">Valor</th><th>Categoria</th><th>Pagamento</th><th>Observações</th><th>A partir de</th><th>Até</th><th></th></tr></thead>
      <tbody>${lista.map(linha).join("")}
      <tr class="nova" id="linha-nova"><td><input type="text" data-nova="descricao" placeholder="Nova entrada fixa…" aria-label="Descrição"></td>
        <td><input type="text" inputmode="numeric" class="num" data-nova="dia" placeholder="dia" maxlength="2" aria-label="Dia" style="max-width:52px"></td>
        <td>${selectTipo(novo.tipo)}</td><td><input type="text" inputmode="decimal" class="num" data-nova="valor" placeholder="0,00" aria-label="Valor"></td>
        <td>${selectCategoria(novo.categoria_id)}</td><td>${selectPagamento(novo.pagamento)}</td><td><input type="text" data-nova="observacao" placeholder="Observações" aria-label="Observações"></td>
        <td>${mesInput("", "inicio", "A partir de").replace("data-campo", "data-nova")}</td><td></td>
        <td class="acoes"><button class="btn primario pequeno" data-adicionar>${icone("mais")}Adicionar</button></td></tr></tbody></table></div></section>`;
  raiz.onchange = onChange; raiz.onclick = onClick;
  raiz.onkeydown = (e) => { if (e.key === "Enter" && e.target.closest("#linha-nova") && e.target.tagName === "INPUT") { e.preventDefault(); adicionar(); } };
}

async function onChange(e) {
  const el = e.target, campo = el.dataset.campo, tr = el.closest("tr[data-id]");
  if (!tr) {
    if (campo === "tipo") { novo.tipo = el.value; el.closest("div").className = `tipo-${CLASSE_TIPO[el.value]}`; }
    if (campo === "categoria_id") novo.categoria_id = el.value;
    if (campo === "pagamento") novo.pagamento = el.value;
    if (el.dataset.nova === "valor") el.value = el.value ? num2(lerValor(el.value)) : "";
    return;
  }
  let corpo;
  if (campo === "valor") corpo = { valor: lerValor(el.value) };
  else if (campo === "dia") corpo = { dia: parseInt(el.value, 10) || 1 };
  else if (campo === "pagamento") corpo = pagamentoParaCampos(el.value);
  else if (campo === "categoria_id") corpo = { categoria_id: el.value || null };
  else if (campo === "inicio" || campo === "fim") corpo = { [campo]: el.value || null };
  else corpo = { [campo]: el.value };
  const f = await tentar(() => apiP("PUT", `fixas/${tr.dataset.id}`, corpo));
  if (!f) { lista = await apiP("GET", "fixas"); return pintar(); }
  lista = lista.map((x) => (x.id === f.id ? f : x));
  if (campo === "valor") el.value = num2(f.valor);
  if (campo === "tipo" || campo === "valor") pintarSemPerderFoco();
}

function pintarSemPerderFoco() {
  const rec = lista.filter((f) => f.tipo === "Renda" && !f.fim).reduce((a, f) => a + f.valor, 0);
  const desp = lista.filter((f) => f.tipo !== "Renda" && !f.fim).reduce((a, f) => a + f.valor, 0);
  const vs = raiz.querySelectorAll(".resumo .v");
  vs[0].textContent = brl(rec); vs[1].textContent = brl(desp); vs[2].textContent = brl(rec - desp);
}

async function adicionar() {
  const g = (k) => $(`#linha-nova [data-nova="${k}"]`, raiz).value;
  const descricao = g("descricao").trim();
  if (!descricao) { aviso("Dê um nome para a entrada fixa.", true); return; }
  const corpo = { descricao, dia: parseInt(g("dia"), 10) || 1, tipo: novo.tipo, valor: lerValor(g("valor")),
    categoria_id: novo.categoria_id || null, ...pagamentoParaCampos(novo.pagamento), observacao: g("observacao"), inicio: g("inicio") || null };
  if (!(await tentar(() => apiP("POST", "fixas", corpo)))) return;
  lista = await apiP("GET", "fixas");
  pintar();
  $('#linha-nova [data-nova="descricao"]', raiz).focus();
}

async function onClick(e) {
  if (e.target.closest("[data-adicionar]")) return adicionar();
  const b = e.target.closest("[data-excluir]");
  if (!b) return;
  const tr = b.closest("tr"), f = lista.find((x) => x.id === Number(tr.dataset.id));
  if (!(await confirmar("Excluir entrada fixa?", `“${f.descricao}” deixa de aparecer nos meses que ainda não foram pagos. O que já foi pago continua no histórico. Para só encerrar a partir de um mês, preencha “Até”.`))) return;
  await tentar(() => apiP("DELETE", `fixas/${f.id}`));
  lista = await apiP("GET", "fixas");
  pintar();
}
