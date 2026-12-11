import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, sign } from 'node:crypto';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { createPhase7AccessController } from '../tools/phase7-access-controller-simulator.mjs';

const NOW = new Date('2026-12-10T12:00:00.000Z');
const KEY = generateKeyPairSync('ed25519');
const TRUSTED_KEY = {
  keyId: 'phase7-dev-key-v1',
  publicKeyX509Base64: KEY.publicKey.export({ format: 'der', type: 'spki' }).toString('base64'),
  state: 'ACTIVE'
};

async function withController(asset, policy, action, options = {}) {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase7-access-'));
  const storagePath = join(directory, 'controller.wal');
  const baseOptions = {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'controller-1',
    asset: { tenantId: 'school-a', securityZone: 'north-zone', offlineCacheTtlSeconds: 60,
      lockType: 'POWER_FAILS_OPEN', fireInterface: 'DRY_CONTACT', controllerModel: 'dev-controller-v1',
      firmwareVersion: '1.0.0', protocol: 'phase7-sim-v1', commMethod: 'TLS_TCP', readerProtocol: 'OSDP_SC',
      localCapacity: 1200, offlineEventCapacity: 8000, antiPassback: false, interlock: false,
      highSecurity: false, nationalCryptoCredentialRequired: false, ...asset },
    policy: { tenantId: 'school-a', doorType: asset.doorType, securityZone: 'north-zone', networkMode: 'LOCAL_CACHE',
      revocationSlaSeconds: asset.doorType === 'HIGH_SECURITY' ? 10 : 60,
      offlineCacheTtlSeconds: asset.doorType === 'HIGH_SECURITY' ? 10 : 60, maximumOfflineWindowSeconds: 300,
      permissionSnapshotTtlSeconds: 180, credentialSnapshotTtlSeconds: 180,
      consumptionSnapshotTtlSeconds: 180, cacheCapacity: 100, expectedOfflineEvents: 100,
      powerLossBehavior: 'FAIL_OPEN', fireAction: 'RELEASE', ...policy },
    trustedKeys: [TRUSTED_KEY],
    clock: () => new Date(NOW),
    ...options
  };
  let controller;
  try {
    controller = await createPhase7AccessController(baseOptions);
    await action(controller, baseOptions);
  } finally {
    await controller?.close();
    await rm(directory, { recursive: true, force: true });
  }
}

function controllerOptions(storagePath) {
  return {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'controller-1',
    asset: { tenantId: 'school-a', doorId: 'door-command', doorType: 'EGRESS_ROUTE',
      securityZone: 'north-zone', lockType: 'POWER_FAILS_OPEN', fireInterface: 'DRY_CONTACT',
      offlineCacheTtlSeconds: 60, controllerModel: 'dev-controller-v1', firmwareVersion: '1.0.0',
      protocol: 'phase7-sim-v1', commMethod: 'TLS_TCP', readerProtocol: 'OSDP_SC', localCapacity: 1200,
      offlineEventCapacity: 8000, antiPassback: false, interlock: false, highSecurity: false,
      nationalCryptoCredentialRequired: false },
    policy: { tenantId: 'school-a', doorType: 'EGRESS_ROUTE', securityZone: 'north-zone',
      fireAction: 'RELEASE', powerLossBehavior: 'FAIL_OPEN', networkMode: 'LOCAL_CACHE',
      revocationSlaSeconds: 60, offlineCacheTtlSeconds: 60, maximumOfflineWindowSeconds: 300,
      permissionSnapshotTtlSeconds: 180, credentialSnapshotTtlSeconds: 180,
      consumptionSnapshotTtlSeconds: 180, cacheCapacity: 100, expectedOfflineEvents: 100 },
    trustedKeys: [TRUSTED_KEY],
    clock: () => new Date(NOW)
  };
}

function signEnvelope(payload, keyId = TRUSTED_KEY.keyId, keyPair = KEY) {
  const canonicalPayload = canonicalJson(payload);
  const contentDigest = createHash('sha256').update(canonicalPayload).digest('hex');
  const metadata = `SHA-256\n${keyId}\nEd25519\n${contentDigest}\n`;
  const signature = sign(null, Buffer.concat([Buffer.from(metadata), canonicalPayload]), keyPair.privateKey)
    .toString('base64url');
  return { payload, digestAlgorithm: 'SHA-256', contentDigest, keyId,
    signatureAlgorithm: 'Ed25519', signature };
}

function permissionSnapshot(overrides = {}) {
  return signEnvelope({
    snapshotId: '11111111-1111-4111-8111-111111111111',
    tenantId: 'school-a', scopeRef: 'north-zone', version: 1,
    issuedAt: '2026-12-10T11:59:50.000Z', expiresAt: '2026-12-10T12:02:00.000Z',
    grants: [{ sourceSystem: 'synthetic-hr', sourceRevision: 1, subjectRef: 'person-ref-1',
      permissionRef: 'north-egress', validFrom: '2026-12-10T11:59:00.000Z',
      validUntil: '2026-12-10T12:01:00.000Z' }],
    ...overrides
  });
}

