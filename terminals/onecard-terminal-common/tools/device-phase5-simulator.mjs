import crypto from 'node:crypto';
import fs from 'node:fs';
import https from 'node:https';

const baseUrl = required('BASE_URL').replace(/\/$/, '');
const tenantId = required('TENANT_ID');
const terminals = (process.env.TERMINAL_IDS ?? 'terminal-sim-01').split(',').map(value => value.trim()).filter(Boolean);
const certificateFiles = (process.env.DEVICE_CERT_FILES ?? required('DEVICE_CERT_FILE')).split(',').map(value => value.trim());
const keyFiles = (process.env.DEVICE_KEY_FILES ?? required('DEVICE_KEY_FILE')).split(',').map(value => value.trim());
const caFile = process.env.DEVICE_CA_FILE;
const delayMs = Number(process.env.SIMULATOR_DELAY_MS ?? '0');
const runDuplicates = process.env.SIMULATOR_DUPLICATES !== 'false';
const runStale = process.env.SIMULATOR_STALE !== 'false';
const failSignature = process.env.SIMULATOR_INVALID_SIGNATURE === 'true';
const clockOffsetSeconds = Number(process.env.SIMULATOR_CLOCK_OFFSET_SECONDS ?? '0');
const firstBusinessSequence = Number(process.env.SIMULATOR_FIRST_BUSINESS_SEQ_NO ?? '2');

if (certificateFiles.length !== keyFiles.length || certificateFiles.length < 1) {
  throw new Error('DEVICE_CERT_FILES and DEVICE_KEY_FILES must have the same non-zero number of entries');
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

function messageId(terminalId, suffix) {
  return crypto.createHash('sha256').update(`${terminalId}:${suffix}:${Date.now()}:${crypto.randomUUID()}`).digest('hex')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.{12}).*$/, '$1-$2-$3-$4-$5');
}

function stableMessageId(terminalId, suffix) {
  return crypto.createHash('sha256').update(`${tenantId}:${terminalId}:${suffix}:v1`).digest('hex')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.{12}).*$/, '$1-$2-$3-$4-$5');
}

