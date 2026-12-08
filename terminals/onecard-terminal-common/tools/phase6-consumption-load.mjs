import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { createPhase6Terminal } from './phase6-consumption-simulator.mjs';

export async function runPhase6Load(environment = process.env, output = console.log) {
  const config = readConfiguration(environment);
  const root = await mkdtemp(join(tmpdir(), 'onecard-phase6-load-'));
  const terminals = [];
  const latencies = [];
  let onlineAttempts = 0;
  let offlineAccepted = 0;
  const startedAt = performance.now();

  try {
    for (let index = 0; index < config.terminalCount; index += 1) {
      terminals.push(await createPhase6Terminal({
        storagePath: join(root, `terminal-${index}.wal`),
        tenantId: 'phase6-load-school',
        terminalId: `phase6-load-terminal-${index}`,
        responseTimeoutMs: config.responseTimeoutMs,
        batchSize: config.batchSize,
        maxOfflineTransactions: config.maxOfflineTransactions,
        policy: {
          version: 1,
          expiresAt: '2030-01-01T00:00:00Z',
          poolLimitMinor: String(config.transactionCount * config.terminalCount * 100),
          remainingMinor: String(config.transactionCount * config.terminalCount * 100),
          maxTransactionMinor: '100',
          offlineAuthorization: {
            reservationId: '44444444-4444-4444-8444-444444444444',
            tokenVersion: 1
          },
          freezeEntries: []
        },
        transport: {
          submitOnlineDebit: async () => {
            onlineAttempts += 1;
            return new Promise(() => {});
          },
          submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
          getDebitStatus: async () => ({ state: 'COMPLETED' })
        }
      }));
    }

    await Promise.all(terminals.map(async (terminal, terminalIndex) => {
      for (let transactionIndex = 0; transactionIndex < config.transactionCount; transactionIndex += 1) {
        const requestStartedAt = performance.now();
        const result = await terminal.charge({
          accountId: '22222222-2222-4222-8222-222222222222',
          cardId: `33333333-3333-4333-8333-${String(terminalIndex + 1).padStart(12, '0')}`,
          amount: '1.00',
          currency: 'CNY',
          occurredAt: new Date().toISOString()
        });
        latencies.push(performance.now() - requestStartedAt);
        if (result.state === 'OFFLINE_ACCEPTED') offlineAccepted += 1;
      }
    }));

    const drainStartedAt = performance.now();
    const recovery = await Promise.all(terminals.map(terminal =>
      terminal.resumeUntilDrained({ pollIntervalMs: config.recoveryPollIntervalMs })));
    const snapshots = terminals.map(terminal => terminal.snapshot());
    const elapsedMs = performance.now() - startedAt;
    output(JSON.stringify({
      type: 'phase6-load-summary',
      result: recovery.every(item => item.state === 'DRAINED') ? 'PASS' : 'BLOCKED',
      terminalCount: config.terminalCount,
      transactionsPerTerminal: config.transactionCount,
      responseTimeoutMs: config.responseTimeoutMs,
      batchSize: config.batchSize,
      onlineAttempts,
      offlineAccepted,
      drainMs: Number((performance.now() - drainStartedAt).toFixed(3)),
      elapsedMs: Number(elapsedMs.toFixed(3)),
      pendingAfterDrain: snapshots.reduce((total, snapshot) => total + snapshot.transactions
        .filter(transaction => !['COMPLETED', 'REJECTED', 'COMPENSATED', 'OFFLINE_REJECTED', 'ONLINE_REQUIRED', 'FROZEN_REJECTED']
          .includes(transaction.state)).length, 0),
      chargeLatencyMs: percentileSummary(latencies)
    }));
    return recovery.every(item => item.state === 'DRAINED') ? 0 : 1;
  } finally {
    await Promise.all(terminals.map(terminal => terminal.close()));
    await rm(root, { recursive: true, force: true });
  }
}

function readConfiguration(environment) {
  return {
    terminalCount: positiveInteger(environment.PHASE6_LOAD_TERMINALS ?? '4', 'PHASE6_LOAD_TERMINALS'),
    transactionCount: positiveInteger(environment.PHASE6_LOAD_TRANSACTIONS ?? '20', 'PHASE6_LOAD_TRANSACTIONS'),
    responseTimeoutMs: positiveInteger(environment.PHASE6_RESPONSE_TIMEOUT_MS ?? '5', 'PHASE6_RESPONSE_TIMEOUT_MS'),
    batchSize: positiveInteger(environment.PHASE6_BATCH_SIZE ?? '5', 'PHASE6_BATCH_SIZE'),
    maxOfflineTransactions: positiveInteger(environment.PHASE6_MAX_OFFLINE_TRANSACTIONS ?? '1000',
      'PHASE6_MAX_OFFLINE_TRANSACTIONS'),
    recoveryPollIntervalMs: positiveInteger(environment.PHASE6_RECOVERY_POLL_INTERVAL_MS ?? '1',
      'PHASE6_RECOVERY_POLL_INTERVAL_MS')
  };
}

function positiveInteger(value, name) {
  if (!/^[1-9]\d*$/.test(value)) throw new Error(name + ' must be a positive integer');
  const parsed = Number(value);
  if (!Number.isSafeInteger(parsed)) throw new Error(name + ' exceeds the safe integer range');
  return parsed;
}

function percentileSummary(values) {
  const sorted = [...values].sort((left, right) => left - right);
  return {
    count: sorted.length,
    p50: percentile(sorted, 0.5),
    p95: percentile(sorted, 0.95),
    p99: percentile(sorted, 0.99),
    max: sorted.length === 0 ? 0 : Number(sorted.at(-1).toFixed(3))
  };
}

function percentile(sorted, fraction) {
  if (sorted.length === 0) return 0;
  return Number(sorted[Math.min(sorted.length - 1, Math.ceil(sorted.length * fraction) - 1)].toFixed(3));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    process.exitCode = await runPhase6Load();
  } catch (error) {
    process.stderr.write(JSON.stringify({ type: 'phase6-load-error', message: error.message }) + '\n');
    process.exitCode = 1;
  }
}
