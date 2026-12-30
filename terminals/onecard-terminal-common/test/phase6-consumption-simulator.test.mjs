import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { appendFile, mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { createPhase6Terminal } from '../tools/phase6-consumption-simulator.mjs';
import { runPhase6Demo } from '../tools/phase6-consumption-demo.mjs';

const BASE_POLICY = {
  version: 3,
  cardId: '33333333-3333-4333-8333-333333333333',
  expiresAt: '2030-01-01T00:00:00.000Z',
  poolLimitMinor: '10000',
  remainingMinor: '10000',
  maxTransactionMinor: '5000',
  offlineAuthorization: {
    reservationId: '44444444-4444-4444-8444-444444444444',
    tokenVersion: 3
  },
  freezeEntries: []
};

async function withTerminal(options, action) {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-'));
  const storagePath = join(directory, 'terminal.wal');
  let generatedId = 0;
  const defaultTransport = {
    submitOnlineDebit: async () => new Promise(() => {}),
    submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
    getDebitStatus: async () => ({ state: 'PROCESSING' })
  };
  let terminal;

  try {
    terminal = await createPhase6Terminal({
      storagePath,
      tenantId: 'school-a',
      terminalId: 'counter-1',
      responseTimeoutMs: 10,
      batchSize: 2,
      maxOfflineTransactions: 20,
      policy: BASE_POLICY,
      idFactory: () => '11111111-1111-4111-8111-' + String(++generatedId).padStart(12, '0'),
      ...options,
      transport: { ...defaultTransport, ...options.transport }
    });
    await action(terminal, storagePath);
  } finally {
    await terminal?.close();
    await rm(directory, { recursive: true, force: true });
  }
}

function sale(overrides = {}) {
  return {
    accountId: '22222222-2222-4222-8222-222222222222',
    cardId: '33333333-3333-4333-8333-333333333333',
    amount: '12.34',
    currency: 'CNY',
    occurredAt: '2026-12-07T03:00:00.000Z',
    ...overrides
  };
}

test('a response timeout durably queues the same operation identity under the server-issued pool', async () => {
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitOfflineEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async () => ({ state: 'PROCESSING' })
    }
  }, async terminal => {
    const result = await terminal.charge(sale());
    const snapshot = terminal.snapshot();
    const transaction = snapshot.transactions[0];

    assert.equal(result.state, 'OFFLINE_ACCEPTED');
    assert.equal(transaction.state, 'OFFLINE_QUEUED');
    assert.equal(transaction.operationId, 'school-a:counter-1:' + transaction.messageId);
    assert.equal(transaction.amount, '12.34');
    assert.equal(snapshot.policy.remainingMinor, '8766');
    assert.equal(snapshot.mode, 'DEGRADED');
  });
});

test('an offline replay event carries the server reservation identity and mode', async () => {
  let replayEvent;
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async event => {
        replayEvent = event;
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async () => ({ state: 'COMPLETED' })
    }
  }, async terminal => {
    const result = await terminal.charge(sale());

    assert.equal(result.state, 'OFFLINE_ACCEPTED');
    assert.equal((await terminal.processBacklog()).state, 'DRAINED');
    assert.equal(replayEvent.payload.mode, 'OFFLINE');
    assert.equal(replayEvent.payload.reservationId, '44444444-4444-4444-8444-444444444444');
    assert.equal(replayEvent.payload.tokenVersion, 3);
  });
});

