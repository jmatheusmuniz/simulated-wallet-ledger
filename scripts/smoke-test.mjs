import crypto from 'node:crypto';

const baseUrl = (process.argv[2] || process.env.DEMO_BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const waitSeconds = Number(process.env.SMOKE_WAIT_SECONDS || '180');
const expectedRevision = (process.env.EXPECTED_REVISION || '').trim();

function assert(cond, message) {
  if (!cond) throw new Error(`Smoke test failed: ${message}`);
}

class CookieJar {
  #cookies = new Map();

  store(res) {
    const headers = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : [];
    for (const raw of headers) {
      const [pair, ...attrs] = raw.split(';');
      const eq = pair.indexOf('=');
      if (eq === -1) continue;
      const name = pair.slice(0, eq).trim();
      const value = pair.slice(eq + 1).trim();
      const maxAge = attrs.find((a) => a.trim().toLowerCase().startsWith('max-age='));
      const expired = maxAge && Number(maxAge.split('=')[1].trim()) <= 0;
      if (!value || expired) {
        this.#cookies.delete(name);
      } else {
        this.#cookies.set(name, value);
      }
    }
  }

  get(name) {
    return this.#cookies.get(name) ?? '';
  }

  header() {
    return [...this.#cookies.entries()].map(([k, v]) => `${k}=${v}`).join('; ');
  }
}

async function waitForReady() {
  const start = Date.now();
  const deadline = start + waitSeconds * 1000;
  let lastError = 'no response';
  while (Date.now() < deadline) {
    try {
      const healthRes = await fetch(`${baseUrl}/actuator/health`, { signal: AbortSignal.timeout(10000) });
      if (healthRes.ok) {
        const body = await healthRes.json();
        if (body.status === 'UP') {
          if (!expectedRevision) {
            return { wakeMs: Date.now() - start, revision: null };
          }
          const revRes = await fetch(`${baseUrl}/`, { signal: AbortSignal.timeout(10000) });
          const liveRev = (revRes.headers.get('x-app-revision') || '').trim();
          if (revRes.ok && liveRev === expectedRevision) {
            return { wakeMs: Date.now() - start, revision: liveRev };
          }
          lastError = `revision=${liveRev || 'missing'} (expected ${expectedRevision})`;
        } else {
          lastError = `status=${body.status}`;
        }
      } else {
        lastError = `HTTP ${healthRes.status}`;
      }
    } catch (err) {
      lastError = err instanceof Error ? err.message : String(err);
    }
    await new Promise((resolve) => setTimeout(resolve, 2000));
  }
  throw new Error(`Smoke test timed out waiting for ready service (${lastError})`);
}

async function fetchCsrf(jar) {
  const res = await fetch(`${baseUrl}/api/csrf`, {
    headers: jar.header() ? { Cookie: jar.header() } : {},
  });
  assert(res.status === 200, `GET /api/csrf expected 200, got ${res.status}`);
  jar.store(res);
  const token = jar.get('XSRF-TOKEN');
  assert(Boolean(token), 'GET /api/csrf did not return XSRF-TOKEN cookie');
  return token;
}

const { wakeMs, revision } = await waitForReady();

// 1. Strict CSP nonce on /
const homeRes = await fetch(`${baseUrl}/`);
assert(homeRes.status === 200, `GET / expected 200, got ${homeRes.status}`);
assert((homeRes.headers.get('content-type') || '').includes('text/html'), 'GET / must return text/html');
assert((homeRes.headers.get('cache-control') || '').includes('no-store'), 'GET / must set Cache-Control: no-store');
const homeHtml = await homeRes.text();
const nonceMatch = /<app-root ngCspNonce="([^"]+)">/.exec(homeHtml);
assert(Boolean(nonceMatch), 'GET / missing ngCspNonce attribute on <app-root>');
const homeCsp = homeRes.headers.get('content-security-policy') || '';
assert(homeCsp.includes(`'nonce-${nonceMatch[1]}'`), 'GET / CSP header missing matching nonce');
assert(!homeCsp.includes('unsafe-inline'), 'GET / CSP header must not allow unsafe-inline');

// 2. Public SPA route fallback
const auditPageRes = await fetch(`${baseUrl}/auditoria`);
assert(auditPageRes.status === 200, `GET /auditoria expected 200, got ${auditPageRes.status}`);
assert((auditPageRes.headers.get('content-type') || '').includes('text/html'), 'GET /auditoria must return text/html');

