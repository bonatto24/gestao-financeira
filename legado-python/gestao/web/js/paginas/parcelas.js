// Compras parceladas: cadastre uma vez, as parcelas aparecem sozinhas em cada mês.
import { $, MESES, aviso, brl, esc, icone } from "../util.js";
import { S, apiP } from "../estado.js";
import { formParcelamento, mesAtualTexto } from "../forms.js";

let lista = [], raiz, mostrarQuitadas = false;

export async function render(el) {
  raiz = el;
  lista = await apiP("GET", "parcelamentos");
  pintar();
}

const fmtMes = (s) => { const [a, m] = s.split("-").map(Number); return `${MESES[m - 1].slice(0, 3)}/${a}`; };

function pintar() {
  const ativas = lista.filter((p) => p.ativo), quit = lista.filter((p) => !p.ativo);
  const mostra = mostrarQuitadas ? lista : ativas;
  const mensal = ativas.filter((p) => p.pagas < p.parcelas && p.inicio <= mesAtualTexto(S.hoje.getFullYear(), S.hoje.getMonth() + 1))
    .reduce((a, p) => a + p.valor_parcela_efetivo, 0);
  const devedor = ativas.reduce((a, p) => a + p.saldo_devedor, 0);
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Parcelas</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · compras e empréstimos parcelados no cartão</p></div>
      <button class="btn primario" id="nova">${icone("mais")}Nova compra parcelada</button></header>
    <div class="resumo" style="grid-template-columns:repeat(3,minmax(0,1fr))">
      <div style="--cor:var(--parc)"><div class="l">Parcelas em andamento</div><div class="v">${ativas.length}</div></div>
      <div style="--cor:var(--nec)"><div class="l">Pagando por mês agora</div><div class="v">${brl(mensal)}</div></div>
      <div style="--cor:var(--vermelho)"><div class="l">Ainda falta pagar</div><div class="v">${brl(devedor)}</div></div></div>
    <section class="secao"><header><div><h2>${mostrarQuitadas ? "Todas as compras" : "Em andamento"}</h2></div>
      ${quit.length ? `<label class="pequeno" style="display:flex;gap:8px;align-items:center;cursor:pointer"><input type="checkbox" id="ver-quit" class="chk" ${mostrarQuitadas ? "checked" : ""}>Mostrar ${quit.length} quitada(s)</label>` : ""}</header>
      <div class="tabela-wrap">${mostra.length ? `<table style="min-width:860px"><thead><tr><th>Compra</th><th>Cartão</th><th>Primeira</th><th>Última</th><th style="min-width:170px">Progresso</th><th class="num">Parcela</th><th class="num">Total</th><th class="num">Falta pagar</th><th></th></tr></thead><tbody>
        ${mostra.map((p) => `<tr style="${p.ativo ? "" : "opacity:.6"}"><td style="padding:10px 8px"><strong>${esc(p.descricao)}</strong></td><td>${esc(p.cartao_nome || "—")}</td>
          <td>${fmtMes(p.inicio)}</td><td>${fmtMes(p.fim)}</td>
          <td><div style="display:flex;align-items:center;gap:8px"><div class="barra-linha" style="display:block;flex:1"><div class="trilho"><i style="width:${(p.pagas / p.parcelas) * 100}%;background:var(--parc)"></i></div></div><span class="pequeno mudo" style="white-space:nowrap">${p.pagas}/${p.parcelas}</span></div></td>
          <td class="num"><strong>${brl(p.valor_parcela_efetivo)}</strong></td><td class="num">${brl(p.valor_total)}</td><td class="num">${brl(p.saldo_devedor)}</td>
          <td class="acoes"><button class="btn pequeno icone" data-editar="${p.id}" aria-label="Editar ${esc(p.descricao)}">${icone("editar")}</button></td></tr>`).join("")}</tbody></table>`
      : `<div class="vazio"><strong>Nenhuma compra parcelada</strong>Parcelou algo no cartão? Cadastre aqui e as parcelas entram sozinhas em cada mês.</div>`}</div></section>`;
  $("#nova", raiz).onclick = () => formParcelamento({ inicioPadrao: mesAtualTexto(S.hoje.getFullYear(), S.hoje.getMonth() + 1), onSalvar: recarregar });
  $("#ver-quit", raiz)?.addEventListener("change", (e) => { mostrarQuitadas = e.target.checked; pintar(); });
  raiz.onclick = (e) => {
    const b = e.target.closest("[data-editar]");
    if (!b) return;
    const p = lista.find((x) => x.id === Number(b.dataset.editar));
    formParcelamento({ id: p.id, valores: { ...p, valor_parcela: p.valor_parcela }, onSalvar: recarregar, onExcluir: recarregar });
  };
}

async function recarregar() { lista = await apiP("GET", "parcelamentos"); pintar(); }