test('online timeout and offline replay retain the same stable debit digest and message identity', async () => {
  let onlineRequest;
  let offlineEvent;
  await withTerminal({
    transport: {
      submitOnlineDebit: async request => {
        onlineRequest = request;
        return new Promise(() => {});
      },
      submitConsumptionEvent: async event => {
        offlineEvent = event;
        return { receiptStatus: 'ACCEPTED' };
      }
    }
  }, async terminal => {
    await terminal.charge(sale());
    await terminal.processBacklog();

    assert.equal(offlineEvent.messageId, onlineRequest.messageId);
    assert.equal(offlineEvent.localSeqNo, onlineRequest.localSeqNo);
    assert.equal(offlineEvent.issuedAt, onlineRequest.issuedAt);
    assert.equal(offlineEvent.occurredAt, onlineRequest.occurredAt);
    assert.equal(offlineEvent.payloadDigest, onlineRequest.payloadDigest);
    const stableIntent = {
      accountId: onlineRequest.accountId,
      amount: onlineRequest.amount,
      cardId: onlineRequest.cardId,
      currency: onlineRequest.currency,
      sourceRef: onlineRequest.sourceRef
    };
    const expectedDigest = createHash('sha256').update(JSON.stringify(stableIntent)).digest('hex');
    assert.equal(offlineEvent.payloadDigest, expectedDigest);
    assert.equal(offlineEvent.payload.mode, 'OFFLINE');
  });
});

test('a server policy without an offline reservation is rejected', async () => {
  const policy = { ...BASE_POLICY };
  delete policy.offlineAuthorization;

  await assert.rejects(
    withTerminal({ policy }, async () => {}),
    /offlineAuthorization/
  );
});

test('an explicit offline debit is queued under the active reservation without an online request', async () => {
  let onlineAttempts = 0;
  let replayEvent;
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => {
        onlineAttempts += 1;
        return { state: 'COMPLETED' };
      },
      submitConsumptionEvent: async event => {
        replayEvent = event;
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async () => ({ state: 'COMPLETED' })
    }
  }, async terminal => {
    const accepted = await terminal.chargeOffline(sale());
    const queuedSnapshot = terminal.snapshot();

    assert.equal(accepted.state, 'OFFLINE_ACCEPTED');
    assert.equal(queuedSnapshot.mode, 'DEGRADED');
    assert.equal(queuedSnapshot.policy.remainingMinor, '8766');
    assert.equal(queuedSnapshot.transactions[0].state, 'OFFLINE_QUEUED');
    assert.equal(onlineAttempts, 0);

    assert.equal((await terminal.processBacklog()).state, 'DRAINED');
    assert.equal(replayEvent.payload.mode, 'OFFLINE');
    assert.equal(replayEvent.payload.reservationId, BASE_POLICY.offlineAuthorization.reservationId);
    assert.equal(terminal.snapshot().transactions[0].state, 'COMPLETED');
    assert.equal(terminal.snapshot().mode, 'ONLINE');
  });
});

test('an explicit offline debit is rejected when no valid reservation policy is installed', async () => {
  let onlineAttempts = 0;
  await withTerminal({
    policy: null,
    transport: {
      submitOnlineDebit: async () => {
        onlineAttempts += 1;
        return { state: 'COMPLETED' };
      }
    }
  }, async terminal => {
    const rejected = await terminal.chargeOffline(sale());

    assert.equal(rejected.state, 'OFFLINE_REJECTED');
    assert.equal(terminal.snapshot().transactions[0].reason, 'OFFLINE_POLICY_UNAVAILABLE');
    assert.equal(terminal.snapshot().mode, 'ONLINE');
    assert.equal(onlineAttempts, 0);
  });
});

test('an online-only terminal submits a debit without reservation metadata', async () => {
  let onlineRequest;
  let offlineEventCount = 0;
  await withTerminal({
    policy: null,
    transport: {
      submitOnlineDebit: async request => {
        onlineRequest = request;
        return { state: 'COMPLETED' };
      },
      submitConsumptionEvent: async () => {
        offlineEventCount += 1;
        return { receiptStatus: 'ACCEPTED' };
      }
    }
  }, async terminal => {
    const result = await terminal.charge(sale());
    const transaction = terminal.snapshot().transactions[0];

    assert.equal(result.state, 'COMPLETED');
    assert.equal(transaction.offlineAuthorization, null);
    assert.equal('reservationId' in onlineRequest, false);
    assert.equal('tokenVersion' in onlineRequest, false);
    assert.equal(offlineEventCount, 0);
  });
});

