import { createHash, randomUUID } from 'node:crypto';
import { open, readFile, mkdir, truncate } from 'node:fs/promises';
import { dirname } from 'node:path';

const TERMINAL_STATES = new Set([
  'COMPLETED',
  'REJECTED',
  'COMPENSATED',
  'OFFLINE_REJECTED',
  'ONLINE_REQUIRED',
  'FROZEN_REJECTED'
]);

export async function createPhase6Terminal(options) {
  validateOptions(options);
  await mkdir(dirname(options.storagePath), { recursive: true });

  const records = await readJournal(options.storagePath);
  const journal = await open(options.storagePath, 'a+', 0o600);
  const terminal = new Phase6Terminal(options, journal, records);

  if (!terminal.policy && options.policy) {
    await terminal.installPolicy(options.policy);
  } else if (terminal.policy && options.policy && options.policy.version > terminal.policy.version) {
    await terminal.installPolicy(options.policy);
  }

  return terminal;
}

export class Phase6TransportError extends Error {
  constructor(message, options) {
    super(message, options);
    this.name = 'Phase6TransportError';
  }
}

class Phase6Terminal {
  constructor(options, journal, records) {
    this.storagePath = options.storagePath;
    this.tenantId = options.tenantId;
    this.terminalId = options.terminalId;
    this.responseTimeoutMs = options.responseTimeoutMs;
    this.batchSize = options.batchSize;
    this.maxOfflineTransactions = options.maxOfflineTransactions;
    this.transport = options.transport;
    this.clock = options.clock ?? (() => new Date());
    this.idFactory = options.idFactory ?? randomUUID;
    this.sequenceFactory = options.sequenceFactory;
    this.initialSequence = options.initialSequence ?? 1;
    this.journal = journal;
    this.transactions = new Map();
    this.batches = [];
    this.policy = null;
    this.policyVersionFloor = 0;
    this.mode = 'ONLINE';
    this.nextSequence = 1;
    this.writeTail = Promise.resolve();
    this.operationTail = Promise.resolve();
    this.backlogPromise = null;
    this.chargeTail = Promise.resolve();
    this.closed = false;

    for (const record of records) this.applyRecord(record);
    this.nextSequence = Math.max(this.initialSequence, ...Array.from(this.transactions.values())
      .map(transaction => transaction.localSeqNo + 1));
    if (Array.from(this.transactions.values()).some(transaction =>
      ['ONLINE_PENDING', 'PENDING_CONFIRMATION'].includes(transaction.state))) {
      this.mode = 'RECONCILING';
    }
  }

  snapshot() {
    return structuredClone({
      tenantId: this.tenantId,
      terminalId: this.terminalId,
      mode: this.mode,
      policy: this.policy,
      transactions: Array.from(this.transactions.values())
        .sort((left, right) => left.localSeqNo - right.localSeqNo),
      batches: this.batches
    });
  }

  async close() {
    if (this.closed) return;
    await this.chargeTail;
    if (this.backlogPromise) await this.backlogPromise;
    await this.writeTail;
    this.closed = true;
    await this.journal.close();
  }

  async installPolicy(policy) {
    validatePolicy(policy);
    if (policy.version < this.policyVersionFloor) {
      throw new Error('Offline policy version cannot move backwards');
    }

    let nextPolicy = structuredClone(policy);
    if (this.policy && policy.version === this.policy.version) {
      const previousRemaining = BigInt(this.policy.remainingMinor);
      const suppliedRemaining = BigInt(policy.remainingMinor);
      nextPolicy.remainingMinor = (previousRemaining < suppliedRemaining
        ? previousRemaining
        : suppliedRemaining).toString();
    }

    await this.writeRecord({ type: 'policy', policy: nextPolicy });
  }

  async disableOfflinePolicy() {
    await this.writeRecord({ type: 'policy-disabled', version: this.policyVersionFloor });
  }

  charge(input) {
    return this.enqueueCharge(input, false);
  }

  chargeOffline(input) {
    return this.enqueueCharge(input, true);
  }

