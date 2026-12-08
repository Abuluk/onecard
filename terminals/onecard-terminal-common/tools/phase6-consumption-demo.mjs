import { pathToFileURL } from 'node:url';
import { basename, dirname, isAbsolute, relative, resolve, sep } from 'node:path';
import { lstat, mkdir, realpath } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { createPhase6Terminal } from './phase6-consumption-simulator.mjs';

export async function runPhase6Demo(environment = process.env, output = console.log) {
  const config = await readConfiguration(environment);
  const statuses = new Map();
  let uploadedEvents = 0;
  let uploadedFreezeEvents = 0;
  let onlineAttempts = 0;
  let nextId = 0;

  const terminal = await createPhase6Terminal({
    storagePath: config.storagePath,
    tenantId: config.tenantId,
    terminalId: config.terminalId,
    responseTimeoutMs: config.responseTimeoutMs,
    batchSize: config.batchSize,
    maxOfflineTransactions: config.maxOfflineTransactions,
    policy: config.policy,
    idFactory: () => '11111111-1111-4111-8111-' + String(++nextId).padStart(12, '0'),
    transport: {
      submitOnlineDebit: async () => {
        onlineAttempts += 1;
        return new Promise(() => {});
      },
      submitConsumptionEvent: async event => {
        uploadedEvents += 1;
        statuses.set(config.tenantId + ':' + config.terminalId + ':' + event.messageId, {
          state: 'COMPLETED'
        });
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async operationId => statuses.get(operationId) ?? { state: 'PROCESSING' },
      submitFreezeEvent: async () => {
        uploadedFreezeEvents += 1;
        return { accepted: true };
      }
    }
  });

  try {
    const transactions = [];
    for (let index = 0; index < config.transactionCount; index += 1) {
      transactions.push(await terminal.charge({
        accountId: config.accountId,
        cardId: config.cardId,
        amount: config.amount,
        currency: 'CNY',
        direction: 'OUTBOUND',
        occurredAt: new Date().toISOString()
      }));
    }

    const recovery = await terminal.resumeUntilDrained({
      pollIntervalMs: config.recoveryPollIntervalMs
    });
    const snapshot = terminal.snapshot();
    output(JSON.stringify({
      type: 'phase6-demo-summary',
      result: recovery.state === 'DRAINED' ? 'PASS' : recovery.state,
      responseTimeoutMs: config.responseTimeoutMs,
      batchSize: config.batchSize,
      requestedTransactions: transactions.length,
      onlineAttempts,
      offlineAccepted: transactions.filter(item => item.state === 'OFFLINE_ACCEPTED').length,
      uploadedEvents,
      uploadedFreezeEvents,
      completed: snapshot.transactions.filter(item => item.state === 'COMPLETED').length,
      remainingOfflinePoolMinor: snapshot.policy.remainingMinor,
      batchCount: snapshot.batches.length,
      finalMode: snapshot.mode
    }));
    return recovery.state === 'DRAINED' ? 0 : 1;
  } finally {
    await terminal.close();
  }
}

async function readConfiguration(environment) {
  const responseTimeoutMs = positiveInteger(environment.PHASE6_RESPONSE_TIMEOUT_MS,
    'PHASE6_RESPONSE_TIMEOUT_MS');
  const batchSize = positiveInteger(environment.PHASE6_BATCH_SIZE, 'PHASE6_BATCH_SIZE');
  const maxOfflineTransactions = positiveInteger(environment.PHASE6_MAX_OFFLINE_TRANSACTIONS,
    'PHASE6_MAX_OFFLINE_TRANSACTIONS');
  const recoveryPollIntervalMs = positiveInteger(environment.PHASE6_RECOVERY_POLL_INTERVAL_MS,
    'PHASE6_RECOVERY_POLL_INTERVAL_MS');
  const transactionCount = positiveInteger(environment.PHASE6_DEMO_COUNT ?? '3', 'PHASE6_DEMO_COUNT');
  const amount = environment.PHASE6_DEMO_AMOUNT ?? '12.34';
  const policyText = environment.PHASE6_POLICY_JSON;
  if (!policyText) throw new Error('PHASE6_POLICY_JSON is required');
  if (!environment.PHASE6_LEDGER_PATH) throw new Error('PHASE6_LEDGER_PATH is required');

  let policy;
  try {
    policy = JSON.parse(policyText);
  } catch {
    throw new Error('PHASE6_POLICY_JSON must be valid JSON');
  }

  return {
    responseTimeoutMs,
    batchSize,
    maxOfflineTransactions,
    recoveryPollIntervalMs,
    transactionCount,
    amount,
    policy,
    storagePath: await validateLedgerPath(environment.PHASE6_LEDGER_PATH),
    tenantId: environment.PHASE6_TENANT_ID ?? 'development-school',
    terminalId: environment.PHASE6_TERMINAL_ID ?? 'development-counter',
    accountId: '22222222-2222-4222-8222-222222222222',
    cardId: '33333333-3333-4333-8333-333333333333'
  };
}

async function validateLedgerPath(storagePath) {
  const lexicalTemporaryRoot = resolve(tmpdir());
  const temporaryRoot = await realpath(lexicalTemporaryRoot);
  const candidate = resolve(storagePath);
  const relativeCandidate = relative(lexicalTemporaryRoot, candidate);
  if (!relativeCandidate || relativeCandidate === '..'
      || relativeCandidate.startsWith('..' + sep) || isAbsolute(relativeCandidate)) {
    throw new Error('PHASE6_LEDGER_PATH must be inside the system temporary directory');
  }

  const parent = dirname(candidate);
  await mkdir(parent, { recursive: true });
  const realParent = await realpath(parent);
  const relativeParent = relative(temporaryRoot, realParent);
  if (relativeParent === '..' || relativeParent.startsWith('..' + sep)
      || isAbsolute(relativeParent)) {
    throw new Error('PHASE6_LEDGER_PATH parent must be inside the system temporary directory');
  }

  try {
    const info = await lstat(candidate);
    if (info.isSymbolicLink()) throw new Error('PHASE6_LEDGER_PATH must not be a symbolic link');
    const realCandidate = await realpath(candidate);
    const relativeRealCandidate = relative(temporaryRoot, realCandidate);
    if (relativeRealCandidate === '..' || relativeRealCandidate.startsWith('..' + sep)
        || isAbsolute(relativeRealCandidate)) {
      throw new Error('PHASE6_LEDGER_PATH must resolve inside the system temporary directory');
    }
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
  }

  return resolve(realParent, basename(candidate));
}

function positiveInteger(value, name) {
  if (!/^[1-9]\d*$/.test(value ?? '')) throw new Error(name + ' must be a positive integer');
  const parsed = Number(value);
  if (!Number.isSafeInteger(parsed)) throw new Error(name + ' exceeds the safe integer range');
  return parsed;
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    process.exitCode = await runPhase6Demo();
  } catch (error) {
    process.stderr.write(JSON.stringify({
      type: 'phase6-demo-error',
      message: error.message
    }) + '\n');
    process.exitCode = 1;
  }
}
