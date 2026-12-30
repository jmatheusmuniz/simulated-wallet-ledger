// Turns the benchmark report.json into a self-contained static page (no dependencies, no scripts).
// Usage: node scripts/generate-concurrency-report.mjs [inputReportJson] [outputDir]
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const REPOSITORY_URL = 'https://github.com/jmatheusmuniz/simulated-wallet-ledger';
const DEMO_URL = 'https://simulated-wallet-ledger.onrender.com';
const DISCLAIMER =
  'Simulação para estudo. Dinheiro 100% fictício. Não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.';

export function formatBrlCents(cents) {
  if (typeof cents !== 'bigint' && !Number.isSafeInteger(cents)) {
    throw new TypeError(`Cents must be a safe integer or a bigint, got ${String(cents)}`);
  }
  const value = BigInt(cents);
  const abs = value < 0n ? -value : value;
  const whole = String(abs / 100n).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  return `${value < 0n ? '− ' : ''}R$ ${whole},${String(abs % 100n).padStart(2, '0')}`;
}

const ENTITIES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

export function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, (char) => ENTITIES[char]);
}

// ---------- validation ----------

const isString = (v) => typeof v === 'string';
const isBoolean = (v) => typeof v === 'boolean';
const isCount = (v) => Number.isSafeInteger(v) && v >= 0;

const FIELD_RULES = [
  [isString, 'a string', 'generatedAt commitSha branch environment.os environment.javaVersion environment.postgresVersion'],
  [isBoolean, 'a boolean', 'naive.brokeInvariant orderedHttp.auditHealthy orderedHttp.invariantsPassed'],
  [isCount, 'a non-negative integer', `environment.cpus
    config.accounts config.uniqueTransfers config.duplicatePercent config.duplicateRetries config.totalSentRequests config.maxInFlight
    naive.requests naive.maxInFlight naive.succeeded naive.insufficientFunds naive.deadlocks naive.otherErrors naive.mismatchedAccounts naive.elapsedMs
    orderedHttp.totalSentRequests orderedHttp.succeeded orderedHttp.replayed orderedHttp.insufficientFunds orderedHttp.deadlocks
    orderedHttp.unexpectedErrors orderedHttp.mismatchedAccounts orderedHttp.unbalancedTransactions orderedHttp.statementMismatches
    orderedHttp.negativeCustomers orderedHttp.duplicateKeyTransactions orderedHttp.unlinkedKeys orderedHttp.transferTransactionCount
    orderedHttp.elapsedMs`],
  [Number.isSafeInteger, 'a safe integer', `config.seed config.initialBalanceCents config.expectedCustomerTotalCents
    naive.seed naive.customerTotalCents naive.expectedCustomerTotalCents naive.diffCents naive.globalTotalCents
    orderedHttp.customerTotalCents orderedHttp.globalTotalCents`],
  [(v) => Number.isFinite(v) && v >= 0, 'a non-negative number',
    'orderedHttp.requestsPerSecond orderedHttp.latencyMs.p50 orderedHttp.latencyMs.p95 orderedHttp.latencyMs.p99 orderedHttp.latencyMs.max'],
];

function check(ok, field, expected) {
  if (!ok) throw new Error(`Invalid report: ${field} must be ${expected}`);
}

function validate(report) {
  check(report?.schemaVersion === 1, 'schemaVersion', '1');
  for (const [test, expected, fields] of FIELD_RULES) {
    for (const field of fields.trim().split(/\s+/)) {
      check(test(field.split('.').reduce((node, key) => node?.[key], report)), field, expected);
    }
  }
  check(!Number.isNaN(Date.parse(report.generatedAt)), 'generatedAt', 'a parseable timestamp');
  const { errorSamples, invariants } = report.orderedHttp;
  check(Array.isArray(errorSamples), 'orderedHttp.errorSamples', 'an array of strings');
  errorSamples.forEach((sample, i) => check(isString(sample), `orderedHttp.errorSamples[${i}]`, 'a string'));
  check(Array.isArray(invariants) && invariants.length > 0, 'orderedHttp.invariants', 'a non-empty array');
  invariants.forEach((item, i) => {
    for (const key of ['id', 'label', 'expected', 'actual']) {
      check(isString(item?.[key]), `orderedHttp.invariants[${i}].${key}`, 'a string');
    }
    check(isBoolean(item.passed), `orderedHttp.invariants[${i}].passed`, 'a boolean');
  });
}