  enqueueCharge(input, forceOffline) {
    const operation = this.chargeTail.then(() => this.processCharge(input, forceOffline));
    this.chargeTail = operation.then(() => undefined, () => undefined);
    return operation;
  }

  async processCharge(input, forceOffline) {
    validateTransactionInput(input);
    if (this.mode === 'RECONCILING') return { state: 'RETRY_LATER' };
    const startedOnline = !forceOffline && this.mode === 'ONLINE';
    if (input.voucherClaimId && !startedOnline) return { state: 'ONLINE_REQUIRED', reason: 'VOUCHER_REQUIRES_ONLINE' };
    const transaction = await this.exclusive(async () => {
      const messageId = this.idFactory();
      const localSeqNo = this.sequenceFactory ? await this.sequenceFactory() : this.nextSequence;
      if (!Number.isSafeInteger(localSeqNo) || localSeqNo < this.nextSequence) {
        throw new Error('Generated device sequence is invalid or moved backwards');
      }
      const operationId = this.tenantId + ':' + this.terminalId + ':' + messageId;
      if (operationId.length > 128) throw new Error('Generated operationId exceeds 128 characters');

      const payload = {
        accountId: input.accountId,
        cardId: input.cardId,
        amount: input.amount,
        currency: input.currency,
        sourceRef: messageId
      };
      if (input.voucherClaimId) {
        payload.voucherClaimId = input.voucherClaimId;
        payload.purchaseAmount = input.amount;
      }
      if (!input.voucherClaimId && this.policy?.offlineAuthorization) {
        payload.reservationId = this.policy.offlineAuthorization.reservationId;
        payload.tokenVersion = this.policy.offlineAuthorization.tokenVersion;
      }
      const issuedAt = this.clock().toISOString();
      const created = {
        tenantId: this.tenantId,
        terminalId: this.terminalId,
        messageId,
        localSeqNo,
        operationId,
        sourceType: 'DEVICE_CONSUMPTION',
        payloadDigest: consumptionDigest(payload),
        accountId: input.accountId,
        cardId: input.cardId,
        amount: input.amount,
        currency: input.currency,
        sourceRef: messageId,
        issuedAt,
        occurredAt: input.occurredAt,
        direction: input.direction ?? 'OUTBOUND',
        state: 'ONLINE_PENDING',
        deliveryStatus: 'NOT_QUEUED',
        freezeHits: [],
        reason: null,
        ...(input.voucherClaimId ? { voucherClaimId: input.voucherClaimId } : {}),
        offlineAuthorization: !input.voucherClaimId && this.policy?.offlineAuthorization
          ? structuredClone(this.policy.offlineAuthorization)
          : null,
        offlineReservedMinor: '0',
        updatedAt: this.clock().toISOString()
      };

      this.nextSequence = Math.max(this.nextSequence, localSeqNo + 1);
      await this.writeRecord({ type: 'transaction', transaction: created });
      return created;
    });

    const freezeResult = await this.applyFreezePolicy(transaction);
    if (freezeResult) return freezeResult;
    if (!startedOnline) {
      const result = await this.queueOffline(transaction, null, false);
      if (result.state === 'OFFLINE_ACCEPTED') await this.setMode('DEGRADED');
      return result;
    }

    try {
      const result = await this.withDeadline(transaction);
      if (isTerminalResult(result)) {
        await this.updateTransaction(transaction.operationId, {
          state: result.state,
          reason: result.reason ?? null
        });
        return {
          state: result.state,
          operationId: transaction.operationId,
          localSeqNo: transaction.localSeqNo
        };
      }

      await this.updateTransaction(transaction.operationId, {
        state: 'PENDING_CONFIRMATION',
        reason: result.reason ?? 'SERVER_OUTCOME_UNKNOWN'
      });
      await this.setMode('RECONCILING');
      return {
        state: 'PENDING_CONFIRMATION',
        operationId: transaction.operationId,
        localSeqNo: transaction.localSeqNo
      };
    } catch (error) {
      if (!(error instanceof Phase6TransportError) && error.name !== 'ResponseDeadlineExceeded') {
        await this.updateTransaction(transaction.operationId, {
          state: 'PENDING_CONFIRMATION',
          reason: 'TRANSPORT_RESULT_UNKNOWN'
        });
        await this.setMode('RECONCILING');
        throw error;
      }

      await this.setMode('DEGRADED');
      return this.queueOffline(transaction, error.message, true);
    }
  }

