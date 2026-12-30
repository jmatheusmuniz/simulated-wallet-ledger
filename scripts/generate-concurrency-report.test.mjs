import assert from 'node:assert/strict';
import { mkdtemp, readFile, rm, stat, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { escapeHtml, formatBrlCents, generateReport, renderReportHtml } from './generate-concurrency-report.mjs';

const invariant = (id, label, expected, actual = expected) => ({ id, label, expected, actual, passed: true });

const FIXTURE = {
  schemaVersion: 1,
  generatedAt: '2026-12-30T15:04:05.123456789Z',
  commitSha: '0123456789abcdef0123456789abcdef01234567',
  branch: 'main',
  environment: { os: 'Linux amd64', cpus: 4, javaVersion: '25.0.5', postgresVersion: '18.7' },
  config: {
    accounts: 20,
    initialBalanceCents: 100000,
    expectedCustomerTotalCents: 2000000,
    uniqueTransfers: 10000,
    duplicatePercent: 10,
    duplicateRetries: 1000,
    totalSentRequests: 11000,
    maxInFlight: 200,
    seed: 42,
  },
  naive: {
    requests: 500,
    maxInFlight: 16,
    seed: 42,
    succeeded: 472,
    insufficientFunds: 5,
    deadlocks: 23,
    otherErrors: 0,
    customerTotalCents: 2276962,
    expectedCustomerTotalCents: 2000000,
    diffCents: 276962,
    globalTotalCents: 276962,
    mismatchedAccounts: 20,
    elapsedMs: 14508,
    brokeInvariant: true,
  },
  orderedHttp: {
    totalSentRequests: 11000,
    succeeded: 9095,
    replayed: 918,
    insufficientFunds: 987,
    deadlocks: 0,
    unexpectedErrors: 0,
    errorSamples: [],
    customerTotalCents: 2000000,
    globalTotalCents: 0,
    mismatchedAccounts: 0,
    unbalancedTransactions: 0,
    statementMismatches: 0,
    negativeCustomers: 0,
    duplicateKeyTransactions: 0,
    unlinkedKeys: 0,
    transferTransactionCount: 9095,
    auditHealthy: true,
    elapsedMs: 18420,
    requestsPerSecond: 597.18,
    latencyMs: { p50: 182.4, p95: 498.12, p99: 712.88, max: 1204.51 },
    invariantsPassed: true,
    invariants: [
      invariant('customer_total', 'Soma dos clientes', 'R$ 20.000,00'),
      invariant('global_zero_sum', 'Soma geral com a emissora', 'R$ 0,00'),
      invariant('account_balance_match', 'Contas com saldo divergente dos lançamentos', '0'),
      invariant('balanced_transactions', 'Transações desbalanceadas', '0'),
      invariant('statement_running_balance', 'Divergências de saldo corrido no extrato', '0'),
      invariant('non_negative_customers', 'Clientes com saldo negativo', '0'),
      invariant('idempotency_uniqueness', 'Chaves duplicadas ou sem vínculo (transferências)', '0 / 0 (9095)', '0 / 0 (9095)'),
      invariant(
        'http_outcomes_and_audit',
        'Reconciliação HTTP (feitas + repetidas + sem saldo), deadlocks e auditoria',
        '11000 | 0 deadlocks | 0 erros | audit=ok',
      ),
    ],
  },
};

const fixture = () => structuredClone(FIXTURE);

async function withTempDir(run) {
  const dir = await mkdtemp(path.join(os.tmpdir(), 'concurrency-report-'));
  try {
    await run(dir);
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}

test('generateReport writes the page, a byte-identical report and .nojekyll', () =>
  withTempDir(async (dir) => {
    const input = path.join(dir, 'input.json');
    const output = path.join(dir, 'nested', 'site');
    await writeFile(input, `${JSON.stringify(fixture(), null, 4)}\r\n`);
    await generateReport(input, output);
    assert.match(await readFile(path.join(output, 'index.html'), 'utf8'), /^<!doctype html>\n<html lang="pt-BR">/);
    assert.deepEqual(await readFile(path.join(output, 'report.json')), await readFile(input));
    assert.equal((await stat(path.join(output, '.nojekyll'))).size, 0);
  }));

test('formatBrlCents formats with integer math only', () => {
  assert.equal(formatBrlCents(0), 'R$ 0,00');
  assert.equal(formatBrlCents(5), 'R$ 0,05');
  assert.equal(formatBrlCents(123456), 'R$ 1.234,56');
  assert.equal(formatBrlCents(-123456), '− R$ 1.234,56');
  assert.equal(formatBrlCents(9007199254740991), 'R$ 90.071.992.547.409,91');
  assert.equal(formatBrlCents(900719925474099301n), 'R$ 9.007.199.254.740.993,01');
  for (const invalid of [1.5, NaN, 2 ** 53, '100']) {
    assert.throws(() => formatBrlCents(invalid), TypeError);
  }
});

test('every string from the JSON is escaped', () => {
  assert.equal(escapeHtml(`&<>"'`), '&amp;&lt;&gt;&quot;&#39;');
  for (const payload of ['<script>alert(1)</script>', '" onmouseover="alert(1)']) {
    const report = fixture();
    report.branch = payload;
    report.commitSha = payload;
    report.environment.os = payload;
    Object.assign(report.orderedHttp.invariants[0], { id: payload, label: payload, expected: payload, actual: payload });
    report.orderedHttp.errorSamples = [payload];
    const html = renderReportHtml(report);
    assert.ok(!html.includes(payload));
    assert.ok(!html.includes('<script'));
    assert.ok(!html.includes('" onmouseover="'));
    assert.ok(html.includes(escapeHtml(payload)));
  }
});

test('commit link only for a full 40-hex SHA', () => {
  assert.ok(renderReportHtml(fixture()).includes(`/commit/${FIXTURE.commitSha}"`));
  for (const commitSha of ['local', 'a'.repeat(39)]) {
    assert.ok(!renderReportHtml({ ...fixture(), commitSha }).includes('/commit/'));
  }
});

test('a passing report shows the corrupted baseline and the approved invariants', () => {
  const html = renderReportHtml(fixture());
  for (const text of ['Saldo corrompido', 'Tudo confere', 'Aprovada', '+ R$ 2.769,62', 'Nenhum centavo sumiu ou apareceu.']) {
    assert.ok(html.includes(text), text);
  }
  assert.ok(!html.includes('Falhou'));
  assert.ok(!html.includes('Erros inesperados'));
  const command = html.match(/<code>(.*?)<\/code>/s)[1].replace(/<[^>]*>/g, '');
  assert.equal(
    command,
    './mvnw test -Dtest.excludedGroups= -Dgroups=benchmark -Dtest=HttpConcurrencyBenchmarkTest -Dbenchmark.transfers=10000 -Dbenchmark.maxInFlight=200',
  );
});

test('a failing report is valid input and shows the failures', () => {
  const report = fixture();
  Object.assign(report.orderedHttp, {
    succeeded: 9090,
    deadlocks: 2,
    unexpectedErrors: 5,
    errorSamples: ['HTTP 500: could not serialize access'],
    customerTotalCents: 1999900,
    invariantsPassed: false,
  });
  Object.assign(report.orderedHttp.invariants[0], { actual: 'R$ 19.999,00', passed: false });
  const html = renderReportHtml(report);
  for (const text of ['Conferência falhou', 'Falhou', 'Amostras de erro', 'Erros inesperados', 'Deadlocks: 2', '− R$ 1,00']) {
    assert.ok(html.includes(text), text);
  }
  // Deadlocked requests are also unexpected errors, so the total still matches the requests sent.
  assert.ok(html.includes('Erros inesperados: 3'));
  assert.ok(html.includes('<td class="num">11.000</td>'));
  assert.ok(html.includes('<td class="num">&lt; 0,1%</td>'));
});

test('the page is self-contained', () => {
  const html = renderReportHtml(fixture());
  assert.doesNotMatch(html, /<script|src=|@import|url\(\s*['"]?http|fonts\.(googleapis|gstatic)|cdn/i);
  assert.deepEqual(html.match(/<link[^>]*href="(?!data:)/g), null);
  assert.equal(html.match(/<link/g).length, 1);
});

test('an invalid report is rejected with the field name and writes no page', () =>
  withTempDir(async (dir) => {
    const cases = [
      [(report) => (report.schemaVersion = 2), /schemaVersion/],
      [(report) => delete report.naive.deadlocks, /naive\.deadlocks must be a non-negative integer/],
      [(report) => (report.orderedHttp.invariants = []), /orderedHttp\.invariants/],
    ];
    for (const [breakIt, message] of cases) {
      const report = fixture();
      breakIt(report);
      const input = path.join(dir, 'input.json');
      await writeFile(input, JSON.stringify(report));
      await assert.rejects(generateReport(input, path.join(dir, 'site')), message);
      await assert.rejects(stat(path.join(dir, 'site', 'index.html')), { code: 'ENOENT' });
    }
  }));
