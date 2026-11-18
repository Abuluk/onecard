import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import { createContext, SourceTextModule, SyntheticModule } from 'node:vm';

test('distributes the complete load and refund originals evenly across four sites', async () => {
  const siteIds = ['site-1', 'site-2', 'site-3', 'site-4'];
  const accounts = siteIds.map((siteId) => ({ siteId, accountId: `account-${siteId}`, cardId: `card-${siteId}` }));
  const refundOriginals = siteIds.flatMap((siteId) => Array.from({ length: 240 }, (_, index) => ({
    siteId, accountId: `account-${siteId}`, operationId: `original-${siteId}-${index}`,
  })));
  const counts = Object.fromEntries(siteIds.map((siteId) => [siteId, { debit: 0, credit: 0, refund: 0 }]));
  const seenRefunds = new Set();
  const execution = { scenario: { iterationInTest: 0 } };
  const http = { post: (_url, body, params) => {
    const { site, operation_type: operation } = params.tags;
    counts[site][operation]++;
    if (operation === 'refund') {
      const request = JSON.parse(body);
      assert.ok(request.originalOperationId.startsWith(`original-${site}-`));
      assert.ok(!seenRefunds.has(request.originalOperationId));
      seenRefunds.add(request.originalOperationId);
    }
    return { status: 200, json: () => 'SUCCESS' };
  } };
  const context = createContext({
    __ENV: {
      BASE_URL: 'http://localhost', ACCOUNT_PERF_DATA_FILE: 'fixture.json',
      ACCOUNT_PERF_DEBIT_TOKEN: 'test', ACCOUNT_PERF_CREDIT_TOKEN: 'test', ACCOUNT_PERF_REFUND_TOKEN: 'test',
      DURATION: '30m', RATE_PER_MINUTE: '3200', RUN_ID: 'test',
    },
    open: () => JSON.stringify({ accounts, refundOriginals }),
  });
  const source = await readFile(new URL('./account-ledger.js', import.meta.url), 'utf8');
  const module = new SourceTextModule(source, { context });
  await module.link((specifier) => {
    const exports = specifier === 'k6/http' ? { default: http }
      : specifier === 'k6/execution' ? { default: execution }
      : specifier === 'k6/data' ? { SharedArray: class { constructor(_name, factory) { return factory(); } } }
      : { check: () => true };
    return new SyntheticModule(Object.keys(exports), function () {
      for (const [name, value] of Object.entries(exports)) this.setExport(name, value);
    }, { context });
  });
  await module.evaluate();
  assert.deepEqual(Array.from(module.namespace.options.thresholds.http_req_duration || []), ['p(95)<=1000']);
  const setup = module.namespace.setup();
  for (let iteration = 0; iteration < 96000; iteration++) {
    execution.scenario.iterationInTest = iteration;
    module.namespace.accountOperation(setup);
    if ((iteration + 1) % 400 === 0) {
      const cycles = (iteration + 1) / 400;
      for (const siteId of siteIds) {
        assert.deepEqual(counts[siteId], {
          debit: 92 * cycles, credit: 7 * cycles, refund: cycles,
        }, `${siteId} after ${iteration + 1} operations`);
      }
    }
  }
  for (const siteId of siteIds) {
    assert.deepEqual(counts[siteId], { debit: 22080, credit: 1680, refund: 240 }, siteId);
  }
  assert.equal(seenRefunds.size, 960);
});

test('renews operation tokens before they expire during a long run', async () => {
  const siteIds = ['site-1', 'site-2', 'site-3', 'site-4'];
  const accounts = siteIds.map((siteId) => ({ siteId, accountId: `account-${siteId}`, cardId: `card-${siteId}` }));
  const refundOriginals = siteIds.flatMap((siteId) => Array.from({ length: 1 }, (_, index) => ({
    siteId, accountId: `account-${siteId}`, operationId: `original-${siteId}-${index}`,
  })));
  const tokenRequests = { debit: 0, credit: 0, refund: 0 };
  const operationTokens = [];
  let now = 1_000_000;
  const http = { post: (url, body, params) => {
    if (url === 'http://keycloak:8080/token') {
      const fields = new URLSearchParams(body);
      const operation = fields.get('scope').endsWith('debit') ? 'debit'
        : fields.get('scope').endsWith('credit') ? 'credit' : 'refund';
      tokenRequests[operation]++;
      return { status: 200, json: () => ({ access_token: `${operation}-${tokenRequests[operation]}`, expires_in: 300 }) };
    }
    operationTokens.push(params.headers.Authorization);
    return { status: 200, json: () => ({ code: 'SUCCESS' }) };
  } };
  const env = {
    BASE_URL: 'http://localhost', ACCOUNT_PERF_DATA_FILE: 'fixture.json',
    ACCOUNT_PERF_CREDENTIALS_FILE: 'credentials.json', DURATION: '1s', RATE_PER_MINUTE: '60', RUN_ID: 'renewal-test',
  };
  const context = createContext({
    __ENV: env,
    Date: class extends Date { static now() { return now; } },
    open: (path) => path === 'fixture.json' ? JSON.stringify({ accounts, refundOriginals }) : JSON.stringify({
      tokenUrl: 'http://keycloak:8080/token',
      clients: Object.fromEntries(['debit', 'credit', 'refund'].map((operation) => [operation, {
        clientId: `client-${operation}`, clientSecret: `secret-${operation}`, scope: `onecard.account.funds.${operation}`,
      }])),
    }),
  });
  const source = await readFile(new URL('./account-ledger.js', import.meta.url), 'utf8');
  const module = new SourceTextModule(source, { context });
  await module.link((specifier) => {
    const exports = specifier === 'k6/http' ? { default: http }
      : specifier === 'k6/execution' ? { default: { scenario: { iterationInTest: 0 } } }
      : specifier === 'k6/data' ? { SharedArray: class { constructor(_name, factory) { return factory(); } } }
      : { check: () => true };
    return new SyntheticModule(Object.keys(exports), function () {
      for (const [name, value] of Object.entries(exports)) this.setExport(name, value);
    }, { context });
  });
  await module.evaluate();
  const setup = module.namespace.setup();
  assert.deepEqual(tokenRequests, { debit: 1, credit: 1, refund: 1 });

  module.namespace.accountOperation(setup);
  assert.equal(operationTokens.at(-1), 'Bearer debit-1');

  now += 205_000;
  module.namespace.accountOperation(setup);
  assert.equal(operationTokens.at(-1), 'Bearer debit-2');
  assert.equal(tokenRequests.debit, 2);
});