  processBacklog() {
    if (!this.backlogPromise) {
      this.backlogPromise = this.drainBacklog().finally(() => {
        this.backlogPromise = null;
      });
    }
    return this.backlogPromise;
  }

  async resumeUntilDrained(options) {
    if (!options || !Number.isSafeInteger(options.pollIntervalMs) || options.pollIntervalMs < 1) {
      throw new Error('pollIntervalMs must be a positive integer');
    }
    while (true) {
      if (options.signal?.aborted) throw abortError();
      const result = await this.processBacklog();
      if (result.state === 'DRAINED') return result;
      await waitForPoll(options.pollIntervalMs, options.signal);
    }
  }

  async drainBacklog() {
    const onlineResolved = await this.resolveUnknownOnlineTransactions();
    if (!onlineResolved) {
      return { state: 'BLOCKED', batchId: null, operationIds: [] };
    }
    await this.processFreezeEvents();
    while (true) {
      const batch = await this.exclusive(async () => this.ensureCurrentBatch());
      if (!batch) {
        const unresolved = Array.from(this.transactions.values()).some(transaction =>
          !TERMINAL_STATES.has(transaction.state)
          || transaction.cardLocked && transaction.freezeEventStatus === 'PENDING');
        if (unresolved) return { state: 'BLOCKED', batchId: null, operationIds: [] };
        let reservationReconciliation = null;
        if (this.policy?.expiresAt && Date.parse(this.policy.expiresAt) <= this.clock().getTime()
            && typeof this.transport.completeReservationReconciliation === 'function') {
          try {
            reservationReconciliation = await this.transport.completeReservationReconciliation({
              cardId: this.policy.cardId,
              reservationId: this.policy.offlineAuthorization.reservationId,
              messageId: this.idFactory(),
              localSeqNo: Math.max(1, (this.transport.nextSequenceValue ?? this.nextSequence) - 1)
            });
          } catch {
            return { state: 'RETRY', batchId: null, operationIds: [] };
          }
          await this.disableOfflinePolicy();
        }
        await this.setMode('ONLINE');
        return { state: 'DRAINED', completedBatches: this.batches.length, reservationReconciliation };
      }

      const transactions = batch.operationIds.map(operationId => this.requireTransaction(operationId));
      for (const transaction of transactions) {
        if (transaction.deliveryStatus === 'ACCEPTED') continue;

        try {
          const receipt = await this.transport.submitConsumptionEvent(this.toDeviceEvent(transaction));
          if (!receipt || !['ACCEPTED', 'DUPLICATE'].includes(receipt.receiptStatus)) {
            return { state: 'RETRY', batchId: batch.batchId, operationIds: batch.operationIds };
          }
          await this.updateTransaction(transaction.operationId, { deliveryStatus: 'ACCEPTED' });
        } catch {
          return { state: 'RETRY', batchId: batch.batchId, operationIds: batch.operationIds };
        }
      }

      const results = await Promise.all(transactions.map(transaction =>
        this.readAndApplyBusinessStatus(transaction)));
      if (results.some(result => !result.completed)) {
        return { state: 'BLOCKED', batchId: batch.batchId, operationIds: batch.operationIds };
      }

      await this.writeRecord({ type: 'batch-completed', batchId: batch.batchId });
    }
  }

  async processFreezeEvents() {
    const pending = Array.from(this.transactions.values())
      .filter(transaction => transaction.cardLocked && transaction.freezeEventStatus === 'PENDING')
      .sort((left, right) => left.localSeqNo - right.localSeqNo);
    let uploaded = 0;

    for (const transaction of pending) {
      if (typeof this.transport.submitFreezeEvent !== 'function') break;
      const entry = transaction.freezeHits.find(hit => hit.mode === 3 || hit.mode === 4);
      try {
        const receipt = await this.transport.submitFreezeEvent({
          tenantId: transaction.tenantId,
          terminalId: transaction.terminalId,
          messageId: transaction.messageId,
          localSeqNo: transaction.localSeqNo,
          operationId: transaction.operationId,
          cardId: transaction.cardId,
          reason: entry.reason,
          mode: entry.mode,
          policyVersion: entry.policyVersion,
          occurredAt: transaction.occurredAt
        });
        if (receipt?.accepted !== true) break;
        await this.updateTransaction(transaction.operationId, { freezeEventStatus: 'UPLOADED' });
        uploaded += 1;
      } catch {
        break;
      }
    }
    return { uploaded, pending: pending.length - uploaded };
  }