test('an online-only terminal keeps an uncertain debit pending instead of replaying it offline', async () => {
  let offlineEventCount = 0;
  await withTerminal({
    policy: null,
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => {
        offlineEventCount += 1;
        return { receiptStatus: 'ACCEPTED' };
      }
    }
  }, async terminal => {
    const result = await terminal.charge(sale());
    const transaction = terminal.snapshot().transactions[0];

    assert.equal(result.state, 'OUTCOME_UNKNOWN');
    assert.equal(transaction.state, 'PENDING_CONFIRMATION');
    assert.equal(offlineEventCount, 0);
  });
});

test('a voucher redemption never uses the offline reserve after an uncertain online result', async () => {
  const claim = '77777777-7777-4777-8777-777777777777';
  const submissions = [];
  await withTerminal({
    transport: {
      submitOnlineDebit: async transaction => {
        submissions.push(transaction);
        return new Promise(() => {});
      }
    }
  }, async terminal => {
    assert.equal((await terminal.chargeOffline(sale({ voucherClaimId: claim }))).state, 'ONLINE_REQUIRED');
    assert.equal(terminal.snapshot().transactions.length, 0);
    const result = await terminal.charge(sale({ voucherClaimId: claim }));
    assert.equal(result.state, 'PENDING_CONFIRMATION');
    assert.equal(submissions[0].voucherClaimId, claim);
    assert.equal(submissions[0].offlineAuthorization, null);
    assert.equal(terminal.snapshot().policy.remainingMinor, BASE_POLICY.remainingMinor);
    assert.equal(terminal.snapshot().transactions[0].state, 'PENDING_CONFIRMATION');
  });
});

test('a second card request waits for the first timeout before deciding whether it is online', async () => {
  let onlineAttempts = 0;
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => {
        onlineAttempts += 1;
        return new Promise(() => {});
      }
    }
  }, async terminal => {
    const results = await Promise.all([
      terminal.charge(sale()),
      terminal.charge(sale({ amount: '1.00' }))
    ]);

    assert.deepEqual(results.map(result => result.state), ['OFFLINE_ACCEPTED', 'OFFLINE_ACCEPTED']);
    assert.equal(onlineAttempts, 1);
    assert.deepEqual(terminal.snapshot().transactions.map(transaction => transaction.localSeqNo), [1, 2]);
  });
});

test('a new degraded-mode sale is rejected locally when the offline pool is too small', async () => {
  await withTerminal({
    policy: { ...BASE_POLICY, remainingMinor: '500' },
    transport: {
      submitOnlineDebit: async () => new Promise(() => {})
    }
  }, async terminal => {
    assert.equal((await terminal.charge(sale({ amount: '5.00' }))).state, 'OFFLINE_ACCEPTED');
    const second = await terminal.charge(sale({ amount: '1.00' }));

    assert.equal(second.state, 'OFFLINE_REJECTED');
    assert.equal(terminal.snapshot().policy.remainingMinor, '0');
    assert.equal(terminal.snapshot().transactions[1].state, 'OFFLINE_REJECTED');
  });
});

test('an exception before the response deadline keeps the same operation pending instead of activating offline mode', async () => {
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => { throw new Error('connection reset'); }
    }
  }, async terminal => {
    await assert.rejects(terminal.charge(sale()), /connection reset/);

    assert.equal(terminal.snapshot().mode, 'RECONCILING');
    assert.equal(terminal.snapshot().transactions[0].state, 'PENDING_CONFIRMATION');
    assert.equal(terminal.snapshot().policy.remainingMinor, '10000');
  });
});