// ---------- formatting ----------

const integer = new Intl.NumberFormat('pt-BR');
const oneDecimal = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
const dateTime = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  timeZone: 'America/Sao_Paulo',
});

const duration = (ms) => (ms < 1000 ? `${integer.format(ms)} ms` : `${oneDecimal.format(ms / 1000)} s`);
const millis = (ms) => `${oneDecimal.format(ms)} ms`;
const fictitious = (cents) => `${formatBrlCents(cents)} fictícios`;

// ---------- page pieces ----------

const icon = (shapes) =>
  `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${shapes}</svg>`;
const INFO = icon('<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>');
const WARNING = icon('<path d="M12 4 2.8 20h18.4L12 4Z"/><path d="M12 10v4M12 17h.01"/>');
const CHECK = icon('<circle cx="12" cy="12" r="9"/><path d="m8 12 3 3 5-6"/>');

// Same artwork as frontend/public/ledger.svg.
const EMBLEM =
  '<rect width="64" height="64" rx="16" fill="#FF8349"/><path fill="#152528" d="M8 10 29 22V40L10 30ZM56 10 35 22V40L54 30ZM8 36 32 48 56 36 32 56Z"/>';
const FAVICON = `data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">${EMBLEM}</svg>`)}`;

const UNCHANGED = 'a soma dos clientes não mudou nesta rodada';
const ZERO_DIFFERENCE = {
  good: 'cada centavo fictício no lugar',
  neutral: UNCHANGED,
  bad: UNCHANGED,
  failed: 'a soma dos clientes bate, mas a conferência achou outra falha',
};

function versionCard({ id, title, tone, statusIcon, status, difference, figureTone, rows }) {
  const value = BigInt(difference);
  const signed = `${value > 0n ? '+ ' : ''}${formatBrlCents(value)}`;
  const sentence =
    value > 0n
      ? 'fictícios surgiram do nada'
      : value < 0n
        ? 'fictícios desapareceram'
        : ZERO_DIFFERENCE[tone];
  return `<section class="card version" aria-labelledby="${id}">
<div class="status ${tone}"><span class="status-icon">${statusIcon}</span><div><h3 id="${id}">${title}</h3><p>${status}</p></div></div>
<div class="difference"><p><strong class="${figureTone}">${signed}</strong> <span class="caption">Diferença</span></p><p>${sentence}</p></div>
<dl class="rows">${rows.map(([label, text]) => `<div><dt>${label}</dt><dd>${text}</dd></div>`).join('')}</dl>
</section>`;
}

function comparisonRows(side, expected, requests, maxInFlight) {
  return [
    ['Total final dos clientes', fictitious(side.customerTotalCents)],
    ['Total esperado', fictitious(expected)],
    ['Soma geral', formatBrlCents(side.globalTotalCents)],
    ['Contas divergentes', integer.format(side.mismatchedAccounts)],
    ['Deadlocks', integer.format(side.deadlocks)],
    ['Pedidos', integer.format(requests)],
    ['Teto em andamento', integer.format(maxInFlight)],
    ['Tempo total', duration(side.elapsedMs)],
  ];
}

function comparison({ config, naive, orderedHttp }) {
  const broke = naive.brokeInvariant;
  const passed = orderedHttp.invariantsPassed;
  const difference = BigInt(orderedHttp.customerTotalCents) - BigInt(config.expectedCustomerTotalCents);
  const first = versionCard({
    id: 'naive-title',
    title: 'Versão ingênua (sem bloqueio)',
    tone: broke ? 'bad' : 'neutral',
    statusIcon: broke ? WARNING : INFO,
    status: broke ? 'Saldo corrompido' : 'Não quebrou nesta rodada',
    difference: naive.diffCents,
    figureTone: broke ? 'debit' : '',
    rows: comparisonRows(naive, naive.expectedCustomerTotalCents, naive.requests, naive.maxInFlight),
  });
  const second = versionCard({
    id: 'ordered-title',
    title: 'Bloqueio em ordem + idempotência',
    tone: passed ? 'good' : 'failed',
    statusIcon: passed ? CHECK : WARNING,
    status: passed ? 'Tudo confere' : 'Conferência falhou',
    difference,
    figureTone: difference === 0n ? 'credit' : 'debit',
    rows: comparisonRows(orderedHttp, config.expectedCustomerTotalCents, orderedHttp.totalSentRequests, config.maxInFlight),
  });
  return `<section aria-labelledby="comparison-title">