  async resolveUnknownOnlineTransactions() {
    const pending = Array.from(this.transactions.values())
      .filter(transaction => ['ONLINE_PENDING', 'PENDING_CONFIRMATION'].includes(transaction.state))
      .sort((left, right) => left.localSeqNo - right.localSeqNo);

    for (const transaction of pending) {
      let status;
      try {
        status = await this.transport.getDebitStatus(transaction.operationId, structuredClone(transaction));
      } catch {
        return false;
      }

      if (status?.state !== 'NOT_FOUND') {
        if (isTerminalResult(status)) {
          await this.updateTransaction(transaction.operationId, {
            state: status.state,
            reason: status.reason ?? null
          });
        } else {
          await this.updateTransaction(transaction.operationId, {
            state: 'PENDING_CONFIRMATION',
            reason: status?.reason ?? status?.state ?? 'SERVER_OUTCOME_UNKNOWN'
          });
          return false;
        }
        continue;
      }

      try {
        const retried = await this.withDeadline(transaction);
        if (isTerminalResult(retried)) {
          await this.updateTransaction(transaction.operationId, {
            state: retried.state,
            reason: retried.reason ?? null
          });
          continue;
        }
        await this.updateTransaction(transaction.operationId, {
          state: 'PENDING_CONFIRMATION',
          reason: retried?.reason ?? retried?.state ?? 'SERVER_OUTCOME_UNKNOWN'
        });
        return false;
      } catch (error) {
        if (error.name === 'ResponseDeadlineExceeded' || error instanceof Phase6TransportError) {
          await this.setMode('DEGRADED');
          const result = await this.queueOffline(transaction, error.message, true);
          if (result.state === 'OFFLINE_ACCEPTED') continue;
        }
        return false;
      }
    }
    return true;
  }