function credentialSnapshot(overrides = {}) {
  return signEnvelope({
    snapshotId: '22222222-2222-4222-8222-222222222222',
    tenantId: 'school-a', scopeRef: 'north-zone', version: 1,
    issuedAt: '2026-12-10T11:59:50.000Z', expiresAt: '2026-12-10T12:02:00.000Z',
    credentials: [{ credentialRef: 'temporary-code-1', subjectRef: 'person-ref-1',
      credentialType: 'TEMPORARY_CODE', temporary: true, singleUse: true, lifecycleStateKnown: true,
      validFrom: '2026-12-10T11:59:00.000Z', validUntil: '2026-12-10T12:01:00.000Z',
      usedAt: null, revokedAt: null }],
    ...overrides
  });
}

function consumptionSnapshot(overrides = {}) {
  return signEnvelope({
    snapshotId: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd',
    tenantId: 'school-a', scopeRef: 'north-zone', version: 1,
    issuedAt: '2026-12-10T11:59:50.000Z', expiresAt: '2026-12-10T12:00:30.000Z',
    offlineLimitMinor: 5000,
    ...overrides
  });
}

function canonicalJson(value) {
  if (Array.isArray(value)) return Buffer.from(`[${value.map(item => canonicalJson(item).toString()).join(',')}]`);
  if (value && typeof value === 'object') {
    const fields = Object.keys(value).sort()
      .map(key => `${JSON.stringify(key)}:${canonicalJson(value[key]).toString()}`);
    return Buffer.from(`{${fields.join(',')}}`);
  }
  return Buffer.from(JSON.stringify(value));
}

test('applies explicit fire, dining-freeze, high-security alarm, and power-loss behavior by door type', async () => {
  const matrix = [
    ['EGRESS_ROUTE', 'RELEASE', 'FAIL_OPEN', 'POWER_FAILS_OPEN', false],
    ['DINING_CONSUMPTION', 'ALLOW_PASSAGE_FREEZE_DEBIT', 'FAIL_OPEN', 'POWER_FAILS_OPEN', false],
    ['KITCHEN', 'RELEASE', 'FAIL_OPEN', 'POWER_FAILS_OPEN', false],
    ['STORAGE', 'RELEASE', 'FAIL_OPEN', 'POWER_FAILS_OPEN', false],
    ['HIGH_SECURITY', 'RELEASE_AND_ALERT', 'FAIL_SECURE_WITH_UPS', 'POWER_FAILS_SECURE', true]
  ];

  for (const [doorType, fireAction, powerLossBehavior, lockType, expectsAlarm] of matrix) {
    const asset = { doorId: `door-${doorType}`, doorType, lockType, upsBackupSeconds: 120,
      upsBackupTestPassed: true };
    const policy = { fireAction, powerLossBehavior };
    await withController(asset, policy, async controller => {
      const fireState = await controller.setFireInput(true);
      assert.equal(fireState.lockState, 'RELEASED', doorType);
      assert.equal(fireState.alarmActive, expectsAlarm, doorType);
      assert.equal(fireState.consumptionAuthorizationEnabled, doorType !== 'DINING_CONSUMPTION');
      await controller.setFireInput(false);
      assert.equal(controller.setPower(false).lockState,
        powerLossBehavior === 'FAIL_OPEN' ? 'RELEASED' : 'SECURED', doorType);
      assert.equal((await controller.setFireInput(true)).lockState, 'RELEASED', `${doorType} fire override`);
      assert.ok(controller.snapshotState().events.some(event => event.payload.eventType === 'FIRE_RELEASE'));
    });
  }
});

test('verifies snapshots and atomically consumes a temporary credential across concurrent requests and restart', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase7-access-restart-'));
  const storagePath = join(directory, 'controller.wal');
  const options = {
    storagePath,
    tenantId: 'school-a',
    terminalId: 'controller-1',
    asset: { tenantId: 'school-a', doorId: 'door-1', doorType: 'EGRESS_ROUTE', securityZone: 'north-zone',
      lockType: 'POWER_FAILS_OPEN', fireInterface: 'DRY_CONTACT', offlineCacheTtlSeconds: 60,
      controllerModel: 'dev-controller-v1', firmwareVersion: '1.0.0', protocol: 'phase7-sim-v1',
      commMethod: 'TLS_TCP', readerProtocol: 'OSDP_SC', localCapacity: 1200, offlineEventCapacity: 8000,
      antiPassback: false, interlock: false, highSecurity: false, nationalCryptoCredentialRequired: false },
    policy: { tenantId: 'school-a', doorType: 'EGRESS_ROUTE', securityZone: 'north-zone', fireAction: 'RELEASE',
      powerLossBehavior: 'FAIL_OPEN', networkMode: 'LOCAL_CACHE', revocationSlaSeconds: 60,
      offlineCacheTtlSeconds: 60, maximumOfflineWindowSeconds: 300, permissionSnapshotTtlSeconds: 180,
      credentialSnapshotTtlSeconds: 180, consumptionSnapshotTtlSeconds: 180, cacheCapacity: 100,
      expectedOfflineEvents: 100 },
    trustedKeys: [TRUSTED_KEY],
    clock: () => new Date(NOW)
  };
  let controller;
  try {
    controller = await createPhase7AccessController(options);
    assert.equal((await controller.installPermissionSnapshot(permissionSnapshot())).applied, true);
    assert.equal((await controller.installCredentialSnapshot(credentialSnapshot())).applied, true);
    controller.setNetworkMode('OFFLINE');
    const concurrent = await Promise.all([
      controller.present({ subjectRef: 'person-ref-1', credentialRef: 'temporary-code-1',
        permissionRef: 'north-egress' }),
      controller.present({ subjectRef: 'person-ref-1', credentialRef: 'temporary-code-1',
        permissionRef: 'north-egress' })
    ]);
    assert.equal(concurrent.filter(event => event.payload.outcome === 'ACCEPTED').length, 1);
    assert.equal(concurrent.filter(event => event.payload.reasonCode === 'CREDENTIAL_ALREADY_USED').length, 1);
    assert.equal(controller.snapshotState().pendingEventCount, 2);
    await controller.close();

    controller = await createPhase7AccessController(options);
    controller.setNetworkMode('OFFLINE');
    const repeated = await controller.present({ subjectRef: 'person-ref-1', credentialRef: 'temporary-code-1',
      permissionRef: 'north-egress' });
    assert.equal(repeated.payload.outcome, 'REJECTED');
    assert.equal(repeated.payload.reasonCode, 'CREDENTIAL_ALREADY_USED');
    assert.ok(controller.snapshotState().consumedCredentials['temporary-code-1']);
  } finally {
    await controller?.close();
    await rm(directory, { recursive: true, force: true });
  }
});

