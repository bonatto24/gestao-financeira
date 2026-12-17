// Gráficos em SVG puro (funcionam offline, sem bibliotecas).
import { brl, compacto, esc, pct } from "./util.js";

/** Escala do termômetro: 0–120% com zonas verde / limite / vermelho. */
export function termometro(valorPct, limiteVerde = 80) {
  const MAX = 120, W = 1000, y = 14, h = 16;
  const x = (p) => (Math.min(Math.max(p, 0), MAX) / MAX) * W;
  const m = x(valorPct);
  const zonas = [
    ["zona-verde", 0, limiteVerde], ["zona-limite", limiteVerde, 100], ["zona-vermelho", 100, MAX],
  ].map(([c, a, b]) => `<rect class="${c}" x="${x(a)}" y="${y}" width="${x(b) - x(a)}" height="${h}" opacity=".9"/>`).join("");
  const marcas = [0, limiteVerde, 100].map((p) =>
    `<text x="${x(p)}" y="${y + h + 16}" text-anchor="${p === 0 ? "start" : "middle"}">${p}%</text>`).join("");
  const anchor = m > W - 40 ? "end" : "middle";
  return `<svg viewBox="0 0 ${W} 46" role="img" aria-label="Termômetro: ${pct(valorPct)} da renda usada">
    ${zonas}${marcas}
    <g class="marcador" style="transform:translateX(${m}px)">
      <rect x="-2.5" y="${y - 7}" width="5" height="${h + 14}" rx="2.5" fill="var(--ink)"/>
      <circle cx="0" cy="${y + h / 2}" r="7" fill="var(--surface)" stroke="var(--ink)" stroke-width="3"/>
    </g></svg>`;
}

/** Anel de progresso com percentual no centro. */
export function anel({ valor, total, cor, tamanho = 92, rotulo = "" }) {
  const p = total > 0 ? Math.max(0, valor / total) : 0;
  const r = 38, c = 2 * Math.PI * r;
  const cheio = Math.min(p, 1) * c;
  const estouro = p > 1;
  return `<svg class="anel" width="${tamanho}" height="${tamanho}" viewBox="0 0 100 100" role="img"
      aria-label="${esc(rotulo)} ${pct(p * 100)}">
    <circle class="trilho" cx="50" cy="50" r="${r}" fill="none" stroke-width="11"/>
    <circle class="progresso" cx="50" cy="50" r="${r}" fill="none" stroke-width="11" stroke-linecap="round"
      stroke="${estouro ? "var(--vermelho)" : cor}" stroke-dasharray="${cheio} ${c}" transform="rotate(-90 50 50)"/>
    <text x="50" y="${rotulo ? 52 : 57}" text-anchor="middle">${pct(p * 100)}</text>
    ${rotulo ? `<text class="sub" x="50" y="66" text-anchor="middle">${esc(rotulo)}</text>` : ""}
  </svg>`;
}

/** Barras horizontais (ranking). itens: [{rotulo, valor, cor?}] */
export function barrasH(itens, { max = null, formatar = brl } = {}) {
  if (!itens.length) return `<p class="mudo">Nada para mostrar ainda.</p>`;
  const topo = max ?? Math.max(...itens.map((i) => i.valor), 1);
  return `<div class="barras">${itens.map((i) => `
    <div class="barra-linha"><span class="nome" title="${esc(i.rotulo)}">${esc(i.rotulo)}</span>
      <span class="trilho"><i style="width:${Math.max((i.valor / topo) * 100, 1.5)}%;${i.cor ? `background:${i.cor}` : ""}"></i></span>
      <span class="val">${formatar(i.valor)}</span></div>`).join("")}</div>`;
}

function nice(max) {
  if (max <= 0) return 1;
  const e = Math.pow(10, Math.floor(Math.log10(max)));
  const f = max / e;
  return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * e;
}

