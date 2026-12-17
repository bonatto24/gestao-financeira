// Categorias: nomes, emojis e descrições usados nos lançamentos.
import { $, aviso, confirmar, esc, icone, tentar } from "../util.js";
import { S, apiP, carregarCadastros } from "../estado.js";

let raiz;
export async function render(el) { raiz = el; pintar(); }

function pintar() {
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Categorias</h1><p class="sub">${esc(S.pessoas.find((p) => p.id === S.pid)?.nome || "")} · organize para onde o dinheiro vai</p></div></header>
    <p class="mudo" style="margin:-8px 0 14px">Em categorias com <strong>Permite itens</strong> (como Mercado), cada lançamento pode ter uma lista de produtos; o valor do lançamento vira a soma dos itens.</p>
    <div class="tabela-wrap"><table style="min-width:720px"><thead><tr><th style="width:70px">Emoji</th><th style="width:220px">Nome</th><th>Descrição</th><th style="width:70px">Ativa</th><th style="width:110px" title="Permite lançar itens (produtos) dentro de um lançamento desta categoria, como no Mercado">Permite itens</th><th></th></tr></thead><tbody>
      ${S.categorias.map((c) => `<tr data-id="${c.id}"><td><input type="text" data-campo="emoji" value="${esc(c.emoji)}" aria-label="Emoji" maxlength="4"></td>
        <td><input type="text" data-campo="nome" value="${esc(c.nome)}" aria-label="Nome"></td><td><input type="text" data-campo="descricao" value="${esc(c.descricao)}" aria-label="Descrição"></td>
        <td style="text-align:center"><input type="checkbox" class="chk" data-campo="ativa" ${c.ativa ? "checked" : ""} aria-label="Ativa"></td>
        <td style="text-align:center"><input type="checkbox" class="chk" data-campo="itens" ${c.itens ? "checked" : ""} aria-label="Permite itens"></td>
        <td class="acoes"><button class="btn pequeno icone" data-excluir aria-label="Excluir ${esc(c.nome)}">${icone("lixo")}</button></td></tr>`).join("")}
      <tr class="nova" id="linha-nova"><td><input type="text" data-nova="emoji" placeholder="🙂" maxlength="4" aria-label="Emoji"></td><td><input type="text" data-nova="nome" placeholder="Nova categoria" aria-label="Nome"></td>
        <td><input type="text" data-nova="descricao" placeholder="Descrição (opcional)" aria-label="Descrição"></td><td></td><td></td>
        <td class="acoes"><button class="btn primario pequeno" data-adicionar>${icone("mais")}Adicionar</button></td></tr></tbody></table></div>`;
  raiz.onchange = async (e) => {
    const el = e.target, tr = el.closest("tr[data-id]");
    if (!tr || !el.dataset.campo) return;
    const v = el.type === "checkbox" ? el.checked : el.value;
    if (!(await tentar(() => apiP("PUT", `categorias/${tr.dataset.id}`, { [el.dataset.campo]: v })))) return recarregar();
    await carregarCadastros();
  };
  const adicionar = async () => {
    const g = (k) => $(`#linha-nova [data-nova="${k}"]`, raiz).value;
    if (!g("nome").trim()) return aviso("Dê um nome para a categoria.", true);
    if (await tentar(() => apiP("POST", "categorias", { emoji: g("emoji"), nome: g("nome"), descricao: g("descricao"), ordem: S.categorias.length + 1 }))) {
      await recarregar(); $('#linha-nova [data-nova="nome"]', raiz).focus();
    }
  };
  raiz.onkeydown = (e) => { if (e.key === "Enter" && e.target.closest("#linha-nova")) { e.preventDefault(); adicionar(); } };
  raiz.onclick = async (e) => {
    if (e.target.closest("[data-adicionar]")) return adicionar();
    const b = e.target.closest("[data-excluir]");
    if (!b) return;
    const c = S.categorias.find((x) => x.id === Number(b.closest("tr").dataset.id));
    if (!(await confirmar("Excluir categoria?", `Os lançamentos que usam “${c.nome}” ficam sem categoria. Se preferir, desmarque “Ativa” para escondê-la.`))) return;
    await tentar(() => apiP("DELETE", `categorias/${c.id}`));
    await recarregar();
  };
}
async function recarregar() { await carregarCadastros(); pintar(); }
