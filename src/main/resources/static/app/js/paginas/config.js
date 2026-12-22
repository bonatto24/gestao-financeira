// Configurações: regra 50/30/20, pessoas e cópia dos dados.
import { $, aviso, confirmar, esc, formulario, icone, lerValor, pct, tentar, api } from "../util.js";
import { S, apiP, carregarBase } from "../estado.js";
import { formNovaPessoa, rotear } from "../app.js";

let raiz, cfg;

export async function render(el) {
  raiz = el;
  cfg = S.pid ? await apiP("GET", "config") : null;
  pintar();
}

function faixaSoma(soma) {
  const dif = Math.round((100 - soma) * 100) / 100;
  if (dif === 0) return `<div class="faixa ok">Tudo certo: os três campos somam 100%.</div>`;
  return dif > 0 ? `<div class="faixa falta">Faltam ${pct(dif, 1)} para chegar a 100%.</div>` : `<div class="faixa passou">Passou ${pct(-dif, 1)} dos 100%.</div>`;
}

function pintar() {
  const eu = S.pessoas.find((p) => p.id === S.pid);
  raiz.innerHTML = `
    <header class="cabeca"><div><h1>Configurações</h1><p class="sub">Regra do orçamento, pessoas e seus dados</p></div></header>
    ${cfg ? `
    <section class="painel"><h2>Regra do orçamento · ${esc(eu?.nome || "")}</h2>
      <p class="mudo" style="margin:6px 0 14px">Divida 100% da renda entre as três fatias. O painel mostra quanto de cada uma ainda pode ser usado.</p>
      <div class="linha-campos" style="margin-bottom:12px">
        <div class="campo"><label for="c-nec">Necessidades (%)</label><input id="c-nec" data-cfg="pct_necessidades" inputmode="decimal" value="${cfg.pct_necessidades}"></div>
        <div class="campo"><label for="c-des">Desejos (%)</label><input id="c-des" data-cfg="pct_desejos" inputmode="decimal" value="${cfg.pct_desejos}"></div>
        <div class="campo"><label for="c-pou">Poupança (%)</label><input id="c-pou" data-cfg="pct_poupanca" inputmode="decimal" value="${cfg.pct_poupanca}"></div></div>
      <div id="soma">${faixaSoma(cfg.soma_pct)}</div>
      <div class="linha-campos" style="margin-top:16px">
        <div class="campo"><label for="c-ren">Renda mensal planejada</label><input id="c-ren" data-cfg="renda_planejada" inputmode="decimal" value="${cfg.renda_planejada ? cfg.renda_planejada.toLocaleString("pt-BR", { minimumFractionDigits: 2 }) : ""}" placeholder="0,00">
          <span class="dica">Base do termômetro enquanto nenhuma receita foi recebida no mês.</span></div>
        <div class="campo"><label for="c-ver">Termômetro fica verde até (%)</label><input id="c-ver" data-cfg="limite_verde" inputmode="decimal" value="${cfg.limite_verde}">
          <span class="dica">Entre esse valor e 100% fica amarelo; acima, vermelho.</span></div></div>
      <div style="margin-top:16px"><button class="btn primario" id="salvar-cfg">Salvar regra</button></div></section>` : ""}

    <section class="secao"><div class="painel"><h2>Pessoas</h2>
      <p class="mudo" style="margin:6px 0 12px">Cada pessoa tem lançamentos, cartões, metas e patrimônio separados, na mesma conta. O mercado e a lista de compras são da casa toda; marque quem participa dele.</p>
      <ul class="lista-checks">${S.pessoas.map((p) => `<li data-id="${p.id}"><span class="avatar" style="background:${esc(p.cor)}">${esc(p.nome.trim()[0]?.toUpperCase())}</span>
        <span class="texto">${esc(p.nome)}${p.id === S.pid ? ' <span class="mudo pequeno">· em uso</span>' : ""}</span>
        <label class="pequeno" style="display:inline-flex;gap:6px;align-items:center;margin-right:8px"><input type="checkbox" data-mercado ${p.mercado ? "checked" : ""}> divide o mercado</label>
        <button class="btn pequeno" data-renomear>Renomear</button><button class="btn pequeno perigo" data-excluir-pessoa>Excluir</button></li>`).join("")}</ul>
      <div style="margin-top:12px"><button class="btn" id="add-pessoa">${icone("mais")}Adicionar pessoa</button></div></div></section>

    <section class="secao"><div class="painel"><h2>Seus dados</h2>
      <p class="mudo" style="margin:6px 0 12px">Os dados ficam guardados na sua conta, no servidor. Baixe uma cópia completa em um arquivo sempre que quiser.</p>
      <div style="display:flex;gap:10px;flex-wrap:wrap"><button class="btn" id="baixar">${icone("baixar")}Baixar cópia dos dados (.json)</button>
        <a class="btn" href="/conta">Conta, plano e senha</a></div></div></section>
    ${S.usuario?.admin ? `
    <section class="secao"><div class="painel"><h2>Importar backup</h2>
      <p class="mudo" style="margin:6px 0 12px">Traz para esta conta os dados de um arquivo de backup (.json), como o que o botão acima baixa. Só funciona numa conta que ainda não tem nenhum lançamento, cartão, meta, patrimônio ou item de mercado, para nunca duplicar nem apagar nada. Investimentos que estiverem no arquivo são ignorados.</p>
      <div class="linha-campos">
        <div class="campo"><label for="imp-arq">Arquivo de backup (.json)</label><input id="imp-arq" type="file" accept=".json,application/json"></div>
        <div class="campo"><label for="imp-dia">O ciclo do mercado começa no dia</label><input id="imp-dia" inputmode="numeric" value="20">
          <span class="dica">Com 20, o ciclo vai do dia 20 ao dia 19 do mês seguinte. Use 1 para o mês de calendário.</span></div></div>
      <div style="margin-top:12px"><button class="btn primario" id="importar">Importar backup</button></div></div></section>` : ""}`;

  const lerCfg = () => Object.fromEntries([...raiz.querySelectorAll("[data-cfg]")].map((i) => [i.dataset.cfg, lerValor(i.value)]));
  raiz.querySelectorAll("[data-cfg^=pct]").forEach((i) => i.addEventListener("input", () => {
    const c = lerCfg(); $("#soma", raiz).innerHTML = faixaSoma(c.pct_necessidades + c.pct_desejos + c.pct_poupanca);
  }));
  $("#salvar-cfg", raiz)?.addEventListener("click", async () => {
    if (await tentar(() => apiP("PUT", "config", lerCfg()))) { aviso("Regra salva."); cfg = await apiP("GET", "config"); pintar(); }
  });
  $("#add-pessoa", raiz).onclick = () => formNovaPessoa(async () => { await rotear(); });
  raiz.querySelector(".lista-checks")?.addEventListener("change", async (e) => {
    const cx = e.target.closest("[data-mercado]");
    if (!cx) return;
    const li = cx.closest("li[data-id]");
    await tentar(() => api("PUT", `/api/pessoas/${li.dataset.id}`, { mercado: cx.checked ? 1 : 0 }));
    await carregarBase();
  });
  raiz.querySelector(".lista-checks")?.addEventListener("click", async (e) => {
    const li = e.target.closest("li[data-id]");
    if (!li) return;
    const p = S.pessoas.find((x) => x.id === Number(li.dataset.id));
    if (e.target.closest("[data-renomear]")) {
      formulario({ titulo: "Renomear pessoa", valores: p, campos: [{ nome: "nome", rotulo: "Nome", tipo: "texto", obrigatorio: true }, { nome: "cor", rotulo: "Cor", tipo: "cor" }],
        onSalvar: async (v) => { await api("PUT", `/api/pessoas/${p.id}`, v); await rotear(); } });
    }
    if (e.target.closest("[data-excluir-pessoa]")) {
      if (!(await confirmar(`Excluir ${p.nome}?`, "Todos os lançamentos, cartões, metas e patrimônio dessa pessoa serão apagados para sempre. Baixe um backup antes, se tiver dúvida.", "Excluir tudo"))) return;
      await tentar(() => api("DELETE", `/api/pessoas/${p.id}`));
      S.pid = null; await rotear();
    }
  });
  $("#importar", raiz)?.addEventListener("click", async () => {
    const arq = $("#imp-arq", raiz).files[0];
    if (!arq) return aviso("Escolha primeiro o arquivo de backup (.json).", true);
    if (arq.size > 4.5 * 1024 * 1024) return aviso("O arquivo é grande demais (limite de 5 MB).", true);
    const dia = Number($("#imp-dia", raiz).value.trim());
    if (!Number.isInteger(dia) || dia < 1 || dia > 28) return aviso("O ciclo do mercado começa entre o dia 1 e o dia 28.", true);
    let dados;
    try { dados = JSON.parse(await arq.text()); } catch { return aviso("Esse arquivo não é um JSON válido.", true); }
    if (!dados || dados.formato !== "gestao-financeira-backup") return aviso("Esse arquivo não é um backup do Gestão Financeira.", true);
    if (!(await confirmar("Importar este backup?", "Os dados do arquivo serão trazidos para esta conta. A pessoa em branco, as categorias e a regra do orçamento criadas automaticamente serão substituídas pelas do arquivo. Isso só é permitido porque a conta ainda não tem dados.", "Importar"))) return;
    const r = await tentar(() => api("POST", `/api/conta/importar-backup?ciclo_dia=${dia}`, dados));
    if (!r) return;
    aviso(`Backup importado: ${r.pessoas} pessoas, ${r.lancamentos} lançamentos e ${r.mercado} itens de mercado.`);
    S.pid = null; await rotear();
  });
  $("#baixar", raiz).onclick = async () => {
    const dados = await tentar(() => api("GET", "/api/backup"));
    if (!dados) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(dados, null, 1)], { type: "application/json" }));
    const a = Object.assign(document.createElement("a"), { href: url, download: `gestao-financeira-backup-${new Date().toISOString().slice(0, 10)}.json` });
    a.click(); URL.revokeObjectURL(url);
  };
}

