import { createHash, randomBytes, sign as cryptoSign, randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import https from 'node:https';
import { createPhase6Terminal, Phase6TransportError } from './phase6-consumption-simulator.mjs';

export class DeviceOfflinePolicyError extends Error {
  constructor(code, message) {
    super(message);
    this.name = 'DeviceOfflinePolicyError';
    this.code = code;
  }
}

export async function createPhase6DeviceHttpTransport(options) {
  validateOptions(options);
  const [certificate, privateKey, certificateAuthority] = await Promise.all([
    readFile(options.certificatePath),
    readFile(options.privateKeyPath),
    readFile(options.certificateAuthorityPath)
  ]);
  const agent = options.request
    ? options.agent ?? { destroy() {} }
    : new https.Agent({
      cert: certificate,
      key: privateKey,
      ca: certificateAuthority,
      minVersion: 'TLSv1.2',
      rejectUnauthorized: true
    });
  const signingKey = privateKey;
  let nextSequence = options.initialSequence ?? 1;
  const allocateSequence = options.sequenceFactory ?? (() => nextSequence++);
  const identity = {
    baseUrl: new URL(options.baseUrl),
    tenantId: options.tenantId,
    terminalId: options.terminalId,
    requestTimeoutMs: options.requestTimeoutMs,
    agent,
    signingKey,
    request: options.request ?? requestJson
  };

  return {
    nextLocalSeqNo: allocateSequence,
    get nextSequenceValue() { return options.peekSequence?.() ?? nextSequence; },
    async activate() {
      const activation = { messageId: randomUUID(), localSeqNo: allocateSequence() };
      const body = JSON.stringify(activation);
      const path = devicePath(identity) + '/activation';
      const response = await sendSigned(identity, 'POST', path, body,
        activation.messageId, activation.localSeqNo);
      return requireSuccess(response, 'Device activation was rejected').data;
    },
    async heartbeat() {
      const heartbeat = {
        messageId: randomUUID(), schemaVersion: 1, localSeqNo: allocateSequence(),
        protocolVersion: 'HTTP_JSON_V1', firmwareVersion: 'onecard-local-simulator'
      };
      const path = devicePath(identity) + '/heartbeat';
      const body = JSON.stringify(heartbeat);
      const response = await sendSigned(identity, 'POST', path, body, heartbeat.messageId, heartbeat.localSeqNo);
      return requireSuccess(response, 'Device heartbeat was rejected').data;
    },
    async submitDeviceEvent(eventType, payload) {
      if (!['ACCESS', 'VERIFICATION'].includes(eventType)) {
        throw new Error('The simulator accepts ACCESS or VERIFICATION device events');
      }
      const event = {
        messageId: randomUUID(), schemaVersion: 1, localSeqNo: allocateSequence(),
        issuedAt: new Date().toISOString(), occurredAt: new Date().toISOString(), eventType,
        payloadDigest: createHash('sha256').update(canonicalJson(payload)).digest('hex'), payload
      };
      const path = devicePath(identity) + '/events';
      const body = JSON.stringify(event);
      const response = await sendSigned(identity, 'POST', path, body, event.messageId, event.localSeqNo);
      return requireSuccess(response, 'Device event was rejected').data;
    },
    async reportShadow(reportedVersion, reportedState) {
      const report = {
        messageId: randomUUID(), schemaVersion: 1, localSeqNo: allocateSequence(),
        reportedVersion, reportedState
      };
      const path = devicePath(identity) + '/shadow/reports';
      const body = JSON.stringify(report);
      const response = await sendSigned(identity, 'POST', path, body, report.messageId, report.localSeqNo);
      return requireSuccess(response, 'Device shadow report was rejected').data;
    },
    async pollCommands(afterVersion = 0, limit = 50) {
      const poll = { afterVersion, limit };
      const body = JSON.stringify(poll);
      const path = devicePath(identity) + '/commands/poll';
      const response = await sendSigned(identity, 'POST', path, body, randomUUID(), allocateSequence());
      return requireSuccess(response, 'Device command poll was rejected').data;
    },
    async acknowledgeCommand(command, result = 'APPLIED', resultPayload = { simulator: true, applied: true }) {
      if (!['APPLIED', 'REJECTED'].includes(result)) throw new Error('Command result must be APPLIED or REJECTED');
      const acknowledgement = {
        commandVersion: command.commandVersion,
        result,
        resultDigest: createHash('sha256').update(canonicalJson(resultPayload)).digest('hex'),
        resultPayload,
        deviceReportedAt: new Date().toISOString()
      };
      const path = devicePath(identity) + '/commands/' + encodeURIComponent(command.commandId)
        + '/acknowledgements';
      const body = JSON.stringify(acknowledgement);
      const response = await sendSigned(identity, 'POST', path, body, randomUUID(), allocateSequence());
      return requireSuccess(response, 'Device command acknowledgement was rejected').data;
    },
    async listCommands(afterVersion = 0, limit = 50) {
      const path = devicePath(identity) + '/commands?afterVersion=' + encodeURIComponent(String(afterVersion))
        + '&limit=' + encodeURIComponent(String(limit));
      const response = await sendSigned(identity, 'GET', path, '', randomUUID(), allocateSequence());
      return requireSuccess(response, 'Device command list could not be read').data;
    },
    async getDeviceDebitStatus(messageId, localSeqNo) {
      const path = devicePath(identity) + '/transactions/' + encodeURIComponent(messageId)
        + '/status?localSeqNo=' + encodeURIComponent(String(localSeqNo));
      const response = await sendSigned(identity, 'GET', path, '', messageId, localSeqNo);
      if (response.status === 404) return { state: 'NOT_FOUND' };
      return requireSuccess(response, 'Device debit status could not be read').data;
    },
    async getOfflinePolicy(cardId) {
      const path = devicePath(identity) + '/cards/' + encodeURIComponent(cardId) + '/offline-policy';
      const response = await sendSigned(identity, 'GET', path, '', randomUUID(), allocateSequence());
      const result = responseBody(response);
      if (result.code === 'NOT_FOUND') {
        throw new DeviceOfflinePolicyError('OFFLINE_POLICY_REQUIRED',
          'This card has no offline policy for the selected device. Create a funds reservation and save a policy before debiting.');
      }
      if (result.code === 'OFFLINE_RESERVATION_UNAVAILABLE') {
        throw new DeviceOfflinePolicyError('OFFLINE_RESERVATION_UNAVAILABLE',
          'The offline funds reservation has expired, been released, or does not match this account, card, and device. Resolve the old reservation, create a new valid reservation, and save the policy again.');
      }
      const body = requireSuccess(response, 'Offline policy could not be read');
      return policyFromResponse(body.data);
    },
    async completeReservationReconciliation(request) {
      const body = JSON.stringify(request);
      const path = devicePath(identity) + '/reconciliations/reservations';
      const response = await sendSigned(identity, 'POST', path, body, request.messageId, request.localSeqNo);
      return requireSuccess(response, 'Reservation reconciliation was rejected').data;
    },
    async submitOnlineDebit(transaction, requestOptions = {}) {
      const path = devicePath(identity) + '/debits';
      const payload = consumptionPayload(transaction, 'ONLINE');
      const body = JSON.stringify(deviceEvent(transaction, payload));
      const response = await sendSigned(identity, 'POST', path, body, transaction.messageId,
        transaction.localSeqNo, requestOptions.signal);
      if (response.status >= 500 || response.status === 429) {
        const result = responseBody(response);
        throw new Phase6TransportError('Device debit service is temporarily unavailable'
          + ' (HTTP ' + response.status + ', code ' + (result.code ?? 'UNKNOWN') + ')');
      }
      const result = responseBody(response);
      if (response.status >= 400 || result.code !== 'SUCCESS' || !result.data) {
        return { state: 'REJECTED', reason: result.code ?? 'DEVICE_DEBIT_REJECTED' };
      }
      return result.data;
    },
    async submitConsumptionEvent(event) {
      const path = devicePath(identity) + '/events';
      const body = JSON.stringify(protocolEvent(event, identity));
      const response = await sendSigned(identity, 'POST', path, body, event.messageId,
        event.localSeqNo);
      if (response.status >= 500 || response.status === 429) {
        throw new Phase6TransportError('Device event service is temporarily unavailable');
      }
      const result = responseBody(response);
      if (response.status >= 400 || result.code !== 'SUCCESS' || !result.data) {
        return { receiptStatus: 'REJECTED', reason: result.code ?? 'DEVICE_EVENT_REJECTED' };
      }
      return result.data;
    },
    async getDebitStatus(operationId, transaction) {
      const messageId = messageIdFromOperation(operationId, identity);
      if (!transaction || transaction.operationId !== operationId) {
        throw new Error('Debit status query requires its original transaction record');
      }
      const path = devicePath(identity) + '/transactions/' + encodeURIComponent(messageId)
        + '/status?localSeqNo=' + encodeURIComponent(String(transaction.localSeqNo));
      const response = await sendSigned(identity, 'GET', path, '', messageId, transaction.localSeqNo);
      if (response.status === 404) return { state: 'NOT_FOUND' };
      if (response.status >= 500 || response.status === 429) {
        throw new Phase6TransportError('Transaction status is temporarily unavailable');
      }
      const result = responseBody(response);
      if (response.status >= 400 || result.code !== 'SUCCESS' || !result.data) {
        throw new Error('Signed debit status query was rejected');
      }
      return result.data;
    },
    close() {
      agent.destroy();
    }
  };
}

export async function createPhase6DeviceTerminal(options) {
  const transport = await createPhase6DeviceHttpTransport(options);
  try {
    let policy = null;
    try {
      policy = await transport.getOfflinePolicy(options.cardId);
    } catch (error) {
      if (!(error instanceof DeviceOfflinePolicyError)) throw error;
    }
    const terminal = await createPhase6Terminal({
      ...options,
      initialSequence: transport.nextSequenceValue,
      sequenceFactory: transport.nextLocalSeqNo,
      policy,
      transport
    });
    const close = terminal.close.bind(terminal);
    terminal.close = async () => {
      try {
        await close();
      } finally {
        transport.close();
      }
    };
    return terminal;
  } catch (error) {
    transport.close();
    throw error;
  }
}

export function policyFromResponse(data) {
  if (!data || !Number.isSafeInteger(data.policyVersion) || !data.accountId || !data.cardId
      || !data.reservationId || !Number.isSafeInteger(data.tokenVersion)) {
    throw new Error('Device policy response is incomplete');
  }
  return {
    version: data.policyVersion,
    accountId: data.accountId,
    cardId: data.cardId,
    expiresAt: data.expiresAt,
    poolLimitMinor: data.poolLimitMinor,
    remainingMinor: data.remainingMinor,
    maxTransactionMinor: data.maxTransactionMinor,
    offlineAuthorization: {
      reservationId: data.reservationId,
      tokenVersion: data.tokenVersion
    },
    freezeEntries: data.freezeEntries
  };
}

function devicePath(identity) {
  return '/api/device/v1/tenants/' + encodeURIComponent(identity.tenantId)
    + '/devices/' + encodeURIComponent(identity.terminalId);
}

function consumptionPayload(transaction, mode) {
  const payload = {
    accountId: transaction.accountId,
    cardId: transaction.cardId,
    amount: transaction.amount,
    currency: transaction.currency,
    sourceRef: transaction.sourceRef,
    mode,
  };
  if (transaction.voucherClaimId) {
    payload.voucherClaimId = transaction.voucherClaimId;
    payload.purchaseAmount = transaction.amount;
  }
  if (transaction.offlineAuthorization) {
    payload.reservationId = transaction.offlineAuthorization.reservationId;
    payload.tokenVersion = transaction.offlineAuthorization.tokenVersion;
  }
  return payload;
}

function deviceEvent(transaction, payload) {
  return {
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

function protocolEvent(event, identity) {
  if (event.tenantId !== identity.tenantId || event.terminalId !== identity.terminalId) {
    throw new Error('Consumption event does not belong to this terminal');
  }
  return {
    messageId: event.messageId,
    schemaVersion: event.schemaVersion,
    localSeqNo: event.localSeqNo,
    payloadDigest: event.payloadDigest,
    issuedAt: event.issuedAt,
    occurredAt: event.occurredAt,
    eventType: event.eventType,
    payload: event.payload
  };
}

async function sendSigned(identity, method, path, body, messageId, localSeqNo, signal) {
  const bodyDigest = createHash('sha256').update(body, 'utf8').digest('hex');
  const nonce = randomBytes(16).toString('base64url');
  const claims = {
    method,
    path,
    tenantId: identity.tenantId,
    terminalId: identity.terminalId,
    messageId,
    localSeqNo,
    issuedAt: new Date().toISOString(),
    nonce,
    bodyDigest
  };
  const protectedHeader = base64url(JSON.stringify({ alg: 'ES256' }));
  const encodedClaims = base64url(JSON.stringify(claims));
  const signingInput = protectedHeader + '.' + encodedClaims;
  const signature = cryptoSign('sha256', Buffer.from(signingInput), {
    key: identity.signingKey,
    dsaEncoding: 'ieee-p1363'
  }).toString('base64url');
  const compactJws = signingInput + '.' + signature;
  const url = new URL(path, identity.baseUrl);
  const request = identity.request;
  try {
    return await request({
      url,
      method,
      body,
      timeoutMs: identity.requestTimeoutMs,
      agent: identity.agent,
      signal,
      headers: {
        'X-Device-Nonce': nonce,
        'X-Device-Signature': compactJws,
        ...(body ? { 'Content-Type': 'application/json' } : {})
      }
    });
  } catch (error) {
    if (error instanceof Phase6TransportError) throw error;
    throw new Phase6TransportError('Device HTTPS request failed', { cause: error });
  }
}

function requestJson(options) {
  return new Promise((resolve, reject) => {
    const request = https.request(options.url, {
      method: options.method,
      agent: options.agent,
      headers: options.headers
    }, response => {
      let body = '';
      response.setEncoding('utf8');
      response.on('data', chunk => {
        body += chunk;
        if (Buffer.byteLength(body) > 1024 * 1024) {
          request.destroy(new Error('Device service response exceeded 1 MiB'));
        }
      });
      response.on('end', () => {
        try {
          resolve({ status: response.statusCode, body: body.length ? JSON.parse(body) : null });
        } catch (error) {
          reject(error);
        }
      });
    });
    request.setTimeout(options.timeoutMs, () => request.destroy(new Error('Device HTTPS request timed out')));
    request.on('error', reject);
    if (options.signal) {
      if (options.signal.aborted) request.destroy(options.signal.reason ?? new Error('Request aborted'));
      else options.signal.addEventListener('abort', () => request.destroy(
        options.signal.reason ?? new Error('Request aborted')), { once: true });
    }
    if (options.body) request.write(options.body);
    request.end();
  });
}

function responseBody(response) {
  const body = response?.body;
  if (!body || typeof body !== 'object' || typeof body.code !== 'string') {
    throw new Error('Device service returned an invalid Result envelope');
  }
  return body;
}

function requireSuccess(response, message) {
  const body = responseBody(response);
  if (response.status >= 400 || body.code !== 'SUCCESS' || !body.data) {
    throw new Error(message + ': ' + (body.code ?? 'unknown error'));
  }
  return body;
}

function messageIdFromOperation(operationId, identity) {
  const prefix = identity.tenantId + ':' + identity.terminalId + ':';
  if (typeof operationId !== 'string' || !operationId.startsWith(prefix)) {
    throw new Error('Debit operation identity does not belong to this terminal');
  }
  const messageId = operationId.slice(prefix.length);
  if (!/^[0-9a-f-]{36}$/i.test(messageId)) throw new Error('Debit operation identity is invalid');
  return messageId;
}

function base64url(value) {
  return Buffer.from(value).toString('base64url');
}

function canonicalJson(value) {
  if (Array.isArray(value)) return '[' + value.map(canonicalJson).join(',') + ']';
  if (value && typeof value === 'object') {
    return '{' + Object.keys(value).sort().map(key => JSON.stringify(key) + ':' + canonicalJson(value[key])).join(',') + '}';
  }
  return JSON.stringify(value);
}

function validateOptions(options) {
  if (!options || !/^https:\/\//i.test(options.baseUrl ?? '')) throw new Error('baseUrl must use HTTPS');
  for (const name of ['certificatePath', 'privateKeyPath', 'certificateAuthorityPath', 'tenantId', 'terminalId']) {
    if (typeof options[name] !== 'string' || options[name].length === 0) {
      throw new Error(name + ' is required');
    }
  }
  if (!Number.isSafeInteger(options.requestTimeoutMs) || options.requestTimeoutMs < 1) {
    throw new Error('requestTimeoutMs must be a positive integer');
  }
}
