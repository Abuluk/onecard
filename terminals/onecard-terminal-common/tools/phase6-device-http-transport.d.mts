import type { Phase6Terminal } from './phase6-consumption-simulator.mjs'

export class DeviceOfflinePolicyError extends Error {
  readonly code: string
}

export interface Phase6OfflinePolicy {
  version: number
  accountId: string
  cardId: string
  expiresAt: string | null
  poolLimitMinor: string
  remainingMinor: string
  maxTransactionMinor: string
  offlineAuthorization: { reservationId: string; tokenVersion: number }
  freezeEntries: unknown[]
}

export interface Phase6DeviceTransport {
  readonly nextSequenceValue: number
  nextLocalSeqNo(): number
  activate(): Promise<unknown>
  heartbeat(): Promise<unknown>
  submitDeviceEvent(eventType: string, payload: unknown): Promise<unknown>
  reportShadow(reportedVersion: number, reportedState: unknown): Promise<unknown>
  pollCommands(afterVersion?: number, limit?: number): Promise<{
    commands: Array<{
      commandId: string
      commandType: string
      commandVersion: number
      expectedShadowVersion: number | null
      expiresAt: string | null
      payloadDigest: string
      payload: unknown
    }>
    nextCommandVersion: number
    hasMore: boolean
  }>
  acknowledgeCommand(
    command: { commandId: string; commandVersion: number },
    result?: 'APPLIED' | 'REJECTED',
    resultPayload?: unknown,
  ): Promise<unknown>
  listCommands(afterVersion?: number, limit?: number): Promise<unknown>
  getDeviceDebitStatus(messageId: string, localSeqNo: number): Promise<unknown>
  getOfflinePolicy(cardId: string): Promise<Phase6OfflinePolicy>
  completeReservationReconciliation(request: {
    cardId: string
    reservationId: string
    messageId: string
    localSeqNo: number
  }): Promise<unknown>
  close(): void
}

export function createPhase6DeviceHttpTransport(options: {
  baseUrl: string
  tenantId: string
  terminalId: string
  certificatePath: string
  privateKeyPath: string
  certificateAuthorityPath: string
  requestTimeoutMs: number
  initialSequence?: number
  sequenceFactory?: () => number
  peekSequence?: () => number
}): Promise<Phase6DeviceTransport>

export function createPhase6DeviceTerminal(options: {
  storagePath: string
  baseUrl: string
  tenantId: string
  terminalId: string
  cardId: string
  certificatePath: string
  privateKeyPath: string
  certificateAuthorityPath: string
  requestTimeoutMs: number
  responseTimeoutMs: number
  batchSize: number
  maxOfflineTransactions: number
}): Promise<Phase6Terminal>

export function policyFromResponse(data: unknown): unknown
