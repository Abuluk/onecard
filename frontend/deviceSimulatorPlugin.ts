import { randomUUID, X509Certificate } from 'node:crypto'
import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Plugin } from 'vite'

import { createPhase6Terminal } from '../terminals/onecard-terminal-common/tools/phase6-consumption-simulator.mjs'
import {
  createPhase6DeviceHttpTransport,
  DeviceOfflinePolicyError,
  type Phase6OfflinePolicy,
} from '../terminals/onecard-terminal-common/tools/phase6-device-http-transport.mjs'

interface SimulatorEnvironment {
  DEVICE_SIMULATOR_ENABLED?: string
  DEVICE_SIMULATOR_BASE_URL?: string
  DEVICE_SIMULATOR_CLIENT_CERT?: string
  DEVICE_SIMULATOR_CLIENT_KEY?: string
  DEVICE_SIMULATOR_ACCESS_CLIENT_CERT?: string
  DEVICE_SIMULATOR_ACCESS_CLIENT_KEY?: string
  DEVICE_SIMULATOR_SERVER_CA?: string
}

interface DeviceSimulatorRequest {
  tenantId: string
  terminalId: string
  deviceType?: string
}

interface DeviceSimulatorDebitRequest extends DeviceSimulatorRequest {
  accountId: string
  cardId: string
  amount: string
  mode?: 'ONLINE' | 'OFFLINE'
}

interface SimulatorCertificate {
  certificatePath: string
  privateKeyPath: string
  certificate: X509Certificate
}

interface DeviceSession {
  transport: Awaited<ReturnType<typeof createPhase6DeviceHttpTransport>>
  certificate: X509Certificate
  terminal?: Awaited<ReturnType<typeof createPhase6Terminal>>
  terminalAccountId?: string
  terminalCardId?: string
  ledgerPath?: string
}

const simulatorPrefix = '/__local/device-simulator'
const localOrigin = 'http://127.0.0.1:5173'
const maxBodyBytes = 32 * 1024