<h2 id="comparison-title">O mesmo problema, dois resultados</h2>
<div class="compare">${first}${second}</div>
<p class="note">A versão ingênua chama o banco direto, com ${integer.format(naive.requests)} pedidos e até ${integer.format(naive.maxInFlight)} em andamento, então os tempos dos dois lados não são comparáveis. Ela é um contraexemplo: o resultado dela não aprova nem reprova a execução.</p>
</section>`;
}

function distributionChart(ordered) {
  const series = [
    { name: 'Feitas (201)', count: ordered.succeeded, fill: '#8ED5BD' },
    { name: 'Repetidas barradas (200)', count: ordered.replayed, fill: '#587B7B' },
    { name: 'Sem saldo (422)', count: ordered.insufficientFunds, fill: '#FFCCA9' },
    // The benchmark counts a deadlocked request in both counters; keep each request in one segment.
    { name: 'Erros inesperados', count: Math.max(0, ordered.unexpectedErrors - ordered.deadlocks), fill: 'url(#hatch)', optional: true },
    { name: 'Deadlocks', count: ordered.deadlocks, fill: '#FF968B', optional: true },
  ].filter((item) => !item.optional || item.count > 0);
  const total = series.reduce((sum, item) => sum + item.count, 0);
  const share = (count) => {
    const text = oneDecimal.format(total ? (count * 100) / total : 0);
    return count > 0 && text === '0,0' ? '&lt; 0,1%' : `${text}%`;
  };
  const describe = (item) => `${item.name}: ${integer.format(item.count)} (${share(item.count)})`;

  // Every non-zero segment gets at least a sliver, so a single error stays visible.
  const drawn = series.filter((item) => item.count > 0);
  const weights = drawn.map((item) => Math.max(item.count / total, 0.01));
  const weightSum = weights.reduce((a, b) => a + b, 0);
  let x = 0;
  const bars = drawn
    .map((item, i) => {
      const width = (weights[i] * 100) / weightSum;
      const rect = `<rect class="bar" x="${x.toFixed(3)}%" y="-1" width="${width.toFixed(3)}%" height="30" rx="4" fill="${item.fill}" stroke="#152528" stroke-width="2"><title>${describe(item)}</title></rect>`;
      x += width;
      return rect;
    })
    .join('');
  const swatch = (fill) => `<svg class="swatch" width="12" height="12" aria-hidden="true"><rect width="12" height="12" rx="3" fill="${fill}"/></svg>`;
  return `<section class="card pad" aria-labelledby="distribution-title">
