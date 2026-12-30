export interface Phase6TerminalOptions {
  storagePath: string
  tenantId: string
  terminalId: string
  accountId?: string
  cardId?: string
  responseTimeoutMs: number
  batchSize: number
  maxOfflineTransactions: number
  policy?: unknown | null
  transport: unknown
  initialSequence?: number
  sequenceFactory?: () => number
}

export interface Phase6Terminal {
  installPolicy(policy: unknown): Promise<void>
  disableOfflinePolicy(): Promise<void>
  charge(input: {
    accountId: string
    cardId: string
    amount: string
    currency: string
    direction?: string
    occurredAt: string
    voucherClaimId?: string
  }): Promise<{ state: string; operationId?: string; localSeqNo?: number; reason?: string }>
  chargeOffline(input: {
    accountId: string
    cardId: string
    amount: string
    currency: string
    direction?: string
    occurredAt: string
  }): Promise<{ state: string; operationId?: string; localSeqNo?: number; reason?: string }>
  processBacklog(): Promise<{ state: string }>
  resumeUntilDrained(options: { pollIntervalMs: number }): Promise<{ state: string }>
  snapshot(): {
    mode: string
    policy: unknown | null
    transactions: Array<Record<string, unknown>>
    batches: Array<Record<string, unknown>>
  }
  close(): Promise<void>
}

export function createPhase6Terminal(options: Phase6TerminalOptions): Promise<Phase6Terminal>

export class Phase6TransportError extends Error {
  constructor(message: string, options?: ErrorOptions)
}