test('a terminal reconciling an unknown online result does not accept a new offline request', async () => {
  let statusState = 'PROCESSING';
  let eventSubmissions = 0;
  let onlineAttempts = 0;
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => {
        onlineAttempts += 1;
        if (onlineAttempts === 1) throw new Error('connection reset');
        return { state: 'COMPLETED' };
      },
      submitConsumptionEvent: async () => {
        eventSubmissions += 1;
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async () => ({ state: statusState })
    }
  }, async terminal => {
    await assert.rejects(terminal.charge(sale()), /connection reset/);
    const deferred = await terminal.charge(sale({ amount: '1.00' }));

    assert.equal(deferred.state, 'RETRY_LATER');
    assert.equal(eventSubmissions, 0);
    assert.equal(terminal.snapshot().transactions.length, 1);

    statusState = 'NOT_FOUND';
    const recovery = await terminal.processBacklog();

    assert.equal(recovery.state, 'DRAINED');
    assert.equal(onlineAttempts, 2);
    assert.equal(terminal.snapshot().transactions[0].state, 'COMPLETED');
  });
});

test('the local pending-transaction capacity is enforced without dropping earlier records', async () => {
  await withTerminal({
    maxOfflineTransactions: 1,
    transport: {
      submitOnlineDebit: async () => new Promise(() => {})
    }
  }, async terminal => {
    assert.equal((await terminal.charge(sale())).state, 'OFFLINE_ACCEPTED');
    const second = await terminal.charge(sale({ amount: '1.00' }));
    const snapshot = terminal.snapshot();

    assert.equal(second.state, 'OFFLINE_REJECTED');
    assert.equal(snapshot.transactions.length, 2);
    assert.equal(snapshot.transactions[0].state, 'OFFLINE_QUEUED');
    assert.equal(snapshot.transactions[1].state, 'OFFLINE_REJECTED');
    assert.equal(snapshot.policy.remainingMinor, '8766');
  });
});

test('a deterministic business rejection does not consume offline funds or degrade the terminal', async () => {
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => ({ state: 'REJECTED', reason: 'INSUFFICIENT_FUNDS' })
    }
  }, async terminal => {
    const result = await terminal.charge(sale());
    const snapshot = terminal.snapshot();

    assert.equal(result.state, 'REJECTED');
    assert.equal(snapshot.mode, 'ONLINE');
    assert.equal(snapshot.transactions[0].state, 'REJECTED');
    assert.equal(snapshot.policy.remainingMinor, '10000');
  });
});

test('a pending result in one batch prevents submitting the next batch', async () => {
  const submitted = [];
  let secondStatus = 'PROCESSING';

  await withTerminal({
    idFactory: (() => {
      let index = 0;
      return () => '11111111-1111-4111-8111-' + String(++index).padStart(12, '0');
    })(),
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async event => {
        submitted.push(event.messageId);
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async operationId => ({
        state: operationId.endsWith('000000000001') ? 'COMPLETED' : secondStatus
      })
    }
  }, async terminal => {
    await terminal.charge(sale());
    await terminal.charge(sale({ amount: '1.00' }));
    await terminal.charge(sale({ amount: '2.00' }));

    assert.deepEqual(terminal.snapshot().transactions.map(transaction => transaction.state),
      ['OFFLINE_QUEUED', 'OFFLINE_QUEUED', 'OFFLINE_QUEUED']);
    const blocked = await terminal.processBacklog();

    assert.equal(blocked.state, 'BLOCKED');
    assert.equal(submitted.length, 2);
    assert.equal(terminal.snapshot().transactions[2].state, 'OFFLINE_QUEUED');

    secondStatus = 'COMPLETED';
    const drained = await terminal.processBacklog();

    assert.equal(drained.state, 'DRAINED');
    assert.equal(submitted.length, 3);
    assert.deepEqual(terminal.snapshot().transactions.map(transaction => transaction.state),
      ['COMPLETED', 'COMPLETED', 'COMPLETED']);
  });
});

test('a compensated rejection completes its batch and releases the recovery barrier', async () => {
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async () => ({ state: 'COMPENSATED' })
    }
  }, async terminal => {
    await terminal.charge(sale());

    const drained = await terminal.processBacklog();
    const snapshot = terminal.snapshot();

    assert.equal(drained.state, 'DRAINED');
    assert.equal(snapshot.transactions[0].state, 'COMPENSATED');
    assert.equal(snapshot.mode, 'ONLINE');
  });
});