/** Gráfico de área/linha. serie: [{x, y, titulo?}] */
export function area(serie, { cor = "var(--brand)", altura = 190, largura = 640, formatar = brl, suave = true, preencher = true, marcarZero = false } = {}) {
  const W = largura, H = altura, ml = 46, mr = 10, mt = 10, mb = 26;
  const maxY = nice(Math.max(...serie.map((s) => s.y), 1));
  const n = serie.length;
  const px = (i) => ml + (n === 1 ? (W - ml - mr) / 2 : (i / (n - 1)) * (W - ml - mr));
  const py = (v) => mt + (1 - v / maxY) * (H - mt - mb);
  const pts = serie.map((s, i) => [px(i), py(s.y)]);
  let d = pts.map((p, i) => `${i ? "L" : "M"}${p[0].toFixed(1)},${p[1].toFixed(1)}`).join(" ");
  if (suave && n > 2) {
    d = `M${pts[0][0]},${pts[0][1]}`;
    for (let i = 1; i < n; i++) {
      const [x0, y0] = pts[i - 1], [x1, y1] = pts[i], cx = (x0 + x1) / 2;
      d += ` C${cx.toFixed(1)},${y0.toFixed(1)} ${cx.toFixed(1)},${y1.toFixed(1)} ${x1.toFixed(1)},${y1.toFixed(1)}`;
    }
  }
  const base = H - mb;
  const areaD = `${d} L${pts[n - 1][0]},${base} L${pts[0][0]},${base} Z`;
  const grade = [0, 0.5, 1].map((f) => {
    const v = maxY * f, y = py(v);
    return `<line class="grade-h" x1="${ml}" x2="${W - mr}" y1="${y}" y2="${y}"/><text x="${ml - 6}" y="${y + 4}" text-anchor="end">${compacto(v)}</text>`;
  }).join("");
  const cada = n > 16 ? Math.ceil(n / 12) : 1;
  const rot = serie.map((s, i) => (i % cada === 0 || i === n - 1)
    ? `<text x="${px(i)}" y="${H - 8}" text-anchor="middle">${esc(s.x)}</text>` : "").join("");
  const pontos = serie.map((s, i) => (s.y > 0 || marcarZero || n <= 12)
    ? `<circle class="ponto" cx="${pts[i][0]}" cy="${pts[i][1]}" r="${n > 16 ? 3 : 4.5}" fill="${cor}"><title>${esc(s.titulo || s.x)}: ${formatar(s.y)}</title></circle>` : "").join("");
  return `<div class="grafico"><svg viewBox="0 0 ${W} ${H}" role="img">
    ${grade}${preencher ? `<path d="${areaD}" fill="${cor}" opacity=".14"/>` : ""}
    <path d="${d}" fill="none" stroke="${cor}" stroke-width="2.5" stroke-linejoin="round"/>
    ${pontos}${rot}</svg></div>`;
}

/** Barras agrupadas por mês. series: [{nome, cor, valores[]}] */
export function colunas(rotulos, series, { altura = 210, formatar = brl } = {}) {
  const W = 640, H = altura, ml = 46, mr = 10, mt = 10, mb = 26;
  const maxY = nice(Math.max(...series.flatMap((s) => s.valores), 1));
  const gw = (W - ml - mr) / rotulos.length;
  const bw = Math.min(16, (gw - 8) / series.length);
  const py = (v) => mt + (1 - v / maxY) * (H - mt - mb);
  const grade = [0, 0.5, 1].map((f) => {
    const v = maxY * f, y = py(v);
    return `<line class="grade-h" x1="${ml}" x2="${W - mr}" y1="${y}" y2="${y}"/><text x="${ml - 6}" y="${y + 4}" text-anchor="end">${compacto(v)}</text>`;
  }).join("");
  const barras = rotulos.map((r, i) => {
    const cx = ml + gw * i + gw / 2;
    const b = series.map((s, k) => {
      const v = Math.max(s.valores[i], 0), x = cx - (bw * series.length) / 2 + k * bw;
      return `<rect x="${x + 1}" y="${py(v)}" width="${bw - 2}" height="${Math.max(H - mb - py(v), 0)}" rx="3" fill="${s.cor}"><title>${esc(r)} · ${esc(s.nome)}: ${formatar(s.valores[i])}</title></rect>`;
    }).join("");
    return `${b}<text x="${cx}" y="${H - 8}" text-anchor="middle">${esc(r)}</text>`;
  }).join("");
  const legenda = `<div class="legenda">${series.map((s) => `<span><i style="background:${s.cor}"></i>${esc(s.nome)}</span>`).join("")}</div>`;
  return `<div class="grafico"><svg viewBox="0 0 ${W} ${H}" role="img">${grade}${barras}</svg>${legenda}</div>`;
}