// 3. Public audit summary health
const auditRes = await fetch(`${baseUrl}/api/audit/summary`);
assert(auditRes.status === 200, `GET /api/audit/summary expected 200, got ${auditRes.status}`);
const audit = await auditRes.json();
assert(audit.healthy === true, `Audit unhealthy: ${JSON.stringify(audit)}`);
assert(audit.totalCents === 0, `Audit totalCents expected 0, got ${audit.totalCents}`);
assert(audit.mismatchedAccounts === 0, `Audit mismatchedAccounts expected 0, got ${audit.mismatchedAccounts}`);
assert(audit.unbalancedTransactions === 0, `Audit unbalancedTransactions expected 0, got ${audit.unbalancedTransactions}`);

// 4-5. CSRF + demo session
const jar = new CookieJar();
const demoCsrf = await fetchCsrf(jar);
const demoRes = await fetch(`${baseUrl}/api/demo-sessions`, {
  method: 'POST',
  headers: {
    Cookie: jar.header(),
    'X-XSRF-TOKEN': demoCsrf,
  },
});
assert(demoRes.status === 201, `POST /api/demo-sessions expected 201, got ${demoRes.status}`);
jar.store(demoRes);
assert(Boolean(jar.get('WALLET_SESSION')), 'POST /api/demo-sessions missing WALLET_SESSION cookie');
const profile = await demoRes.json();
assert(profile.balanceCents === 100000, `Expected 100000 balanceCents, got ${profile.balanceCents}`);
assert(profile.demo === true, 'Expected demo=true');

// 6-7. Rotated CSRF + transfer
const transferCsrf = await fetchCsrf(jar);
const idempotencyKey = crypto.randomUUID();
const payload = JSON.stringify({ toHandle: 'ana', amountCents: 5000, description: 'Smoke test' });
const txRes = await fetch(`${baseUrl}/api/transfers`, {
  method: 'POST',
  headers: {
    'Content-Type': 'application/json',
    Cookie: jar.header(),
    'X-XSRF-TOKEN': transferCsrf,
    'Idempotency-Key': idempotencyKey,
  },
  body: payload,
});
assert(txRes.status === 201, `POST /api/transfers expected 201, got ${txRes.status}`);
const tx = await txRes.json();
assert(tx.balanceAfterCents === 95000, `Expected 95000 balanceAfterCents, got ${tx.balanceAfterCents}`);

// 8. Idempotent replay
const replayRes = await fetch(`${baseUrl}/api/transfers`, {
  method: 'POST',
  headers: {
    'Content-Type': 'application/json',
    Cookie: jar.header(),
    'X-XSRF-TOKEN': transferCsrf,
    'Idempotency-Key': idempotencyKey,
  },
  body: payload,
});
assert(replayRes.status === 200, `Replay expected 200, got ${replayRes.status}`);
assert(replayRes.headers.get('idempotent-replayed') === 'true', 'Replay missing Idempotent-Replayed: true');
const replay = await replayRes.json();
assert(replay.transactionId === tx.transactionId, 'Replay returned a different transactionId');

// 9. Statement check
const stmtRes = await fetch(`${baseUrl}/api/statement?limit=20`, {
  headers: { Cookie: jar.header() },
});
assert(stmtRes.status === 200, `GET /api/statement expected 200, got ${stmtRes.status}`);
const stmt = await stmtRes.json();
assert(
  stmt.items.some((e) => e.transactionId === tx.transactionId && e.amountCents === -5000),
  'Statement missing -5000 transfer entry',
);
assert(
  stmt.items.some((e) => e.kind === 'INITIAL_CREDIT' && e.amountCents === 100000),
  'Statement missing INITIAL_CREDIT entry',
);

// 10. Receipt auth check
const receiptRes = await fetch(`${baseUrl}/api/transfers/${tx.transactionId}`, {
  headers: { Cookie: jar.header() },
});
assert(receiptRes.status === 200, `Authenticated receipt expected 200, got ${receiptRes.status}`);
const unauthReceiptRes = await fetch(`${baseUrl}/api/transfers/${tx.transactionId}`);
assert(unauthReceiptRes.status === 401, `Unauthenticated receipt expected 401, got ${unauthReceiptRes.status}`);

// 11. Sign out
const signOutRes = await fetch(`${baseUrl}/api/session`, {
  method: 'DELETE',
  headers: {
    Cookie: jar.header(),
    'X-XSRF-TOKEN': transferCsrf,
  },
});
assert(signOutRes.status === 204, `DELETE /api/session expected 204, got ${signOutRes.status}`);

console.log(
  JSON.stringify(
    {
      ok: true,
      baseUrl,
      wakeMs,
      revision,
      transactionId: tx.transactionId,
      auditHealthy: audit.healthy,
    },
    null,
    2,
  ),
);
