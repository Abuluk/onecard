import assert from 'node:assert/strict';
import { createPhase6DeviceTerminal } from '../tools/phase6-device-http-transport.mjs';

const terminal = await createPhase6DeviceTerminal({
  storagePath: process.env.PHASE6_LEDGER_PATH,
  baseUrl: process.env.ONECARD_DEVICE_BASE_URL,
  tenantId: process.env.ONECARD_TENANT_ID,
  terminalId: process.env.ONECARD_TERMINAL_ID,
  cardId: process.env.ONECARD_CARD_ID,
  certificatePath: process.env.ONECARD_DEVICE_CERTIFICATE,
  privateKeyPath: process.env.ONECARD_DEVICE_PRIVATE_KEY,
  certificateAuthorityPath: process.env.ONECARD_SERVER_CA,
  requestTimeoutMs: Number(process.env.PHASE6_HTTP_TIMEOUT_MS),
  responseTimeoutMs: Number(process.env.PHASE6_RESPONSE_TIMEOUT_MS),
  batchSize: Number(process.env.PHASE6_BATCH_SIZE),
  maxOfflineTransactions: Number(process.env.PHASE6_MAX_OFFLINE_TRANSACTIONS)
});

try {
  let charge = null;
  if (process.env.PHASE6_E2E_RECOVERY_ONLY !== 'true') {
    charge = await terminal.charge({
      accountId: process.env.ONECARD_ACCOUNT_ID,
      cardId: process.env.ONECARD_CARD_ID,
      amount: '1.00',
      currency: 'CNY',
      occurredAt: new Date().toISOString()
    });
    assert.equal(charge.state, 'OFFLINE_ACCEPTED');
  }

  const recovery = process.env.PHASE6_E2E_SKIP_DRAIN === 'true'
    ? { state: 'NOT_RUN' }
    : await terminal.processBacklog();
  if (process.env.PHASE6_E2E_EXPECT_STATE) {
    assert.equal(recovery.state, process.env.PHASE6_E2E_EXPECT_STATE);
  }
  const snapshot = terminal.snapshot();
  if (process.env.PHASE6_E2E_EXPECT_MODE) {
    assert.equal(snapshot.mode, process.env.PHASE6_E2E_EXPECT_MODE);
  }
  assert.equal(snapshot.transactions.length, 1);

  const transaction = snapshot.transactions[0];
  process.stdout.write(JSON.stringify({
    state: transaction.state,
    recoveryState: recovery.state,
    reason: transaction.reason,
    mode: snapshot.mode,
    messageId: transaction.messageId,
    localSeqNo: transaction.localSeqNo,
    payloadDigest: transaction.payloadDigest,
    reservationId: transaction.offlineAuthorization.reservationId,
    tokenVersion: transaction.offlineAuthorization.tokenVersion
  }) + '\n');
} finally {
  await terminal.close();
}
