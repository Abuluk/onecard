import crypto from 'node:crypto';
import fs from 'node:fs';
import https from 'node:https';

const baseUrl = required('BASE_URL').replace(/\/$/, '');
const defaultTenantId = required('TENANT_ID');
const terminals = (process.env.TERMINAL_IDS ?? 'terminal-sim-01').split(',').map(value => value.trim()).filter(Boolean);
const terminalTenantIds = (process.env.TERMINAL_TENANT_IDS ?? terminals.map(() => defaultTenantId).join(','))
  .split(',').map(value => value.trim());
const certificateFiles = (process.env.DEVICE_CERT_FILES ?? required('DEVICE_CERT_FILE')).split(',').map(value => value.trim());
const keyFiles = (process.env.DEVICE_KEY_FILES ?? required('DEVICE_KEY_FILE')).split(',').map(value => value.trim());
const caFile = process.env.DEVICE_CA_FILE;
const delayMs = Number(process.env.SIMULATOR_DELAY_MS ?? '0');
const runDuplicates = process.env.SIMULATOR_DUPLICATES !== 'false';
const runStale = process.env.SIMULATOR_STALE !== 'false';
const eventCount = Number(process.env.SIMULATOR_EVENT_COUNT ?? '1');
const eventOnly = process.env.SIMULATOR_EVENT_ONLY === 'true';
const failSignature = process.env.SIMULATOR_INVALID_SIGNATURE === 'true';
const clockOffsetSeconds = Number(process.env.SIMULATOR_CLOCK_OFFSET_SECONDS ?? '0');
const firstBusinessSequence = Number(process.env.SIMULATOR_FIRST_BUSINESS_SEQ_NO ?? '2');

if (certificateFiles.length !== keyFiles.length || certificateFiles.length < 1) {
  throw new Error('DEVICE_CERT_FILES and DEVICE_KEY_FILES must have the same non-zero number of entries');
}
if (terminalTenantIds.length !== terminals.length || terminalTenantIds.some(value => !value)) {
  throw new Error('TERMINAL_TENANT_IDS must contain one non-empty tenant for each terminal');
}
if (terminals.length === 0) throw new Error('TERMINAL_IDS must contain at least one terminal');
if (!Number.isSafeInteger(eventCount) || eventCount < 1 || eventCount > 10000) {
  throw new Error('SIMULATOR_EVENT_COUNT must be an integer between 1 and 10000');
}
if (!Number.isSafeInteger(firstBusinessSequence) || firstBusinessSequence < 2
  || firstBusinessSequence > Number.MAX_SAFE_INTEGER - 4) {
  throw new Error('SIMULATOR_FIRST_BUSINESS_SEQ_NO must be a safe integer greater than or equal to 2');
}
if (!Number.isSafeInteger(clockOffsetSeconds) || Math.abs(clockOffsetSeconds) > 3600) {
  throw new Error('SIMULATOR_CLOCK_OFFSET_SECONDS must be a safe integer between -3600 and 3600');
}

function required(name) {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
}

function base64url(value) {
  return Buffer.from(value).toString('base64url');
}

function canonical(value) {
  if (Array.isArray(value)) return `[${value.map(canonical).join(',')}]`;
  if (value && typeof value === 'object') {
    return `{${Object.keys(value).sort().map(key => `${JSON.stringify(key)}:${canonical(value[key])}`).join(',')}}`;
  }
  return JSON.stringify(value);
}

function sha256(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

function nonce() {
  return crypto.randomBytes(16).toString('base64url');
}

function percentile(samples, fraction) {
  if (samples.length === 0) return 0;
  const sorted = [...samples].sort((left, right) => left - right);
  return sorted[Math.min(sorted.length - 1, Math.ceil(sorted.length * fraction) - 1)];
}

function messageId(terminalId, suffix) {
  return crypto.createHash('sha256').update(`${terminalId}:${suffix}:${Date.now()}:${crypto.randomUUID()}`).digest('hex')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.{12}).*$/, '$1-$2-$3-$4-$5');
}

function stableMessageId(tenantId, terminalId, suffix) {
  return crypto.createHash('sha256').update(`${tenantId}:${terminalId}:${suffix}:v1`).digest('hex')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.{12}).*$/, '$1-$2-$3-$4-$5');
}

