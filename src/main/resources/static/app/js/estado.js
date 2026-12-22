// Estado global simples do app.
import { api } from "./util.js";

export const S = {
  pessoas: [], pid: null, hoje: new Date(),
  categorias: [], cartoes: [], metas: [],
  usuario: null, plano: null,
};

const CHAVE = "gestao.pessoa";
const guardar = (v) => { try { localStorage.setItem(CHAVE, v); } catch { /* sem armazenamento */ } };
const lembrado = () => { try { return localStorage.getItem(CHAVE); } catch { return null; } };

export async function carregarBase() {
  const est = await api("GET", "/api/estado");
  S.pessoas = est.pessoas;
  S.usuario = est.usuario;
  S.plano = est.plano;
  S.hoje = new Date(est.hoje + "T12:00:00");
  if (!S.pessoas.some((p) => p.id === S.pid)) {
    const salvo = Number(lembrado());
    S.pid = S.pessoas.find((p) => p.id === salvo)?.id ?? S.pessoas[0]?.id ?? null;
  }
  return est;
}

export function escolherPessoa(id) {
  S.pid = id;
  guardar(String(id));
}

export const pessoaAtual = () => S.pessoas.find((p) => p.id === S.pid);
export const apiP = (metodo, recurso, corpo) => api(metodo, `/api/p/${S.pid}/${recurso}`, corpo);

export async function carregarCadastros() {
  if (!S.pid) return;
  [S.categorias, S.cartoes, S.metas] = await Promise.all([
    apiP("GET", "categorias"), apiP("GET", "cartoes"), apiP("GET", "metas"),
  ]);
}

export const rotuloCategoria = (c) => `${c.emoji ? c.emoji + " " : ""}${c.nome}`;
export const categoriaPorId = (id) => S.categorias.find((c) => c.id === id);
export const cartaoPorId = (id) => S.cartoes.find((c) => c.id === id);
export const nomeCartao = (c) => (c.banco ? `${c.nome} · ${c.banco}` : c.nome);

/** Opções de "Pagamento": cartões cadastrados + Pix/Dinheiro/Débito. */
export function opcoesPagamento() {
  return [
    ...S.cartoes.filter((c) => c.ativo).map((c) => [`cartao:${c.id}`, nomeCartao(c)]),
    ["pix", "Pix"], ["dinheiro", "Dinheiro"], ["debito", "Débito"],
  ];
}
export const valorPagamento = (l) => (l.forma === "cartao" && l.cartao_id ? `cartao:${l.cartao_id}` : l.forma === "cartao" ? "pix" : l.forma);
export function pagamentoParaCampos(v) {
  if (v.startsWith("cartao:")) return { forma: "cartao", cartao_id: Number(v.split(":")[1]) };
  return { forma: v, cartao_id: null };
}
