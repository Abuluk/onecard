import { createHash, createPublicKey, randomUUID, verify as verifySignature } from 'node:crypto';
import { open, mkdir } from 'node:fs/promises';
import { dirname } from 'node:path';

const FIRE_ACTIONS = new Set(['RELEASE', 'RELEASE_AND_ALERT', 'ALLOW_PASSAGE_FREEZE_DEBIT']);
const NETWORK_MODES = new Set(['ONLINE_ONLY', 'LOCAL_CACHE']);
const POWER_MODES = new Set(['FAIL_OPEN', 'FAIL_SECURE_WITH_UPS']);

export async function createPhase7AccessController(options) {
  validateOptions(options);
  await mkdir(dirname(options.storagePath), { recursive: true });
  const journal = await open(options.storagePath, 'a+', 0o600);
  const records = await readRecords(journal);
  const controller = new Phase7AccessController(options, journal, records);
  return controller;
}

class Phase7AccessController {
  constructor(options, journal, records) {
    this.tenantId = options.tenantId;
    this.terminalId = options.terminalId;
    this.asset = structuredClone(options.asset);
    this.policy = structuredClone(options.policy);
    this.keys = new Map(options.trustedKeys.map(key => [key.keyId, normalizeKey(key)]));
    this.clock = options.clock ?? (() => new Date());
    this.idFactory = options.idFactory ?? randomUUID;
    this.journal = journal;
    this.snapshot = null;
    this.credentialSnapshot = null;
    this.consumptionSnapshot = null;
    this.consumedCredentials = new Map();
    this.consumptionUsedBySnapshot = new Map();
    this.events = [];
    this.uploadedEventIds = new Set();
    this.nextEventSequence = 1;
    this.mode = 'ONLINE';
    this.powered = true;
    this.fireActive = false;
    this.closed = false;
    this.operationTail = Promise.resolve();
    this.writeTail = Promise.resolve();

    for (const record of records) this.applyRecord(record);
  }

  state() {
    const fireReleased = this.fireActive;
    const powerReleased = !this.powered && this.policy.powerLossBehavior === 'FAIL_OPEN';
    return structuredClone({
      tenantId: this.tenantId,
      terminalId: this.terminalId,
      doorId: this.asset.doorId,
      doorType: this.asset.doorType,
      online: this.mode === 'ONLINE',
      powered: this.powered,
      fireActive: this.fireActive,
      lockState: fireReleased || powerReleased ? 'RELEASED' : 'SECURED',
      consumptionAuthorizationEnabled: this.asset.doorType !== 'DINING_CONSUMPTION'
        || (this.isConsumptionAuthorizationAvailable(this.now())
          && (this.mode === 'ONLINE' || this.consumptionRemainingMinor() > 0)),
      consumptionSnapshotVersion: this.consumptionSnapshot?.version ?? null,
      consumptionRemainingMinor: this.consumptionRemainingMinor(),
      alarmActive: this.fireActive && this.asset.doorType === 'HIGH_SECURITY'
    });
  }

  async close() {
    if (this.closed) return;
    await this.operationTail;
    await this.writeTail;
    this.closed = true;
    await this.journal.close();
  }

  setNetworkMode(mode) {
    if (!['ONLINE', 'OFFLINE'].includes(mode)) throw new TypeError('Network mode must be ONLINE or OFFLINE');
    this.mode = mode;
    return this.state();
  }

  setPower(powered) {
    if (typeof powered !== 'boolean') throw new TypeError('Powered state must be boolean');
    this.powered = powered;
    return this.state();
  }

  async setFireInput(active) {
    if (typeof active !== 'boolean') throw new TypeError('Fire input state must be boolean');
    const previous = this.fireActive;
    this.fireActive = active;
    if (active && !previous) {
      await this.serializeOperation(() => this.appendAuditEvent({
        eventType: 'FIRE_RELEASE',
        outcome: 'APPLIED',
        doorId: this.asset.doorId,
        scopeRef: this.asset.securityZone,
        actorRef: null,
        subjectRef: null,
        snapshotVersion: this.snapshot?.version ?? null,
        reasonCode: this.asset.doorType === 'HIGH_SECURITY' ? 'FIRE_RELEASE_AND_ALERT' : 'FIRE_RELEASE'
      }));
    }
    return this.state();
  }