function sign(method, path, body, tenantId, terminalId, id, seq, key, nonceValue) {
  const header = base64url(JSON.stringify({ alg: 'ES256', typ: 'JWT' }));
  const claims = {
    method,
    path,
    tenantId,
    terminalId,
    messageId: id,
    localSeqNo: seq,
    issuedAt: new Date(Date.now() + clockOffsetSeconds * 1000).toISOString(),
    nonce: nonceValue,
    bodyDigest: sha256(body)
  };
  const input = `${header}.${base64url(JSON.stringify(claims))}`;
  const signer = crypto.createSign('SHA256');
  signer.update(input);
  const signature = signer.sign({ key, dsaEncoding: 'ieee-p1363' });
  return `${input}.${signature.toString('base64url')}`;
}

function request(method, path, body, tenantId, terminalId, cert, key) {
  const url = new URL(path, baseUrl);
  const rawBody = body ?? '';
  let parsedBody = null;
  try { parsedBody = rawBody ? JSON.parse(rawBody) : null; } catch { parsedBody = null; }
  const id = parsedBody?.messageId ?? messageId(terminalId, `${method}:${path}`);
  const seq = parsedBody?.localSeqNo ?? sequenceByTerminal.get(terminalId) + 1;
  sequenceByTerminal.set(terminalId, Math.max(sequenceByTerminal.get(terminalId), seq));
  const requestNonce = nonce();
  let signature = sign(method, `${url.pathname}${url.search}`, rawBody, tenantId, terminalId, id, seq, key,
    requestNonce);
  if (failSignature) {
    const signatureParts = signature.split('.');
    const signatureValue = signatureParts[2];
    signatureParts[2] = `${signatureValue[0] === 'A' ? 'B' : 'A'}${signatureValue.slice(1)}`;
    signature = signatureParts.join('.');
  }
  const agent = new https.Agent({ cert, key, ca: caFile ? fs.readFileSync(caFile) : undefined, rejectUnauthorized: process.env.DEVICE_TLS_INSECURE !== 'true' });
  const startedAt = performance.now();
  return new Promise((resolve, reject) => {
    const req = https.request(url, {
      method,
      agent,
      headers: { 'Content-Type': 'application/json', 'X-Device-Nonce': requestNonce, 'X-Device-Signature': signature }
    }, response => {
      let data = '';
      response.setEncoding('utf8');
      response.on('data', chunk => { data += chunk; });
      response.on('end', () => resolve({ status: response.statusCode, body: data,
        elapsedMs: Number((performance.now() - startedAt).toFixed(3)) }));
    });
    req.on('error', reject);
    req.setTimeout(10_000, () => req.destroy(new Error('Device simulator request timed out')));
    if (rawBody) req.write(rawBody);
    req.end();
  });
}

