// Configurações: regra 50/30/20, pessoas, backup e importação de planilhas.
import { $, MESES, aviso, brl, confirmar, esc, formulario, icone, lerValor, pct, tentar, api } from "../util.js";
import { S, apiP, carregarBase, escolherPessoa } from "../estado.js";
import { formNovaPessoa, menu, rotear } from "../app.js";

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
    <header class="cabeca"><div><h1>Configurações</h1><p class="sub">Regra do orçamento, pessoas, backup e importação</p></div></header>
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
      <p class="mudo" style="margin:6px 0 12px">Cada pessoa tem lançamentos, cartões, metas e patrimônio separados — no mesmo programa e no mesmo arquivo de dados.</p>
      <ul class="lista-checks">${S.pessoas.map((p) => `<li data-id="${p.id}"><span class="avatar" style="background:${esc(p.cor)}">${esc(p.nome.trim()[0]?.toUpperCase())}</span>
        <span class="texto">${esc(p.nome)}${p.id === S.pid ? ' <span class="mudo pequeno">· em uso</span>' : ""}</span>
        <button class="btn pequeno" data-renomear>Renomear</button><button class="btn pequeno perigo" data-excluir-pessoa>Excluir</button></li>`).join("")}</ul>
      <div style="margin-top:12px"><button class="btn" id="add-pessoa">${icone("mais")}Adicionar pessoa</button></div></div></section>

    <section class="secao"><div class="painel"><h2>Importar planilha</h2>
      <p class="mudo" style="margin:6px 0 12px">Traga uma planilha .xlsx de gestão (abas Jan a Dez, Despesas Fixas, Cartões, Patrimônio…) para uma pessoa nova. O arquivo é lido aqui mesmo, no seu computador.</p>
      <div class="linha-campos"><div class="campo"><label for="imp-nome">Nome da pessoa</label><input id="imp-nome" placeholder="Ex.: Maria"></div>
        <div class="campo"><label for="imp-ano">Ano da planilha</label><input id="imp-ano" type="number" value="${S.hoje.getFullYear()}"></div>
        <div class="campo"><label for="imp-arq">Arquivo .xlsx</label><input id="imp-arq" type="file" accept=".xlsx"></div></div>
      <div style="margin-top:14px"><button class="btn primario" id="importar">Importar</button></div><div id="rel-import" style="margin-top:16px"></div></div></section>

    <section class="secao"><div class="painel"><h2>Backup dos dados</h2>
      <p class="mudo" style="margin:6px 0 12px">Seus dados ficam na pasta <code>dados/</code> do programa e o app guarda uma cópia por dia em <code>dados/backups/</code>. Você também pode baixar tudo num único arquivo.</p>
      <div style="display:flex;gap:10px;flex-wrap:wrap"><button class="btn" id="baixar">${icone("baixar")}Baixar backup (.json)</button>
        <label class="btn" style="cursor:pointer">Restaurar de um backup…<input type="file" id="restaurar" accept=".json" hidden></label></div></div></section>`;

  const lerCfg = () => Object.fromEntries([...raiz.querySelectorAll("[data-cfg]")].map((i) => [i.dataset.cfg, lerValor(i.value)]));
  raiz.querySelectorAll("[data-cfg^=pct]").forEach((i) => i.addEventListener("input", () => {
    const c = lerCfg(); $("#soma", raiz).innerHTML = faixaSoma(c.pct_necessidades + c.pct_desejos + c.pct_poupanca);
  }));
  $("#salvar-cfg", raiz)?.addEventListener("click", async () => {
    if (await tentar(() => apiP("PUT", "config", lerCfg()))) { aviso("Regra salva."); cfg = await apiP("GET", "config"); pintar(); }
  });
  $("#add-pessoa", raiz).onclick = () => formNovaPessoa(async () => { await rotear(); });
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
  $("#importar", raiz).onclick = importar;
  $("#baixar", raiz).onclick = async () => {
    const dados = await tentar(() => api("GET", "/api/backup"));
    if (!dados) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(dados, null, 1)], { type: "application/json" }));
    const a = Object.assign(document.createElement("a"), { href: url, download: `gestao-financeira-backup-${new Date().toISOString().slice(0, 10)}.json` });
    a.click(); URL.revokeObjectURL(url);
  };
  $("#restaurar", raiz).onchange = async (e) => {
    const arq = e.target.files[0];
    if (!arq) return;
    if (!(await confirmar("Restaurar backup?", "Tudo o que está no programa agora será substituído pelo conteúdo do arquivo.", "Restaurar"))) return;
    const dados = JSON.parse(await arq.text().catch(() => "{}") || "{}");
    if (await tentar(() => api("POST", "/api/restaurar", dados))) { aviso("Backup restaurado."); S.pid = null; await rotear(); }
  };
}

async function importar() {
  const nome = $("#imp-nome", raiz).value.trim(), ano = $("#imp-ano", raiz).value, arq = $("#imp-arq", raiz).files[0];
  if (!nome || !arq) return aviso("Informe o nome da pessoa e escolha o arquivo .xlsx.", true);
  const alvo = $("#rel-import", raiz);
  alvo.innerHTML = '<p class="mudo">Importando… planilhas grandes levam alguns segundos.</p>';
  let rel;
  try { rel = await api("POST", `/api/importar-xlsx?pessoa=${encodeURIComponent(nome)}&ano=${encodeURIComponent(ano)}`, await arq.arrayBuffer()); }
  catch (e) { alvo.innerHTML = `<div class="faixa falta">${esc(e.message)}</div>`; return; }
  await carregarBase(); menu("config");
  const linhas = rel.conferencia.filter((c) => Object.values(c.planilha).some((v) => v) || !c.ok);
  alvo.innerHTML = `<div class="faixa ok">Importação concluída para “${esc(rel.pessoa)}”.</div>
    <p class="pequeno mudo" style="margin:10px 0">${Object.entries(rel.contagens).map(([k, v]) => `${v} ${k.replaceAll("_", " ")}`).join(" · ")}</p>
    ${linhas.length ? `<div class="tabela-wrap"><table style="min-width:520px"><thead><tr><th>Mês</th><th class="num">Receitas</th><th class="num">Necessidades</th><th class="num">Desejos</th><th class="num">Poupança</th><th class="num">Parcelas</th><th>Conferência</th></tr></thead><tbody>
      ${linhas.map((c) => `<tr><td style="padding:8px">${MESES[c.mes - 1]}/${c.ano}</td>${["renda", "necessidades", "desejos", "poupanca", "parcelas"].map((k) => `<td class="num">${brl(c.app[k])}</td>`).join("")}
      <td>${c.ok ? "✔ bate com a planilha" : "≠ " + Object.entries(c.diferencas).map(([k, v]) => `${k} ${v > 0 ? "+" : ""}${v.toFixed(2).replace(".", ",")}`).join(", ")}</td></tr>`).join("")}</tbody></table></div>` : ""}
    ${rel.avisos.length ? `<div class="faixa atencao" style="margin-top:12px"><strong>Avisos</strong><ul style="margin:6px 0 0 18px;padding:0">${rel.avisos.map((a) => `<li>${esc(a)}</li>`).join("")}</ul></div>` : ""}
    <p style="margin-top:14px"><button class="btn primario" id="ver-importada">Ver o painel de ${esc(rel.pessoa)}</button></p>`;
  $("#ver-importada", alvo).onclick = () => { escolherPessoa(rel.pessoa_id); location.hash = "#/painel"; rotear(); };
}