  async queueOffline(transaction, reason = null, mayHaveReachedServer) {
    return this.exclusive(async () => {
      const current = this.requireTransaction(transaction.operationId);
      if (current.voucherClaimId) {
        const state = mayHaveReachedServer ? 'PENDING_CONFIRMATION' : 'ONLINE_REQUIRED';
        await this.updateTransaction(current.operationId, { state, reason: 'VOUCHER_REQUIRES_ONLINE' });
        return { state, operationId: current.operationId, localSeqNo: current.localSeqNo, reason: 'VOUCHER_REQUIRES_ONLINE' };
      }
      const pendingCount = Array.from(this.transactions.values())
        .filter(item => item.operationId !== current.operationId && !TERMINAL_STATES.has(item.state))
        .length;
      if (pendingCount >= this.maxOfflineTransactions) {
        await this.updateTransaction(current.operationId, {
          state: mayHaveReachedServer ? 'PENDING_CONFIRMATION' : 'OFFLINE_REJECTED',
          reason: 'OFFLINE_QUEUE_FULL'
        });
        return {
          state: mayHaveReachedServer ? 'OUTCOME_UNKNOWN' : 'OFFLINE_REJECTED',
          operationId: current.operationId,
          localSeqNo: current.localSeqNo
        };
      }
      if (!this.policy || !current.offlineAuthorization
          || !sameOfflineAuthorization(this.policy.offlineAuthorization, current.offlineAuthorization)
          || policyExpired(this.policy, this.clock().getTime())) {
        await this.updateTransaction(current.operationId, {
          state: mayHaveReachedServer ? 'PENDING_CONFIRMATION' : 'OFFLINE_REJECTED',
          reason: 'OFFLINE_POLICY_UNAVAILABLE'
        });
        return {
          state: mayHaveReachedServer ? 'OUTCOME_UNKNOWN' : 'OFFLINE_REJECTED',
          operationId: current.operationId,
          localSeqNo: current.localSeqNo
        };
      }

      const amountMinor = toMinorUnits(current.amount);
      if (amountMinor > BigInt(this.policy.maxTransactionMinor)) {
        await this.updateTransaction(current.operationId, {
          state: mayHaveReachedServer ? 'PENDING_CONFIRMATION' : 'ONLINE_REQUIRED',
          reason: 'ONLINE_REQUIRED_SINGLE_TRANSACTION_LIMIT'
        });
        return {
          state: mayHaveReachedServer ? 'OUTCOME_UNKNOWN' : 'ONLINE_REQUIRED',
          operationId: current.operationId,
          localSeqNo: current.localSeqNo
        };
      }
      if (amountMinor > BigInt(this.policy.remainingMinor)) {
        await this.updateTransaction(current.operationId, {
          state: mayHaveReachedServer ? 'PENDING_CONFIRMATION' : 'OFFLINE_REJECTED',
          reason: 'OFFLINE_POOL_EXHAUSTED'
        });
        return {
          state: mayHaveReachedServer ? 'OUTCOME_UNKNOWN' : 'OFFLINE_REJECTED',
          operationId: current.operationId,
          localSeqNo: current.localSeqNo
        };
      }

      const remainingMinor = (BigInt(this.policy.remainingMinor) - amountMinor).toString();
      await this.writeRecord({
        type: 'offline-accepted',
        policy: { ...this.policy, remainingMinor },
        transaction: {
          ...current,
          state: 'OFFLINE_QUEUED',
          reason,
          offlineReservedMinor: amountMinor.toString(),
          updatedAt: this.clock().toISOString()
        }
      });
      return {
        state: 'OFFLINE_ACCEPTED',
        operationId: current.operationId,
        localSeqNo: current.localSeqNo
      };
    });
  }

  async applyFreezePolicy(transaction) {
    if (!this.policy || policyExpired(this.policy, this.clock().getTime())) return null;
    const matches = this.policy.freezeEntries.filter(entry => entry.cardId === transaction.cardId);
    if (matches.length === 0) return null;

    const freezeHits = matches.map(entry => ({
      reason: entry.reason,
      mode: entry.mode,
      policyVersion: this.policy.version,
      occurredAt: this.clock().toISOString()
    }));
    await this.updateTransaction(transaction.operationId, { freezeHits });

    const rejectedEntries = matches.filter(entry => freezeModeRejects(entry.mode, transaction.direction));
    if (rejectedEntries.length === 0) return null;
    const rejection = rejectedEntries.find(entry => entry.mode === 3 || entry.mode === 4)
      ?? rejectedEntries[0];
    const lockCard = rejectedEntries.some(entry => entry.mode === 3 || entry.mode === 4);
    await this.updateTransaction(transaction.operationId, {
      state: 'FROZEN_REJECTED',
      reason: rejection.reason,
      cardLocked: lockCard,
      freezeEventStatus: lockCard ? 'PENDING' : 'NOT_REQUIRED'
    });

    if (lockCard) await this.processFreezeEvents();

    return {
      state: 'FROZEN_REJECTED',
      operationId: transaction.operationId,
      localSeqNo: transaction.localSeqNo
    };
  }

  async withDeadline(transaction) {
    const controller = new AbortController();
    let timeout;
    try {
      return await Promise.race([
        this.transport.submitOnlineDebit(structuredClone(transaction), { signal: controller.signal }),
        new Promise((_, reject) => {
          timeout = setTimeout(() => {
            controller.abort();
            const error = new Error('Online response deadline exceeded');
            error.name = 'ResponseDeadlineExceeded';
            reject(error);
          }, this.responseTimeoutMs);
        })
      ]);
    } finally {
      clearTimeout(timeout);
    }
  }

