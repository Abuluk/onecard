import { request } from './http'

export interface BalanceSummary {
  availableBalance: string
  bookBalance: string
  reservedBalance: string
  currency: string
}

export interface TransactionRecord {
  operationId: string
  occurredAt: string
  sourceType: string
  amount: string
  currency: string
  status: string
}

export interface TransactionPage {
  items: TransactionRecord[]
  page: number
  size: number
  totalElements: number
}

export interface RechargeRequest {
  operationId: string
  amount: string
  channelId: string
}

export interface RechargeOption {
  channelId: string
  provider: string
  environment: string
}

export interface RechargeOrder {
  orderId: string
  operationId: string
  amount: string
  currency: string
  channelId: string
  status: string
  channelStatus: string
  accountStatus: string
  paymentPayload: string | null
  expiresAt: string
  updatedAt: string
}

export interface NotificationPreferences {
  eventType: 'CONSUMPTION_RECEIPT' | 'RISK_REVIEW_RESULT' | 'PAYMENT_STATUS'
  channel: 'SMS' | 'PUSH' | 'TEMPLATE'
  enabled: boolean
}

export interface PaymentChannelConfiguration {
  channelId: string
  provider: 'ALIPAY' | 'WECHAT_PAY' | 'UNIONPAY'
  product: string
  environment: 'SANDBOX' | 'TEST' | 'APPROVED_DEV'
  endpointRef: string
  merchantRef: string
  callbackPath: string
  notifyUrl: string
  queryPolicy: string
  refundPolicy: string
  settlementRuleVersion: string
  approvedTestAmount: string
  enabled: boolean
  adapterAvailable: boolean
  credentialsConfigured: boolean
  revision: number
  createdBy: string | null
  updatedBy: string | null
  createTime: string | null
  updateTime: string | null
}

export interface SavePaymentChannelConfiguration {
  provider: 'ALIPAY'
  product: 'ALIPAY_PRECREATE' | 'ALIPAY_BARCODE'
  environment: 'SANDBOX'
  endpointRef: string
  merchantRef: string
  notifyUrl: string
  refundPolicy: string
  settlementRuleVersion: string
  approvedTestAmount: string
  enabled: boolean
  revision?: number
}

export type AccountStatus = 'ACTIVE' | 'FROZEN' | 'CLOSED'

export interface AdminAccount {
  accountId: string
  subjectSource: string
  subjectRef: string
  status: AccountStatus
  currency: string
  bookBalance: string
  availableBalance: string
  reservedBalance: string
  cardCount: number
  createdAt: string
}

export interface AdminAccountPage {
  items: AdminAccount[]
  page: number
  size: number
  totalElements: number
}

export interface AdminAccountSummary {
  totalAccounts: number
  activeAccounts: number
  frozenAccounts: number
  closedAccounts: number
  totalAvailableBalance: string
}

export interface AdminIdentityCapabilities {
  accountProvisioningEnabled: boolean
}

export interface AdminAccountCreateRequest {
  operationId: string
  username: string
  email: string
  subjectSource: string
  subjectRef: string
  temporaryPassword: string
}

export interface AdminAuditRecord {
  auditId: string
  operationId: string | null
  actor: string
  action: string
  entityType: string
  entityId: string
  reason: string | null
  outcome: string
  traceId: string | null
  occurredAt: string
  details?: string | null
  integrityHash?: string | null
}

export interface AdminAuditPage {
  items: AdminAuditRecord[]
  page: number
  size: number
  totalElements: number
}

export interface AdminTransaction {
  operationId: string
  accountId: string
  cardId: string
  amount: string
  currency: string
  sourceType: string
  sourceRef: string
  occurredAt: string
  status: string
}

export interface AdminTransactionPage {
  items: AdminTransaction[]
  page: number
  size: number
  totalElements: number
}