function sign(method, path, body, terminalId, id, seq, key, nonceValue) {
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

function request(method, path, body, terminalId, cert, key) {
  const url = new URL(path, baseUrl);
  const rawBody = body ?? '';
  let parsedBody = null;
  try { parsedBody = rawBody ? JSON.parse(rawBody) : null; } catch { parsedBody = null; }
  const id = parsedBody?.messageId ?? messageId(terminalId, `${method}:${path}`);
  const seq = parsedBody?.localSeqNo ?? sequenceByTerminal.get(terminalId) + 1;
  sequenceByTerminal.set(terminalId, Math.max(sequenceByTerminal.get(terminalId), seq));
  const requestNonce = nonce();
  let signature = sign(method, `${url.pathname}${url.search}`, rawBody, terminalId, id, seq, key, requestNonce);
  if (failSignature) {
    const signatureParts = signature.split('.');
    const signatureValue = signatureParts[2];
    signatureParts[2] = `${signatureValue[0] === 'A' ? 'B' : 'A'}${signatureValue.slice(1)}`;
    signature = signatureParts.join('.');
  }
  const agent = new https.Agent({ cert, key, ca: caFile ? fs.readFileSync(caFile) : undefined, rejectUnauthorized: process.env.DEVICE_TLS_INSECURE !== 'true' });
  return new Promise((resolve, reject) => {
    const req = https.request(url, {
      method,
      agent,
      headers: { 'Content-Type': 'application/json', 'X-Device-Nonce': requestNonce, 'X-Device-Signature': signature }
    }, response => {
      let data = '';
      response.setEncoding('utf8');
      response.on('data', chunk => { data += chunk; });
      response.on('end', () => resolve({ status: response.statusCode, body: data }));
    });
    req.on('error', reject);
    req.setTimeout(10_000, () => req.destroy(new Error('Device simulator request timed out')));
    if (rawBody) req.write(rawBody);
    req.end();
  });
}

async function runTerminal(terminalId, index) {
  const cert = fs.readFileSync(certificateFiles[index % certificateFiles.length]);
  const key = fs.readFileSync(keyFiles[index % keyFiles.length]);
  const activationPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/activation`;
  const heartbeatPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/heartbeat`;
  const eventPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/events`;
  const shadowReportPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/shadow/reports`;
  const commandPollPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/commands/poll`;
  const commandPollBody = canonical({ afterVersion: 0, limit: 100 });
  const activation = { messageId: stableMessageId(terminalId, 'activation'), localSeqNo: 1 };
  const activationBody = canonical(activation);
  const heartbeat = { messageId: messageId(terminalId, 'heartbeat'), schemaVersion: 1, localSeqNo: firstBusinessSequence, protocolVersion: 'HTTP_JSON_V1', firmwareVersion: process.env.FIRMWARE_VERSION ?? 'phase5-simulator' };
  const heartbeatBody = canonical(heartbeat);
  const eventPayload = process.env.CONSUMPTION_PAYLOAD_JSON ? JSON.parse(process.env.CONSUMPTION_PAYLOAD_JSON) : { simulator: true, terminalId };
  const event = { messageId: messageId(terminalId, 'event'), schemaVersion: 1, localSeqNo: firstBusinessSequence + 2, payloadDigest: sha256(canonical(eventPayload)), issuedAt: new Date().toISOString(), occurredAt: new Date().toISOString(), eventType: process.env.EVENT_TYPE ?? 'CONSUMPTION', payload: eventPayload };
  const eventBody = canonical(event);
  const shadowReport = { messageId: messageId(terminalId, 'shadow-report'), schemaVersion: 1, localSeqNo: firstBusinessSequence + 4, reportedVersion: 1, reportedState: { simulator: true, firmwareVersion: heartbeat.firmwareVersion } };
  const shadowReportBody = canonical(shadowReport);
  console.log(JSON.stringify({ terminalId, activation: await request('POST', activationPath, activationBody, terminalId, cert, key) }));
  console.log(JSON.stringify({ terminalId, heartbeat: await request('POST', heartbeatPath, heartbeatBody, terminalId, cert, key) }));
  if (delayMs) await new Promise(resolve => setTimeout(resolve, delayMs));
  const eventResult = await request('POST', eventPath, eventBody, terminalId, cert, key);
  console.log(JSON.stringify({ terminalId, event: eventResult }));
  console.log(JSON.stringify({ terminalId, shadowReport: await request('POST', shadowReportPath, shadowReportBody, terminalId, cert, key) }));
  if (runDuplicates) console.log(JSON.stringify({ terminalId, duplicate: await request('POST', eventPath, eventBody, terminalId, cert, key) }));
  if (runStale) {
    const delayedHeartbeat = { ...heartbeat, messageId: messageId(terminalId, 'delayed-heartbeat'), localSeqNo: firstBusinessSequence + 3 };
    console.log(JSON.stringify({ terminalId, delayedHeartbeat: await request('POST', heartbeatPath,
      canonical(delayedHeartbeat), terminalId, cert, key) }));
    const staleHeartbeat = { ...heartbeat, messageId: messageId(terminalId, 'stale-heartbeat'), localSeqNo: firstBusinessSequence + 1 };
    console.log(JSON.stringify({ terminalId, staleHeartbeat: await request('POST', heartbeatPath,
      canonical(staleHeartbeat), terminalId, cert, key) }));
  }
  const commands = await request('POST', commandPollPath, commandPollBody, terminalId, cert, key);
  console.log(JSON.stringify({ terminalId, commands }));
  const parsed = JSON.parse(commands.body || '{}');
  for (const command of parsed.data?.commands ?? []) {
    const ackPath = `/api/device/v1/tenants/${tenantId}/devices/${terminalId}/commands/${command.commandId}/acknowledgements`;
    const resultPayload = { simulator: true, applied: true };
    const ack = { commandVersion: command.commandVersion, result: 'APPLIED', resultDigest: sha256(canonical(resultPayload)), resultPayload, deviceReportedAt: new Date().toISOString() };
    console.log(JSON.stringify({ terminalId, acknowledgement: await request('POST', ackPath, canonical(ack), terminalId, cert, key) }));
  }
}

const sequenceByTerminal = new Map(terminals.map(terminal => [terminal, 0]));
await Promise.all(terminals.map(runTerminal));