  async ensureCurrentBatch() {
    const current = this.batches.find(batch => batch.state === 'OPEN');
    if (current) return structuredClone(current);

    const assigned = new Set(this.batches.flatMap(batch => batch.operationIds));
    const candidates = Array.from(this.transactions.values())
      .filter(transaction => transaction.state === 'OFFLINE_QUEUED'
        && !assigned.has(transaction.operationId))
      .sort((left, right) => left.localSeqNo - right.localSeqNo)
      .slice(0, this.batchSize);
    if (candidates.length === 0) return null;

    const batch = {
      batchId: randomUUID(),
      state: 'OPEN',
      operationIds: candidates.map(transaction => transaction.operationId)
    };
    await this.writeRecord({ type: 'batch', batch });
    return structuredClone(batch);
  }

  async readAndApplyBusinessStatus(transaction) {
    let result;
    try {
      result = await this.transport.getDebitStatus(transaction.operationId, structuredClone(transaction));
    } catch {
      return { completed: false };
    }

    if (!result || typeof result.state !== 'string') return { completed: false };
    if (result.state === 'COMPLETED') {
      await this.updateTransaction(transaction.operationId, { state: 'COMPLETED', reason: null });
      return { completed: true };
    }
    if (result.state === 'COMPENSATED') {
      await this.updateTransaction(transaction.operationId, {
        state: 'COMPENSATED',
        reason: result.reason ?? 'OFFLINE_REJECTION_COMPENSATED'
      });
      return { completed: true };
    }
    if (result.state === 'COMPENSATED'
        || result.state === 'REJECTED' && result.compensationComplete === true) {
      await this.updateTransaction(transaction.operationId, {
        state: 'REJECTED',
        reason: result.reason ?? 'REJECTED_AND_COMPENSATED'
      });
      return { completed: true };
    }

      const state = result.state === 'NEED_REVIEW' ? 'NEED_REVIEW'
      : result.state === 'REJECTED' ? 'COMPENSATING'
        : 'OFFLINE_QUEUED';
    await this.updateTransaction(transaction.operationId, {
      state,
      reason: result.reason ?? result.state
    });
    return { completed: false };
  }

  async updateTransaction(operationId, changes) {
    const transaction = this.requireTransaction(operationId);
    await this.writeRecord({
      type: 'transaction',
      transaction: {
        ...transaction,
        ...changes,
        updatedAt: this.clock().toISOString()
      }
    });
  }

  async setMode(mode) {
    if (this.mode !== mode) await this.writeRecord({ type: 'mode', mode });
  }

  async writeRecord(record) {
    const previous = this.writeTail;
    let release;
    this.writeTail = new Promise(resolve => { release = resolve; });
    await previous;
    try {
      await this.journal.writeFile(JSON.stringify(record) + '\n', 'utf8');
      await this.journal.sync();
      this.applyRecord(record);
    } finally {
      release();
    }
  }

  async exclusive(operation) {
    const previous = this.operationTail;
    let release;
    this.operationTail = new Promise(resolve => { release = resolve; });
    await previous;
    try {
      return await operation();
    } finally {
      release();
    }
  }

  applyRecord(record) {
    if (record.type === 'policy') {
      this.policy = record.policy;
      this.policyVersionFloor = Math.max(this.policyVersionFloor, record.policy.version);
    } else if (record.type === 'policy-disabled') {
      this.policy = null;
      this.policyVersionFloor = Math.max(this.policyVersionFloor, record.version);
    } else if (record.type === 'offline-accepted') {
      this.policy = record.policy;
      this.policyVersionFloor = Math.max(this.policyVersionFloor, record.policy.version);
      this.transactions.set(record.transaction.operationId, record.transaction);
    } else if (record.type === 'transaction') {
      this.transactions.set(record.transaction.operationId, record.transaction);
    } else if (record.type === 'batch') {
      this.batches.push(record.batch);
    } else if (record.type === 'batch-completed') {
      const batch = this.batches.find(item => item.batchId === record.batchId);
      if (batch) batch.state = 'COMPLETED';
    } else if (record.type === 'mode') {
      this.mode = record.mode;
    }
  }

  requireTransaction(operationId) {
    const transaction = this.transactions.get(operationId);
    if (!transaction) throw new Error('Transaction was not found in the local ledger');
    return transaction;
  }