test('applies permission, credential, and consumption snapshots atomically and returns independent digests', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase7-access-command-'));
  const storagePath = join(directory, 'controller.wal');
  const options = controllerOptions(storagePath);
  let controller;
  try {
    controller = await createPhase7AccessController(options);
    const permission = permissionSnapshot({ version: 2,
      snapshotId: '99999999-9999-4999-8999-999999999999' });
    const credential = credentialSnapshot({ version: 2,
      snapshotId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa' });
    const consumption = consumptionSnapshot({ version: 2,
      snapshotId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb' });
    const result = await controller.applySnapshotCommand({
      tenantId: 'school-a',
      terminalId: 'controller-1',
      commandType: 'ACCESS_SNAPSHOT_APPLY',
      payload: { snapshotId: permission.payload.snapshotId, snapshotVersion: permission.payload.version,
        snapshotDigest: permission.contentDigest, signedSnapshot: permission,
        signedCredentialSnapshot: credential, signedConsumptionSnapshot: consumption }
    });
    assert.equal(result.applied, true);
    assert.equal(result.acknowledgement.snapshotVersion, permission.payload.version);
    assert.equal(result.acknowledgement.snapshotDigest, permission.contentDigest);
    assert.equal(result.acknowledgement.credentialSnapshotVersion, credential.payload.version);
    assert.equal(result.acknowledgement.credentialSnapshotDigest, credential.contentDigest);
    assert.equal(result.acknowledgement.consumptionSnapshotVersion, consumption.payload.version);
    assert.equal(result.acknowledgement.consumptionSnapshotDigest, consumption.contentDigest);
    assert.equal(controller.snapshotState().credentialVersion, 2);
    assert.equal(controller.snapshotState().consumptionVersion, 2);
    await controller.close();

    controller = await createPhase7AccessController(options);
    assert.equal(controller.snapshotState().permissionVersion, 2);
    assert.equal(controller.snapshotState().credentialVersion, 2);
    assert.equal(controller.snapshotState().consumptionVersion, 2);
  } finally {
    await controller?.close();
    await rm(directory, { recursive: true, force: true });
  }
});

test('consumption snapshot expiry and offline limits freeze debit without denying passage', async () => {
  let currentTime = new Date(NOW);
  await withController({ doorId: 'dining-door', doorType: 'DINING_CONSUMPTION' }, {
    fireAction: 'ALLOW_PASSAGE_FREEZE_DEBIT'
  }, async controller => {
    const reusableCredential = credentialSnapshot({ credentials: [{
      credentialRef: 'staff-card-1', subjectRef: 'person-ref-1', credentialType: 'CARD_REFERENCE',
      temporary: false, singleUse: false, lifecycleStateKnown: true,
      validFrom: '2026-12-10T11:59:00.000Z', validUntil: '2026-12-10T12:02:00.000Z',
      usedAt: null, revokedAt: null
    }] });
    await controller.installPermissionSnapshot(permissionSnapshot());
    await controller.installCredentialSnapshot(reusableCredential);
    await controller.installConsumptionSnapshot(consumptionSnapshot());
    controller.setNetworkMode('OFFLINE');

    const first = await controller.present({ subjectRef: 'person-ref-1', credentialRef: 'staff-card-1',
      permissionRef: 'north-egress', debitAmountMinor: 3000 });
    assert.equal(first.payload.outcome, 'ACCEPTED');
    assert.equal(controller.snapshotState().consumptionRemainingMinor, 2000);
    const overLimit = await controller.present({ subjectRef: 'person-ref-1', credentialRef: 'staff-card-1',
      permissionRef: 'north-egress', debitAmountMinor: 3000 });
    assert.equal(overLimit.payload.outcome, 'ACCEPTED');
    assert.equal(controller.snapshotState().consumptionRemainingMinor, 2000);
    assert.ok(controller.snapshotState().events.some(event => event.payload.eventType === 'CONSUMPTION_FREEZE'
      && event.payload.reasonCode === 'OFFLINE_CONSUMPTION_LIMIT_EXCEEDED'));

    controller.setNetworkMode('ONLINE');
    currentTime = new Date('2026-12-10T12:00:31.000Z');
    const expiredQuota = await controller.present({ subjectRef: 'person-ref-1', credentialRef: 'staff-card-1',
      permissionRef: 'north-egress' });
    assert.equal(expiredQuota.payload.outcome, 'ACCEPTED');
    assert.equal(controller.state().consumptionAuthorizationEnabled, false);
    assert.ok(controller.snapshotState().events.some(event => event.payload.eventType === 'CONSUMPTION_FREEZE'
      && event.payload.reasonCode === 'CONSUMPTION_SNAPSHOT_EXPIRED'));
  }, { clock: () => new Date(currentTime) });
});

test('rejects an invalid credential envelope without partially applying its permission snapshot', async () => {
  await withController({ doorId: 'door-atomic', doorType: 'EGRESS_ROUTE' }, {}, async controller => {
    await controller.installPermissionSnapshot(permissionSnapshot());
    await controller.installCredentialSnapshot(credentialSnapshot());
    const permission = permissionSnapshot({ version: 2,
      snapshotId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb' });
    const credential = credentialSnapshot({ version: 2,
      snapshotId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc' });
    credential.payload.credentials[0].subjectRef = 'tampered';
    const result = await controller.applySnapshotCommand({
      tenantId: 'school-a', terminalId: 'controller-1', commandType: 'ACCESS_SNAPSHOT_APPLY',
      payload: { snapshotId: permission.payload.snapshotId, snapshotVersion: permission.payload.version,
        snapshotDigest: permission.contentDigest, signedSnapshot: permission,
        signedCredentialSnapshot: credential }
    });
    assert.deepEqual(result, { applied: false, reason: 'INVALID_CREDENTIAL_SNAPSHOT' });
    assert.equal(controller.snapshotState().permissionVersion, 1);
    assert.equal(controller.snapshotState().credentialVersion, 1);
  });
});

test('rejects a changed snapshot digest, expired snapshot, stale version, and revoked signing key', async () => {
  await withController({ doorId: 'door-1', doorType: 'EGRESS_ROUTE' }, {}, async (controller, options) => {
    const valid = permissionSnapshot();
    const tampered = structuredClone(valid);
    tampered.payload.grants[0].permissionRef = 'changed';
    assert.deepEqual(await controller.installPermissionSnapshot(tampered),
      { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
    const expired = permissionSnapshot({ version: 2, snapshotId: '33333333-3333-4333-8333-333333333333',
      expiresAt: '2026-12-10T11:59:59.000Z' });
    assert.deepEqual(await controller.installPermissionSnapshot(expired),
      { applied: false, reason: 'SNAPSHOT_NOT_CURRENT' });
    assert.equal((await controller.installPermissionSnapshot(valid)).applied, true);
    const stale = permissionSnapshot({ version: 0, snapshotId: '44444444-4444-4444-8444-444444444444' });
    assert.deepEqual(await controller.installPermissionSnapshot(stale),
      { applied: false, reason: 'STALE_VERSION' });

    const old = signEnvelope({ ...valid.payload, version: 2,
      snapshotId: '55555555-5555-4555-8555-555555555555' });
    await controller.acknowledgeKeyRotation(TRUSTED_KEY.keyId, 'REVOKED');
    assert.deepEqual(await controller.installPermissionSnapshot(old),
      { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
  });
});

test('accepts an old verification key during overlap and revokes it after the replacement snapshot is applied', async () => {
  const replacementKeyPair = generateKeyPairSync('ed25519');
  const replacementKey = {
    keyId: 'phase7-dev-key-v2',
    publicKeyX509Base64: replacementKeyPair.publicKey.export({ format: 'der', type: 'spki' }).toString('base64'),
    state: 'ACTIVE'
  };
  await withController({ doorId: 'door-rotation', doorType: 'EGRESS_ROUTE' }, {}, async controller => {
    await controller.installPermissionSnapshot(permissionSnapshot());
    const replacement = signEnvelope({ ...permissionSnapshot().payload, version: 2,
      snapshotId: '88888888-8888-4888-8888-888888888888' }, replacementKey.keyId, replacementKeyPair);
    await controller.acknowledgeKeyRotation(TRUSTED_KEY.keyId, 'VERIFY_ONLY');
    assert.ok(controller.snapshotState().events.some(event => event.payload.eventType === 'KEY_ROTATION'
      && event.payload.reasonCode === 'SIGNING_KEY_VERIFY_ONLY'));
    assert.equal((await controller.installPermissionSnapshot(replacement)).applied, true);
    await controller.acknowledgeKeyRotation(TRUSTED_KEY.keyId, 'REVOKED');
    assert.equal((await controller.installPermissionSnapshot(replacement)).duplicate, true);
    assert.deepEqual(await controller.installPermissionSnapshot(permissionSnapshot()),
      { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
    assert.equal(controller.snapshotState().permissionVersion, 2);
  }, { trustedKeys: [TRUSTED_KEY, replacementKey] });
});

test('applies durable signing-key rotation commands idempotently and acknowledges the requested phase', async () => {
  const replacementKeyPair = generateKeyPairSync('ed25519');
  const replacementKey = {
    keyId: 'phase7-command-key-v2',
    publicKeyX509Base64: replacementKeyPair.publicKey.export({ format: 'der', type: 'spki' }).toString('base64')
  };
  let currentTime = new Date('2026-12-10T12:00:00.000Z');
  const rotationId = 'c98fefea-eae4-49de-8d21-cf1d47406821';
  const command = (action, previousKeyAcceptUntil) => ({
    commandType: 'ACCESS_SIGNING_KEY_ROTATION',
    expiresAt: '2040-01-01T00:00:00.000Z',
    payload: {
      rotationId,
      action,
      previousKeyId: TRUSTED_KEY.keyId,
      replacementKeyId: replacementKey.keyId,
      signatureAlgorithm: 'Ed25519',
      replacementPublicKeyX509Base64: replacementKey.publicKeyX509Base64,
      previousKeyAcceptUntil
    }
  });
  await withController({ doorId: 'door-command-key-rotation', doorType: 'EGRESS_ROUTE' }, {}, async (controller, options) => {
    const staged = await controller.applySigningKeyRotationCommand(command('PREPARE', '9999-12-31T23:59:59Z'));
    assert.equal(staged.applied, true);
    assert.equal(staged.payload.action, 'PREPARE');
    assert.equal((await controller.applySigningKeyRotationCommand(
      command('PREPARE', '9999-12-31T23:59:59Z'))).duplicate, true);

    const promoted = await controller.applySigningKeyRotationCommand(command('PROMOTE', '9999-12-31T23:59:59Z'));
    assert.equal(promoted.applied, true);
    const replacementSnapshot = signEnvelope({ ...permissionSnapshot().payload, version: 2,
      snapshotId: 'a8888888-8888-4888-8888-888888888888' }, replacementKey.keyId, replacementKeyPair);
    assert.equal((await controller.installPermissionSnapshot(replacementSnapshot)).applied, true);

    currentTime = new Date('2026-12-10T12:01:30.000Z');
    const retired = await controller.applySigningKeyRotationCommand(command('RETIRE', '2026-12-10T12:01:00Z'));
    assert.equal(retired.applied, true);
    assert.equal((await controller.applySigningKeyRotationCommand(
      command('RETIRE', '2026-12-10T12:01:00Z'))).duplicate, true);
    assert.deepEqual(await controller.installPermissionSnapshot(permissionSnapshot()),
      { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
    assert.equal(controller.snapshotState().permissionVersion, 2);
    assert.ok(controller.snapshotState().events.filter(event => event.payload.eventType === 'KEY_ROTATION')
      .some(event => event.payload.reasonCode === 'SIGNING_KEY_PREPARED'));

    await controller.close();
    const restarted = await createPhase7AccessController(options);
    try {
      assert.equal(restarted.snapshotState().permissionVersion, 2);
      assert.deepEqual(await restarted.installPermissionSnapshot(permissionSnapshot()),
        { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
      const restoredSnapshot = await restarted.installPermissionSnapshot(replacementSnapshot);
      assert.equal(restoredSnapshot.applied, true);
      assert.equal(restoredSnapshot.duplicate, true);
      assert.ok(restarted.snapshotState().events.some(event => event.payload.eventType === 'KEY_ROTATION'
        && event.payload.reasonCode === 'SIGNING_KEY_RETIRED'));
    } finally {
      await restarted.close();
    }
  }, { clock: () => new Date(currentTime) });
});

test('cancels a partially promoted rotation and restores the previous key across restart', async () => {
  const replacementKeyPair = generateKeyPairSync('ed25519');
  const replacementKey = {
    keyId: 'phase7-cancel-key-v2',
    publicKeyX509Base64: replacementKeyPair.publicKey.export({ format: 'der', type: 'spki' }).toString('base64')
  };
  const rotationId = '8f281781-113d-44a0-b9d2-c2db8f1efefe';
  const command = action => ({
    commandType: 'ACCESS_SIGNING_KEY_ROTATION',
    expiresAt: '2040-01-01T00:00:00.000Z',
    payload: {
      rotationId,
      action,
      previousKeyId: TRUSTED_KEY.keyId,
      replacementKeyId: replacementKey.keyId,
      signatureAlgorithm: 'Ed25519',
      replacementPublicKeyX509Base64: replacementKey.publicKeyX509Base64,
      previousKeyAcceptUntil: '9999-12-31T23:59:59Z'
    }
  });
  await withController({ doorId: 'door-command-key-cancel', doorType: 'EGRESS_ROUTE' }, {}, async (controller, options) => {
    assert.equal((await controller.applySigningKeyRotationCommand(command('PREPARE'))).applied, true);
    assert.equal((await controller.applySigningKeyRotationCommand(command('PROMOTE'))).applied, true);
    const cancelled = await controller.applySigningKeyRotationCommand(command('CANCEL'));
    assert.equal(cancelled.applied, true);
    const restoredSnapshot = await controller.installPermissionSnapshot(permissionSnapshot({ version: 2,
      snapshotId: 'abbdc396-dbb5-4f09-8c22-65e0e5161e74' }));
    assert.equal(restoredSnapshot.applied, true);
    assert.equal(restoredSnapshot.version, 2);
    const replacementSnapshot = signEnvelope({ ...permissionSnapshot().payload, version: 3,
      snapshotId: 'b5f20936-7e1d-42e7-86d1-b608b8f89a38' }, replacementKey.keyId, replacementKeyPair);
    assert.deepEqual(await controller.installPermissionSnapshot(replacementSnapshot),
      { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });

    await controller.close();
    const restarted = await createPhase7AccessController(options);
    try {
      assert.equal(restarted.snapshotState().permissionVersion, 2);
      assert.deepEqual(await restarted.installPermissionSnapshot(replacementSnapshot),
        { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' });
      assert.ok(restarted.snapshotState().events.some(event => event.payload.eventType === 'KEY_ROTATION'
        && event.payload.reasonCode === 'SIGNING_KEY_ROTATION_CANCELLED'));
    } finally {
      await restarted.close();
    }
  });
});

test('recovers in clock, permissions, credentials, events order and retries unacknowledged uploads', async () => {
  await withController({ doorId: 'door-1', doorType: 'EGRESS_ROUTE' }, {}, async controller => {
    await controller.installPermissionSnapshot(permissionSnapshot());
    await controller.installCredentialSnapshot(credentialSnapshot());
    controller.setNetworkMode('OFFLINE');
    await controller.present({ subjectRef: 'unknown-person', credentialRef: 'unknown-code',
      permissionRef: 'north-egress' });
    controller.setNetworkMode('ONLINE');
    const sequence = [];
    await assert.rejects(controller.recover({
      synchronizeClock: async () => sequence.push('clock'),
      fetchPermissionSnapshot: async () => {
        sequence.push('permissions');
        return permissionSnapshot({ version: 2, snapshotId: '66666666-6666-4666-8666-666666666666' });
      },
      fetchCredentialSnapshot: async () => {
        sequence.push('credentials');
        return credentialSnapshot({ version: 2, snapshotId: '77777777-7777-4777-8777-777777777777' });
      },
      fetchConsumptionSnapshot: async () => {
        sequence.push('consumption');
        return consumptionSnapshot({ version: 2, snapshotId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee' });
      },
      uploadEvents: async () => { sequence.push('events'); throw new Error('temporary upload failure'); }
    }));
    assert.deepEqual(sequence, ['clock', 'permissions', 'credentials', 'consumption', 'events']);
    assert.equal(controller.snapshotState().pendingEventCount, 1);

    sequence.length = 0;
    const recovered = await controller.recover({
      synchronizeClock: async () => sequence.push('clock'),
      fetchPermissionSnapshot: async () => {
        sequence.push('permissions');
        return permissionSnapshot({ version: 2, snapshotId: '66666666-6666-4666-8666-666666666666' });
      },
      fetchCredentialSnapshot: async () => {
        sequence.push('credentials');
        return credentialSnapshot({ version: 2, snapshotId: '77777777-7777-4777-8777-777777777777' });
      },
      fetchConsumptionSnapshot: async () => {
        sequence.push('consumption');
        return consumptionSnapshot({ version: 2, snapshotId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee' });
      },
      uploadEvents: async events => { sequence.push('events'); assert.equal(events.length, 1); }
    });
    assert.deepEqual(sequence, ['clock', 'permissions', 'credentials', 'consumption', 'events']);
    assert.equal(recovered.permissionVersion, 2);
    assert.equal(recovered.credentialVersion, 2);
    assert.equal(recovered.consumptionVersion, 2);
    assert.equal(recovered.uploadedEventCount, 1);
    assert.equal(controller.snapshotState().pendingEventCount, 0);
  });
});

test('requires an explicit policy compatible with the asset lock and door type', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase7-access-invalid-'));
  try {
    await assert.rejects(createPhase7AccessController({
      storagePath: join(directory, 'controller.wal'), tenantId: 'school-a', terminalId: 'controller-1',
      asset: { tenantId: 'school-a', doorId: 'door-1', doorType: 'EGRESS_ROUTE', securityZone: 'north-zone',
        lockType: 'POWER_FAILS_SECURE', fireInterface: 'DRY_CONTACT', offlineCacheTtlSeconds: 60,
        controllerModel: 'dev-controller-v1', firmwareVersion: '1.0.0', protocol: 'phase7-sim-v1',
        commMethod: 'TLS_TCP', readerProtocol: 'OSDP_SC', localCapacity: 1200, offlineEventCapacity: 8000,
        antiPassback: false, interlock: false, highSecurity: false, nationalCryptoCredentialRequired: false },
      policy: { tenantId: 'school-a', doorType: 'EGRESS_ROUTE', securityZone: 'north-zone',
        fireAction: 'RELEASE', powerLossBehavior: 'FAIL_SECURE_WITH_UPS', networkMode: 'ONLINE_ONLY',
        revocationSlaSeconds: 60, offlineCacheTtlSeconds: 0, maximumOfflineWindowSeconds: 0,
        permissionSnapshotTtlSeconds: 120, credentialSnapshotTtlSeconds: 120,
        consumptionSnapshotTtlSeconds: 120, cacheCapacity: 0, expectedOfflineEvents: 0 },
      trustedKeys: [TRUSTED_KEY]
    }), /Egress route doors must release on power loss/);
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('records a 100-controller, 8000-person snapshot and mixed-audit recovery baseline', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'onecard-phase7-access-load-'));
  const controllers = [];
  const applyLatencies = [];
  const recoveryLatencies = [];
  const doorTypes = ['EGRESS_ROUTE', 'DINING_CONSUMPTION', 'KITCHEN', 'STORAGE', 'HIGH_SECURITY'];
  const startedAt = process.hrtime.bigint();
  const heapBefore = process.memoryUsage().heapUsed;

  try {
    const controllerCases = await Promise.all(Array.from({ length: 100 }, async (_, index) => {
      const doorType = doorTypes[index % doorTypes.length];
      const securityZone = `scope-${String(index).padStart(3, '0')}`;
      const highSecurity = doorType === 'HIGH_SECURITY';
      const dining = doorType === 'DINING_CONSUMPTION';
      const failSecure = highSecurity;
      const policy = {
        tenantId: 'school-a', doorType, securityZone,
        fireAction: dining ? 'ALLOW_PASSAGE_FREEZE_DEBIT' : highSecurity ? 'RELEASE_AND_ALERT' : 'RELEASE',
        powerLossBehavior: failSecure ? 'FAIL_SECURE_WITH_UPS' : 'FAIL_OPEN',
        networkMode: 'LOCAL_CACHE', revocationSlaSeconds: highSecurity ? 10 : 60,
        offlineCacheTtlSeconds: highSecurity ? 10 : 60, maximumOfflineWindowSeconds: 60,
        permissionSnapshotTtlSeconds: 180, credentialSnapshotTtlSeconds: 180,
        consumptionSnapshotTtlSeconds: 180, cacheCapacity: 80, expectedOfflineEvents: 20
      };
      const options = {
        storagePath: join(directory, `controller-${index}.wal`),
        tenantId: 'school-a', terminalId: `controller-${index}`,
        asset: {
          tenantId: 'school-a', doorId: `door-${index}`, doorType, securityZone,
          lockType: failSecure ? 'POWER_FAILS_SECURE' : 'POWER_FAILS_OPEN', fireInterface: 'DRY_CONTACT',
          offlineCacheTtlSeconds: highSecurity ? 10 : 60, controllerModel: 'synthetic-load-controller-v1',
          firmwareVersion: '1.0.0', protocol: 'phase7-sim-v1', commMethod: 'TLS_TCP', readerProtocol: 'OSDP_SC',
          localCapacity: 9600, offlineEventCapacity: 8000, antiPassback: false, interlock: false,
          highSecurity, nationalCryptoCredentialRequired: false,
          ...(highSecurity ? { upsBackupSeconds: 120, upsBackupTestPassed: true } : {})
        },
        policy, trustedKeys: [TRUSTED_KEY], clock: () => new Date(NOW)
      };
      const controller = await createPhase7AccessController(options);
      controllers.push(controller);
      return { controller, doorType, securityZone, index };
    }));

    const bundles = new Map(controllerCases.map(({ securityZone, index }) => {
      const entries = Array.from({ length: 80 }, (_, personIndex) => {
        const personRef = `person-${String(index * 80 + personIndex).padStart(5, '0')}`;
        return {
          subjectRef: personRef,
          permissionRef: 'door-entry',
          validFrom: '2026-12-10T11:59:00.000Z',
          validUntil: '2026-12-10T12:05:00.000Z',
          sourceSystem: 'synthetic-hr', sourceRevision: 1
        };
      });
      const credentials = entries.map(entry => ({
        credentialRef: `credential-${entry.subjectRef}`, subjectRef: entry.subjectRef,
        credentialType: 'CARD_REFERENCE', temporary: false, singleUse: false, lifecycleStateKnown: true,
        validFrom: entry.validFrom, validUntil: entry.validUntil, usedAt: null, revokedAt: null
      }));
      const snapshotTime = new Date(NOW.getTime() - 1000).toISOString();
      const expiry = new Date(NOW.getTime() + 120_000).toISOString();
      const snapshotId = (version, kind) => {
        const suffix = String(index * 10 + version).padStart(12, '0');
        const kindPart = { permission: 'a', credential: 'b', consumption: 'c' }[kind];
        return `0000000${kindPart}-0000-4000-8000-${suffix}`;
      };
      const permission = signEnvelope({
        snapshotId: snapshotId(1, 'permission'), tenantId: 'school-a', scopeRef: securityZone, version: 1,
        issuedAt: snapshotTime, expiresAt: expiry, grants: entries
      });
      const credential = signEnvelope({
        snapshotId: snapshotId(1, 'credential'), tenantId: 'school-a', scopeRef: securityZone, version: 1,
        issuedAt: snapshotTime, expiresAt: expiry, credentials
      });
      const consumption = signEnvelope({
        snapshotId: snapshotId(1, 'consumption'), tenantId: 'school-a', scopeRef: securityZone, version: 1,
        issuedAt: snapshotTime, expiresAt: expiry, offlineLimitMinor: 500
      });
      const replacement = {
        permission: signEnvelope({ ...permission.payload, snapshotId: snapshotId(2, 'permission'), version: 2 }),
        credential: signEnvelope({ ...credential.payload, snapshotId: snapshotId(2, 'credential'), version: 2 }),
        consumption: signEnvelope({ ...consumption.payload, snapshotId: snapshotId(2, 'consumption'), version: 2 })
      };
      return [securityZone, { permission, credential, consumption, replacement }];
    }));

    await Promise.all(controllerCases.map(async ({ controller, securityZone, index }) => {
      const bundle = bundles.get(securityZone);
      const started = process.hrtime.bigint();
      const applied = await controller.applySnapshotCommand({
        tenantId: 'school-a', terminalId: `controller-${index}`, commandType: 'ACCESS_SNAPSHOT_APPLY',
        payload: {
          snapshotId: bundle.permission.payload.snapshotId,
          snapshotVersion: bundle.permission.payload.version,
          snapshotDigest: bundle.permission.contentDigest,
          signedSnapshot: bundle.permission,
          signedCredentialSnapshot: bundle.credential,
          signedConsumptionSnapshot: bundle.consumption
        }
      });
      applyLatencies.push(Number(process.hrtime.bigint() - started) / 1_000_000);
      assert.equal(applied.applied, true);
      controller.setNetworkMode('OFFLINE');
    }));

    await Promise.all(controllerCases.map(async ({ controller, doorType, index }) => {
      const result = await controller.present({
        subjectRef: `person-${String(index * 80).padStart(5, '0')}`,
        credentialRef: `credential-person-${String(index * 80).padStart(5, '0')}`,
        permissionRef: 'door-entry',
        ...(doorType === 'DINING_CONSUMPTION' ? { debitAmountMinor: 600 } : {})
      });
      assert.equal(result.payload.outcome, 'ACCEPTED');
      await controller.setFireInput(true);
      await controller.setFireInput(false);
    }));

    const eventCounts = { PASSAGE_DECISION: 0, FIRE_RELEASE: 0, CONSUMPTION_FREEZE: 0 };
    for (const controller of controllers) {
      for (const event of controller.snapshotState().events) {
        if (Object.hasOwn(eventCounts, event.payload.eventType)) eventCounts[event.payload.eventType]++;
      }
      controller.setNetworkMode('ONLINE');
    }

    let uploadedEventCount = 0;
    await Promise.all(controllerCases.map(async ({ controller, securityZone }) => {
      const bundle = bundles.get(securityZone);
      const started = process.hrtime.bigint();
      await controller.recover({
        synchronizeClock: async () => {},
        fetchPermissionSnapshot: async () => bundle.replacement.permission,
        fetchCredentialSnapshot: async () => bundle.replacement.credential,
        fetchConsumptionSnapshot: async () => bundle.replacement.consumption,
        uploadEvents: async events => { uploadedEventCount += events.length; }
      });
      recoveryLatencies.push(Number(process.hrtime.bigint() - started) / 1_000_000);
    }));

    const percentile95 = values => values.sort((left, right) => left - right)[Math.ceil(values.length * 0.95) - 1];
    const report = {
      syntheticPeople: 8000, scopes: 100, controllers: 100, snapshotBundleAcknowledgements: 100,
      passageEvents: eventCounts.PASSAGE_DECISION, fireReleaseEvents: eventCounts.FIRE_RELEASE,
      consumptionFreezeEvents: eventCounts.CONSUMPTION_FREEZE, uploadedEvents: uploadedEventCount,
      snapshotApplyLatencyP95Ms: Number(percentile95(applyLatencies).toFixed(2)),
      reconnectRecoveryLatencyP95Ms: Number(percentile95(recoveryLatencies).toFixed(2)),
      totalElapsedMs: Number((Number(process.hrtime.bigint() - startedAt) / 1_000_000).toFixed(2)),
      heapUsedBeforeBytes: heapBefore, heapUsedAfterBytes: process.memoryUsage().heapUsed
    };
    assert.deepEqual(eventCounts, { PASSAGE_DECISION: 100, FIRE_RELEASE: 100, CONSUMPTION_FREEZE: 20 });
    assert.equal(uploadedEventCount, 220);
    assert.equal(controllers.length, 100);
    console.log(`PHASE7_ACCESS_CONTROLLER_LOAD=${JSON.stringify(report)}`);
  } finally {
    await Promise.all(controllers.map(controller => controller.close()));
    await rm(directory, { recursive: true, force: true });
  }
});