<h2 id="distribution-title">Distribuição das respostas HTTP</h2>
<figure>
<svg width="100%" height="28" role="img" aria-labelledby="distribution-name distribution-desc">
<title id="distribution-name">Respostas HTTP por tipo</title>
<desc id="distribution-desc">${series.map(describe).join('; ')}</desc>
<defs><pattern id="hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="6" height="6" fill="#FF968B"/><rect width="2" height="6" fill="#152528"/></pattern></defs>
${bars}
</svg>
<table class="legend">
<thead><tr><th scope="col">Resposta</th><th scope="col" class="num">Pedidos</th><th scope="col" class="num">Parcela</th></tr></thead>
<tbody>${series.map((item) => `<tr><th scope="row">${swatch(item.fill)}${item.name}</th><td class="num">${integer.format(item.count)}</td><td class="num">${share(item.count)}</td></tr>`).join('')}</tbody>
<tfoot><tr><th scope="row">Total</th><td class="num">${integer.format(total)}</td><td class="num">${share(total)}</td></tr></tfoot>
</table>
</figure>
</section>`;
}

function latencyChart({ latencyMs, requestsPerSecond }) {
  const rows = [['p50', latencyMs.p50], ['p95', latencyMs.p95], ['p99', latencyMs.p99], ['máx', latencyMs.max]];
  const max = Math.max(...rows.map(([, value]) => value));
  const bars = rows
    .map(([label, value], i) => {
      const y = i * 48;
      const bar = value > 0
        ? `<rect class="bar" y="${y + 22}" width="${((value * 100) / max).toFixed(3)}%" height="12" rx="4" fill="#A1CDD8"><title>${label}: ${millis(value)}</title></rect>`
        : '';
      return `<text x="0" y="${y + 14}" fill="#CBD9D8">${label}</text><text x="100%" y="${y + 14}" text-anchor="end" fill="#E6EAEA">${millis(value)}</text><rect y="${y + 22}" width="100%" height="12" rx="4" fill="#1D3337"/>${bar}`;
    })
    .join('');
  return `<section class="card pad" aria-labelledby="latency-title">
<h2 id="latency-title">Latência por requisição</h2>
<figure>
<svg width="100%" height="178" role="img" aria-labelledby="latency-name latency-desc">
<title id="latency-name">Percentis de latência</title>
<desc id="latency-desc">${rows.map(([label, value]) => `${label}: ${millis(value)}`).join('; ')}</desc>
${bars}
</svg>
<figcaption><strong>${oneDecimal.format(requestsPerSecond)} req/s</strong> <span class="caption">vazão média</span></figcaption>
</figure>
</section>`;
}

function invariantsSection({ invariants, errorSamples }) {
  const rows = invariants
    .map(
      (item) => `<tr role="row" data-invariant="${escapeHtml(item.id)}">
<th role="rowheader" scope="row">${escapeHtml(item.label)}</th>
<td role="cell" data-label="Esperado">${escapeHtml(item.expected)}</td>
<td role="cell" data-label="Obtido">${escapeHtml(item.actual)}</td>
<td role="cell"><span class="tag ${item.passed ? 'good' : 'failed'}">${item.passed ? `${CHECK}Aprovada` : `${WARNING}Falhou`}</span></td>
</tr>`,
    )
    .join('');
  const errors = errorSamples.length
    ? `<div class="alert"><h3>Amostras de erro</h3><ul>${errorSamples.map((sample) => `<li>${escapeHtml(sample)}</li>`).join('')}</ul></div>`
    : '';
  return `<section aria-labelledby="invariants-title">
<h2 id="invariants-title">Verificação das ${invariants.length} invariantes</h2>
<div class="card">
<table class="invariants" role="table" aria-labelledby="invariants-title">
<thead role="rowgroup"><tr role="row"><th role="columnheader" scope="col">Invariante</th><th role="columnheader" scope="col">Esperado</th><th role="columnheader" scope="col">Obtido</th><th role="columnheader" scope="col">Resultado</th></tr></thead>
<tbody role="rowgroup">${rows}</tbody>
</table>
</div>
${errors}
</section>`;
}

function environmentSection({ config, environment }) {
  const command = `./mvnw test -Dtest.excludedGroups= -Dgroups=benchmark -Dtest=HttpConcurrencyBenchmarkTest -Dbenchmark.transfers=${config.uniqueTransfers} -Dbenchmark.maxInFlight=${config.maxInFlight}`;
  const items = [
    ['Semente', String(config.seed)],
    ['Contas', integer.format(config.accounts)],
    ['Saldo inicial por conta', fictitious(config.initialBalanceCents)],
    ['Transferências únicas', integer.format(config.uniqueTransfers)],
    ['Repetições', `${config.duplicatePercent}% (${integer.format(config.duplicateRetries)})`],
    ['Teto em andamento', integer.format(config.maxInFlight)],
    ['Sistema', escapeHtml(environment.os)],
    ['CPUs', integer.format(environment.cpus)],
    ['Java', escapeHtml(environment.javaVersion)],
    ['PostgreSQL', escapeHtml(environment.postgresVersion)],
  ];
  return `<section aria-labelledby="environment-title">
