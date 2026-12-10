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