export interface AdminPaymentRefund {
  refundId: string
  paymentId: string
  accountId: string
  channelId: string
  merchantOrderNo: string
  refundRequestNo: string
  amount: string
  currency: string
  refundStatus: string
  accountStatus: string
  channelRefundNo: string | null
  failureCode: string | null
  reason: string
  createdAt: string
  updatedAt: string
}

export interface AdminPaymentRefundPage {
  items: AdminPaymentRefund[]
  page: number
  size: number
  totalElements: number
}

export interface AdminRefundablePayment {
  paymentId: string
  accountId: string
  channelId: string
  merchantOrderNo: string
  amount: string
  refundableAmount: string
  currency: string
  createdAt: string
}

export interface AdminRefundablePaymentPage {
  items: AdminRefundablePayment[]
  page: number
  size: number
  totalElements: number
}

export interface AdminPaymentSummary {
  todaySucceededPayments: number
  todaySucceededAmount: string
  refundsAwaitingConvergence: number
}

export interface AdminTransactionSummary {
  todayCompletedCount: number
  todayCompletedAmount: string
}

export interface AdminTransactionReversalRequest {
  operationId: string
  amount: string
  reason: string
}

export interface AdminCreatePaymentRefundRequest {
  paymentId: string
  refundRequestNo: string
  amount: string
  currency: 'CNY'
  reason: string
}

export interface AdminTransactionReversal {
  operationId: string
  accountId: string
  amount: string
  currency: string
  status: string
  journalId: string
}

export type DoorType = 'EGRESS_ROUTE' | 'DINING_CONSUMPTION' | 'KITCHEN' | 'STORAGE' | 'HIGH_SECURITY'

export interface DoorAsset {
  tenantId: string
  doorId: string
  deviceId: string | null
  doorType: DoorType
  securityZone: string
  status: 'DRAFT' | 'APPROVED' | 'PENDING_HARDWARE_SELECTION'
  lockType: 'POWER_FAILS_OPEN' | 'POWER_FAILS_SECURE' | null
  fireInterface: 'DRY_CONTACT' | 'FIRE_SIGNAL_INPUT' | 'NONE' | null
  antiPassback: boolean | null
  interlock: boolean | null
  highSecurity: boolean | null
  nationalCryptoCredentialRequired: boolean | null
  upsBackupSeconds: number | null
  upsBackupTestPassed: boolean | null
  approvalEvidenceReference: string | null
  controllerModel: string | null
  firmwareVersion: string | null
  protocol: string | null
  commMethod: string | null
  readerProtocol: string | null
  localCapacity: number | null
  offlineEventCapacity: number | null
  offlineCacheTtlSeconds: number | null
}

export interface DoorPolicy {
  tenantId: string
  doorType: DoorType
  securityZone: string
  policyVersion: number
  status: 'DRAFT' | 'PUBLISHED' | 'REVOKED'
  fireReview: { fireAction: string | null; powerLossBehavior: string | null; approved: boolean; evidenceReference: string | null } | null
  offlineSettings: {
    networkMode: string | null
    cacheCapacity: number | null
    cacheTtlSeconds: number | null
    revocationSlaSeconds: number | null
    maximumOfflineWindowSeconds: number | null
    expectedOfflineEvents: number | null
    offlineConsumptionCap: number | null
    approvedOfflineConsumptionCeiling: number | null
    recoveryOrder: string[] | null
    recoveryOrderApproved: boolean
    consumptionCapEvidenceReference: string | null
  } | null
  snapshotTtls: { permissionSeconds: number | null; credentialSeconds: number | null; consumptionSeconds: number | null } | null
  capacityPlan: { peakPeople: number | null; capacityFactor: number | null } | null
}

export interface DoorPolicyPage {
  items: DoorPolicy[]
  page: number
  size: number
  totalElements: number
}

