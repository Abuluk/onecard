import { createHash, randomBytes, sign as cryptoSign, randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import https from 'node:https';
import { createPhase6Terminal, Phase6TransportError } from './phase6-consumption-simulator.mjs';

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
    async getOfflinePolicy(cardId) {
      const path = devicePath(identity) + '/cards/' + encodeURIComponent(cardId) + '/offline-policy';
      const response = await sendSigned(identity, 'GET', path, '', randomUUID(), 1);
      const body = requireSuccess(response, 'Offline policy could not be read');
      return policyFromResponse(body.data);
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
    const policy = await transport.getOfflinePolicy(options.cardId);
    const terminal = await createPhase6Terminal({ ...options, policy, transport });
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
  if (!data || !Number.isSafeInteger(data.policyVersion) || !data.reservationId
      || !Number.isSafeInteger(data.tokenVersion)) {
    throw new Error('Device policy response is incomplete');
  }
  return {
    version: data.policyVersion,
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
  return {
    accountId: transaction.accountId,
    cardId: transaction.cardId,
    amount: transaction.amount,
    currency: transaction.currency,
    sourceRef: transaction.sourceRef,
    mode,
    reservationId: transaction.offlineAuthorization.reservationId,
    tokenVersion: transaction.offlineAuthorization.tokenVersion
  };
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