/** Faixa empilhada (composição). partes: [{rotulo, valor, cor}] */
export function faixaEmpilhada(partes) {
  const total = partes.reduce((a, p) => a + p.valor, 0) || 1;
  return `<div class="faixa-secoes">${partes.filter((p) => p.valor > 0).map((p) =>
    `<i style="width:${(p.valor / total) * 100}%;background:${p.cor}" title="${esc(p.rotulo)}: ${brl(p.valor)}"></i>`).join("")}</div>
    <div class="legenda">${partes.map((p) => `<span><i style="background:${p.cor}"></i>${esc(p.rotulo)} ${total > 1 ? pct((p.valor / total) * 100) : ""}</span>`).join("")}</div>`;
}

/**
 * Linhas com várias séries (projeções). series: [{nome, cor, valores[], tracejado?}]
 * banda: {inferior[], superior[], cor, nome} sombreia o intervalo entre duas séries.
 */
export function linhas(rotulos, series, { altura = 260, largura = 720, formatar = brl, banda = null } = {}) {
  const W = largura, H = altura, ml = 54, mr = 12, mt = 12, mb = 28;
  const todos = [...series.flatMap((s) => s.valores), ...(banda ? banda.superior : [])];
  const maxY = nice(Math.max(...todos, 1));
  const n = rotulos.length;
  const px = (i) => ml + (n === 1 ? (W - ml - mr) / 2 : (i / (n - 1)) * (W - ml - mr));
  const py = (v) => mt + (1 - Math.min(v, maxY) / maxY) * (H - mt - mb);
  const caminho = (vals) => vals.map((v, i) => `${i ? "L" : "M"}${px(i).toFixed(1)},${py(v).toFixed(1)}`).join(" ");
  const grade = [0, 0.25, 0.5, 0.75, 1].map((f) => {
    const v = maxY * f, y = py(v);
    return `<line class="grade-h" x1="${ml}" x2="${W - mr}" y1="${y}" y2="${y}"/><text x="${ml - 6}" y="${y + 4}" text-anchor="end">${compacto(v)}</text>`;
  }).join("");
  const cada = n > 16 ? Math.ceil(n / 10) : 1;
  const rot = rotulos.map((r, i) => (i % cada === 0 || i === n - 1)
    ? `<text x="${px(i)}" y="${H - 8}" text-anchor="middle">${esc(r)}</text>` : "").join("");
  let sombra = "";
  if (banda) {
    const topo = banda.superior.map((v, i) => `${i ? "L" : "M"}${px(i).toFixed(1)},${py(v).toFixed(1)}`).join(" ");
    const baixo = banda.inferior.map((v, i) => `L${px(n - 1 - i).toFixed(1)},${py(banda.inferior[n - 1 - i]).toFixed(1)}`).join(" ");
    sombra = `<path d="${topo} ${baixo} Z" fill="${banda.cor}" opacity=".16"><title>${esc(banda.nome || "")}</title></path>`;
  }
  const tracos = series.map((s) => `<path d="${caminho(s.valores)}" fill="none" stroke="${s.cor}" stroke-width="2.4"
      stroke-linejoin="round" ${s.tracejado ? 'stroke-dasharray="6 5"' : ""}/>
    <circle cx="${px(n - 1)}" cy="${py(s.valores[n - 1])}" r="4" fill="${s.cor}"><title>${esc(s.nome)} em ${esc(rotulos[n - 1])}: ${formatar(s.valores[n - 1])}</title></circle>`).join("");
  const legenda = `<div class="legenda">${banda ? `<span><i style="background:${banda.cor};opacity:.4"></i>${esc(banda.nome)}</span>` : ""}${series.map((s) =>
    `<span><i style="background:${s.cor}"></i>${esc(s.nome)}</span>`).join("")}</div>`;
  return `<div class="grafico"><svg viewBox="0 0 ${W} ${H}" role="img">${grade}${sombra}${tracos}${rot}</svg>${legenda}</div>`;
}
