// Formulários em diálogo reutilizados em várias páginas.
import { MESES, TIPOS, formulario, FORMAS } from "./util.js";
import { S, apiP, nomeCartao, rotuloCategoria } from "./estado.js";

const optCategorias = () => [["", "— sem categoria —"], ...S.categorias.filter((c) => c.ativa).map((c) => [c.id, rotuloCategoria(c)])];
const optCartoes = () => [["", "— nenhum —"], ...S.cartoes.filter((c) => c.ativo).map((c) => [c.id, nomeCartao(c)])];
export const mesAtualTexto = (ano, mes) => `${ano}-${String(mes).padStart(2, "0")}`;

export function formParcelamento({ valores = {}, onSalvar, id, onExcluir, inicioPadrao }) {
  formulario({
    titulo: id ? "Editar compra parcelada" : "Nova compra parcelada",
    descricao: "Cadastre uma vez: as parcelas aparecem sozinhas em cada mês, até a última.",
    valores: { inicio: inicioPadrao, dia: 1, parcelas: 2, ...valores },
    campos: [
      { nome: "descricao", rotulo: "Compra", tipo: "texto", obrigatorio: true, placeholder: "Ex.: Notebook" },
      { nome: "cartao_id", rotulo: "Cartão", tipo: "select", opcoes: optCartoes(), grupo: "a" },
      { nome: "categoria_id", rotulo: "Categoria", tipo: "select", opcoes: optCategorias(), grupo: "a" },
      { nome: "valor_total", rotulo: "Valor total", tipo: "dinheiro", grupo: "b" },
      { nome: "parcelas", rotulo: "Nº de parcelas", tipo: "inteiro", min: 1, grupo: "b" },
      { nome: "valor_parcela", rotulo: "Valor da parcela", tipo: "dinheiro", grupo: "b", dica: "Deixe 0,00 para dividir o total igualmente." },
      { nome: "inicio", rotulo: "Mês da 1ª parcela", tipo: "mes", grupo: "c" },
      { nome: "dia", rotulo: "Dia da cobrança", tipo: "inteiro", min: 1, max: 31, grupo: "c" },
      { nome: "observacao", rotulo: "Observações", tipo: "texto" },
    ],
    onSalvar: async (d) => {
      const corpo = { ...d, cartao_id: d.cartao_id || null, categoria_id: d.categoria_id || null };
      if (id) await apiP("PUT", `parcelamentos/${id}`, corpo); else await apiP("POST", "parcelamentos", corpo);
      await onSalvar?.();
    },
    excluir: id && onExcluir ? async () => { await apiP("DELETE", `parcelamentos/${id}`); await onExcluir(); } : null,
  });
}

export function formCartao({ valores = {}, id, onSalvar, onExcluir }) {
  formulario({
    titulo: id ? "Editar cartão" : "Novo cartão",
    valores: { cor: "#2b3fd0", ...valores },
    campos: [
      { nome: "nome", rotulo: "Nome", tipo: "texto", obrigatorio: true, placeholder: "Ex.: Cartão 01", grupo: "a" },
      { nome: "banco", rotulo: "Banco", tipo: "texto", placeholder: "Ex.: Itaú", grupo: "a" },
      { nome: "limite", rotulo: "Limite total", tipo: "dinheiro", grupo: "b" },
      { nome: "dia_fechamento", rotulo: "Dia do fechamento", tipo: "inteiro", min: 0, max: 31, grupo: "b" },
      { nome: "cor", rotulo: "Cor", tipo: "cor" },
    ],
    onSalvar: async (d) => {
      if (id) await apiP("PUT", `cartoes/${id}`, d); else await apiP("POST", "cartoes", d);
      await onSalvar?.();
    },
    excluir: id ? async () => { await apiP("DELETE", `cartoes/${id}`); await onExcluir?.(); } : null,
  });
}

export function formMeta({ valores = {}, id, onSalvar, onExcluir }) {
  formulario({
    titulo: id ? "Editar meta" : "Nova meta",
    valores: { cor: "#0b8f8f", ...valores },
    campos: [
      { nome: "nome", rotulo: "Nome da meta", tipo: "texto", obrigatorio: true, placeholder: "Ex.: Reserva de emergência" },
      { nome: "valor_total", rotulo: "Valor total da meta", tipo: "dinheiro", grupo: "a" },
      { nome: "valor_inicial", rotulo: "Já guardado antes", tipo: "dinheiro", grupo: "a", dica: "Opcional: o que você já tinha ao criar a meta." },
      { nome: "cor", rotulo: "Cor", tipo: "cor" },
    ],
    onSalvar: async (d) => {
      if (id) await apiP("PUT", `metas/${id}`, d); else await apiP("POST", "metas", d);
      await onSalvar?.();
    },
    excluir: id ? async () => { await apiP("DELETE", `metas/${id}`); await onExcluir?.(); } : null,
  });
}

export function formCopiarMes({ ano, mes, onSalvar }) {
  const ant = mes === 1 ? { ano: ano - 1, mes: 12 } : { ano, mes: mes - 1 };
  formulario({
    titulo: "Copiar lançamentos de outro mês",
    descricao: `Copia os lançamentos variáveis (não as entradas fixas) para ${MESES[mes - 1]} de ${ano}, como não pagos.`,
    valores: { mes_de: ant.mes, ano_de: ant.ano },
    campos: [
      { nome: "mes_de", rotulo: "Mês", tipo: "select", opcoes: MESES.map((m, i) => [i + 1, m]), grupo: "a" },
      { nome: "ano_de", rotulo: "Ano", tipo: "inteiro", min: 1990, max: 2200, grupo: "a" },
    ],
    salvar: "Copiar",
    onSalvar: async (d) => {
      const r = await apiP("POST", "copiar-mes", { de: { ano: d.ano_de, mes: Number(d.mes_de) }, para: { ano, mes } });
      await onSalvar?.(r.copiados);
    },
  });
}

export function formRendaPlanejada({ ano, mes, atual, padrao, onSalvar }) {
  formulario({
    titulo: `Renda planejada de ${MESES[mes - 1]}`,
    descricao: "Usada como base do termômetro e das metas 50/30/20 enquanto nenhuma receita estiver marcada como recebida.",
    valores: { renda_planejada: atual ?? padrao ?? 0 },
    campos: [{ nome: "renda_planejada", rotulo: "Renda esperada no mês", tipo: "dinheiro", dica: `Padrão da pessoa: ${padrao ? padrao.toLocaleString("pt-BR", { style: "currency", currency: "BRL" }) : "não definido"}.` }],
    onSalvar: async (d) => { await apiP("PUT", `mes/${ano}/${mes}`, { renda_planejada: d.renda_planejada }); await onSalvar?.(); },
  });
}

export { TIPOS, FORMAS };