export function createDeviceSimulatorPlugin(environment: SimulatorEnvironment): Plugin {
  const enabled = environment.DEVICE_SIMULATOR_ENABLED === 'true'
  const baseUrl = environment.DEVICE_SIMULATOR_BASE_URL || 'https://127.0.0.1:18090'
  const consumptionCertificatePath = environment.DEVICE_SIMULATOR_CLIENT_CERT
  const consumptionPrivateKeyPath = environment.DEVICE_SIMULATOR_CLIENT_KEY
  const accessCertificatePath = environment.DEVICE_SIMULATOR_ACCESS_CLIENT_CERT
  const accessPrivateKeyPath = environment.DEVICE_SIMULATOR_ACCESS_CLIENT_KEY
  const authorityPath = environment.DEVICE_SIMULATOR_SERVER_CA
  const sessions = new Map<string, Promise<DeviceSession>>()
  const certificates = new Map<string, SimulatorCertificate>()
  let certificateError = ''
  let sequencePath = ''
  let sequenceState: Record<string, number> = {}

  if (enabled && consumptionCertificatePath && consumptionPrivateKeyPath && authorityPath
      && existsSync(consumptionCertificatePath) && existsSync(consumptionPrivateKeyPath) && existsSync(authorityPath)) {
    try {
      const consumptionCertificate = new X509Certificate(readFileSync(consumptionCertificatePath))
      certificates.set('CONSUMPTION', {
        certificatePath: consumptionCertificatePath,
        privateKeyPath: consumptionPrivateKeyPath,
        certificate: consumptionCertificate,
      })
      if (accessCertificatePath && accessPrivateKeyPath
          && existsSync(accessCertificatePath) && existsSync(accessPrivateKeyPath)) {
        certificates.set('ACCESS', {
          certificatePath: accessCertificatePath,
          privateKeyPath: accessPrivateKeyPath,
          certificate: new X509Certificate(readFileSync(accessCertificatePath)),
        })
      }
      sequencePath = join(resolve(authorityPath, '..'), 'sequence-state.json')
      if (existsSync(sequencePath)) sequenceState = JSON.parse(readFileSync(sequencePath, 'utf8'))
    } catch (error) {
      certificateError = error instanceof Error ? error.message : 'Device simulator certificate could not be loaded.'
    }
  }

  function allocateSequence(key: string): number {
    const next = (sequenceState[key] ?? 1)
    if (!Number.isSafeInteger(next) || next < 1) throw new Error('Simulator sequence state is invalid.')
    sequenceState[key] = next + 1
    const temporaryPath = sequencePath + '.tmp'
    writeFileSync(temporaryPath, JSON.stringify(sequenceState), { mode: 0o600 })
    renameSync(temporaryPath, sequencePath)
    return next
  }

  async function getSession(tenantId: string, terminalId: string, deviceType = 'CONSUMPTION'): Promise<DeviceSession> {
    const deviceCertificate = certificates.get(deviceType)
    if (!enabled || !deviceCertificate || !authorityPath) {
      throw new Error(certificateError || 'Run scripts/prepare-device-simulator.ps1 to enable the local mTLS simulator.')
    }
    validateIdentifier(tenantId, 'tenantId')
    validateIdentifier(terminalId, 'terminalId')
    const key = tenantId + ':' + terminalId
    const sessionKey = key + ':' + deviceType
    const existing = sessions.get(sessionKey)
    if (existing) return existing
    const created = createPhase6DeviceHttpTransport({
      baseUrl,
      tenantId,
      terminalId,
      certificatePath: deviceCertificate.certificatePath,
      privateKeyPath: deviceCertificate.privateKeyPath,
      certificateAuthorityPath: authorityPath,
      requestTimeoutMs: 12_000,
      initialSequence: sequenceState[key] ?? 1,
      sequenceFactory: () => allocateSequence(key),
      peekSequence: () => sequenceState[key] ?? 1,
    }).then(transport => ({ transport, certificate: deviceCertificate.certificate }))
    sessions.set(sessionKey, created)
    return created
  }

  async function handle(request: IncomingMessage, response: ServerResponse): Promise<void> {
    const origin = request.headers.origin
    if (request.headers.host !== '127.0.0.1:5173' || (origin && origin !== localOrigin)
        || (request.method !== 'GET' && origin !== localOrigin)) {
      send(response, 403, { code: 'LOCAL_ORIGIN_REQUIRED', message: 'The local simulator accepts requests from the OneCard frontend only.' })
      return
    }

    const pathname = new URL(request.url ?? '/', 'http://localhost').pathname
    if (request.method === 'GET' && pathname === '/status') {
      send(response, 200, {
        enabled,
        ready: Boolean(enabled && certificates.has('CONSUMPTION') && certificates.has('ACCESS') && authorityPath),
        consumptionCertificate: certificateDetails(certificates.get('CONSUMPTION')),
        accessCertificate: certificateDetails(certificates.get('ACCESS')),
        error: certificateError || null,
      })
      return
    }

    if (request.method === 'GET' && pathname === '/offline-policy') {
      const query = new URL(request.url ?? '/', 'http://localhost').searchParams
      const tenantId = query.get('tenantId') ?? ''
      const terminalId = query.get('terminalId') ?? ''
      const cardId = query.get('cardId') ?? ''
      validateIdentifier(tenantId, 'tenantId')
      validateIdentifier(terminalId, 'terminalId')
      validateUuid(cardId, 'cardId')
      const deviceType = query.get('deviceType') ?? 'CONSUMPTION'
      const session = await getSession(tenantId, terminalId, deviceType)
      send(response, 200, await session.transport.getOfflinePolicy(cardId))
      return
    }

    if (request.method === 'GET' && pathname === '/commands/list') {
      const query = new URL(request.url ?? '/', 'http://localhost').searchParams
      const tenantId = query.get('tenantId') ?? ''
      const terminalId = query.get('terminalId') ?? ''
      validateIdentifier(tenantId, 'tenantId')
      validateIdentifier(terminalId, 'terminalId')
      const deviceType = query.get('deviceType') ?? 'CONSUMPTION'
      const session = await getSession(tenantId, terminalId, deviceType)
      send(response, 200, await session.transport.listCommands(
        Number(query.get('afterVersion') ?? 0), Number(query.get('limit') ?? 50)))
      return
    }

    const body = await readJson(request)
    const { tenantId, terminalId, deviceType } = body as unknown as DeviceSimulatorRequest
    const session = await getSession(tenantId, terminalId, deviceType)

    if (request.method === 'POST' && pathname === '/offline-policy/cache') {
      const cacheRequest = body as unknown as DeviceSimulatorRequest & { accountId: string; cardId: string }
      validateUuid(cacheRequest.accountId, 'accountId')
      validateUuid(cacheRequest.cardId, 'cardId')
      const policy = await session.transport.getOfflinePolicy(cacheRequest.cardId)
      if (policy.accountId !== cacheRequest.accountId || policy.cardId !== cacheRequest.cardId) {
        throw new SimulatorRequestError(409, 'OFFLINE_POLICY_IDENTITY_MISMATCH',
          'The downloaded offline policy does not match the selected account and card.')
      }
      await cacheOfflinePolicy(session, cacheRequest, tenantId, terminalId, policy)
      send(response, 200, { policy, terminal: session.terminal?.snapshot() })
      return
    }

    if (request.method === 'POST' && pathname === '/activation') {
      send(response, 200, await session.transport.activate())
      return
    }
    if (request.method === 'POST' && pathname === '/heartbeat') {
      send(response, 202, await session.transport.heartbeat())
      return
    }
    if (request.method === 'POST' && pathname === '/events') {
      const event = body as unknown as DeviceSimulatorRequest & { eventType: string; payload: unknown }
      send(response, 202, await session.transport.submitDeviceEvent(event.eventType, event.payload))
      return
    }
    if (request.method === 'POST' && pathname === '/shadow') {
      const report = body as unknown as DeviceSimulatorRequest & { reportedVersion: number; reportedState: unknown }
      send(response, 200, await session.transport.reportShadow(report.reportedVersion, report.reportedState))
      return
    }
    if (request.method === 'POST' && pathname === '/commands/poll') {
      const poll = body as unknown as DeviceSimulatorRequest & { afterVersion?: number; limit?: number }
      send(response, 200, await session.transport.pollCommands(poll.afterVersion ?? 0, poll.limit ?? 50))
      return
    }
    if (request.method === 'POST' && pathname === '/transactions/status') {
      const query = body as unknown as DeviceSimulatorRequest & { messageId: string; localSeqNo: number }
      validateUuid(query.messageId, 'messageId')
      if (!Number.isSafeInteger(query.localSeqNo) || query.localSeqNo < 1) {
        throw new SimulatorRequestError(400, 'INVALID_SEQUENCE', 'localSeqNo must be a positive integer.')
      }
      send(response, 200, await session.transport.getDeviceDebitStatus(query.messageId, query.localSeqNo))
      return
    }
    if (request.method === 'POST' && pathname === '/recover') {
      const recoveryRequest = body as unknown as DeviceSimulatorRequest & { accountId: string; cardId: string }
      validateUuid(recoveryRequest.accountId, 'accountId')
      validateUuid(recoveryRequest.cardId, 'cardId')
      if (!session.terminal || session.terminalAccountId !== recoveryRequest.accountId
          || session.terminalCardId !== recoveryRequest.cardId) {
        throw new SimulatorRequestError(409, 'LOCAL_LEDGER_NOT_FOUND',
          'The local terminal ledger for this account and card is not available in this browser session.')
      }
      const recovery = await session.terminal.processBacklog()
      send(response, 200, { recovery, terminal: session.terminal.snapshot() })
      return
    }
    const acknowledgement = pathname.match(/^\/commands\/([0-9a-f-]{36})\/acknowledge$/i)
    if (request.method === 'POST' && acknowledgement) {
      const command = body as unknown as DeviceSimulatorRequest & {
        commandVersion: number
        result: 'APPLIED' | 'REJECTED'
        resultPayload?: unknown
      }
      send(response, 200, await session.transport.acknowledgeCommand({
        commandId: acknowledgement[1], commandVersion: command.commandVersion,
      }, command.result, command.resultPayload ?? { simulated: true }))
      return
    }
    if (request.method === 'POST' && pathname === '/debit') {
      await simulateDebit(session, body as unknown as DeviceSimulatorDebitRequest, tenantId, terminalId)
        .then(result => send(response, 200, result))
      return
    }

    send(response, 404, { code: 'NOT_FOUND', message: 'Local simulator route was not found.' })
  }

  return {
    name: 'onecard-local-device-simulator',
    configureServer(server) {
      const temporaryStateDirectory = sequencePath ? resolve(sequencePath, '..') : ''
      if (temporaryStateDirectory) mkdirSync(temporaryStateDirectory, { recursive: true })
      server.middlewares.use(simulatorPrefix, (request, response, next) => {
        if (!request.url || request.url === '/') return next()
        response.setHeader('Cache-Control', 'no-store')
        void handle(request, response).catch(error => {
          const policyError = error instanceof DeviceOfflinePolicyError
          const status = error instanceof SimulatorRequestError ? error.status : policyError ? 409 : 502
          send(response, status, {
            code: error instanceof SimulatorRequestError
              ? error.code
              : policyError ? error.code : 'DEVICE_SIMULATION_FAILED',
            message: error instanceof Error ? error.message : 'Device simulation failed.',
          })
        })
      })
      server.httpServer?.once('close', () => {
        for (const sessionPromise of sessions.values()) {
          void sessionPromise.then(async session => {
            await session.terminal?.close()
            session.transport.close()
            if (session.ledgerPath) rmSync(session.ledgerPath, { force: true })
          })
        }
      })
    },
  }
}

