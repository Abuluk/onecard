import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, verify as cryptoVerify } from 'node:crypto';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import {
  DeviceOfflinePolicyError,
  createPhase6DeviceHttpTransport,
  createPhase6DeviceTerminal,
  policyFromResponse
} from '../tools/phase6-device-http-transport.mjs';
import { Phase6TransportError } from '../tools/phase6-consumption-simulator.mjs';

test('signed device HTTP transport loads policy and drains one stable timed-out debit', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase6-http-'));
  const keys = generateKeyPairSync('ec', {
    namedCurve: 'prime256v1',
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' }
  });
  const certificatePath = join(directory, 'device.pem');
  const privateKeyPath = join(directory, 'device-key.pem');
  const authorityPath = join(directory, 'server-ca.pem');
  const storagePath = join(directory, 'terminal.wal');
  await Promise.all([
    writeFile(certificatePath, 'test certificate'),
    writeFile(privateKeyPath, keys.privateKey),
    writeFile(authorityPath, 'test authority')
  ]);

  const requests = [];
  const verificationErrors = [];
  let offlineEventAccepted = false;
  const policy = {
    policyVersion: 1,
    accountId: '11111111-1111-4111-8111-111111111111',
    cardId: '22222222-2222-4222-8222-222222222222',
    reservationId: '44444444-4444-4444-8444-444444444444',
    tokenVersion: 3,
    poolLimitMinor: '5000',
    remainingMinor: '5000',
    maxTransactionMinor: '1000',
    expiresAt: '2030-01-01T00:00:00Z',
    freezeEntries: []
  };
  const terminal = await createPhase6DeviceTerminal({
    storagePath,
    baseUrl: 'https://device.example.test',
    tenantId: 'school-a',
    terminalId: 'counter-1',
    cardId: policy.cardId,
    certificatePath,
    privateKeyPath,
    certificateAuthorityPath: authorityPath,
    requestTimeoutMs: 2000,
    responseTimeoutMs: 10,
    batchSize: 2,
    maxOfflineTransactions: 20,
    request: async request => {
      const signature = request.headers['X-Device-Signature'];
      const [encodedHeader, encodedClaims, encodedSignature] = signature.split('.');
      const signingInput = encodedHeader + '.' + encodedClaims;
      const claims = JSON.parse(Buffer.from(encodedClaims, 'base64url').toString('utf8'));
      try {
        assert.equal(cryptoVerify('sha256', Buffer.from(signingInput), {
          key: keys.publicKey,
          dsaEncoding: 'ieee-p1363'
        }, Buffer.from(encodedSignature, 'base64url')), true);
        assert.equal(claims.method, request.method);
        assert.equal(claims.path, request.url.pathname + request.url.search);
        assert.equal(claims.tenantId, 'school-a');
        assert.equal(claims.terminalId, 'counter-1');
        assert.equal(claims.bodyDigest, createHash('sha256').update(request.body, 'utf8').digest('hex'));
      } catch (error) {
        verificationErrors.push(error);
      }
      requests.push({ ...request, claims });

      if (request.url.pathname.endsWith('/offline-policy')) {
        return { status: 200, body: { code: 'SUCCESS', data: policy } };
      }
      if (request.url.pathname.endsWith('/debits')) {
        throw new Phase6TransportError('simulated lost online response');
      }
      if (request.url.pathname.endsWith('/events')) {
        offlineEventAccepted = true;
        return { status: 202, body: { code: 'SUCCESS', data: { receiptStatus: 'ACCEPTED' } } };
      }
      if (request.url.pathname.endsWith('/status') && offlineEventAccepted) {
        return {
          status: 200,
          body: {
            code: 'SUCCESS',
            data: {
              operationId: 'school-a:counter-1:' + requests[1].claims.messageId,
              state: 'COMPLETED',
              journalId: null,
              riskReason: null,
              accountReason: null
            }
          }
        };
      }
      throw new Error('Unexpected device endpoint');
    }
  });

  try {
    assert.deepEqual(terminal.snapshot().policy.offlineAuthorization, {
      reservationId: policy.reservationId,
      tokenVersion: 3
    });
    const charged = await terminal.charge({
      accountId: policy.accountId,
      cardId: policy.cardId,
      amount: '1.00',
      currency: 'CNY',
      occurredAt: '2026-12-08T00:00:00Z'
    });
    assert.equal(charged.state, 'OFFLINE_ACCEPTED');
    const drainResult = await terminal.processBacklog();
    assert.equal(drainResult.state, 'DRAINED', JSON.stringify({
      drainResult,
      requests: requests.map(request => request.url.pathname),
      verificationErrors: verificationErrors.map(error => error.message)
    }));
    assert.equal(terminal.snapshot().mode, 'ONLINE');
    assert.equal(verificationErrors.length, 0, verificationErrors[0]?.stack);

    const online = JSON.parse(requests.find(request => request.url.pathname.endsWith('/debits')).body);
    const event = JSON.parse(requests.find(request => request.url.pathname.endsWith('/events')).body);
    assert.equal(event.messageId, online.messageId);
    assert.equal(event.localSeqNo, online.localSeqNo);
    assert.equal(event.payloadDigest, online.payloadDigest);
    assert.equal(event.payload.mode, 'OFFLINE');
    assert.equal(event.payload.reservationId, online.payload.reservationId);
    assert.equal(event.payload.tokenVersion, online.payload.tokenVersion);
    const status = requests.find(request => request.url.pathname.endsWith('/status'));
    assert.equal(status.claims.messageId, online.messageId);
    assert.equal(status.claims.localSeqNo, online.localSeqNo);
    assert.equal(status.url.searchParams.get('localSeqNo'), String(online.localSeqNo));
  } finally {
    await terminal.close();
    await rm(directory, { recursive: true, force: true });
  }
});