  toDeviceEvent(transaction) {
    if (!transaction.offlineAuthorization) {
      throw new Error('Offline replay requires the reservation used by the original online request');
    }
    const payload = {
      accountId: transaction.accountId,
      cardId: transaction.cardId,
      amount: transaction.amount,
      currency: transaction.currency,
      sourceRef: transaction.sourceRef
    };
    payload.mode = 'OFFLINE';
    payload.reservationId = transaction.offlineAuthorization.reservationId;
    payload.tokenVersion = transaction.offlineAuthorization.tokenVersion;
    return {
      tenantId: transaction.tenantId,
      terminalId: transaction.terminalId,
      messageId: transaction.messageId,
      schemaVersion: 1,
      localSeqNo: transaction.localSeqNo,
      payloadDigest: transaction.payloadDigest,
      issuedAt: transaction.issuedAt,
      occurredAt: transaction.occurredAt,
      eventType: 'CONSUMPTION',
      payload
    };
  }
}

async function readJournal(storagePath) {
  let contents;
  try {
    contents = await readFile(storagePath, 'utf8');
  } catch (error) {
    if (error.code === 'ENOENT') return [];
    throw error;
  }
  const lastNewline = contents.lastIndexOf('\n');
  const completeContents = contents.slice(0, lastNewline + 1);
  if (completeContents.length !== contents.length) {
    await truncate(storagePath, Buffer.byteLength(completeContents, 'utf8'));
  }

  const records = [];
  for (const line of completeContents.split('\n')) {
    if (line.length === 0) continue;
    records.push(JSON.parse(line));
  }
  return records;
}

function validateOptions(options) {
  if (!options || typeof options.storagePath !== 'string' || options.storagePath.length === 0) {
    throw new Error('storagePath is required');
  }
  for (const [name, value] of [['tenantId', options.tenantId], ['terminalId', options.terminalId]]) {
    if (typeof value !== 'string' || value.length === 0) throw new Error(name + ' is required');
  }
  if (!Number.isSafeInteger(options.responseTimeoutMs) || options.responseTimeoutMs < 1) {
    throw new Error('responseTimeoutMs must be a positive integer');
  }
  if (!Number.isSafeInteger(options.batchSize) || options.batchSize < 1) {
    throw new Error('batchSize must be a positive integer');
  }
  if (!Number.isSafeInteger(options.maxOfflineTransactions) || options.maxOfflineTransactions < 1) {
    throw new Error('maxOfflineTransactions must be a positive integer');
  }
  if (options.initialSequence !== undefined
      && (!Number.isSafeInteger(options.initialSequence) || options.initialSequence < 1)) {
    throw new Error('initialSequence must be a positive integer');
  }
  if (options.sequenceFactory !== undefined && typeof options.sequenceFactory !== 'function') {
    throw new Error('sequenceFactory must be a function');
  }
  if (!options.transport || typeof options.transport.submitOnlineDebit !== 'function'
      || typeof options.transport.submitConsumptionEvent !== 'function'
      || typeof options.transport.getDebitStatus !== 'function') {
    throw new Error('transport must provide online debit, consumption event, and debit status methods');
  }
  if (options.policy !== null && options.policy !== undefined) validatePolicy(options.policy);
}

function sameOfflineAuthorization(first, second) {
  return first.reservationId === second.reservationId && first.tokenVersion === second.tokenVersion;
}

