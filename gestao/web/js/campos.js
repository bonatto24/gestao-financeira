// Pedaços de HTML reutilizados nas tabelas editáveis.
import { CLASSE_TIPO, TIPOS, esc, num2 } from "./util.js";
import { S, opcoesPagamento, rotuloCategoria } from "./estado.js";

export const opcoes = (lista, atual) => lista.map(([v, r]) =>
  `<option value="${esc(v)}" ${String(v) === String(atual) ? "selected" : ""}>${esc(r)}</option>`).join("");

export function selectTipo(valor, campo = "tipo", rotulo = "Tipo") {
  return `<div class="tipo-${CLASSE_TIPO[valor] || "nec"}"><select data-campo="${campo}" aria-label="${rotulo}">${opcoes(TIPOS.map((t) => [t, t]), valor)}</select></div>`;
}

export function selectCategoria(valor, campo = "categoria_id") {
  const lista = S.categorias.filter((c) => c.ativa || c.id === valor).map((c) => [c.id, rotuloCategoria(c)]);
  return `<select data-campo="${campo}" aria-label="Categoria"><option value="">—</option>${opcoes(lista, valor)}</select>`;
}

export function selectPagamento(valor, campo = "pagamento") {
  return `<select data-campo="${campo}" aria-label="Forma de pagamento">${opcoes(opcoesPagamento(), valor)}</select>`;
}

export const inputValor = (v, campo = "valor") =>
  `<input type="text" inputmode="decimal" class="num" data-campo="${campo}" value="${num2(v)}" aria-label="Valor">`;

export const inputTexto = (v, campo, rotulo, extra = "") =>
  `<input type="text" data-campo="${campo}" value="${esc(v)}" aria-label="${rotulo}" ${extra}>`;

export const inputDia = (v, campo = "dia") =>
  `<input type="text" inputmode="numeric" class="num" data-campo="${campo}" value="${esc(v)}" maxlength="2" aria-label="Dia" style="max-width:52px">`;
