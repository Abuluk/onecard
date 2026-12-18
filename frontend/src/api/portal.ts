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
}