<h2 id="environment-title">Ambiente e como reproduzir</h2>
<div class="card">
<dl class="facts">${items.map(([label, value]) => `<div><dt>${label}</dt><dd>${value}</dd></div>`).join('')}</dl>
<div class="pad reproduce">
<p>Na pasta backend/, com o Docker ligado:</p>
<pre><code>${command.split(' ').map((part) => `<span>${part}</span>`).join(' ')}</code></pre>
</div>
</div>
</section>`;
}

const STYLES = `
*, *::before, *::after { box-sizing: border-box; }
html { color-scheme: dark; }
body { margin: 0; background: #0F1C1E; color: #CBD9D8; font: 15px/1.5 'Inter Variable', Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; -webkit-font-smoothing: antialiased; }
h1, h2, h3, p, figure, dl, dd, ul, pre { margin: 0; }
h1, h2, h3, strong { color: #E6EAEA; font-weight: 600; }
h1 { font-size: 28px; line-height: 1.2; letter-spacing: -0.025em; }
h2 { font-size: 18px; line-height: 1.35; }
h3 { font-size: 16px; line-height: 1.35; }
a { color: #A1CDD8; text-underline-offset: 3px; }
:focus-visible { outline: 2px solid #A1CDD8; outline-offset: 2px; }
.icon { flex: none; }
.wrap { width: min(100% - 64px, 1056px); margin-inline: auto; }
.skip { position: absolute; left: 16px; top: -100px; padding: 12px 16px; background: #152528; border-radius: 10px; z-index: 1; }
.skip:focus { top: 12px; }
.topbar { background: #152528; border-bottom: 1px solid #2D484C; }
.topbar .wrap { display: flex; align-items: center; gap: 12px; min-height: 68px; color: #E6EAEA; font-weight: 600; }
main { display: grid; grid-template-columns: minmax(0, 1fr); gap: 32px; padding-block: 32px; }
main > section > h2 { margin-bottom: 16px; }
.head { display: grid; grid-template-columns: minmax(0, 1fr); gap: 20px; }
.head p { margin-top: 8px; max-width: 70ch; }
.meta { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; color: #9FB5B4; font-size: 13px; }
.commit { padding: 2px 10px; border: 1px solid #2D484C; border-radius: 9999px; }
.commit span { font-family: ui-monospace, SFMono-Regular, Consolas, monospace; }
.actions { display: flex; flex-wrap: wrap; align-content: start; gap: 12px; }
.btn { display: inline-flex; align-items: center; justify-content: center; min-height: 44px; padding: 10px 18px; border: 1px solid #587B7B; border-radius: 10px; background: #1D3337; color: #E6EAEA; font-size: 14px; font-weight: 600; text-decoration: none; }
.btn:hover { background: #254147; border-color: #A1CDD8; }
.btn.primary { background: #FF8349; border-color: transparent; color: #152528; }
.btn.primary:hover { background: #FFA57A; }
.notice { display: flex; gap: 12px; padding: 12px 16px; border: 1px solid #644638; border-radius: 10px; background: #302925; color: #FFCCA9; font-size: 14px; }
.card { background: #152528; border: 1px solid #2D484C; border-radius: 18px; box-shadow: 0 18px 48px -24px #030b0ea6, 0 3px 8px #060f111a, inset 0 1px #ffffff08; min-width: 0; }
.pad { padding: 24px; }
.compare, .charts { display: grid; grid-template-columns: minmax(0, 1fr); gap: 24px; }
.version { overflow: hidden; }
.status { display: flex; align-items: center; gap: 16px; padding: 24px; }
.status.neutral { background: #1D3337; }
.status.bad, .status.failed { background: #3D2A2B; }
.status.good { background: #1F3B34; }
.status-icon { display: grid; place-items: center; flex: none; width: 40px; height: 40px; border-radius: 50%; background: #152528; color: #9FB5B4; }
.bad .status-icon, .failed .status-icon { color: #FF968B; }
.good .status-icon { color: #8ED5BD; }
.status p { margin-top: 4px; color: #E6EAEA; font-size: 15px; font-weight: 600; }
.status.bad p, .status.failed p { color: #FF968B; }
.status.good p { color: #8ED5BD; }
.head p, .note { text-wrap: pretty; }
.difference { padding: 24px 24px 16px; }
.difference strong { font-size: 36px; line-height: 1.1; letter-spacing: -0.03em; margin-right: 8px; }
.debit { color: #FF968B !important; }
.credit { color: #8ED5BD !important; }
.caption { color: #9FB5B4; font-size: 13px; }
.rows { padding: 0 24px 8px; font-size: 14px; }
.rows div { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 4px 16px; padding-block: 10px; border-top: 1px solid #2D484C; }
dt { color: #9FB5B4; }
dd { color: #E6EAEA; font-weight: 500; }
.rows dd { margin-left: auto; text-align: right; }
.note { margin-top: 12px; color: #9FB5B4; font-size: 13px; }
figure { margin-top: 20px; }
figure > svg { display: block; overflow: hidden; font-size: 13px; }
table { width: 100%; border-collapse: collapse; font-size: 14px; }
th, td { padding: 10px 0; text-align: left; vertical-align: top; font-weight: 400; }
thead th { color: #9FB5B4; font-size: 13px; }
.legend { margin-top: 16px; }
.legend th, .legend td { border-bottom: 1px solid #2D484C; }
.legend .num { padding-left: 12px; text-align: right; white-space: nowrap; }
.legend tfoot th, .legend tfoot td { border: 0; color: #E6EAEA; font-weight: 600; }
.swatch { margin-right: 8px; }
figcaption { margin-top: 20px; }
figcaption strong { font-size: 22px; margin-right: 8px; }
.invariants { table-layout: fixed; }
.invariants th, .invariants td { padding: 14px 12px; border-top: 1px solid #2D484C; }
.invariants thead th { border-top: 0; }
.invariants th:first-child { width: 34%; padding-left: 24px; }
.invariants thead th:last-child { width: 164px; }
.invariants tbody th { color: #E6EAEA; }
.tag { display: inline-flex; align-items: center; gap: 6px; padding: 4px 10px; border: 1px solid; border-radius: 9999px; font-size: 13px; font-weight: 600; white-space: nowrap; }
.tag.good { color: #8ED5BD; background: #1F3B34; border-color: #2F5A50; }
.tag.failed { color: #FF968B; background: #3D2A2B; border-color: #714440; }
.alert { margin-top: 16px; padding: 16px; border: 1px solid #714440; border-radius: 10px; background: #3D2A2B; font-size: 14px; }
.alert h3 { color: #FF968B; }
.alert ul { margin-top: 8px; padding-left: 20px; }
.facts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 1px; overflow: hidden; border-radius: 17px 17px 0 0; border-bottom: 1px solid #2D484C; }
.facts div { padding: 16px 24px; box-shadow: 0 0 0 1px #2D484C; font-size: 14px; }
.reproduce pre { margin-top: 12px; padding: 16px; border-radius: 10px; background: #0F1C1E; color: #E6EAEA; font: 13px/1.6 ui-monospace, SFMono-Regular, Consolas, monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
.reproduce code { font: inherit; }
.reproduce code span { display: inline-block; max-width: 100%; line-break: anywhere; }
footer { padding-bottom: 32px; }
@media (min-width: 768px) {
  .compare { grid-template-columns: repeat(2, minmax(0, 1fr)); row-gap: 0; }
  .version { display: grid; grid-template-rows: subgrid; grid-row: span 3; row-gap: 0; }
}
@media (min-width: 900px) {
  .head { grid-template-columns: minmax(0, 1fr) auto; align-items: end; }
  .charts { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (min-width: 960px) { .facts { grid-template-columns: repeat(5, minmax(0, 1fr)); } }
@media (max-width: 767px) {
  .wrap { width: min(100% - 32px, 1056px); }
  main { gap: 24px; padding-block: 24px; }
  .pad, .status, .difference { padding: 16px; }
  .rows { padding-inline: 16px; }
  .facts div { padding: 12px 16px; }
  .difference strong { font-size: 28px; }
  .invariants, .invariants tbody, .invariants tr, .invariants th, .invariants td { display: block; }
  .invariants thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  .invariants tr { padding: 16px; border-top: 1px solid #2D484C; }
  .invariants tr:first-child { border-top: 0; }
  .invariants th, .invariants td, .invariants th:first-child { width: auto; padding: 4px 0; border: 0; }
  .invariants tbody tr { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); column-gap: 16px; }
  .invariants tbody th, .invariants tbody td:last-child { grid-column: 1 / -1; }
  .invariants td[data-label]::before { content: attr(data-label); display: block; color: #9FB5B4; font-size: 13px; }
}
@media (prefers-reduced-motion: no-preference) {
  a, .btn { transition: color 160ms, background-color 160ms, border-color 160ms; }
  .bar { transform-box: fill-box; transform-origin: left; animation: grow 280ms cubic-bezier(0.2, 0, 0, 1) both; }
  @keyframes grow { from { transform: scaleX(0); } }
}
`;

export function renderReportHtml(report) {
  validate(report);
  const { commitSha, branch, generatedAt, config, orderedHttp } = report;
  const commit = /^[0-9a-f]{40}$/i.test(commitSha)
    ? `<a class="commit" href="${REPOSITORY_URL}/commit/${commitSha}">commit <span>${commitSha.slice(0, 7)}</span></a>`
    : `<span class="commit">commit <span>${escapeHtml(commitSha)}</span></span>`;
  const verdict = orderedHttp.invariantsPassed
    ? 'Nenhum centavo sumiu ou apareceu.'
    : 'A conferência encontrou falhas: veja as invariantes abaixo.';
  const notice = `<p class="notice">${INFO}<span>${DISCLAIMER}</span></p>`;
  const date = new Date(generatedAt);
  return `<!doctype html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<meta name="description" content="Resultado do teste de concorrência da Carteira Simulada, um projeto de estudo com dinheiro fictício.">
<title>Relatório de concorrência · Carteira Simulada</title>
<link rel="icon" href="${FAVICON}">
<style>${STYLES}</style>
</head>
<body>
<a class="skip" href="#main-content">Pular para o conteúdo</a>
<header class="topbar"><div class="wrap"><svg width="32" height="32" viewBox="0 0 64 64" aria-hidden="true">${EMBLEM}</svg><span>Carteira Simulada</span></div></header>
<main id="main-content" class="wrap" tabindex="-1">
<div class="head">
<div>
<h1>Relatório de concorrência</h1>
<p>${integer.format(orderedHttp.totalSentRequests)} pedidos pela API, até ${integer.format(config.maxInFlight)} ao mesmo tempo. ${verdict}</p>
<p class="meta">${commit}<span>branch ${escapeHtml(branch)}</span><time datetime="${date.toISOString()}">${dateTime.format(date).replace(',', '')} (horário de Brasília)</time></p>
</div>
<div class="actions">
<a class="btn primary" href="${DEMO_URL}">Abrir demo ao vivo</a>
<a class="btn" href="report.json" download>Baixar JSON</a>
<a class="btn" href="${REPOSITORY_URL}">Repositório</a>
</div>
</div>
${notice}
${comparison(report)}
<div class="charts">
${distributionChart(orderedHttp)}
${latencyChart(orderedHttp)}
</div>
${invariantsSection(orderedHttp)}
${environmentSection(report)}
</main>
<footer class="wrap">${notice}</footer>
</body>
</html>
`;
}

export async function generateReport(inputPath, outputDir) {
  const bytes = await readFile(inputPath);
  let report;
  try {
    report = JSON.parse(bytes.toString('utf8'));
  } catch (error) {
    throw new Error(`Invalid report: ${inputPath} is not valid JSON (${error.message})`);
  }
  const html = renderReportHtml(report);
  await mkdir(outputDir, { recursive: true });
  await writeFile(path.join(outputDir, 'index.html'), html);
  await writeFile(path.join(outputDir, 'report.json'), bytes);
  await writeFile(path.join(outputDir, '.nojekyll'), '');
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const [input = 'reports/concurrency/report.json', output = 'reports/concurrency/site'] = process.argv.slice(2);
  try {
    await generateReport(input, output);
    console.log(`Report written to ${path.resolve(output)}`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