async function simulateDebit(
  session: DeviceSession,
  request: DeviceSimulatorDebitRequest,
  tenantId: string,
  terminalId: string,
) {
  validateUuid(request.accountId, 'accountId')
  validateUuid(request.cardId, 'cardId')
  const [wholeAmount, fractionalAmount = ''] = request.amount.split('.')
  if (!/^\d{1,17}(?:\.\d{1,2})?$/.test(request.amount)
      || BigInt(wholeAmount + fractionalAmount.padEnd(2, '0')) <= 0n) {
    throw new SimulatorRequestError(400, 'INVALID_AMOUNT', 'Amount must be positive with no more than two decimal places.')
  }

  const mode = request.mode ?? 'ONLINE'
  if (mode !== 'ONLINE' && mode !== 'OFFLINE') {
    throw new SimulatorRequestError(400, 'INVALID_MODE', 'mode must be ONLINE or OFFLINE.')
  }
  let terminal = session.terminal
  const sameTerminalCard = Boolean(terminal && session.terminalAccountId === request.accountId
    && session.terminalCardId === request.cardId)
  if (!sameTerminalCard && hasPendingTransactions(session)) {
    throw new SimulatorRequestError(409, 'OFFLINE_RECOVERY_REQUIRED',
      'Reconcile the pending local terminal transactions before switching the account or card.')
  }
  if (mode === 'ONLINE' && sameTerminalCard && terminal?.snapshot().mode !== 'ONLINE'
      && hasPendingTransactions(session)) {
    throw new SimulatorRequestError(409, 'OFFLINE_RECOVERY_REQUIRED',
      'Reconcile the pending local terminal transactions before starting another online debit.')
  }

  if (mode === 'OFFLINE') {
    const cachedPolicy = terminal?.snapshot().policy as Phase6OfflinePolicy | null | undefined
    if (!sameTerminalCard || !terminal || !cachedPolicy
        || cachedPolicy.accountId !== request.accountId || cachedPolicy.cardId !== request.cardId) {
      throw new SimulatorRequestError(409, 'OFFLINE_POLICY_NOT_CACHED',
        'Preload a valid offline policy while the device is online before simulating offline consumption.')
    }
  } else {
    let offlinePolicy = await readOptionalOfflinePolicy(session.transport, request.cardId)
    if (offlinePolicy && (offlinePolicy.accountId !== request.accountId || offlinePolicy.cardId !== request.cardId)) {
      offlinePolicy = null
    }
    if (!sameTerminalCard) {
      await terminal?.close()
      terminal = await createTerminalForCard(session, tenantId, terminalId,
        request.accountId, request.cardId, offlinePolicy)
    } else if (terminal) {
      if (offlinePolicy) await terminal.installPolicy(offlinePolicy)
      else await terminal.disableOfflinePolicy()
    }
  }

  if (!terminal) throw new Error('The local terminal session was lost.')

  const debit = {
    accountId: request.accountId,
    cardId: request.cardId,
    amount: request.amount,
    currency: 'CNY',
    direction: 'OUTBOUND',
    occurredAt: new Date().toISOString(),
  }
  const charge = mode === 'OFFLINE'
    ? await terminal.chargeOffline(debit)
    : await terminal.charge(debit)
  let recovery = null
  if (mode === 'ONLINE' && (charge.state === 'OFFLINE_ACCEPTED' || charge.state === 'PENDING_CONFIRMATION')) {
    recovery = await terminal.processBacklog()
  }
  return { charge, recovery, terminal: terminal.snapshot() }
}

