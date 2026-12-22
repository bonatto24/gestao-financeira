// Cartões de crédito: limite, fechamento e cor.
import { $, brl, esc, icone } from "../util.js";
import { S, apiP, carregarCadastros } from "../estado.js";
import { formCartao } from "../forms.js";

let raiz;
export async function render(el) { raiz = el; pintar(); }

function pintar() {
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Cartões</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · cadastre quantos precisar</p></div>
      <button class="btn primario" id="novo">${icone("mais")}Novo cartão</button></header>
    ${S.cartoes.length ? `<div class="grade-cartoes">${S.cartoes.map((c) => `
      <div class="cartao-card" style="--cor:${esc(c.cor)};opacity:${c.ativo ? 1 : .55}">
        <div style="display:flex;justify-content:space-between;align-items:start"><div><div class="n">${esc(c.nome)}</div><div class="b">${esc(c.banco || " ")}</div></div>
          <button class="btn pequeno icone" data-editar="${c.id}" style="background:rgba(255,255,255,.2);border-color:transparent;color:#fff" aria-label="Editar ${esc(c.nome)}">${icone("editar")}</button></div>
        <div><div class="u">${brl(c.limite)}</div><div class="meta"><span>Limite total</span><span>${c.dia_fechamento ? "Fecha dia " + c.dia_fechamento : "Fechamento não informado"}</span></div></div></div>`).join("")}</div>`
      : `<div class="painel vazio"><strong>Nenhum cartão ainda</strong>Cadastre seus cartões para ver limite usado e fatura em cada mês, e para escolher o cartão nos lançamentos.</div>`}`;
  $("#novo", raiz).onclick = () => formCartao({ onSalvar: recarregar });
  raiz.onclick = (e) => {
    const b = e.target.closest("[data-editar]");
    if (!b) return;
    const c = S.cartoes.find((x) => x.id === Number(b.dataset.editar));
    formCartao({ id: c.id, valores: c, onSalvar: recarregar, onExcluir: recarregar });
  };
}
async function recarregar() { await carregarCadastros(); pintar(); }