const eventResults = [];
const heartbeatResults = [];
async function runTerminal(terminalId, index) {
  const tenantId = terminalTenantIds[index];
  const cert = fs.readFileSync(certificateFiles[index % certificateFiles.length]);
  const key = fs.readFileSync(keyFiles[index % keyFiles.length]);
  const activationPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/activation`;
  const heartbeatPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/heartbeat`;
  const eventPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/events`;
  const shadowReportPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/shadow/reports`;
  const commandPollPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/commands/poll`;
  const commandPollBody = canonical({ afterVersion: 0, limit: 100 });
  const activation = { messageId: stableMessageId(tenantId, terminalId, 'activation'), localSeqNo: 1 };
  const activationBody = canonical(activation);
  const heartbeat = { messageId: messageId(terminalId, 'heartbeat'), schemaVersion: 1, localSeqNo: firstBusinessSequence, protocolVersion: 'HTTP_JSON_V1', firmwareVersion: process.env.FIRMWARE_VERSION ?? 'phase5-simulator' };
  const heartbeatBody = canonical(heartbeat);
  const eventPayload = process.env.CONSUMPTION_PAYLOAD_JSON ? JSON.parse(process.env.CONSUMPTION_PAYLOAD_JSON) : { simulator: true, terminalId };
  console.log(JSON.stringify({ terminalId, activation: await request('POST', activationPath, activationBody, tenantId, terminalId, cert, key) }));
  const heartbeatResult = await request('POST', heartbeatPath, heartbeatBody, tenantId, terminalId, cert, key);
  heartbeatResults.push(heartbeatResult);
  console.log(JSON.stringify({ terminalId, heartbeat: heartbeatResult }));
  if (process.env.SIMULATOR_HEARTBEAT_ONLY === 'true') return;
  if (delayMs) await new Promise(resolve => setTimeout(resolve, delayMs));
  let eventBody;
  for (let eventIndex = 0; eventIndex < eventCount; eventIndex++) {
    const event = { messageId: messageId(terminalId, `event-${eventIndex}`), schemaVersion: 1,
      localSeqNo: firstBusinessSequence + 2 + eventIndex, payloadDigest: sha256(canonical(eventPayload)),
      issuedAt: new Date().toISOString(), occurredAt: new Date().toISOString(),
      eventType: process.env.EVENT_TYPE ?? 'CONSUMPTION', payload: eventPayload };
    eventBody = canonical(event);
    const eventResult = await request('POST', eventPath, eventBody, tenantId, terminalId, cert, key);
    eventResults.push(eventResult);
    console.log(JSON.stringify({ terminalId, event: eventResult }));
  }
  if (!eventOnly) {
    const shadowReport = { messageId: messageId(terminalId, 'shadow-report'), schemaVersion: 1,
      localSeqNo: firstBusinessSequence + 3 + eventCount, reportedVersion: 1,
      reportedState: { simulator: true, firmwareVersion: heartbeat.firmwareVersion } };
    const shadowReportBody = canonical(shadowReport);
    console.log(JSON.stringify({ terminalId, shadowReport: await request('POST', shadowReportPath,
      shadowReportBody, tenantId, terminalId, cert, key) }));
  }
  if (runDuplicates) console.log(JSON.stringify({ terminalId, duplicate: await request('POST', eventPath,
    eventBody, tenantId, terminalId, cert, key) }));
  if (runStale) {
    const delayedHeartbeat = { ...heartbeat, messageId: messageId(terminalId, 'delayed-heartbeat'),
      localSeqNo: firstBusinessSequence + 2 + eventCount };
    console.log(JSON.stringify({ terminalId, delayedHeartbeat: await request('POST', heartbeatPath,
      canonical(delayedHeartbeat), tenantId, terminalId, cert, key) }));
    const staleHeartbeat = { ...heartbeat, messageId: messageId(terminalId, 'stale-heartbeat'), localSeqNo: firstBusinessSequence + 1 };
    console.log(JSON.stringify({ terminalId, staleHeartbeat: await request('POST', heartbeatPath,
      canonical(staleHeartbeat), tenantId, terminalId, cert, key) }));
  }
  if (eventOnly) return;
  const commands = await request('POST', commandPollPath, commandPollBody, tenantId, terminalId, cert, key);
  console.log(JSON.stringify({ terminalId, commands }));
  const parsed = JSON.parse(commands.body || '{}');
  for (const command of parsed.data?.commands ?? []) {
    const ackPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/commands/${command.commandId}/acknowledgements`;
    const resultPayload = { simulator: true, applied: true };
    const ack = { commandVersion: command.commandVersion, result: 'APPLIED', resultDigest: sha256(canonical(resultPayload)), resultPayload, deviceReportedAt: new Date().toISOString() };
    console.log(JSON.stringify({ terminalId, acknowledgement: await request('POST', ackPath, canonical(ack),
      tenantId, terminalId, cert, key) }));
  }
}

const sequenceByTerminal = new Map(terminals.map(terminal => [terminal, 0]));
const runStartedAt = performance.now();
await Promise.all(terminals.map(runTerminal));
const elapsedMs = Number((performance.now() - runStartedAt).toFixed(3));
const eventLatencies = eventResults.map(result => result.elapsedMs);
const heartbeatLatencies = heartbeatResults.map(result => result.elapsedMs);
console.log(JSON.stringify({ type: 'load-summary', terminalCount: terminals.length,
  heartbeatOnly: process.env.SIMULATOR_HEARTBEAT_ONLY === 'true',
  heartbeatCount: heartbeatResults.length,
  acceptedHeartbeats: heartbeatResults.filter(result => result.status === 202).length,
  heartbeatLatencyMs: { p50: percentile(heartbeatLatencies, 0.50), p95: percentile(heartbeatLatencies, 0.95),
    p99: percentile(heartbeatLatencies, 0.99), max: heartbeatLatencies.length ? Math.max(...heartbeatLatencies) : 0 },
  eventCount: eventResults.length, acceptedEvents: eventResults.filter(result => result.status === 202).length,
  elapsedMs, eventsPerSecond: Number((eventResults.length * 1000 / elapsedMs).toFixed(2)),
  eventLatencyMs: { p50: percentile(eventLatencies, 0.50), p95: percentile(eventLatencies, 0.95),
    p99: percentile(eventLatencies, 0.99), max: eventLatencies.length ? Math.max(...eventLatencies) : 0 } }));