test('concurrent backlog drains do not submit a batch twice', async () => {
  let eventSubmissions = 0;
  let releaseStatus;
  const statusGate = new Promise(resolve => { releaseStatus = resolve; });

  await withTerminal({
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => {
        eventSubmissions += 1;
        return { receiptStatus: 'ACCEPTED' };
      },
      getDebitStatus: async () => {
        await statusGate;
        return { state: 'COMPLETED' };
      }
    }
  }, async terminal => {
    await terminal.charge(sale());
    const firstDrain = terminal.processBacklog();
    const secondDrain = terminal.processBacklog();
    releaseStatus();
    await Promise.all([firstDrain, secondDrain]);

    assert.equal(eventSubmissions, 1);
  });
});

test('offline spending is still rejected by a matching freeze entry', async () => {
  let onlineCalls = 0;
  await withTerminal({
    policy: {
      ...BASE_POLICY,
      freezeEntries: [{
        cardId: '33333333-3333-4333-8333-333333333333',
        reason: 'LOSS_REPORT',
        mode: 4
      }]
    },
    transport: {
      submitOnlineDebit: async () => {
        onlineCalls += 1;
        return new Promise(() => {});
      }
    }
  }, async terminal => {
    const result = await terminal.charge(sale({ direction: 'ENTRY' }));

    assert.equal(result.state, 'FROZEN_REJECTED');
    assert.equal(onlineCalls, 0);
    assert.equal(terminal.snapshot().policy.remainingMinor, '10000');
  });
});