test('device policy response maps into the terminal policy contract', () => {
  assert.deepEqual(policyFromResponse({
    policyVersion: 2,
    accountId: '11111111-1111-4111-8111-111111111111',
    cardId: '22222222-2222-4222-8222-222222222222',
    reservationId: '44444444-4444-4444-8444-444444444444',
    tokenVersion: 7,
    poolLimitMinor: '10000',
    remainingMinor: '8000',
    maxTransactionMinor: '500',
    expiresAt: '2030-01-01T00:00:00Z',
    freezeEntries: []
  }), {
    version: 2,
    accountId: '11111111-1111-4111-8111-111111111111',
    cardId: '22222222-2222-4222-8222-222222222222',
    expiresAt: '2030-01-01T00:00:00Z',
    poolLimitMinor: '10000',
    remainingMinor: '8000',
    maxTransactionMinor: '500',
    offlineAuthorization: {
      reservationId: '44444444-4444-4444-8444-444444444444',
      tokenVersion: 7
    },
    freezeEntries: []
  });
});

test('offline policy lookup reports missing and inactive reservation preconditions', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-device-policy-'));
  const keys = generateKeyPairSync('ec', {
    namedCurve: 'prime256v1',
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' }
  });
  const certificatePath = join(directory, 'device.pem');
  const privateKeyPath = join(directory, 'device-key.pem');
  const authorityPath = join(directory, 'server-ca.pem');
  let onlinePayload;
  await Promise.all([
    writeFile(certificatePath, 'test certificate'),
    writeFile(privateKeyPath, keys.privateKey),
    writeFile(authorityPath, 'test authority')
  ]);
  let resultCode = 'NOT_FOUND';
  const transport = await createPhase6DeviceHttpTransport({
    baseUrl: 'https://device.example.test',
    tenantId: 'school-a',
    terminalId: 'reader-1',
    certificatePath,
    privateKeyPath,
    certificateAuthorityPath: authorityPath,
    requestTimeoutMs: 2000,
    request: async request => {
      if (request.url.pathname.endsWith('/debits')) {
        onlinePayload = JSON.parse(request.body).payload;
        return { status: 200, body: { code: 'SUCCESS', data: { state: 'COMPLETED' } } };
      }
      return { status: 400, body: { code: resultCode, message: 'Offline policy lookup failed' } };
    }
  });

  try {
    await assert.rejects(transport.getOfflinePolicy('22222222-2222-4222-8222-222222222222'), error =>
      error instanceof DeviceOfflinePolicyError && error.code === 'OFFLINE_POLICY_REQUIRED');
    resultCode = 'OFFLINE_RESERVATION_UNAVAILABLE';
    await assert.rejects(transport.getOfflinePolicy('22222222-2222-4222-8222-222222222222'), error =>
      error instanceof DeviceOfflinePolicyError && error.code === 'OFFLINE_RESERVATION_UNAVAILABLE');
    await transport.submitOnlineDebit({
      tenantId: 'school-a',
      terminalId: 'reader-1',
      messageId: '33333333-3333-4333-8333-333333333333',
      localSeqNo: 1,
      payloadDigest: 'a'.repeat(64),
      issuedAt: '2026-12-08T00:00:00Z',
      occurredAt: '2026-12-08T00:00:00Z',
      accountId: '11111111-1111-4111-8111-111111111111',
      cardId: '22222222-2222-4222-8222-222222222222',
      amount: '1.00',
      currency: 'CNY',
      sourceRef: 'online-only-debit',
      offlineAuthorization: null
    });
    assert.equal(onlinePayload.mode, 'ONLINE');
    assert.equal('reservationId' in onlinePayload, false);
    assert.equal('tokenVersion' in onlinePayload, false);
  } finally {
    transport.close();
    await rm(directory, { recursive: true, force: true });
  }
});