export interface DoorPolicyAuditRecord {
  eventId: string
  tenantId: string
  doorType: DoorType
  securityZone: string
  eventSequence: number
  policyVersion: number
  eventType: string
  actorId: string
  occurredAt: string
  payloadHash: string
  previousHash: string | null
  eventHash: string
  eventPayload: string
}

export interface DoorPolicyAuditPage {
  items: DoorPolicyAuditRecord[]
  page: number
  size: number
  totalElements: number
}

export interface DoorAssetRequest {
  deviceId: string | null
  doorType: DoorType
  status: 'DRAFT' | 'APPROVED' | 'PENDING_HARDWARE_SELECTION'
  lockType: DoorAsset['lockType']
  fireInterface: DoorAsset['fireInterface']
  antiPassback: boolean | null
  interlock: boolean | null
  highSecurity: boolean | null
  nationalCryptoCredentialRequired: boolean | null
  upsBackupSeconds: number | null
  upsBackupTestPassed: boolean | null
  approvalEvidenceReference: string | null
  controllerModel: string | null
  firmwareVersion: string | null
  protocol: string | null
  commMethod: string | null
  readerProtocol: string | null
  localCapacity: number | null
  offlineEventCapacity: number | null
  offlineCacheTtlSeconds: number | null
}

export interface DoorPolicyRequest {
  doorType: DoorType
  securityZone: string
  fireAction: string | null
  powerLossBehavior: string | null
  fireReviewApproved: boolean
  fireEvidenceReference: string | null
  networkMode: string | null
  cacheCapacity: number | null
  cacheTtlSeconds: number | null
  revocationSlaSeconds: number | null
  maximumOfflineWindowSeconds: number | null
  expectedOfflineEvents: number | null
  offlineConsumptionCap: number | null
  approvedOfflineConsumptionCeiling: number | null
  consumptionCapEvidenceReference: string | null
  recoveryOrder: string[]
  recoveryOrderApproved: boolean
  permissionSnapshotTtlSeconds: number | null
  credentialSnapshotTtlSeconds: number | null
  consumptionSnapshotTtlSeconds: number | null
  peakPeople: number | null
  capacityFactor: number | null
}

