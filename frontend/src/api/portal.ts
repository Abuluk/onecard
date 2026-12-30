import { request } from './http'

import type { ApprovalRequest, VoucherCampaign } from '@/data/vouchers'

export interface BalanceSummary {
  availableBalance: string
  bookBalance: string
  reservedBalance: string
  currency: string
}

export interface AccountClosureState {
  status: AccountStatus
  cardCount: number
}

export interface AccountClosurePreview {
  currency: string
  bookBalance: string
  reservedBalance: string
  traceableRecharge: string
  subsidyBalance: string
  manualReview: string
  unclassifiedBalance: string
  crossOrderRefund: string
  traceComplete: boolean
  rechargeSources: { paymentId: string; originalAmount: string; spentAmount: string; refundFundingAmount: string; remainingAmount: string }[]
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

export type SelfServiceRequestType =
  | 'CARD_ACTIVATION'
  | 'CARD_CORRECTION'
  | 'SPENDING_LIMIT'
  | 'TRADE_PASSWORD_CHANGE'
  | 'CARD_PICKUP'

export interface SelfServiceRequest {
  requestId: string
  requestType: SelfServiceRequestType
  detail: string
  status: string
  pickupLocation: string | null
  pickupDate: string | null
  resultNote?: string | null
  fulfilledCardId?: string | null
  createdAt: string
}

export interface AdminSelfServiceRequest {
  accountId: string
  request: SelfServiceRequest
}

export type SelfServiceHandlingAction = 'VERIFY_AT_COUNTER' | 'RECORD_VERIFICATION' | 'REJECT' | 'ISSUE_PICKUP_CARD'

export interface CreateSelfServiceRequest {
  operationId: string
  requestType: SelfServiceRequestType
  detail: string
  pickupLocation?: string
  pickupDate?: string
}

export interface VoucherCampaignPage {
  items: VoucherCampaign[]
  page: number
  size: number
  totalElements: number
}

export interface VoucherApprovalPage {
  items: ApprovalRequest[]
  page: number
  size: number
  totalElements: number
}

export interface CreateVoucherCampaign {
  operationId: string
  name: string
  type: string
  value: string
  threshold: string | null
  quantity: number
  audience: string
  scene: string
  validUntil: string
  approvalDepartment: string | null
  scopeType: 'ALL' | 'SUBJECT_SOURCE' | 'ACCOUNT_IDS'
  subjectSource?: string
  accountIds: string[]
}

export interface VoucherClaim {
  claimId: string
  campaignId: string
  campaignName: string
  type: string
  faceValue: string
  scene: string
  remainingAmount: string
  remainingUses: number
  expires: string
  status: string
  claimedAt: string
}

export interface VoucherClaimPage {
  items: VoucherClaim[]
  page: number
  size: number
  totalElements: number
}

export interface VoucherRedemption {
  redemptionId: string
  operationId: string
  claimId: string
  campaignId: string
  campaignName: string
  accountId: string
  tenantId: string
  terminalId: string
  purchaseAmount: string
  voucherAmount: string
  accountAmount: string
  currency: string
  status: string
  redeemedAt: string | null
}

export interface VoucherRedemptionPage {
  items: VoucherRedemption[]
  page: number
  size: number
  totalElements: number
}

export interface ReconciliationReportBatch {
  importId: string
  channelId: string
  batchId: string
  status: string
  registeredAt: string
  businessDay: string
  sourceRangeFrom: string | null
  sourceRangeTo: string | null
  sourceRowCount: number
  matchedCount: number
  billDifferenceCount: number
  sourceDifferenceCount: number
  differenceCategories: { recordType: string; differenceCode: string; count: number }[]
}

export interface ReconciliationReportPage {
  items: ReconciliationReportBatch[]
  registeredAtCutoff: string
  nextCreatedAt: string | null
  nextImportId: string | null
  hasMore: boolean
}

export interface ReconciliationDifference {
  differenceId: string
  recordType: string
  operationId: string | null
  sourceRowNumber: number | null
  businessType: string | null
  merchantOrderNo: string | null
  providerTradeNo: string | null
  refundRequestNo: string | null
  providerAmount: string | number | null
  serviceFee: string | number | null
  paymentId: string | null
  refundId: string | null
  accountId: string | null
  sourceJournalId: string | null
  accountJournalId: string | null
  sourceAmount: string | number | null
  accountAmount: string | number | null
  currency: string | null
  differenceCode: string | null
  tenantId: string | null
  terminalId: string | null
  localSequence: number | null
  messageId: string | null
}

export interface ReconciliationDifferencePage {
  items: ReconciliationDifference[]
  nextDifferenceId: string | null
  nextRecordType: string | null
  hasMore: boolean
}

export interface ReconciliationDifferenceReview {
  reviewId: string
  importId: string
  differenceId: string
  recordType: string
  reviewRound: number
  disposition: 'ACCEPT_DIFFERENCE' | 'FOLLOW_UP'
  status: 'PENDING_APPROVAL' | 'APPROVED' | 'DECLINED'
  reviewerSubject: string
  reviewerComment: string
  approverSubject: string | null
  approverComment: string | null
  createdAt: string
  updatedAt: string
}

export interface ClearingMerchant {
  merchantId: string
  name: string
  category: string
  area: string
  status: 'ACTIVE' | 'PAUSED'
  windowCount: number
  createdAt: string
  updatedAt: string
}

export interface ClearingMerchantPage {
  items: ClearingMerchant[]
  page: number
  size: number
  totalElements: number
}

export interface ClearingMerchantTerminal {
  tenantId: string
  terminalId: string
  merchantId: string
  windowName: string
  status: 'ACTIVE' | 'PAUSED'
  updatedAt: string
}

export interface VoucherSettlementBatch {
  batchId: string
  operationId: string
  businessDay: string
  revision: number
  supersedesBatchId: string | null
  snapshotAt: string
  sourceCount: number
  sourceSha256: string
  merchantCount: number
  totalPurchaseAmount: string
  totalVoucherAmount: string
  totalAccountAmount: string
  totalPaidAmount: string
  status: string
  createdBy: string
  recheckReason: string | null
  createdAt: string
}

export interface VoucherSettlementBatchPage {
  items: VoucherSettlementBatch[]
  page: number
  size: number
  totalElements: number
}

export interface VoucherSettlementItem {
  itemId: string
  originItemId: string
  batchId: string
  merchantId: string
  merchantName: string
  tenantId: string
  terminalId: string
  windowName: string
  redemptionCount: number
  purchaseAmount: string
  voucherAmount: string
  accountAmount: string
  paidAmount: string
  outstandingAmount: string
  status: string
}

export interface VoucherSettlementItemPage {
  items: VoucherSettlementItem[]
  page: number
  size: number
  totalElements: number
}

export interface VoucherSettlementPayment {
  paymentId: string
  operationId: string
  batchId: string
  originItemId: string
  amount: string
  paymentReference: string
  paidBy: string
  paidAt: string
  comment: string
}

export interface ClearingAdminAuditRecord {
  auditId: string
  operationId: string
  actorSubject: string
  action: string
  entityType: string
  entityId: string
  reason: string
  outcome: string
  approverSubject: string | null
  approverComment: string | null
  occurredAt: string
}

export interface ClearingAdminAuditPage {
  items: ClearingAdminAuditRecord[]
  page: number
  size: number
  totalElements: number
}

export interface CreateClearingMerchant {
  operationId: string
  merchantId: string
  name: string
  category: string
  area: string
  tenantId: string
  terminalId: string
  windowName: string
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

export interface RechargeOrderPage {
  items: RechargeOrder[]
  page: number
  size: number
  totalElements: number
}

export interface NotificationPreferences {
  eventType: 'CONSUMPTION_RECEIPT' | 'RISK_REVIEW_RESULT' | 'PAYMENT_STATUS'
  channel: 'SMS' | 'PUSH' | 'TEMPLATE'
  enabled: boolean
}

export interface MyCard {
  cardId: string
  issuer: string
  status: 'ACTIVE' | 'LOST' | 'FROZEN' | 'CANCELLED'
}

export interface ChangeMyCardStatus {
  operationId: string
  targetStatus: 'ACTIVE' | 'LOST'
  reason: string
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

export interface AdminCard {
  cardId: string
  issuer: string
  status: string
}

export interface AdminReservation {
  reservationId: string
  accountId: string
  cardId: string
  terminalId: string
  amount: string
  remainingAmount: string
  status: string
  tokenVersion: number
  expiresAt: string | null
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

export interface SubsidyScope {
  subjectSource: string
  activeAccounts: number
}

export type SubsidyScopeType = 'SUBJECT_SOURCE' | 'ACCOUNT_IDS'

export interface CreateSubsidyBatch {
  operationId: string
  name: string
  department: string
  scopeType: SubsidyScopeType
  subjectSource?: string
  accountIds: string[]
  amountPerRecipient: string
  reason: string
}

export interface SubsidyBatch {
  batchId: string
  name: string
  department: string
  scopeType: SubsidyScopeType
  scopeValue: string
  amountPerRecipient: string
  recipientCount: number
  totalAmount: string
  approvedCount: number
  issuedCount: number
  status: string
  createdBy: string
  createdAt: string
  updatedAt: string
}

export interface SubsidyBatchPage {
  items: SubsidyBatch[]
  page: number
  size: number
  totalElements: number
}

export interface SubsidyRecipient {
  accountId: string
  amount: string
  status: string
  operationId: string
  journalId: string | null
  updatedAt: string
}

export interface SubsidyRecipientPage {
  items: SubsidyRecipient[]
  page: number
  size: number
  totalElements: number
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

export interface AdminRechargeOrder {
  paymentId: string
  accountId: string
  merchantOrderNo: string
  channelId: string
  amount: string
  currency: string
  platformStatus: string
  accountStatus: string
  createdAt: string
}

export interface OwnRechargeRefund {
  refundId: string
  paymentId: string
  merchantOrderNo: string
  channelId: string
  amount: string
  currency: string
  refundStatus: string
  accountStatus: string
  createdAt: string
  updatedAt: string
}

interface PaymentRecordPage<T> {
  items: T[]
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

export interface AdminClosureRefundQuote {
  paymentId: string
  merchantOrderNo: string
  channelId: string
  originalAmount: string
  unusedAmount: string
  channelRemainingAmount: string
  refundableAmount: string
  currency: 'CNY'
  unavailableReason: string | null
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
  status: 'DRAFT' | 'APPROVED' | 'PENDING_HARDWARE_SELECTION' | 'RETIRED'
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

export interface DoorAssetPage { items: DoorAsset[]; page: number; size: number; totalElements: number }

export interface DoorGroup {
  groupId: string
  tenantId: string
  name: string
  building: string
  policyRef: string
  accessHours: string
  status: 'ACTIVE' | 'INACTIVE' | 'RETIRED'
  doorCount: number
  memberCount: number
  doorIds: string[]
  memberIds: string[]
}

export interface DoorGroupPage { items: DoorGroup[]; page: number; size: number; totalElements: number }

export interface AccessPerson {
  personId: string
  sourceSystem: string
  displayName: string
  departmentCode: string | null
  personnelType: string
  employmentStatus: string
  status: 'ACTIVE' | 'INACTIVE' | 'RETIRED'
  cardCount: number
  activeCardCount: number
}

export interface AccessPersonPage { items: AccessPerson[]; page: number; size: number; totalElements: number }

export interface AccessCard {
  cardId: string
  personId: string
  maskedNumber: string
  issuer: string
  status: 'ACTIVE' | 'LOST' | 'RETIRED'
  validFrom: string
  validUntil: string | null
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
  status: 'DRAFT' | 'APPROVED' | 'PENDING_HARDWARE_SELECTION' | 'RETIRED'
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

export type DeviceType = 'CONSUMPTION' | 'ACCESS' | 'VERIFICATION'
export type DeviceProtocol = 'HTTP_JSON' | 'VENDOR_GATEWAY'
export type DeviceStatus = 'REGISTERED' | 'ACTIVE' | 'SUSPENDED' | 'REVOKED'
export type DeviceManagementReason = 'MAINTENANCE' | 'SECURITY_CONCERN' | 'DEVICE_REPORTED_LOST' | 'DECOMMISSIONED' | 'OTHER'

export interface DeviceManagement {
  tenantId: string
  terminalId: string
  deviceType: DeviceType
  protocol: DeviceProtocol
  certificateFingerprint: string
  status: DeviceStatus
  registeredAt: string
  updatedAt: string
}

export interface DeviceRegistryPage { items: DeviceManagement[]; page: number; size: number; totalElements: number }

export interface AccessSecurityAuditEvent {
  eventId: string
  sourceId: string
  actorId: string
  eventType: string
  outcome: string
  doorId: string | null
  scopeRef: string | null
  subjectRef: string | null
  snapshotVersion: number | null
  reasonCode: string | null
  credentialRef: string | null
  usedAt: string | null
  occurredAt: string
  receivedAt: string
}

export interface AccessSecurityAuditPage {
  total: number
  page: number
  size: number
  events: AccessSecurityAuditEvent[]
}

export interface AccessOverview {
  occurredFrom: string
  occurredTo: string
  totalDoors: number
  activeDoors: number
  retiredDoors: number
  acceptedEvents: number
  deniedEvents: number
}

export interface DeviceConnection {
  tenantId: string
  terminalId: string
  deviceStatus: DeviceStatus
  connectionStatus: 'UNKNOWN' | 'ONLINE' | 'OFFLINE'
  protocolVersion: string | null
  firmwareVersion: string | null
  lastLocalSeqNo: number
  lastHeartbeatAt: string | null
  checkedAt: string
}

export interface DeviceShadow {
  tenantId: string
  terminalId: string
  desiredVersion: number
  desiredState: Record<string, unknown> | null
  desiredDigest: string | null
  desiredUpdatedAt: string | null
  reportedVersion: number
  reportedState: Record<string, unknown> | null
  reportedDigest: string | null
  reportedUpdatedAt: string | null
}

export interface DeviceCommand {
  commandId: string
  tenantId: string
  terminalId: string
  commandType: string
  commandVersion: number
  expectedShadowVersion: number | null
  expiresAt: string
  payloadDigest: string
  status: string
  createdAt: string
  updatedAt: string
}

export interface DeviceCommandStatus {
  commandId: string
  tenantId: string
  terminalId: string
  commandType: string
  commandVersion: number
  status: string
  deliveryAttempts: number
  expiresAt: string
  updatedAt: string
}

export interface DeviceCommandDelivery {
  attemptNumber: number
  deliveryStatus: string
  leaseUntil: string | null
  responseDigest: string | null
  failureType: string | null
  createdAt: string
  updatedAt: string
}

export interface DeviceAuditEvent {
  auditEventId: string
  tenantId: string
  terminalId: string
  actorClientId: string | null
  action: string
  outcome: string
  traceId: string | null
  referenceType: string | null
  referenceId: string | null
  reasonCode: string | null
  localSeqNo: number | null
  createdAt: string
}

export interface DeviceAuditPage {
  items: DeviceAuditEvent[]
  page: number
  size: number
  total: number
}

export interface RegisterDeviceRequest {
  terminalId: string
  deviceType: DeviceType
  protocol: DeviceProtocol
  certificateFingerprint: string
  certificateSerialNumber: string
  certificateNotAfter: string
}

export interface DeviceOfflinePolicyRequest {
  accountId: string
  reservationId: string
  policyVersion: number
  maxTransactionAmount: string
  freezeEntries: Record<string, unknown>[]
}

export interface DeviceOfflinePolicyConfiguration {
  accountId: string
  cardId: string
  reservationId: string
  policyVersion: number
  reservationStatus: string
  remainingAmount: string
}

export interface DeviceCapabilityRequest {
  controllerModel: string
  firmwareVersion: string
  protocol: string
  commMethod: string
  readerProtocol: string
  localCapacity: number
  offlineEventCapacity: number
  maxOfflineCacheTtlSeconds: number
  supportedPowerLossModes: ('POWER_FAILS_OPEN' | 'POWER_FAILS_SECURE')[]
  supportedFireInterfaces: ('DRY_CONTACT' | 'FIRE_SIGNAL_INPUT' | 'NONE')[]
  masterSlaveGroupId: string | null
  controllerLinkProtection: string
  osdpSecureChannelCipher: string
  capabilityEvidenceReference: string
  verificationProfileReference: string
  osdpSecureChannelSupported: boolean
  osdpSecureChannelEnforced: boolean
  controllerLinkProtectionVerified: boolean
  firmwareAttested: boolean
  firmwareConsistentAcrossMasterSlave: boolean
  deviceWhiteListed: boolean
  nationalCryptoCredentialChainVerified: boolean
  verified: boolean
}

export interface AccessSnapshotDelivery {
  deliveryId: string
  doorId: string
  snapshotId: string
  snapshotVersion: number
  snapshotDigest: string
  status: string
  deviceCommandId: string | null
  deviceCommandVersion: number | null
  deliveryAttempts: number
  expiresAt: string
  updatedAt: string
  lastErrorCode: string | null
}

export interface SpendingLimits {
  versionId: number
  businessDate: string
  accountSingle: string
  accountDaily: string
  cardSingle: string
  cardDaily: string
  usedToday: string
  reservedToday: string
  remainingToday: string
}

export interface RiskPolicyDraft {
  accountSingle: string
  accountDaily: string
  accountCount: number
  cardSingle: string
  cardDaily: string
  cardCount: number
  reason: string
}

export interface RiskPolicy extends RiskPolicyDraft {
  versionId: number
  active: boolean
  createdAt: string
}

export interface RiskBlacklistEntry {
  entryId: string
  subjectType: 'ACCOUNT' | 'CARD'
  subjectId: string
  status: 'ACTIVE' | 'SCHEDULED' | 'EXPIRED' | 'REVOKED'
  activeFrom: string
  activeUntil: string | null
  reason: string
}

interface RiskPage<T> {
  items: T[]
  page: number
  size: number
  totalElements: number
}

export interface ConsumptionDiscount {
  id: string
  name: string
  payPercent: string | null
  reductionAmount: string | null
  minimumSpend: string | null
  windowDays: number | null
  exclusive: boolean
  startsAt: string
  endsAt: string | null
  status: 'ACTIVE' | 'SCHEDULED' | 'ENDED' | 'RETIRED'
  canEnable: boolean
}

export const portalApi = {
  getAdminClosureRefundQuote: (paymentId: string) =>
    request<AdminClosureRefundQuote>(`/payments/v1/admin/closure-refunds/${encodeURIComponent(paymentId)}/quote`),
  createAdminClosureRefund: (body: AdminCreatePaymentRefundRequest) =>
    request<AdminPaymentRefund>('/payments/v1/admin/closure-refunds', { method: 'POST', body: JSON.stringify(body) }),
  getMyAccountClosureState: () => request<AccountClosureState>('/account/v1/me/closure'),
  closeMyAccount: (operationId: string, reason: string) =>
    request<AccountClosureState>('/account/v1/me/closure', {
      method: 'POST', body: JSON.stringify({ operationId, reason }),
    }),
  getAccountClosurePreview: (accountId?: string) => request<AccountClosurePreview>(accountId
    ? `/account/v1/admin/accounts/${encodeURIComponent(accountId)}/closure-preview`
    : '/account/v1/me/closure-preview'),
  getConsumptionDiscounts: (page: number, size: number) =>
    request<RiskPage<ConsumptionDiscount>>(`/transactions/v1/admin/discounts?page=${page}&size=${size}`),
  saveConsumptionDiscount: (body: Omit<ConsumptionDiscount, 'id' | 'status' | 'canEnable'> & { operationId: string }) =>
    request<ConsumptionDiscount>('/transactions/v1/admin/discounts/drafts', { method: 'POST', body: JSON.stringify(body) }),
  changeConsumptionDiscountStatus: (id: string, operationId: string, enabled: boolean) =>
    request<ConsumptionDiscount>(`/transactions/v1/admin/discounts/${encodeURIComponent(id)}/status`, {
      method: 'PATCH', body: JSON.stringify({ operationId, enabled }),
    }),
  getSpendingLimits: () => request<SpendingLimits | null>('/risk/v1/me/limits'),
  getRiskPolicies: (page = 0, size = 8) =>
    request<RiskPage<RiskPolicy>>(`/risk/v1/admin/rules?page=${page}&size=${size}`),
  saveRiskPolicy: (operationId: string, body: RiskPolicyDraft) =>
    request<RiskPolicy>('/risk/v1/admin/rules/drafts', { method: 'POST', headers: { 'Idempotency-Key': operationId }, body: JSON.stringify(body) }),
  activateRiskPolicy: (versionId: number, operationId: string, reason: string) =>
    request<RiskPolicy>(`/risk/v1/admin/rules/${versionId}/activate`, { method: 'POST', headers: { 'Idempotency-Key': operationId }, body: JSON.stringify({ reason }) }),
  getRiskBlacklist: (page = 0, size = 8) =>
    request<RiskPage<RiskBlacklistEntry>>(`/risk/v1/admin/blacklist?page=${page}&size=${size}`),
  addRiskBlacklistEntry: (operationId: string, body: Pick<RiskBlacklistEntry, 'subjectType' | 'subjectId' | 'activeFrom' | 'activeUntil' | 'reason'>) =>
    request<RiskBlacklistEntry>('/risk/v1/admin/blacklist', { method: 'POST', headers: { 'Idempotency-Key': operationId }, body: JSON.stringify(body) }),
  revokeRiskBlacklistEntry: (entryId: string, operationId: string, reason: string) =>
    request<void>(`/risk/v1/admin/blacklist/${encodeURIComponent(entryId)}/revoke`, { method: 'POST', headers: { 'Idempotency-Key': operationId }, body: JSON.stringify({ reason }) }),
  getBalance: () => request<BalanceSummary>('/account/v1/me/balance'),
  getMyCards: () => request<MyCard[]>('/account/v1/me/cards'),
  changeMyCardStatus: (cardId: string, body: ChangeMyCardStatus) =>
    request<MyCard>(`/account/v1/me/cards/${encodeURIComponent(cardId)}/status`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  getAdminSelfServiceRequests: (page: number, size: number, status: string, requestId: string) => {
    const query = new URLSearchParams({ page: String(page), size: String(size) })
    if (status) query.set('status', status)
    if (requestId) query.set('requestId', requestId)
    return request<{ items: AdminSelfServiceRequest[]; totalElements: number }>(`/account/v1/admin/service-requests?${query}`)
  },
  getAdminSelfServiceHistory: (id: string) => request<{
    action: SelfServiceHandlingAction; actor: string; note: string; createdAt: string
  }[]>(`/account/v1/admin/service-requests/${encodeURIComponent(id)}/actions`),
  handleAdminSelfServiceRequest: (id: string, body: {
    operationId: string; action: SelfServiceHandlingAction; note: string; issuer?: string; opaqueToken?: string
  }) => request<AdminSelfServiceRequest>(`/account/v1/admin/service-requests/${encodeURIComponent(id)}/actions`, {
    method: 'POST', body: JSON.stringify(body),
  }),
  getSelfServiceRequests: () => request<SelfServiceRequest[]>('/account/v1/me/service-requests'),
  createSelfServiceRequest: (body: CreateSelfServiceRequest) =>
    request<SelfServiceRequest>('/account/v1/me/service-requests', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getTransactions: (page = 0, size = 20) =>
    request<TransactionPage>(`/transactions/v1/me/transactions?page=${page}&size=${size}`),
  getOwnRechargeRefunds: (page: number, size: number) =>
    request<PaymentRecordPage<OwnRechargeRefund>>(`/payments/v1/me/recharge-orders/refunds?page=${page}&size=${size}`),
  getAdminRechargeOrders: (page: number, size: number, status: string, accountId: string) => {
    const query = new URLSearchParams({ page: String(page), size: String(size) })
    if (status) query.set('status', status)
    if (accountId) query.set('accountId', accountId)
    return request<PaymentRecordPage<AdminRechargeOrder>>(`/payments/v1/admin/recharge-orders?${query}`)
  },
  getRechargeOptions: () => request<RechargeOption[]>('/payments/v1/me/recharge-orders/options'),
  getRechargeOrders: (page = 0, size = 20) =>
    request<RechargeOrderPage>(`/payments/v1/me/recharge-orders?page=${page}&size=${size}`),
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
  getAdminAccount: (accountId: string) =>
    request<AdminAccount>(`/account/v1/admin/accounts/${encodeURIComponent(accountId)}`),
  getSubsidyScopes: () => request<SubsidyScope[]>('/account/v1/admin/subsidies/scopes'),
  getSubsidyBatches: (page = 0, size = 20, search = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    return request<SubsidyBatchPage>(`/account/v1/admin/subsidies?${query.toString()}`)
  },
  createSubsidyBatch: (body: CreateSubsidyBatch) =>
    request<SubsidyBatch>('/account/v1/admin/subsidies', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  decideSubsidyBatch: (batchId: string, body: {
    operationId: string
    decision: 'APPROVE' | 'REJECT'
    comment: string
  }) => request<SubsidyBatch>(`/account/v1/admin/subsidies/${encodeURIComponent(batchId)}/approvals`, {
    method: 'POST',
    body: JSON.stringify(body),
  }),
  getSubsidyRecipients: (batchId: string, page = 0, size = 20) =>
    request<SubsidyRecipientPage>(`/account/v1/admin/subsidies/${encodeURIComponent(batchId)}/recipients?page=${page}&size=${size}`),
  disburseSubsidyRecipient: (batchId: string, accountId: string) =>
    request<SubsidyRecipient>(`/account/v1/admin/subsidies/${encodeURIComponent(batchId)}/recipients/${encodeURIComponent(accountId)}/disbursements`, {
      method: 'POST',
    }),
  getVoucherCampaigns: (page = 0, size = 100, search = '', status = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (status) query.set('status', status)
    return request<VoucherCampaignPage>(`/transactions/v1/admin/vouchers/campaigns?${query}`)
  },
  createVoucherCampaign: (body: CreateVoucherCampaign) =>
    request<VoucherCampaign>('/transactions/v1/admin/vouchers/campaigns', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getVoucherRedemptions: (page = 0, size = 20) =>
    request<VoucherRedemptionPage>(`/transactions/v1/admin/vouchers/redemptions?page=${page}&size=${size}`),
  getClaimableVouchers: (page = 0, size = 20) =>
    request<VoucherCampaignPage>(`/transactions/v1/me/vouchers/campaigns?page=${page}&size=${size}`),
  getMyVoucherClaims: (page = 0, size = 20) =>
    request<VoucherClaimPage>(`/transactions/v1/me/vouchers?page=${page}&size=${size}`),
  getMyVoucherRedemptions: (page = 0, size = 20) =>
    request<VoucherRedemptionPage>(`/transactions/v1/me/vouchers/redemptions?page=${page}&size=${size}`),
  claimVoucher: (campaignId: string, operationId: string) =>
    request<VoucherClaim>(`/transactions/v1/me/vouchers/campaigns/${encodeURIComponent(campaignId)}/claims`, {
      method: 'POST',
      body: JSON.stringify({ operationId }),
    }),
  updateVoucherCampaignStatus: (campaignId: string, status: 'ACTIVE' | 'PAUSED') =>
    request<VoucherCampaign>(`/transactions/v1/admin/vouchers/campaigns/${encodeURIComponent(campaignId)}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    }),
  getVoucherApprovals: (page = 0, size = 100) =>
    request<VoucherApprovalPage>(`/transactions/v1/admin/vouchers/approvals?page=${page}&size=${size}`),
  decideVoucherApproval: (approvalId: string, approved: boolean) =>
    request<void>(`/transactions/v1/admin/vouchers/approvals/${encodeURIComponent(approvalId)}/decisions`, {
      method: 'POST',
      body: JSON.stringify({ operationId: crypto.randomUUID(), approved }),
    }),
  getAdminReconciliationBatches: (query: {
    limit?: number
    registeredAtCutoff?: string
    afterCreatedAt?: string
    afterImportId?: string
  } = {}) => {
    const parameters = new URLSearchParams({ limit: `${query.limit ?? 100}` })
    if (query.registeredAtCutoff) parameters.set('registeredAtCutoff', query.registeredAtCutoff)
    if (query.afterCreatedAt) parameters.set('afterCreatedAt', query.afterCreatedAt)
    if (query.afterImportId) parameters.set('afterImportId', query.afterImportId)
    return request<ReconciliationReportPage>(`/clearing/v1/admin/reconciliation-batches?${parameters}`)
  },
  getAdminReconciliationDifferences: (importId: string, cursor?: { id: string; recordType: string }) => {
    const query = new URLSearchParams({ limit: '100' })
    if (cursor) {
      query.set('afterDifferenceId', cursor.id)
      query.set('afterRecordType', cursor.recordType)
    }
    return request<ReconciliationDifferencePage>(`/clearing/v1/admin/reconciliation-batches/${encodeURIComponent(importId)}/differences?${query.toString()}`)
  },
  getAdminReconciliationDifferenceReview: (importId: string, differenceId: string, recordType: string) =>
    request<ReconciliationDifferenceReview | null>(`/clearing/v1/admin/reconciliation-batches/${encodeURIComponent(importId)}/differences/${encodeURIComponent(differenceId)}/review?recordType=${encodeURIComponent(recordType)}`),
  reviewAdminReconciliationDifference: (importId: string, differenceId: string, recordType: string, body: {
    disposition: 'ACCEPT_DIFFERENCE' | 'FOLLOW_UP'
    comment: string
  }) => request<ReconciliationDifferenceReview>(`/clearing/v1/admin/reconciliation-batches/${encodeURIComponent(importId)}/differences/${encodeURIComponent(differenceId)}/review?recordType=${encodeURIComponent(recordType)}`, {
    method: 'POST',
    body: JSON.stringify(body),
  }),
  decideAdminReconciliationDifference: (importId: string, differenceId: string, recordType: string, body: {
    decision: 'APPROVE' | 'REJECT'
    comment: string
  }) => request<ReconciliationDifferenceReview>(`/clearing/v1/admin/reconciliation-batches/${encodeURIComponent(importId)}/differences/${encodeURIComponent(differenceId)}/approval?recordType=${encodeURIComponent(recordType)}`, {
    method: 'POST',
    body: JSON.stringify(body),
  }),
  getClearingMerchants: (page = 0, size = 100, search = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    return request<ClearingMerchantPage>(`/clearing/v1/admin/merchants?${query.toString()}`)
  },
  createClearingMerchant: (body: CreateClearingMerchant) =>
    request<ClearingMerchant>('/clearing/v1/admin/merchants', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getClearingMerchantTerminals: (merchantId: string) =>
    request<ClearingMerchantTerminal[]>(`/clearing/v1/admin/merchants/${encodeURIComponent(merchantId)}/terminals`),
  saveClearingMerchantTerminal: (merchantId: string, body: {
    operationId: string
    tenantId: string
    terminalId: string
    windowName: string
    reason: string
  }) => request<ClearingMerchantTerminal>(`/clearing/v1/admin/merchants/${encodeURIComponent(merchantId)}/terminals`, {
    method: 'PUT',
    body: JSON.stringify(body),
  }),
  changeClearingMerchantStatus: (merchantId: string, body: {
    operationId: string
    status: 'ACTIVE' | 'PAUSED'
    reason: string
  }) => request<ClearingMerchant>(`/clearing/v1/admin/merchants/${encodeURIComponent(merchantId)}/status`, {
    method: 'PATCH',
    body: JSON.stringify(body),
  }),
  getVoucherSettlementBatches: (businessDay?: string, page = 0, size = 100) => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (businessDay) query.set('businessDay', businessDay)
    return request<VoucherSettlementBatchPage>(`/clearing/v1/admin/voucher-settlements?${query.toString()}`)
  },
  createVoucherSettlementBatch: (body: {
    operationId: string
    businessDay: string
    supersedesBatchId?: string
    recheckReason?: string
  }) => request<VoucherSettlementBatch>('/clearing/v1/admin/voucher-settlements', {
    method: 'POST',
    body: JSON.stringify(body),
  }),
  getVoucherSettlementItems: (batchId: string, page = 0, size = 100) =>
    request<VoucherSettlementItemPage>(`/clearing/v1/admin/voucher-settlements/${encodeURIComponent(batchId)}/items?page=${page}&size=${size}`),
  getVoucherSettlementPayments: (batchId: string) =>
    request<VoucherSettlementPayment[]>(`/clearing/v1/admin/voucher-settlements/${encodeURIComponent(batchId)}/payments`),
  recordVoucherSettlementPayment: (itemId: string, body: {
    operationId: string
    amount: string
    paymentReference: string
    paidAt: string
    comment: string
  }) => request<VoucherSettlementPayment>(`/clearing/v1/admin/voucher-settlements/items/${encodeURIComponent(itemId)}/payments`, {
    method: 'POST',
    body: JSON.stringify(body),
  }),
  getClearingAudit: (page = 0, size = 100) =>
    request<ClearingAdminAuditPage>(`/clearing/v1/admin/audit-records?page=${page}&size=${size}`),
  getClearingMerchantAudit: (page = 0, size = 100) =>
    request<ClearingAdminAuditPage>(`/clearing/v1/admin/merchants/audit-records?page=${page}&size=${size}`),
  getAdminAccountCards: (accountId: string) =>
    request<AdminCard[]>(`/account/v1/admin/accounts/${encodeURIComponent(accountId)}/cards`),
  issueAdminCard: (accountId: string, operationId: string, issuer: string, opaqueToken: string) =>
    request<AdminCard>(`/account/v1/admin/accounts/${encodeURIComponent(accountId)}/cards`, {
      method: 'POST',
      body: JSON.stringify({ operationId, issuer, opaqueToken }),
    }),
  createAdminReservation: (accountId: string, body: {
    operationId: string
    cardId: string
    terminalId: string
    amount: string
    expiresAt: string | null
    tokenVersion: number
  }) =>
    request<AdminReservation>(`/account/v1/admin/accounts/${encodeURIComponent(accountId)}/reservations`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  releaseAdminReservation: (reservationId: string, body: { operationId: string; amount: string; reason: string }) =>
    request<AdminReservation>(`/account/v1/admin/reservations/${encodeURIComponent(reservationId)}/releases`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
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
  getDoorAssetPage: (tenantId: string, page = 0, size = 12, search = '', status = '', deviceId = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (status) query.set('status', status)
    if (deviceId) query.set('deviceId', deviceId)
    return request<DoorAssetPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/doors/page?${query}`)
  },
  getDeviceDoors: (tenantId: string, deviceId: string, page = 0, size = 12, search = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    return request<DoorAssetPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(deviceId)}/doors?${query}`)
  },
  retireDoorAsset: (tenantId: string, doorId: string, reason = '') =>
    request<DoorAsset>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/doors/${encodeURIComponent(doorId)}/retirement`, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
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
  queueDoorAccessSnapshot: (tenantId: string, doorId: string, idempotencyKey: string) =>
    request<AccessSnapshotDelivery>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/doors/${encodeURIComponent(doorId)}/access-snapshot`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
  getDoorAccessSnapshotDelivery: (tenantId: string, deliveryId: string) =>
    request<AccessSnapshotDelivery>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/access-snapshot-deliveries/${encodeURIComponent(deliveryId)}`),
  getDoorGroups: (tenantId: string, page = 0, size = 20, search = '', active?: boolean) => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (active !== undefined) query.set('active', `${active}`)
    return request<DoorGroupPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups?${query}`)
  },
  createDoorGroup: (tenantId: string, body: { name: string; building: string; policyRef: string; accessHours: string }) =>
    request<DoorGroup>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups`, { method: 'POST', body: JSON.stringify(body) }),
  getDoorGroup: (tenantId: string, groupId: string) =>
    request<DoorGroup>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}`),
  updateDoorGroup: (tenantId: string, groupId: string, body: { name: string; building: string; policyRef: string; accessHours: string }) =>
    request<DoorGroup>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}`, { method: 'PUT', body: JSON.stringify(body) }),
  retireDoorGroup: (tenantId: string, groupId: string) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}/retirement`, { method: 'POST' }),
  replaceDoorGroupDoors: (tenantId: string, groupId: string, doorIds: string[]) =>
    request<DoorGroup>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}/doors`, { method: 'PUT', body: JSON.stringify({ doorIds }) }),
  getDoorGroupMembers: (tenantId: string, groupId: string) =>
    request<AccessPerson[]>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}/members`),
  addDoorGroupMember: (tenantId: string, groupId: string, personId: string) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}/members`, { method: 'POST', body: JSON.stringify({ personId }) }),
  removeDoorGroupMember: (tenantId: string, groupId: string, personId: string) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/door-groups/${encodeURIComponent(groupId)}/members/${encodeURIComponent(personId)}`, { method: 'DELETE' }),
  getAccessPeople: (tenantId: string, page = 0, size = 20, search = '', status = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (status) query.set('status', status)
    return request<AccessPersonPage>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel?${query}`)
  },
  createAccessPerson: (tenantId: string, body: { personId: string; displayName: string; departmentCode?: string; personnelType: string; employmentStatus: string }) =>
    request<AccessPerson>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel`, { method: 'POST', body: JSON.stringify(body) }),
  updateAccessPerson: (tenantId: string, personId: string, body: { personId: string; displayName: string; departmentCode?: string; personnelType: string; employmentStatus: string }) =>
    request<AccessPerson>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}`, { method: 'PUT', body: JSON.stringify(body) }),
  updateAccessPersonStatus: (tenantId: string, personId: string, status: string) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  getAccessPersonCards: (tenantId: string, personId: string) =>
    request<AccessCard[]>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}/cards`),
  createAccessPersonCard: (tenantId: string, personId: string, body: { credentialRef: string; maskedNumber: string; issuer: string; validFrom?: string; validUntil?: string | null }) =>
    request<AccessCard>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}/cards`, { method: 'POST', body: JSON.stringify(body) }),
  updateAccessPersonCard: (tenantId: string, personId: string, cardId: string, body: { maskedNumber: string; issuer: string; validFrom?: string; validUntil?: string | null }) =>
    request<AccessCard>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}/cards/${encodeURIComponent(cardId)}`, { method: 'PUT', body: JSON.stringify(body) }),
  updateAccessCardStatus: (tenantId: string, personId: string, cardId: string, status: string) =>
    request<void>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/personnel/${encodeURIComponent(personId)}/cards/${encodeURIComponent(cardId)}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  registerDevice: (tenantId: string, body: RegisterDeviceRequest) =>
    request<DeviceManagement>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  getDevicePage: (tenantId: string, page = 0, size = 20, search = '', deviceType = '', status = '') => {
    const query = new URLSearchParams({ page: `${page}`, size: `${size}` })
    if (search) query.set('search', search)
    if (deviceType) query.set('deviceType', deviceType)
    if (status) query.set('status', status)
    return request<DeviceRegistryPage>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices?${query}`)
  },
  getAccessAudit: (tenantId: string, eventType: string | undefined, occurredFrom: string, occurredTo: string, page = 0, size = 100) => {
    const query = new URLSearchParams({ occurredFrom, occurredTo, page: `${page}`, size: `${size}` })
    if (eventType) query.set('eventType', eventType)
    return request<AccessSecurityAuditPage>(`/access/audit/v1/tenants/${encodeURIComponent(tenantId)}/events?${query}`)
  },
  getAccessOverview: (tenantId: string, occurredFrom: string, occurredTo: string) => {
    const query = new URLSearchParams({ occurredFrom, occurredTo })
    return request<AccessOverview>(`/access/management/v1/tenants/${encodeURIComponent(tenantId)}/overview?${query}`)
  },
  getDevice: (tenantId: string, terminalId: string) =>
    request<DeviceManagement>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}`),
  getDeviceConnection: (tenantId: string, terminalId: string) =>
    request<DeviceConnection>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/connection`),
  getDeviceShadow: (tenantId: string, terminalId: string) =>
    request<DeviceShadow>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/shadow`),
  updateDeviceShadow: (tenantId: string, terminalId: string, expectedVersion: number, desiredState: Record<string, unknown>, idempotencyKey: string) =>
    request<{ desiredVersion: number; desiredState: Record<string, unknown>; desiredDigest: string; updatedAt: string }>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/shadow/desired`, {
      method: 'PUT',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ expectedVersion, desiredState }),
    }),
  getDeviceAudit: (tenantId: string, terminalId: string, page = 1, size = 50) =>
    request<DeviceAuditPage>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/audit-events?page=${page}&size=${size}`),
  setDeviceAccessCapability: (tenantId: string, terminalId: string, body: DeviceCapabilityRequest) =>
    request<Record<string, unknown>>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/access-capability`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  setDeviceOfflinePolicy: (tenantId: string, terminalId: string, cardId: string, body: DeviceOfflinePolicyRequest) =>
    request<Record<string, unknown>>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/cards/${encodeURIComponent(cardId)}/offline-policy`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  getDeviceOfflinePolicyConfiguration: (tenantId: string, terminalId: string, cardId: string) =>
    request<DeviceOfflinePolicyConfiguration>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/cards/${encodeURIComponent(cardId)}/offline-policy`),
  createDeviceCommand: (tenantId: string, terminalId: string, idempotencyKey: string, commandType: string, payload: Record<string, unknown>, expiresAt: string, expectedShadowVersion: number | null = null) =>
    request<DeviceCommand>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/commands`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ commandType, expectedShadowVersion, expiresAt, payload }),
    }),
  getDeviceCommand: (tenantId: string, terminalId: string, commandId: string) =>
    request<DeviceCommandStatus>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/commands/${encodeURIComponent(commandId)}`),
  getDeviceCommandDeliveries: (tenantId: string, terminalId: string, commandId: string) =>
    request<DeviceCommandDelivery[]>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/commands/${encodeURIComponent(commandId)}/deliveries`),
  cancelDeviceCommand: (tenantId: string, terminalId: string, commandId: string) =>
    request<DeviceCommand>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/commands/${encodeURIComponent(commandId)}/cancel`, { method: 'POST' }),
  changeDeviceLifecycle: (tenantId: string, terminalId: string, action: 'suspend' | 'resume' | 'revoke', reasonCode: DeviceManagementReason) =>
    request<DeviceManagement>(`/device/management/v1/tenants/${encodeURIComponent(tenantId)}/devices/${encodeURIComponent(terminalId)}/${action}`, {
      method: 'POST',
      headers: { 'Idempotency-Key': crypto.randomUUID() },
      body: JSON.stringify({ reasonCode }),
    }),
  getDeviceSimulatorStatus: () =>
    fetch('/__local/device-simulator/status').then(readLocalSimulatorResponse<DeviceSimulatorStatus>),
  activateSimulatedDevice: (body: DeviceSimulatorIdentity) =>
    fetch('/__local/device-simulator/activation', localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
  sendSimulatedHeartbeat: (body: DeviceSimulatorIdentity) =>
    fetch('/__local/device-simulator/heartbeat', localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
  submitSimulatedDebit: (body: DeviceSimulatorIdentity & {
    accountId: string
    cardId: string
    amount: string
    mode?: 'ONLINE' | 'OFFLINE'
    voucherClaimId?: string
  }) =>
    fetch('/__local/device-simulator/debit', localSimulatorPost(body)).then(readLocalSimulatorResponse<DeviceSimulatorDebitResult>),
  recoverSimulatedOfflineDebit: (body: DeviceSimulatorIdentity & { accountId: string; cardId: string }) =>
    fetch('/__local/device-simulator/recover', localSimulatorPost(body))
      .then(readLocalSimulatorResponse<DeviceSimulatorRecoveryResult>),
  cacheSimulatedOfflinePolicy: (body: DeviceSimulatorIdentity & { accountId: string; cardId: string }) =>
    fetch('/__local/device-simulator/offline-policy/cache', localSimulatorPost(body))
      .then(readLocalSimulatorResponse<DeviceSimulatorOfflinePolicyCacheResult>),
  sendSimulatedEvent: (body: DeviceSimulatorIdentity & { eventType: 'ACCESS' | 'VERIFICATION'; payload: Record<string, unknown> }) =>
    fetch('/__local/device-simulator/events', localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
  reportSimulatedShadow: (body: DeviceSimulatorIdentity & { reportedVersion: number; reportedState: Record<string, unknown> }) =>
    fetch('/__local/device-simulator/shadow', localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
  pollSimulatedDeviceCommands: (body: DeviceSimulatorIdentity & { afterVersion: number; limit?: number }) =>
    fetch('/__local/device-simulator/commands/poll', localSimulatorPost(body)).then(readLocalSimulatorResponse<DeviceSimulatorCommandBatch>),
  listSimulatedDeviceCommands: (body: DeviceSimulatorIdentity & { afterVersion: number; limit?: number }) =>
    fetch(`/__local/device-simulator/commands/list?${new URLSearchParams({ tenantId: body.tenantId, terminalId: body.terminalId, afterVersion: `${body.afterVersion}`, limit: `${body.limit ?? 50}`, deviceType: body.deviceType ?? 'CONSUMPTION' })}`).then(readLocalSimulatorResponse<DeviceSimulatorCommandBatch>),
  getSimulatedDeviceDebitStatus: (body: DeviceSimulatorIdentity & { messageId: string; localSeqNo: number }) =>
    fetch('/__local/device-simulator/transactions/status', localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
  acknowledgeSimulatedCommand: (commandId: string, body: DeviceSimulatorIdentity & { commandVersion: number; result: 'APPLIED' | 'REJECTED'; resultPayload?: Record<string, unknown> }) =>
    fetch(`/__local/device-simulator/commands/${encodeURIComponent(commandId)}/acknowledge`, localSimulatorPost(body)).then(readLocalSimulatorResponse<Record<string, unknown>>),
}

export interface DeviceSimulatorIdentity {
  tenantId: string
  terminalId: string
  deviceType?: 'CONSUMPTION' | 'ACCESS' | 'VERIFICATION'
}

export interface DeviceSimulatorStatus {
  enabled: boolean
  ready: boolean
  consumptionCertificate: DeviceSimulatorCertificate | null
  accessCertificate: DeviceSimulatorCertificate | null
  error: string | null
}

export interface DeviceSimulatorCertificate {
  fingerprint: string
  serialNumber: string
  notAfter: string
}

export interface DeviceSimulatorCommandBatch {
  commands: Array<{
    commandId: string
    commandType: string
    commandVersion: number
    expiresAt: string
    payloadDigest: string
    payload: Record<string, unknown>
  }>
  nextCommandVersion: number
  hasMore: boolean
}

export interface DeviceSimulatorDebitResult {
  charge: { state: string; operationId?: string; localSeqNo?: number; reason?: string }
  recovery: { state: string } | null
  terminal: { mode: string; transactions: Array<Record<string, unknown>>; batches: Array<Record<string, unknown>> }
}

export interface DeviceSimulatorRecoveryResult {
  recovery: {
    state: string
    batchId?: string | null
    operationIds?: string[]
    reservationReconciliation?: { reservationId: string; status: string; remainingAmount: string } | null
  }
  terminal: { mode: string; transactions: Array<Record<string, unknown>>; batches: Array<Record<string, unknown>> }
}

export interface DeviceSimulatorOfflinePolicyCacheResult {
  policy: Record<string, unknown>
  terminal: { mode: string; transactions: Array<Record<string, unknown>>; batches: Array<Record<string, unknown>> }
}

function localSimulatorPost(body: unknown): RequestInit {
  return { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
}

async function readLocalSimulatorResponse<T>(response: Response): Promise<T> {
  const result = await response.json() as { code?: string; message?: string } & T
  if (!response.ok) throw new Error(result.message ?? '本机设备模拟器请求失败。')
  return result as T
}