test('signed device transport connects activation, heartbeat, events, shadow, polling, and acknowledgements', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-device-protocol-'));
  const keys = generateKeyPairSync('ec', {
    namedCurve: 'prime256v1',
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' }
  });
  const certificatePath = join(directory, 'device.pem');
  const privateKeyPath = join(directory, 'device-key.pem');
  const authorityPath = join(directory, 'server-ca.pem');
  await Promise.all([
    writeFile(certificatePath, 'test certificate'),
    writeFile(privateKeyPath, keys.privateKey),
    writeFile(authorityPath, 'test authority')
  ]);

  const requests = [];
  const transport = await createPhase6DeviceHttpTransport({
    baseUrl: 'https://device.example.test',
    tenantId: 'school-a',
    terminalId: 'door-1',
    certificatePath,
    privateKeyPath,
    certificateAuthorityPath: authorityPath,
    requestTimeoutMs: 2000,
    request: async request => {
      const [encodedHeader, encodedClaims, encodedSignature] = request.headers['X-Device-Signature'].split('.');
      const claims = JSON.parse(Buffer.from(encodedClaims, 'base64url').toString('utf8'));
      const signingInput = encodedHeader + '.' + encodedClaims;
      assert.equal(cryptoVerify('sha256', Buffer.from(signingInput), {
        key: keys.publicKey,
        dsaEncoding: 'ieee-p1363'
      }, Buffer.from(encodedSignature, 'base64url')), true);
      assert.equal(claims.path, request.url.pathname + request.url.search);
      assert.equal(claims.bodyDigest, createHash('sha256').update(request.body, 'utf8').digest('hex'));
      requests.push({ ...request, claims });
      return { status: 200, body: { code: 'SUCCESS', data: { receiptStatus: 'ACCEPTED', commands: [] } } };
    }
  });

  try {
    await transport.activate();
    await transport.heartbeat();
    await transport.submitDeviceEvent('ACCESS', { doorId: 'door-1', result: 'ALLOWED' });
    await transport.reportShadow(1, { lockState: 'SECURED' });
    await transport.pollCommands(0, 10);
    await transport.acknowledgeCommand({
      commandId: '11111111-1111-4111-8111-111111111111', commandVersion: 1
    });
    await transport.completeReservationReconciliation({
      cardId: '22222222-2222-4222-8222-222222222222',
      reservationId: '44444444-4444-4444-8444-444444444444',
      messageId: '55555555-5555-4555-8555-555555555555',
      localSeqNo: 6
    });

    assert.deepEqual(requests.map(request => request.url.pathname.split('/').at(-1)), [
      'activation', 'heartbeat', 'events', 'reports', 'poll', 'acknowledgements', 'reservations'
    ]);
    assert.deepEqual(requests.map(request => request.claims.localSeqNo), [1, 2, 3, 4, 5, 6, 6]);
    assert.equal(JSON.parse(requests.at(-1).body).reservationId, '44444444-4444-4444-8444-444444444444');
  } finally {
    transport.close();
    await rm(directory, { recursive: true, force: true });
  }
});