function validatePolicy(policy) {
  if (!policy || !Number.isSafeInteger(policy.version) || policy.version < 1) {
    throw new Error('Offline policy version is invalid');
  }
  if (policy.expiresAt !== null && !Number.isFinite(Date.parse(policy.expiresAt))) {
    throw new Error('Offline policy expiry is invalid');
  }
  const poolLimit = parseMinorUnits(policy.poolLimitMinor, 'poolLimitMinor');
  const remaining = parseMinorUnits(policy.remainingMinor, 'remainingMinor');
  const perTransaction = parseMinorUnits(policy.maxTransactionMinor, 'maxTransactionMinor');
  if (poolLimit < 1n || perTransaction < 1n || remaining > poolLimit) {
    throw new Error('Offline policy limits are inconsistent');
  }
  if (!policy.offlineAuthorization
      || !/^[0-9a-f-]{36}$/i.test(policy.offlineAuthorization.reservationId)
      || !Number.isSafeInteger(policy.offlineAuthorization.tokenVersion)
      || policy.offlineAuthorization.tokenVersion < 1) {
    throw new Error('offlineAuthorization is required in the server policy');
  }
  if (!Array.isArray(policy.freezeEntries)) throw new Error('freezeEntries must be an array');
  for (const entry of policy.freezeEntries) {
    if (!entry || !/^[0-9a-f-]{36}$/i.test(entry.cardId)
        || typeof entry.reason !== 'string' || entry.reason.length === 0
        || !Number.isInteger(entry.mode) || entry.mode < 0 || entry.mode > 4) {
      throw new Error('Freeze list entry is invalid');
    }
  }
}

function policyExpired(policy, now) {
  return policy.expiresAt !== null && Date.parse(policy.expiresAt) <= now;
}

function validateTransactionInput(input) {
  if (!input || !/^[0-9a-f-]{36}$/i.test(input.accountId) || !/^[0-9a-f-]{36}$/i.test(input.cardId)) {
    throw new Error('accountId and cardId must be UUIDs');
  }
  if (input.voucherClaimId !== undefined && !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(input.voucherClaimId)) {
    throw new Error('voucherClaimId must be a UUID');
  }
  toMinorUnits(input.amount);
  if (!/^[A-Z]{3}$/.test(input.currency)) throw new Error('currency must be a three-letter code');
  if (!Number.isFinite(Date.parse(input.occurredAt))) throw new Error('occurredAt must be a valid timestamp');
  if (input.direction !== undefined && !['ENTRY', 'EXIT', 'INBOUND', 'OUTBOUND'].includes(input.direction)) {
    throw new Error('direction must identify entry or exit');
  }
  if (input.offlineAuthorization !== undefined) {
    throw new Error('offlineAuthorization must come from the server policy');
  }
}

function isTerminalResult(result) {
  return result && (result.state === 'COMPLETED'
    || result.state === 'COMPENSATED'
    || result.state === 'REJECTED' && result.compensationComplete !== false);
}

function freezeModeRejects(mode, direction) {
  const outbound = direction === 'EXIT' || direction === 'OUTBOUND';
  if (mode === 1 || mode === 3) return outbound;
  if (mode === 2 || mode === 4) return true;
  return false;
}

function toMinorUnits(amount) {
  if (typeof amount !== 'string' || !/^(?!0+\.00$)\d{1,17}\.\d{2}$/.test(amount)) {
    throw new Error('amount must be a positive decimal string with two places');
  }
  return BigInt(amount.replace('.', ''));
}

function parseMinorUnits(value, name) {
  if (typeof value !== 'string' || !/^(0|[1-9]\d*)$/.test(value)) {
    throw new Error(name + ' must be a non-negative integer string');
  }
  return BigInt(value);
}

function canonical(value) {
  if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']';
  if (value && typeof value === 'object') {
    return '{' + Object.keys(value).sort()
      .map(key => JSON.stringify(key) + ':' + canonical(value[key])).join(',') + '}';
  }
  return JSON.stringify(value);
}

function sha256(value) {
  return createHash('sha256').update(value).digest('hex');
}

function consumptionDigest(payload) {
  const stableIntent = Object.fromEntries(Object.entries(payload)
    .filter(([key]) => !['mode', 'reservationId', 'tokenVersion'].includes(key)));
  return sha256(canonical(stableIntent));
}

function waitForPoll(pollIntervalMs, signal) {
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      signal?.removeEventListener('abort', abort);
      resolve();
    }, pollIntervalMs);
    const abort = () => {
      clearTimeout(timeout);
      signal?.removeEventListener('abort', abort);
      reject(abortError());
    };
    if (signal?.aborted) {
      abort();
    } else {
      signal?.addEventListener('abort', abort, { once: true });
    }
  });
}

function abortError() {
  const error = new Error('Recovery loop was cancelled');
  error.name = 'AbortError';
  return error;
}
