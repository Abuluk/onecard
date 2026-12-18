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
}