async function cacheOfflinePolicy(
  session: DeviceSession,
  request: DeviceSimulatorRequest & { accountId: string; cardId: string },
  tenantId: string,
  terminalId: string,
  offlinePolicy: Phase6OfflinePolicy,
): Promise<void> {
  const sameTerminalCard = session.terminal && session.terminalAccountId === request.accountId
    && session.terminalCardId === request.cardId
  if (!sameTerminalCard && hasPendingTransactions(session)) {
    throw new SimulatorRequestError(409, 'OFFLINE_RECOVERY_REQUIRED',
      'Reconcile the pending local terminal transactions before switching the account or card.')
  }
  if (sameTerminalCard && session.terminal) {
    await session.terminal.installPolicy(offlinePolicy)
    return
  }
  await session.terminal?.close()
  await createTerminalForCard(session, tenantId, terminalId, request.accountId, request.cardId, offlinePolicy)
}

async function createTerminalForCard(
  session: DeviceSession,
  tenantId: string,
  terminalId: string,
  accountId: string,
  cardId: string,
  offlinePolicy: Phase6OfflinePolicy | null,
) {
  const ledgerPath = join(tmpdir(), 'onecard-device-simulator-' + randomUUID() + '.wal')
  const terminal = await createPhase6Terminal({
    storagePath: ledgerPath,
    tenantId,
    terminalId,
    accountId,
    cardId,
    responseTimeoutMs: 1_500,
    batchSize: 20,
    maxOfflineTransactions: 100,
    policy: offlinePolicy,
    transport: session.transport,
    initialSequence: session.transport.nextSequenceValue,
    sequenceFactory: session.transport.nextLocalSeqNo,
  })
  session.terminalAccountId = accountId
  session.terminalCardId = cardId
  session.ledgerPath = ledgerPath
  session.terminal = terminal
  return terminal
}