export const portalApi = {
  getBalance: () => request<BalanceSummary>('/account/v1/me/balance'),
  getTransactions: (page = 0, size = 20) =>
    request<TransactionPage>(`/transactions/v1/me/transactions?page=${page}&size=${size}`),
  getRechargeOptions: () => request<RechargeOption[]>('/payments/v1/me/recharge-orders/options'),
  requestRecharge: (body: RechargeRequest) =>
    request<RechargeOrder>('/payments/v1/me/recharge-orders', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getRechargeOrder: (orderId: string) =>
    request<RechargeOrder>(`/payments/v1/me/recharge-orders/${encodeURIComponent(orderId)}`),
  refreshRechargeOrder: (orderId: string) =>
    request<RechargeOrder>(`/payments/v1/me/recharge-orders/${encodeURIComponent(orderId)}/refresh`, { method: 'POST' }),
  refreshRechargeQrCode: (orderId: string) =>
    request<RechargeOrder>(`/payments/v1/me/recharge-orders/${encodeURIComponent(orderId)}/qr-code`, { method: 'POST' }),
  getNotificationPreferences: () =>
    request<NotificationPreferences[]>('/notifications/v1/me/preferences'),
  saveNotificationPreference: (body: NotificationPreferences) =>
    request<NotificationPreferences>('/notifications/v1/me/preferences', {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  getPaymentChannels: () => request<PaymentChannelConfiguration[]>('/payments/v1/admin/channels'),
  savePaymentChannel: (channelId: string, body: SavePaymentChannelConfiguration) =>
    request<PaymentChannelConfiguration>(`/payments/v1/admin/channels/${encodeURIComponent(channelId)}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  getAdminAccounts: (page = 0, size = 20, search = '', status = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (status) query.set('status', status)
    return request<AdminAccountPage>(`/account/v1/admin/accounts?${query.toString()}`)
  },
  getAdminAccountSummary: () => request<AdminAccountSummary>('/account/v1/admin/summary'),
  getAdminIdentityCapabilities: () => request<AdminIdentityCapabilities>('/account/v1/admin/identity-provisioning'),
  createAdminAccount: (body: AdminAccountCreateRequest) =>
    request<AdminAccount>('/account/v1/admin/accounts', { method: 'POST', body: JSON.stringify(body) }),
  changeAdminAccountStatus: (accountId: string, operationId: string, targetStatus: AccountStatus, reason: string) =>
    request<AdminAccount>(`/account/v1/admin/accounts/${encodeURIComponent(accountId)}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ operationId, targetStatus, reason }),
    }),
  getAccountAudit: (page = 0, size = 100) =>
    request<AdminAuditPage>(`/account/v1/admin/audit-records?page=${page}&size=${size}`),
  getAdminTransactions: (page = 0, size = 20, search = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    return request<AdminTransactionPage>(`/transactions/v1/admin/transactions?${query.toString()}`)
  },
  getAdminTransactionSummary: () => request<AdminTransactionSummary>('/transactions/v1/admin/summary'),
  reverseAdminTransaction: (operationId: string, body: AdminTransactionReversalRequest) =>
    request<AdminTransactionReversal>(`/transactions/v1/admin/transactions/${encodeURIComponent(operationId)}/reversals`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getAdminPaymentRefunds: (page = 0, size = 20, status = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (status) query.set('status', status)
    return request<AdminPaymentRefundPage>(`/payments/v1/admin/refunds?${query.toString()}`)
  },
  getAdminRefundablePayments: (page = 0, size = 20, search = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    return request<AdminRefundablePaymentPage>(`/payments/v1/admin/payments?${query.toString()}`)
  },
  createAdminPaymentRefund: (body: AdminCreatePaymentRefundRequest) =>
    request<AdminPaymentRefund>('/payments/v1/admin/refunds', { method: 'POST', body: JSON.stringify(body) }),
  refreshAdminPaymentRefund: (refundId: string) =>
    request<AdminPaymentRefund>(`/payments/v1/admin/refunds/${encodeURIComponent(refundId)}/refresh`, { method: 'POST' }),
  getAdminPaymentSummary: () => request<AdminPaymentSummary>('/payments/v1/admin/summary'),
  getPaymentAudit: (page = 0, size = 100) =>
    request<AdminAuditPage>(`/payments/v1/admin/audit-records?page=${page}&size=${size}`),
  getDoorAssets: (tenantId: string) =>
    request<DoorAsset[]>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/doors`),
  getDoorPolicies: (tenantId: string, page = 0, size = 100) =>
    request<DoorPolicyPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-policies?page=${page}&size=${size}`),
  getDoorPolicyAudit: (tenantId: string, page = 0, size = 100) =>
    request<DoorPolicyAuditPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-policy-audit-records?page=${page}&size=${size}`),
  saveDoorAsset: (tenantId: string, doorId: string, securityZone: string, body: DoorAssetRequest) =>
    request<DoorAsset>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/doors/${encodeURIComponent(doorId)}?securityZone=${encodeURIComponent(securityZone)}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  createDoorPolicy: (tenantId: string, idempotencyKey: string, body: DoorPolicyRequest) =>
    request<DoorPolicy>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-policies`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(body),
    }),
  publishDoorPolicy: (tenantId: string, policy: DoorPolicy) =>
    request<DoorPolicy>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-policies/${policy.doorType}/${encodeURIComponent(policy.securityZone)}/${policy.policyVersion}/publication`, { method: 'PUT' }),
  revokeDoorPolicy: (tenantId: string, policy: DoorPolicy) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-policies/${policy.doorType}/${encodeURIComponent(policy.securityZone)}/${policy.policyVersion}/revocation`, { method: 'PUT' }),
}
