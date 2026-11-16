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