  async installPermissionSnapshot(signedSnapshot) {
    return this.serializeOperation(async () => {
      const payload = verifyEnvelope(signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        return { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' };
      }
      if (!isCurrent(payload, this.now())) return { applied: false, reason: 'SNAPSHOT_NOT_CURRENT' };
      if (!isWithinTtl(payload, this.policy.permissionSnapshotTtlSeconds, this.now())) {
        return { applied: false, reason: 'SNAPSHOT_TTL_EXCEEDED' };
      }
      if (this.snapshot && payload.version < this.snapshot.version) {
        return { applied: false, reason: 'STALE_VERSION' };
      }
      if (this.snapshot && payload.version === this.snapshot.version) {
        return payload.snapshotId === this.snapshot.snapshotId
          && signedSnapshot.contentDigest === this.snapshot.contentDigest
          ? { applied: true, duplicate: true, version: payload.version, digest: signedSnapshot.contentDigest }
          : { applied: false, reason: 'VERSION_CONFLICT' };
      }
      await this.appendRecord({ type: 'permission-snapshot', signedSnapshot });
      this.snapshot = structuredClone({ ...payload, keyId: signedSnapshot.keyId,
        contentDigest: signedSnapshot.contentDigest });
      return { applied: true, duplicate: false, version: payload.version, digest: signedSnapshot.contentDigest };
    });
  }

  async installCredentialSnapshot(signedSnapshot) {
    return this.serializeOperation(async () => {
      const payload = verifyEnvelope(signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        return { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' };
      }
      if (!isCurrent(payload, this.now())) return { applied: false, reason: 'SNAPSHOT_NOT_CURRENT' };
      if (!isWithinTtl(payload, this.policy.credentialSnapshotTtlSeconds, this.now())) {
        return { applied: false, reason: 'SNAPSHOT_TTL_EXCEEDED' };
      }
      if (this.credentialSnapshot && payload.version < this.credentialSnapshot.version) {
        return { applied: false, reason: 'STALE_VERSION' };
      }
      if (this.credentialSnapshot && payload.version === this.credentialSnapshot.version) {
        return payload.snapshotId === this.credentialSnapshot.snapshotId
          && signedSnapshot.contentDigest === this.credentialSnapshot.contentDigest
          ? { applied: true, duplicate: true, version: payload.version, digest: signedSnapshot.contentDigest }
          : { applied: false, reason: 'VERSION_CONFLICT' };
      }
      await this.appendRecord({ type: 'credential-snapshot', signedSnapshot });
      this.credentialSnapshot = structuredClone({ ...payload, keyId: signedSnapshot.keyId,
        contentDigest: signedSnapshot.contentDigest });
      return { applied: true, duplicate: false, version: payload.version, digest: signedSnapshot.contentDigest };
    });
  }

  async installConsumptionSnapshot(signedSnapshot) {
    return this.serializeOperation(async () => {
      const payload = verifyEnvelope(signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        return { applied: false, reason: 'INVALID_SIGNATURE_OR_SCOPE' };
      }
      if (!Number.isSafeInteger(payload.offlineLimitMinor) || payload.offlineLimitMinor < 0
          || !isWithinTtl(payload, this.policy.consumptionSnapshotTtlSeconds, this.now())) {
        return { applied: false, reason: 'INVALID_CONSUMPTION_SNAPSHOT' };
      }
      const decision = snapshotVersionDecision(payload, signedSnapshot, this.consumptionSnapshot);
      if (!decision.applied) return decision;
      if (decision.duplicate) {
        return { applied: true, duplicate: true, version: payload.version, digest: signedSnapshot.contentDigest };
      }
      await this.appendRecord({ type: 'consumption-snapshot', signedSnapshot });
      this.consumptionSnapshot = structuredClone({ ...payload, keyId: signedSnapshot.keyId,
        contentDigest: signedSnapshot.contentDigest });
      return { applied: true, duplicate: false, version: payload.version, digest: signedSnapshot.contentDigest };
    });
  }

  async applySnapshotCommand(command) {
    return this.serializeOperation(async () => {
      if (!command || command.tenantId !== this.tenantId || command.terminalId !== this.terminalId
          || !command.payload || command.commandType !== 'ACCESS_SNAPSHOT_APPLY') {
        return { applied: false, reason: 'INVALID_COMMAND_TARGET' };
      }
      const permission = command.payload.signedSnapshot;
      const credential = command.payload.signedCredentialSnapshot ?? null;
      const consumption = command.payload.signedConsumptionSnapshot ?? null;
      const permissionPayload = verifyEnvelope(permission, this.keys);
      if (!permissionPayload || permissionPayload.tenantId !== this.tenantId
          || permissionPayload.scopeRef !== this.asset.securityZone
          || permissionPayload.snapshotId !== command.payload.snapshotId
          || permissionPayload.version !== command.payload.snapshotVersion
          || permission.contentDigest !== command.payload.snapshotDigest
          || !isWithinTtl(permissionPayload, this.policy.permissionSnapshotTtlSeconds, this.now())) {
        return { applied: false, reason: 'INVALID_PERMISSION_SNAPSHOT' };
      }
      const permissionDecision = snapshotVersionDecision(permissionPayload, permission, this.snapshot);
      if (!permissionDecision.applied) return permissionDecision;

      let credentialPayload = null;
      let credentialDecision = { applied: true, duplicate: true };
      if (credential) {
        credentialPayload = verifyEnvelope(credential, this.keys);
        if (!credentialPayload || credentialPayload.tenantId !== this.tenantId
            || credentialPayload.scopeRef !== this.asset.securityZone
            || !isWithinTtl(credentialPayload, this.policy.credentialSnapshotTtlSeconds, this.now())) {
          return { applied: false, reason: 'INVALID_CREDENTIAL_SNAPSHOT' };
        }
        credentialDecision = snapshotVersionDecision(credentialPayload, credential, this.credentialSnapshot);
        if (!credentialDecision.applied) return credentialDecision;
      }
      let consumptionPayload = null;
      let consumptionDecision = { applied: true, duplicate: true };
      if (consumption) {
        consumptionPayload = verifyEnvelope(consumption, this.keys);
        if (!consumptionPayload || consumptionPayload.tenantId !== this.tenantId
            || consumptionPayload.scopeRef !== this.asset.securityZone
            || !Number.isSafeInteger(consumptionPayload.offlineLimitMinor)
            || consumptionPayload.offlineLimitMinor < 0
            || !isWithinTtl(consumptionPayload, this.policy.consumptionSnapshotTtlSeconds, this.now())) {
          return { applied: false, reason: 'INVALID_CONSUMPTION_SNAPSHOT' };
        }
        consumptionDecision = snapshotVersionDecision(consumptionPayload, consumption, this.consumptionSnapshot);
        if (!consumptionDecision.applied) return consumptionDecision;
      }
      if (permissionDecision.duplicate && credentialDecision.duplicate && consumptionDecision.duplicate) {
        return { applied: true, duplicate: true, acknowledgement: snapshotAcknowledgement(this.snapshot,
          this.credentialSnapshot, this.consumptionSnapshot) };
      }

      await this.appendRecord({ type: 'snapshot-bundle', signedSnapshot: permission,
        signedCredentialSnapshot: credential, signedConsumptionSnapshot: consumption });
      this.snapshot = structuredClone({ ...permissionPayload, keyId: permission.keyId,
        contentDigest: permission.contentDigest });
      if (credentialPayload) {
        this.credentialSnapshot = structuredClone({ ...credentialPayload, keyId: credential.keyId,
          contentDigest: credential.contentDigest });
      }
      if (consumptionPayload) {
        this.consumptionSnapshot = structuredClone({ ...consumptionPayload, keyId: consumption.keyId,
          contentDigest: consumption.contentDigest });
      }
      return { applied: true, duplicate: false,
        acknowledgement: snapshotAcknowledgement(this.snapshot, this.credentialSnapshot,
          this.consumptionSnapshot) };
    });
  }

  async present(input) {
    return this.serializeOperation(async () => {
      const occurredAt = this.now();
      const subjectRef = requireText(input?.subjectRef, 'subjectRef');
      const credentialRef = requireText(input?.credentialRef, 'credentialRef');
      const permissionRef = requireText(input?.permissionRef, 'permissionRef');
      let outcome = this.state().lockState === 'RELEASED' ? 'ALLOWED' : 'DENIED';
      let reason = this.state().lockState === 'RELEASED' ? 'SAFETY_RELEASE' : 'NO_PERMISSION';
      let usedAt = null;

      if (this.fireActive) {
        outcome = this.policy.fireAction === 'PENDING_APPROVAL' ? 'DENIED' : 'ALLOWED';
        reason = this.policy.fireAction === 'PENDING_APPROVAL' ? 'FIRE_POLICY_UNAVAILABLE' : 'FIRE_RELEASE';
      } else if (!this.powered) {
        outcome = this.policy.powerLossBehavior === 'FAIL_OPEN' ? 'ALLOWED' : 'DENIED';
        reason = 'POWER_LOSS';
      } else if (this.isNetworkAuthorizationAvailable(occurredAt)) {
        const permission = this.findPermission(subjectRef, permissionRef, occurredAt);
        const credential = this.findCredential(subjectRef, credentialRef, occurredAt);
        if (permission.allowed && credential.allowed) {
          outcome = 'ALLOWED';
          reason = 'GRANTED';
          if (credential.singleUse) {
            usedAt = occurredAt.toISOString();
          }
        } else {
          outcome = 'DENIED';
          reason = permission.allowed ? credential.reason : permission.reason;
        }
      } else {
        outcome = 'DENIED';
        reason = this.mode === 'OFFLINE' && this.policy.networkMode === 'ONLINE_ONLY'
          ? 'ONLINE_REQUIRED' : 'SNAPSHOT_EXPIRED_OR_MISSING';
      }

      const event = await this.appendAuditEvent({
        eventType: 'PASSAGE_DECISION',
        outcome: outcome === 'ALLOWED' ? 'ACCEPTED' : 'REJECTED',
        scopeRef: this.asset.securityZone,
        doorId: this.asset.doorId,
        subjectRef,
        actorRef: null,
        credentialRef: usedAt ? credentialRef : null,
        snapshotVersion: usedAt ? this.credentialSnapshot?.version ?? null : this.snapshot?.version ?? null,
        reasonCode: reason,
        usedAt
      }, occurredAt);
      if (this.asset.doorType === 'DINING_CONSUMPTION') {
        const debitAmountMinor = input?.debitAmountMinor;
        const authorization = this.consumptionAuthorization(occurredAt, debitAmountMinor);
        if (!authorization.allowed) {
          await this.appendAuditEvent({
            eventType: 'CONSUMPTION_FREEZE',
            outcome: 'REJECTED',
            doorId: this.asset.doorId,
            scopeRef: this.asset.securityZone,
            subjectRef,
            reasonCode: authorization.reason
          }, occurredAt);
        } else if (debitAmountMinor !== undefined) {
          const snapshotId = this.consumptionSnapshot.snapshotId;
          await this.appendRecord({ type: 'consumption-debit', snapshotId, amountMinor: debitAmountMinor });
          this.consumptionUsedBySnapshot.set(snapshotId,
            (this.consumptionUsedBySnapshot.get(snapshotId) ?? 0) + debitAmountMinor);
        }
      }
      const expiredSnapshot = [this.snapshot, this.credentialSnapshot, this.consumptionSnapshot]
        .find(snapshot => snapshot && !isCurrent(snapshot, occurredAt));
      if (expiredSnapshot && ['SNAPSHOT_EXPIRED_OR_MISSING', 'PERMISSION_SNAPSHOT_EXPIRED',
        'CREDENTIAL_SNAPSHOT_EXPIRED', 'CONSUMPTION_SNAPSHOT_EXPIRED'].includes(reason)) {
        await this.appendAuditEvent({
          eventType: 'SNAPSHOT_EXPIRY',
          outcome: 'REJECTED',
          scopeRef: this.asset.securityZone,
          doorId: this.asset.doorId,
          actorRef: null,
          subjectRef: null,
          snapshotVersion: expiredSnapshot.version,
          reasonCode: reason
        }, occurredAt);
      }
      return event;
    });
  }

  async appendAuditEvent(audit, occurredAt = this.now(), recordType = 'passage-event', recordFields = {}) {
    const payload = {
      eventSchemaVersion: 1,
      eventId: this.idFactory(),
      eventType: audit.eventType,
      outcome: audit.outcome,
      doorId: audit.doorId ?? null,
      scopeRef: audit.scopeRef ?? null,
      actorRef: audit.actorRef ?? null,
      subjectRef: audit.subjectRef ?? null,
      snapshotVersion: audit.snapshotVersion ?? null,
      reasonCode: audit.reasonCode ?? null,
      credentialRef: audit.credentialRef ?? null,
      usedAt: audit.usedAt ?? null
    };
    const event = {
      tenantId: this.tenantId,
      terminalId: this.terminalId,
      messageId: payload.eventId,
      schemaVersion: 1,
      localSeqNo: this.nextEventSequence,
      payloadDigest: createHash('sha256').update(canonicalJson(payload)).digest('hex'),
      issuedAt: occurredAt.toISOString(),
      occurredAt: occurredAt.toISOString(),
      eventType: 'ACCESS',
      payload
    };
    await this.appendRecord({ type: recordType, ...recordFields, event });
    this.rememberEvent(event);
    return structuredClone(event);
  }

  rememberEvent(event) {
    this.events.push(event);
    this.nextEventSequence++;
    if (event.payload.usedAt) this.consumedCredentials.set(event.payload.credentialRef, event.payload.usedAt);
  }

  async acknowledgeKeyRotation(keyId, state) {
    if (!['ACTIVE', 'VERIFY_ONLY', 'REVOKED'].includes(state)) {
      throw new TypeError('Trusted key state is invalid');
    }
    const key = this.keys.get(keyId);
    if (!key) throw new Error('Unknown signing key');
    await this.serializeOperation(async () => {
      await this.appendAuditEvent({
        eventType: 'KEY_ROTATION',
        outcome: 'APPLIED',
        scopeRef: this.asset.securityZone,
        doorId: this.asset.doorId,
        actorRef: 'system:key-rotation',
        reasonCode: `SIGNING_KEY_${state}`
      }, this.now(), 'trusted-key-state', { keyId, state });
      key.state = state;
      this.keys.set(keyId, key);
      if (state === 'REVOKED') {
        if (this.snapshot?.keyId === keyId) this.snapshot = null;
        if (this.credentialSnapshot?.keyId === keyId) this.credentialSnapshot = null;
        if (this.consumptionSnapshot?.keyId === keyId) this.consumptionSnapshot = null;
      }
    });
    return { keyId, state };
  }

  async applySigningKeyRotationCommand(command) {
    if (command?.commandType !== 'ACCESS_SIGNING_KEY_ROTATION' || !command.payload
        || !['PREPARE', 'PROMOTE', 'RETIRE', 'CANCEL'].includes(command.payload.action)) {
      return { applied: false, reason: 'UNSUPPORTED_SIGNING_KEY_ROTATION_COMMAND' };
    }
    const { payload } = command;
    const now = this.now();
    const commandExpiresAt = Date.parse(command.expiresAt);
    if (!Number.isFinite(commandExpiresAt) || commandExpiresAt <= now.getTime()) {
      return { applied: false, reason: 'SIGNING_KEY_ROTATION_COMMAND_EXPIRED' };
    }
    if (!payload.rotationId || !payload.previousKeyId || !payload.replacementKeyId
        || payload.signatureAlgorithm !== 'Ed25519') {
      return { applied: false, reason: 'INVALID_SIGNING_KEY_ROTATION_COMMAND' };
    }

    return this.serializeOperation(async () => {
      const existingPreviousKey = this.keys.get(payload.previousKeyId);
      const existingReplacementKey = this.keys.get(payload.replacementKeyId);
      if (payload.action === 'RETIRE' && existingPreviousKey?.state === 'REVOKED'
          && existingReplacementKey?.state === 'ACTIVE') {
        return {
          applied: true,
          duplicate: true,
          payload: {
            rotationId: payload.rotationId,
            action: payload.action,
            previousKeyId: payload.previousKeyId,
            replacementKeyId: payload.replacementKeyId,
            applied: true
          }
        };
      }
      if (!existingPreviousKey || existingPreviousKey.state === 'REVOKED') {
        return { applied: false, reason: 'PREVIOUS_SIGNING_KEY_UNAVAILABLE' };
      }
      const previousKey = { ...existingPreviousKey };
      let replacementKey = existingReplacementKey ? { ...existingReplacementKey } : null;
      let retiredPreviousKey = false;
      let cancelledReplacementKey = false;
      if (payload.action === 'PREPARE') {
        let publicKey;
        try {
          publicKey = createPublicKey({ key: Buffer.from(payload.replacementPublicKeyX509Base64, 'base64'),
            format: 'der', type: 'spki' });
        } catch {
          return { applied: false, reason: 'INVALID_REPLACEMENT_PUBLIC_KEY' };
        }
        if (replacementKey) {
          const existing = replacementKey.publicKey.export({ format: 'der', type: 'spki' });
          const incoming = publicKey.export({ format: 'der', type: 'spki' });
          if (!existing.equals(incoming)) return { applied: false, reason: 'REPLACEMENT_KEY_ID_CONFLICT' };
          if (replacementKey.state === 'REVOKED') {
            return { applied: false, reason: 'REPLACEMENT_SIGNING_KEY_REVOKED' };
          }
          if (replacementKey.state === 'VERIFY_ONLY' || replacementKey.state === 'ACTIVE') {
            return rotationCommandResult(payload, true);
          }
        } else {
          replacementKey = { publicKey, state: 'VERIFY_ONLY' };
        }
      } else if (payload.action === 'PROMOTE') {
        if (!replacementKey || replacementKey.state === 'REVOKED') {
          return { applied: false, reason: 'REPLACEMENT_SIGNING_KEY_NOT_PREPARED' };
        }
        if (replacementKey.state === 'ACTIVE' && previousKey.state === 'VERIFY_ONLY') {
          return rotationCommandResult(payload, true);
        }
        if (replacementKey.state !== 'VERIFY_ONLY' || previousKey.state !== 'ACTIVE') {
          return { applied: false, reason: 'SIGNING_KEY_PROMOTION_STATE_CONFLICT' };
        }
        replacementKey.state = 'ACTIVE';
        previousKey.state = 'VERIFY_ONLY';
      } else if (payload.action === 'RETIRE') {
        if (!replacementKey || replacementKey.state !== 'ACTIVE' || previousKey.state !== 'VERIFY_ONLY') {
          return { applied: false, reason: 'SIGNING_KEY_PROMOTION_NOT_APPLIED' };
        }
        const previousKeyAcceptUntil = Date.parse(payload.previousKeyAcceptUntil);
        if (!Number.isFinite(previousKeyAcceptUntil) || previousKeyAcceptUntil > now.getTime()) {
          return { applied: false, reason: 'OLD_SIGNING_KEY_RETENTION_NOT_ELAPSED' };
        }
        previousKey.state = 'REVOKED';
        retiredPreviousKey = true;
      } else {
        if (previousKey.state === 'ACTIVE' && (!replacementKey || replacementKey.state === 'REVOKED')) {
          return rotationCommandResult(payload, true);
        }
        if (previousKey.state === 'REVOKED') {
          return { applied: false, reason: 'PREVIOUS_SIGNING_KEY_UNAVAILABLE' };
        }
        previousKey.state = 'ACTIVE';
        cancelledReplacementKey = replacementKey !== null;
      }

      const reasonCode = {
        PREPARE: 'SIGNING_KEY_PREPARED',
        PROMOTE: 'SIGNING_KEY_PROMOTED',
        RETIRE: 'SIGNING_KEY_RETIRED',
        CANCEL: 'SIGNING_KEY_ROTATION_CANCELLED'
      }[payload.action];
      await this.appendAuditEvent({
        eventType: 'KEY_ROTATION',
        outcome: 'APPLIED',
        scopeRef: this.asset.securityZone,
        doorId: this.asset.doorId,
        actorRef: 'system:key-rotation',
        reasonCode
      }, now, 'signing-key-rotation-command', {
        rotationId: payload.rotationId,
        action: payload.action,
        previousKeyId: payload.previousKeyId,
        replacementKeyId: payload.replacementKeyId,
        rotationPayload: structuredClone(payload)
      });
      this.keys.set(payload.previousKeyId, previousKey);
      if (replacementKey) this.keys.set(payload.replacementKeyId, replacementKey);
      if (cancelledReplacementKey) {
        replacementKey.state = 'REVOKED';
        this.keys.set(payload.replacementKeyId, replacementKey);
      }
      if (retiredPreviousKey) {
        if (this.snapshot?.keyId === payload.previousKeyId) this.snapshot = null;
        if (this.credentialSnapshot?.keyId === payload.previousKeyId) this.credentialSnapshot = null;
        if (this.consumptionSnapshot?.keyId === payload.previousKeyId) this.consumptionSnapshot = null;
      }
      return rotationCommandResult(payload, false);
    });
  }

  async recover({ synchronizeClock, fetchPermissionSnapshot, fetchCredentialSnapshot,
    fetchConsumptionSnapshot, uploadEvents }) {
    if (this.mode !== 'ONLINE') throw new Error('Controller recovery requires an online connection');
    await synchronizeClock();
    const permission = await fetchPermissionSnapshot();
    const permissionResult = await this.installPermissionSnapshot(permission);
    if (!permissionResult.applied) throw new Error(`Permission snapshot recovery failed: ${permissionResult.reason}`);
    const credential = await fetchCredentialSnapshot();
    if (credential) {
      const credentialResult = await this.installCredentialSnapshot(credential);
      if (!credentialResult.applied) throw new Error(`Credential snapshot recovery failed: ${credentialResult.reason}`);
    }
    const consumption = await fetchConsumptionSnapshot?.();
    if (consumption) {
      const consumptionResult = await this.installConsumptionSnapshot(consumption);
      if (!consumptionResult.applied) {
        throw new Error(`Consumption snapshot recovery failed: ${consumptionResult.reason}`);
      }
    }
    const pending = structuredClone(this.events.filter(event => !this.uploadedEventIds.has(event.messageId)));
    await uploadEvents(pending);
    if (pending.length > 0) {
      const eventIds = pending.map(event => event.messageId);
      await this.appendRecord({ type: 'events-acknowledged', eventIds });
      eventIds.forEach(eventId => this.uploadedEventIds.add(eventId));
    }
    return {
      permissionVersion: permissionResult.version,
      credentialVersion: this.credentialSnapshot?.version ?? null,
      consumptionVersion: this.consumptionSnapshot?.version ?? null,
      uploadedEventCount: pending.length
    };
  }

  snapshotState() {
    return structuredClone({
      state: this.state(),
      permissionVersion: this.snapshot?.version ?? null,
      credentialVersion: this.credentialSnapshot?.version ?? null,
      consumptionVersion: this.consumptionSnapshot?.version ?? null,
      consumptionRemainingMinor: this.consumptionRemainingMinor(),
      consumedCredentials: Object.fromEntries(this.consumedCredentials),
      events: this.events,
      pendingEventCount: this.events.filter(event => !this.uploadedEventIds.has(event.messageId)).length
    });
  }

  isNetworkAuthorizationAvailable(now) {
    if (this.mode === 'ONLINE') return true;
    if (this.policy.networkMode !== 'LOCAL_CACHE' || !this.snapshot || !this.credentialSnapshot) return false;
    const offlineSeconds = this.policy.offlineCacheTtlSeconds;
    return now.getTime() < Date.parse(this.snapshot.expiresAt)
      && now.getTime() < Date.parse(this.credentialSnapshot.expiresAt)
      && offlineSeconds > 0
      && now.getTime() - Date.parse(this.snapshot.issuedAt) < offlineSeconds * 1000
      && now.getTime() - Date.parse(this.credentialSnapshot.issuedAt) < offlineSeconds * 1000;
  }

  isConsumptionAuthorizationAvailable(now) {
    return !this.fireActive && this.consumptionSnapshot !== null
      && isWithinTtl(this.consumptionSnapshot, this.policy.consumptionSnapshotTtlSeconds, now)
      && (this.mode === 'ONLINE' || (this.policy.networkMode === 'LOCAL_CACHE'
        && now.getTime() - Date.parse(this.consumptionSnapshot.issuedAt)
          < this.policy.maximumOfflineWindowSeconds * 1000));
  }

  consumptionRemainingMinor() {
    return this.consumptionSnapshot
      ? Math.max(0, this.consumptionSnapshot.offlineLimitMinor
        - (this.consumptionUsedBySnapshot.get(this.consumptionSnapshot.snapshotId) ?? 0)) : null;
  }

  consumptionAuthorization(now, debitAmountMinor) {
    if (!this.isConsumptionAuthorizationAvailable(now)) {
      return { allowed: false, reason: this.fireActive ? 'FIRE_CONSUMPTION_FREEZE' : 'CONSUMPTION_SNAPSHOT_EXPIRED' };
    }
    if (debitAmountMinor === undefined) return { allowed: true };
    if (!Number.isSafeInteger(debitAmountMinor) || debitAmountMinor <= 0) {
      return { allowed: false, reason: 'INVALID_DEBIT_AMOUNT' };
    }
    if (this.mode === 'OFFLINE') {
      const used = this.consumptionUsedBySnapshot.get(this.consumptionSnapshot.snapshotId) ?? 0;
      if (used + debitAmountMinor > this.consumptionSnapshot.offlineLimitMinor) {
        return { allowed: false, reason: 'OFFLINE_CONSUMPTION_LIMIT_EXCEEDED' };
      }
    }
    return { allowed: true };
  }

  findPermission(subjectRef, permissionRef, now) {
    if (!this.snapshot || !isCurrent(this.snapshot, now)) return { allowed: false, reason: 'PERMISSION_SNAPSHOT_EXPIRED' };
    const grant = this.snapshot.grants.find(item => item.subjectRef === subjectRef
      && item.permissionRef === permissionRef
      && now >= new Date(item.validFrom) && now < new Date(item.validUntil));
    return grant ? { allowed: true } : { allowed: false, reason: 'NO_PERMISSION' };
  }

  findCredential(subjectRef, credentialRef, now) {
    if (!this.credentialSnapshot || !isCurrent(this.credentialSnapshot, now)) {
      return { allowed: false, reason: 'CREDENTIAL_SNAPSHOT_EXPIRED' };
    }
    const credential = this.credentialSnapshot.credentials.find(item => item.credentialRef === credentialRef
      && item.subjectRef === subjectRef);
    if (!credential) return { allowed: false, reason: 'CREDENTIAL_NOT_FOUND' };
    if (credential.temporary && (!credential.singleUse || !credential.lifecycleStateKnown)) {
      return { allowed: false, reason: 'CREDENTIAL_STATE_UNKNOWN' };
    }
    if (now < new Date(credential.validFrom)) return { allowed: false, reason: 'CREDENTIAL_NOT_YET_VALID' };
    if (now >= new Date(credential.validUntil)) return { allowed: false, reason: 'CREDENTIAL_EXPIRED' };
    if (credential.revokedAt && now >= new Date(credential.revokedAt)) return { allowed: false, reason: 'CREDENTIAL_REVOKED' };
    if (credential.singleUse && (credential.usedAt || this.consumedCredentials.has(credentialRef))) {
      return { allowed: false, reason: 'CREDENTIAL_ALREADY_USED' };
    }
    return { allowed: true, singleUse: credential.singleUse };
  }

  serializeOperation(operation) {
    const result = this.operationTail.then(operation);
    this.operationTail = result.catch(() => {});
    return result;
  }

  appendRecord(record) {
    const serialized = this.writeTail.then(async () => {
      await this.journal.write(`${JSON.stringify(record)}\n`);
      await this.journal.sync();
    });
    this.writeTail = serialized.catch(() => {});
    return serialized;
  }

  applyRecord(record) {
    if (record.type === 'permission-snapshot') {
      const payload = verifyEnvelope(record.signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        this.snapshot = null;
        return;
      }
      this.snapshot = structuredClone({ ...payload, keyId: record.signedSnapshot.keyId,
        contentDigest: record.signedSnapshot.contentDigest });
    } else if (record.type === 'credential-snapshot') {
      const payload = verifyEnvelope(record.signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        this.credentialSnapshot = null;
        return;
      }
      this.credentialSnapshot = structuredClone({ ...payload, keyId: record.signedSnapshot.keyId,
        contentDigest: record.signedSnapshot.contentDigest });
    } else if (record.type === 'consumption-snapshot') {
      const payload = verifyEnvelope(record.signedSnapshot, this.keys);
      if (!payload || payload.tenantId !== this.tenantId || payload.scopeRef !== this.asset.securityZone) {
        this.consumptionSnapshot = null;
        return;
      }
      this.consumptionSnapshot = structuredClone({ ...payload, keyId: record.signedSnapshot.keyId,
        contentDigest: record.signedSnapshot.contentDigest });
    } else if (record.type === 'snapshot-bundle') {
      const permissionPayload = verifyEnvelope(record.signedSnapshot, this.keys);
      const credentialPayload = record.signedCredentialSnapshot
        ? verifyEnvelope(record.signedCredentialSnapshot, this.keys) : null;
      const consumptionPayload = record.signedConsumptionSnapshot
        ? verifyEnvelope(record.signedConsumptionSnapshot, this.keys) : null;
      if (!permissionPayload || permissionPayload.tenantId !== this.tenantId
          || permissionPayload.scopeRef !== this.asset.securityZone
          || (record.signedCredentialSnapshot && (!credentialPayload || credentialPayload.tenantId !== this.tenantId
            || credentialPayload.scopeRef !== this.asset.securityZone))
          || (record.signedConsumptionSnapshot && (!consumptionPayload || consumptionPayload.tenantId !== this.tenantId
            || consumptionPayload.scopeRef !== this.asset.securityZone))) {
        this.snapshot = null;
        this.credentialSnapshot = null;
        this.consumptionSnapshot = null;
        return;
      }
      this.snapshot = structuredClone({ ...permissionPayload, keyId: record.signedSnapshot.keyId,
        contentDigest: record.signedSnapshot.contentDigest });
      if (credentialPayload) {
        this.credentialSnapshot = structuredClone({ ...credentialPayload,
          keyId: record.signedCredentialSnapshot.keyId,
          contentDigest: record.signedCredentialSnapshot.contentDigest });
      }
      if (consumptionPayload) {
        this.consumptionSnapshot = structuredClone({ ...consumptionPayload,
          keyId: record.signedConsumptionSnapshot.keyId,
          contentDigest: record.signedConsumptionSnapshot.contentDigest });
      }
    } else if (record.type === 'consumption-debit') {
      this.consumptionUsedBySnapshot.set(record.snapshotId,
        (this.consumptionUsedBySnapshot.get(record.snapshotId) ?? 0) + record.amountMinor);
    } else if (record.type === 'passage-event') {
      this.events.push(record.event);
      this.nextEventSequence = Math.max(this.nextEventSequence, record.event.localSeqNo + 1);
      if (record.event.payload.usedAt) {
        this.consumedCredentials.set(record.event.payload.credentialRef, record.event.payload.usedAt);
      }
    } else if (record.type === 'trusted-key-state') {
      const key = this.keys.get(record.keyId);
      if (key) key.state = record.state;
      if (record.event) this.rememberEvent(record.event);
      if (record.state === 'REVOKED') {
        if (this.snapshot?.keyId === record.keyId) this.snapshot = null;
        if (this.credentialSnapshot?.keyId === record.keyId) this.credentialSnapshot = null;
        if (this.consumptionSnapshot?.keyId === record.keyId) this.consumptionSnapshot = null;
      }
    } else if (record.type === 'signing-key-rotation-command') {
      this.applySigningKeyRotationRecord(record.rotationPayload);
      if (record.event) this.rememberEvent(record.event);
    } else if (record.type === 'events-acknowledged') {
      record.eventIds.forEach(eventId => this.uploadedEventIds.add(eventId));
    }
  }

  applySigningKeyRotationRecord(payload) {
    if (payload?.action === 'PREPARE') {
      this.keys.set(payload.replacementKeyId, {
        publicKey: createPublicKey({ key: Buffer.from(payload.replacementPublicKeyX509Base64, 'base64'),
          format: 'der', type: 'spki' }),
        state: 'VERIFY_ONLY'
      });
    } else if (payload?.action === 'PROMOTE') {
      const replacementKey = this.keys.get(payload.replacementKeyId);
      const previousKey = this.keys.get(payload.previousKeyId);
      if (replacementKey && previousKey) {
        replacementKey.state = 'ACTIVE';
        previousKey.state = 'VERIFY_ONLY';
      }
    } else if (payload?.action === 'RETIRE') {
      const previousKey = this.keys.get(payload.previousKeyId);
      if (previousKey) previousKey.state = 'REVOKED';
      if (this.snapshot?.keyId === payload.previousKeyId) this.snapshot = null;
      if (this.credentialSnapshot?.keyId === payload.previousKeyId) this.credentialSnapshot = null;
      if (this.consumptionSnapshot?.keyId === payload.previousKeyId) this.consumptionSnapshot = null;
    } else if (payload?.action === 'CANCEL') {
      const previousKey = this.keys.get(payload.previousKeyId);
      const replacementKey = this.keys.get(payload.replacementKeyId);
      if (previousKey) previousKey.state = 'ACTIVE';
      if (replacementKey) replacementKey.state = 'REVOKED';
    }
  }

  now() {
    const value = this.clock();
    const instant = value instanceof Date ? value : new Date(value);
    if (!Number.isFinite(instant.getTime())) throw new TypeError('Controller clock returned an invalid instant');
    return instant;
  }
}

function rotationCommandResult(payload, duplicate) {
  return {
    applied: true,
    duplicate,
    payload: {
      rotationId: payload.rotationId,
      action: payload.action,
      previousKeyId: payload.previousKeyId,
      replacementKeyId: payload.replacementKeyId,
      applied: true
    }
  };
}

function validateOptions(options) {
  requireText(options?.tenantId, 'tenantId');
  requireText(options?.terminalId, 'terminalId');
  requireText(options?.storagePath, 'storagePath');
  if (!options.asset || options.asset.tenantId !== options.tenantId || !options.asset.doorId
      || !options.asset.securityZone || !options.asset.doorType || !options.asset.lockType
      || !options.asset.controllerModel || !options.asset.firmwareVersion || !options.asset.protocol
      || !options.asset.commMethod || !options.asset.readerProtocol || !Number.isInteger(options.asset.localCapacity)
      || options.asset.localCapacity < 1 || !Number.isInteger(options.asset.offlineEventCapacity)
      || options.asset.offlineEventCapacity < 0 || !Number.isInteger(options.asset.offlineCacheTtlSeconds)
      || options.asset.offlineCacheTtlSeconds < 0 || !options.asset.fireInterface
      || typeof options.asset.antiPassback !== 'boolean' || typeof options.asset.interlock !== 'boolean'
      || typeof options.asset.highSecurity !== 'boolean'
      || typeof options.asset.nationalCryptoCredentialRequired !== 'boolean'
      || !options.policy || options.policy.tenantId !== options.tenantId
      || options.policy.doorType !== options.asset.doorType
      || options.policy.securityZone !== options.asset.securityZone
      || !FIRE_ACTIONS.has(options.policy.fireAction)
      || !POWER_MODES.has(options.policy.powerLossBehavior)
      || !NETWORK_MODES.has(options.policy.networkMode)
      || !Number.isInteger(options.policy.revocationSlaSeconds) || options.policy.revocationSlaSeconds < 1
      || !Number.isInteger(options.policy.offlineCacheTtlSeconds) || options.policy.offlineCacheTtlSeconds < 0
      || !Number.isInteger(options.policy.maximumOfflineWindowSeconds)
      || options.policy.maximumOfflineWindowSeconds < 0
      || !Number.isInteger(options.policy.permissionSnapshotTtlSeconds)
      || options.policy.permissionSnapshotTtlSeconds < 1
      || !Number.isInteger(options.policy.credentialSnapshotTtlSeconds)
      || options.policy.credentialSnapshotTtlSeconds < 1
      || !Number.isInteger(options.policy.consumptionSnapshotTtlSeconds)
      || options.policy.consumptionSnapshotTtlSeconds < 1
      || !Number.isInteger(options.policy.cacheCapacity) || options.policy.cacheCapacity < 0
      || !Number.isInteger(options.policy.expectedOfflineEvents) || options.policy.expectedOfflineEvents < 0) {
    throw new TypeError('A complete tenant, door asset, and explicit door policy are required');
  }
  if (options.policy.networkMode === 'LOCAL_CACHE'
      && (options.policy.offlineCacheTtlSeconds > options.policy.revocationSlaSeconds
        || options.policy.offlineCacheTtlSeconds > options.policy.maximumOfflineWindowSeconds
        || options.policy.offlineCacheTtlSeconds > options.asset.offlineCacheTtlSeconds
        || options.policy.offlineCacheTtlSeconds > options.policy.permissionSnapshotTtlSeconds
        || options.policy.offlineCacheTtlSeconds > options.policy.credentialSnapshotTtlSeconds
        || options.policy.cacheCapacity < 1 || options.policy.expectedOfflineEvents < 1)) {
    throw new TypeError('Offline snapshot TTL exceeds the configured door or revocation limit');
  }
  if (options.policy.networkMode === 'ONLINE_ONLY'
      && (options.policy.offlineCacheTtlSeconds !== 0 || options.policy.cacheCapacity !== 0
        || options.policy.expectedOfflineEvents !== 0 || options.policy.maximumOfflineWindowSeconds !== 0)) {
    throw new TypeError('Online-only policy cannot declare offline cache capacity or an offline window');
  }
  const expectedFireAction = {
    EGRESS_ROUTE: 'RELEASE',
    DINING_CONSUMPTION: 'ALLOW_PASSAGE_FREEZE_DEBIT',
    HIGH_SECURITY: 'RELEASE_AND_ALERT'
  }[options.asset.doorType];
  if (expectedFireAction && options.policy.fireAction !== expectedFireAction) {
    throw new TypeError('Fire action does not match the explicit door type policy');
  }
  if (options.asset.doorType === 'EGRESS_ROUTE'
      && options.policy.powerLossBehavior !== 'FAIL_OPEN') {
    throw new TypeError('Egress route doors must release on power loss');
  }
  const highSecurity = options.asset.doorType === 'HIGH_SECURITY' || options.asset.highSecurity;
  const maximumRevocationSeconds = highSecurity ? 10 : 60;
  if (options.policy.revocationSlaSeconds > maximumRevocationSeconds) {
    throw new TypeError('Revocation target exceeds the door security-zone limit');
  }
  if (options.asset.fireInterface === 'NONE') throw new TypeError('Fire interface is required by the door policy');
  const expectedLockType = options.policy.powerLossBehavior === 'FAIL_OPEN'
    ? 'POWER_FAILS_OPEN' : 'POWER_FAILS_SECURE';
  if (options.asset.lockType !== expectedLockType) {
    throw new TypeError('Power-loss behavior does not match the door asset lock type');
  }
  if (options.policy.powerLossBehavior === 'FAIL_SECURE_WITH_UPS'
      && (!Number.isInteger(options.asset.upsBackupSeconds) || options.asset.upsBackupSeconds < 1
        || options.asset.upsBackupTestPassed !== true || !highSecurity)) {
    throw new TypeError('Fail-secure behavior requires a tested UPS on a high-security door');
  }
  if (!Array.isArray(options.trustedKeys) || options.trustedKeys.length === 0) {
    throw new TypeError('At least one trusted snapshot signing key is required');
  }
}

function normalizeKey(key) {
  requireText(key?.keyId, 'trusted key ID');
  if (!['ACTIVE', 'VERIFY_ONLY', 'REVOKED'].includes(key.state)) throw new TypeError('Trusted key state is invalid');
  return {
    publicKey: createPublicKey({ key: Buffer.from(key.publicKeyX509Base64, 'base64'), format: 'der', type: 'spki' }),
    state: key.state
  };
}

function verifyEnvelope(envelope, keys) {
  if (!envelope || envelope.digestAlgorithm !== 'SHA-256' || envelope.signatureAlgorithm !== 'Ed25519'
      || !/^[a-f0-9]{64}$/.test(envelope.contentDigest ?? '') || !/^[A-Za-z0-9_-]+$/.test(envelope.signature ?? '')) {
    return null;
  }
  const trustedKey = keys.get(envelope.keyId);
  if (!trustedKey || trustedKey.state === 'REVOKED') return null;
  const canonicalPayload = Buffer.from(canonicalJson(envelope.payload));
  const digest = createHash('sha256').update(canonicalPayload).digest('hex');
  if (digest !== envelope.contentDigest) return null;
  const metadata = Buffer.from(`SHA-256\n${envelope.keyId}\n${envelope.signatureAlgorithm}\n${digest}\n`);
  const signedContent = Buffer.concat([metadata, canonicalPayload]);
  const signature = Buffer.from(envelope.signature, 'base64url');
  return trustedKey.state === 'REVOKED' ? null
    : verifySignature(null, signedContent, trustedKey.publicKey, signature) ? envelope.payload : null;
}

function snapshotVersionDecision(payload, envelope, current) {
  if (current && payload.version < current.version) return { applied: false, reason: 'STALE_VERSION' };
  if (current && payload.version === current.version) {
    return payload.snapshotId === current.snapshotId && envelope.contentDigest === current.contentDigest
      ? { applied: true, duplicate: true }
      : { applied: false, reason: 'VERSION_CONFLICT' };
  }
  return { applied: true, duplicate: false };
}

function isWithinTtl(payload, maximumSeconds, now) {
  return isCurrent(payload, now)
    && Date.parse(payload.expiresAt) - Date.parse(payload.issuedAt) <= maximumSeconds * 1000;
}

function snapshotAcknowledgement(permissionSnapshot, credentialSnapshot, consumptionSnapshot) {
  const acknowledgement = {
    snapshotVersion: permissionSnapshot.version,
    snapshotDigest: permissionSnapshot.contentDigest
  };
  if (credentialSnapshot) {
    acknowledgement.credentialSnapshotVersion = credentialSnapshot.version;
    acknowledgement.credentialSnapshotDigest = credentialSnapshot.contentDigest;
  }
  if (consumptionSnapshot) {
    acknowledgement.consumptionSnapshotVersion = consumptionSnapshot.version;
    acknowledgement.consumptionSnapshotDigest = consumptionSnapshot.contentDigest;
  }
  return acknowledgement;
}

function canonicalJson(value) {
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(',')}]`;
  if (value && typeof value === 'object') {
    return `{${Object.keys(value).sort().map(key => `${JSON.stringify(key)}:${canonicalJson(value[key])}`).join(',')}}`;
  }
  return JSON.stringify(value);
}

function isCurrent(payload, now) {
  return payload?.issuedAt && payload.expiresAt && now >= new Date(payload.issuedAt)
    && now < new Date(payload.expiresAt);
}

async function readRecords(journal) {
  const { size } = await journal.stat();
  if (size === 0) return [];
  const buffer = Buffer.alloc(size);
  await journal.read(buffer, 0, size, 0);
  const content = buffer.toString('utf8');
  const lines = content.split('\n');
  const records = [];
  for (let index = 0; index < lines.length; index++) {
    const line = lines[index];
    if (!line) continue;
    try {
      records.push(JSON.parse(line));
    } catch (error) {
      if (index === lines.length - 1) break;
      throw new Error(`Controller journal contains invalid record ${index + 1}`, { cause: error });
    }
  }
  return records;
}

function requireText(value, field) {
  if (typeof value !== 'string' || value.trim().length === 0) throw new TypeError(`${field} is required`);
  return value;
}