test('the local ledger restores transaction identity and sequence after restart', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-restart-'));
  const storagePath = join(directory, 'terminal.wal');
  const options = {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'counter-1',
    responseTimeoutMs: 10,
    batchSize: 2,
    maxOfflineTransactions: 20,
    policy: BASE_POLICY,
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async () => ({ state: 'PROCESSING' })
    }
  };

  try {
    const first = await createPhase6Terminal(options);
    const created = await first.charge(sale());
    await first.close();

    const reopened = await createPhase6Terminal(options);
    const snapshot = reopened.snapshot();
    const next = await reopened.charge(sale({ amount: '1.00' }));

    assert.equal(snapshot.transactions[0].operationId, created.operationId);
    assert.equal(snapshot.transactions[0].state, 'OFFLINE_QUEUED');
    assert.equal(next.localSeqNo, 2);
    await reopened.close();
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('a recovered not-found online intent is retried with its original operation identity', async () => {
  let attempts = 0;
  let submittedRequest;
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-unknown-'));
  const storagePath = join(directory, 'terminal.wal');
  const options = {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'counter-1',
    responseTimeoutMs: 10,
    batchSize: 2,
    maxOfflineTransactions: 20,
    policy: BASE_POLICY,
    transport: {
      submitOnlineDebit: async request => {
        attempts += 1;
        submittedRequest = request;
        if (attempts === 1) throw new Error('socket closed after request write');
        return { state: 'COMPLETED' };
      },
      submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async operationId => {
        assert.equal(operationId, submittedRequest.operationId);
        return { state: 'NOT_FOUND' };
      }
    }
  };

  try {
    const terminal = await createPhase6Terminal(options);
    await assert.rejects(terminal.charge(sale()), /socket closed/);
    const operationId = terminal.snapshot().transactions[0].operationId;
    await terminal.processBacklog();

    assert.equal(attempts, 2);
    assert.equal(submittedRequest.operationId, operationId);
    assert.equal(submittedRequest.sourceType, 'DEVICE_CONSUMPTION');
    assert.equal(terminal.snapshot().transactions[0].state, 'COMPLETED');
    await terminal.close();
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('a transaction above the server single-transaction limit remains online-only', async () => {
  await withTerminal({}, async terminal => {
    const result = await terminal.charge(sale({ amount: '50.01' }));

    assert.equal(result.state, 'OUTCOME_UNKNOWN');
    assert.equal(terminal.snapshot().policy.remainingMinor, '10000');
    assert.equal(terminal.snapshot().transactions[0].state, 'PENDING_CONFIRMATION');
  });
});

test('an expired freeze policy is not used to reject an online transaction', async () => {
  await withTerminal({
    policy: {
      ...BASE_POLICY,
      expiresAt: '2020-01-01T00:00:00.000Z',
      freezeEntries: [{
        cardId: '33333333-3333-4333-8333-333333333333',
        reason: 'LOSS_REPORT',
        mode: 4
      }]
    },
    transport: {
      submitOnlineDebit: async () => ({ state: 'COMPLETED' })
    }
  }, async terminal => {
    const result = await terminal.charge(sale({ direction: 'ENTRY' }));

    assert.equal(result.state, 'COMPLETED');
    assert.equal(terminal.snapshot().transactions[0].cardLocked ?? false, false);
  });
});

test('a permanent reservation remains usable for offline consumption', async () => {
  await withTerminal({ policy: { ...BASE_POLICY, expiresAt: null } }, async terminal => {
    const result = await terminal.chargeOffline(sale());

    assert.equal(result.state, 'OFFLINE_ACCEPTED');
    assert.equal(terminal.snapshot().policy.expiresAt, null);
    assert.equal(terminal.snapshot().policy.remainingMinor, '8766');
  });
});

test('an expired reservation releases after the terminal drains all pending transactions', async () => {
  let reconciliation;
  await withTerminal({
    policy: { ...BASE_POLICY, expiresAt: '2020-01-01T00:00:00.000Z' },
    clock: () => new Date('2026-12-21T00:00:00.000Z'),
    transport: {
      completeReservationReconciliation: async request => {
        reconciliation = request;
        return { status: 'RELEASED', remainingAmount: '0.00' };
      }
    }
  }, async terminal => {
    const result = await terminal.processBacklog();

    assert.equal(result.state, 'DRAINED');
    assert.equal(reconciliation.cardId, BASE_POLICY.cardId);
    assert.equal(reconciliation.reservationId, BASE_POLICY.offlineAuthorization.reservationId);
    assert.equal(terminal.snapshot().policy, null);
  });
});

test('freeze mode 0 records a hit without rejecting the transaction', async () => {
  await withTerminal({
    policy: {
      ...BASE_POLICY,
      freezeEntries: [{
        cardId: '33333333-3333-4333-8333-333333333333',
        reason: 'LOSS_REPORT',
        mode: 0
      }]
    },
    transport: {
      submitOnlineDebit: async () => ({ state: 'COMPLETED' })
    }
  }, async terminal => {
    const result = await terminal.charge(sale());
    const transaction = terminal.snapshot().transactions[0];

    assert.equal(result.state, 'COMPLETED');
    assert.equal(transaction.freezeHits[0].reason, 'LOSS_REPORT');
    assert.equal(transaction.freezeHits[0].mode, 0);
  });
});

test('freeze mode 4 blocks entry, locks the card and persists an upload event', async () => {
  const uploaded = [];
  let onlineCalls = 0;

  await withTerminal({
    policy: {
      ...BASE_POLICY,
      freezeEntries: [{
        cardId: '33333333-3333-4333-8333-333333333333',
        reason: 'ARREARS_LIMIT',
        mode: 4
      }]
    },
    transport: {
      submitOnlineDebit: async () => {
        onlineCalls += 1;
        return { state: 'COMPLETED' };
      },
      submitFreezeEvent: async event => {
        uploaded.push(event);
        return { accepted: true };
      }
    }
  }, async terminal => {
    const result = await terminal.charge(sale({ direction: 'ENTRY' }));
    const transaction = terminal.snapshot().transactions[0];

    assert.equal(result.state, 'FROZEN_REJECTED');
    assert.equal(onlineCalls, 0);
    assert.equal(transaction.cardLocked, true);
    assert.equal(transaction.freezeEventStatus, 'UPLOADED');
    assert.equal(uploaded[0].reason, 'ARREARS_LIMIT');
  });
});

test('the most restrictive matching freeze rule wins regardless of server list order', async () => {
  const uploaded = [];
  await withTerminal({
    policy: {
      ...BASE_POLICY,
      freezeEntries: [
        {
          cardId: '33333333-3333-4333-8333-333333333333',
          reason: 'OUTBOUND_BLOCK',
          mode: 1
        },
        {
          cardId: '33333333-3333-4333-8333-333333333333',
          reason: 'CARD_LOCK',
          mode: 4
        }
      ]
    },
    transport: {
      submitOnlineDebit: async () => ({ state: 'COMPLETED' }),
      submitFreezeEvent: async event => {
        uploaded.push(event);
        return { accepted: true };
      }
    }
  }, async terminal => {
    const result = await terminal.charge(sale({ direction: 'ENTRY' }));
    const transaction = terminal.snapshot().transactions[0];

    assert.equal(result.state, 'FROZEN_REJECTED');
    assert.equal(transaction.cardLocked, true);
    assert.equal(uploaded[0].reason, 'CARD_LOCK');
  });
});

test('freeze modes 1 through 4 apply to the configured entry and exit directions', async t => {
  const scenarios = [
    { mode: 1, direction: 'ENTRY', rejected: false, locks: false },
    { mode: 1, direction: 'EXIT', rejected: true, locks: false },
    { mode: 2, direction: 'ENTRY', rejected: true, locks: false },
    { mode: 2, direction: 'EXIT', rejected: true, locks: false },
    { mode: 3, direction: 'ENTRY', rejected: false, locks: false },
    { mode: 3, direction: 'EXIT', rejected: true, locks: true },
    { mode: 4, direction: 'ENTRY', rejected: true, locks: true },
    { mode: 4, direction: 'EXIT', rejected: true, locks: true }
  ];

  for (const scenario of scenarios) {
    await t.test('mode ' + scenario.mode + ' ' + scenario.direction, async () => {
      await withTerminal({
        policy: {
          ...BASE_POLICY,
          freezeEntries: [{
            cardId: '33333333-3333-4333-8333-333333333333',
            reason: 'EXCEPTIONAL_ACTIVITY',
            mode: scenario.mode
          }]
        },
        transport: {
          submitOnlineDebit: async () => ({ state: 'COMPLETED' })
        }
      }, async terminal => {
        const result = await terminal.charge(sale({ direction: scenario.direction }));
        const transaction = terminal.snapshot().transactions[0];

        assert.equal(result.state === 'FROZEN_REJECTED', scenario.rejected);
        assert.equal(transaction.cardLocked ?? false, scenario.locks);
        assert.equal(transaction.freezeHits[0].mode, scenario.mode);
      });
    });
  }
});

test('a failed freeze event upload is retried after connectivity returns', async () => {
  let shouldFail = true;
  let attempts = 0;
  await withTerminal({
    policy: {
      ...BASE_POLICY,
      freezeEntries: [{
        cardId: '33333333-3333-4333-8333-333333333333',
        reason: 'LOSS_REPORT',
        mode: 3
      }]
    },
    transport: {
      submitOnlineDebit: async () => { throw new Error('Frozen cards cannot go online'); },
      submitFreezeEvent: async () => {
        attempts += 1;
        if (shouldFail) throw new Error('Device service unavailable');
        return { accepted: true };
      }
    }
  }, async terminal => {
    await terminal.charge(sale({ direction: 'EXIT' }));
    shouldFail = false;
    const result = await terminal.processFreezeEvents();

    assert.equal(result.uploaded, 1);
    assert.equal(attempts, 2);
    assert.equal(terminal.snapshot().transactions[0].freezeEventStatus, 'UPLOADED');
  });
});

test('an incomplete WAL tail is discarded without losing committed transaction records', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-tail-'));
  const storagePath = join(directory, 'terminal.wal');
  const options = {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'counter-1',
    responseTimeoutMs: 10,
    batchSize: 2,
    maxOfflineTransactions: 20,
    policy: BASE_POLICY,
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async () => ({ state: 'PROCESSING' })
    }
  };

  try {
    const first = await createPhase6Terminal(options);
    await first.charge(sale());
    await first.close();
    await appendFile(storagePath, '{"type":"transaction"');

    const reopened = await createPhase6Terminal(options);

    assert.equal(reopened.snapshot().transactions.length, 1);
    assert.equal(reopened.snapshot().transactions[0].state, 'OFFLINE_QUEUED');
    await reopened.close();
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('the developer-computer demo drains configured batches and prints a redacted summary', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-demo-'));
  const output = [];
  const policy = {
    ...BASE_POLICY,
    poolLimitMinor: '100000',
    remainingMinor: '100000',
    maxTransactionMinor: '5000'
  };

  try {
    const result = await runPhase6Demo({
      PHASE6_RESPONSE_TIMEOUT_MS: '2',
      PHASE6_BATCH_SIZE: '2',
      PHASE6_MAX_OFFLINE_TRANSACTIONS: '20',
      PHASE6_RECOVERY_POLL_INTERVAL_MS: '1',
      PHASE6_DEMO_COUNT: '3',
      PHASE6_LEDGER_PATH: join(directory, 'demo.wal'),
      PHASE6_POLICY_JSON: JSON.stringify(policy)
    }, line => output.push(JSON.parse(line)));

    assert.equal(result, 0);
    assert.deepEqual(output[0], {
      type: 'phase6-demo-summary',
      result: 'PASS',
      responseTimeoutMs: 2,
      batchSize: 2,
      requestedTransactions: 3,
      onlineAttempts: 1,
      offlineAccepted: 3,
      uploadedEvents: 3,
      uploadedFreezeEvents: 0,
      completed: 3,
      remainingOfflinePoolMinor: '96298',
      batchCount: 2,
      finalMode: 'ONLINE'
    });
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('the developer-computer demo requires an explicit timeout, batch size, and server policy', async () => {
  await assert.rejects(
    runPhase6Demo({}, () => {}),
    /PHASE6_RESPONSE_TIMEOUT_MS must be a positive integer/
  );
});

test('the developer-computer demo keeps its ledger under the system temporary directory', async () => {
  await assert.rejects(
    runPhase6Demo({
      PHASE6_RESPONSE_TIMEOUT_MS: '2',
      PHASE6_BATCH_SIZE: '2',
      PHASE6_MAX_OFFLINE_TRANSACTIONS: '20',
      PHASE6_RECOVERY_POLL_INTERVAL_MS: '1',
      PHASE6_LEDGER_PATH: join(process.cwd(), 'phase6-demo.wal'),
      PHASE6_POLICY_JSON: JSON.stringify(BASE_POLICY)
    }, () => {}),
    /PHASE6_LEDGER_PATH must be inside the system temporary directory/
  );
});

test('the background recovery loop retries a blocked batch until the service returns completed', async () => {
  let statusCalls = 0;
  await withTerminal({
    transport: {
      submitOnlineDebit: async () => new Promise(() => {}),
      submitConsumptionEvent: async () => ({ receiptStatus: 'ACCEPTED' }),
      getDebitStatus: async () => {
        statusCalls += 1;
        return { state: statusCalls === 1 ? 'PROCESSING' : 'COMPLETED' };
      }
    }
  }, async terminal => {
    await terminal.charge(sale());
    const result = await terminal.resumeUntilDrained({ pollIntervalMs: 1 });

    assert.equal(result.state, 'DRAINED');
    assert.equal(statusCalls, 2);
    assert.equal(terminal.snapshot().mode, 'ONLINE');
  });
});