function hasPendingTransactions(session: DeviceSession): boolean {
  if (!session.terminal) return false
  const terminalStates = new Set([
    'COMPLETED', 'REJECTED', 'COMPENSATED', 'OFFLINE_REJECTED', 'ONLINE_REQUIRED', 'FROZEN_REJECTED',
  ])
  return session.terminal.snapshot().transactions.some(transaction => !terminalStates.has(String(transaction.state)))
}

async function readOptionalOfflinePolicy(
  transport: DeviceSession['transport'],
  cardId: string,
) {
  try {
    return await transport.getOfflinePolicy(cardId)
  } catch (error) {
    if (error instanceof DeviceOfflinePolicyError) return null
    throw error
  }
}

class SimulatorRequestError extends Error {
  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
  status: number
  code: string
}

function certificateDetails(certificate?: SimulatorCertificate) {
  return certificate ? {
    fingerprint: certificate.certificate.fingerprint256.replaceAll(':', '').toLowerCase(),
    serialNumber: certificate.certificate.serialNumber,
    notAfter: new Date(certificate.certificate.validTo).toISOString(),
  } : null
}

async function readJson(request: IncomingMessage): Promise<Record<string, unknown>> {
  const chunks: Buffer[] = []
  let size = 0
  for await (const chunk of request) {
    const buffer = Buffer.from(chunk)
    size += buffer.byteLength
    if (size > maxBodyBytes) throw new SimulatorRequestError(413, 'PAYLOAD_TOO_LARGE', 'Simulator request is too large.')
    chunks.push(buffer)
  }
  if (size === 0) return {}
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8'))
  } catch {
    throw new SimulatorRequestError(400, 'INVALID_JSON', 'Simulator request must contain valid JSON.')
  }
}

function validateIdentifier(value: unknown, field: string): asserts value is string {
  if (typeof value !== 'string' || !/^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$/.test(value)) {
    throw new SimulatorRequestError(400, 'INVALID_IDENTIFIER', `${field} is invalid.`)
  }
}

function validateUuid(value: string, field: string): void {
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value)) {
    throw new SimulatorRequestError(400, 'INVALID_IDENTIFIER', `${field} must be a UUID.`)
  }
}

function send(response: ServerResponse, status: number, data: unknown): void {
  response.statusCode = status
  response.setHeader('Content-Type', 'application/json; charset=utf-8')
  response.end(JSON.stringify(data))
}
