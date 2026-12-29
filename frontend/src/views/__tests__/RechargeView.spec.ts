import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

import { portalApi, type RechargeOrder } from '@/api/portal'
import RechargeView from '../RechargeView.vue'

vi.mock('qrcode', () => ({ default: { toDataURL: async () => 'data:image/png;base64,fixture' } }))
vi.mock('@/api/portal', () => ({
  portalApi: {
    getBalance: async () => ({ availableBalance: '286.50' }),
    getRechargeOptions: async () => [{ channelId: 'ALIPAY_TEST', provider: 'ALIPAY', environment: 'SANDBOX' }],
    getRechargeOrders: async () => ({ items: [], page: 0, size: 20, totalElements: 0 }),
    requestRecharge: vi.fn<typeof portalApi.requestRecharge>(),
    refreshRechargeOrder: vi.fn<typeof portalApi.refreshRechargeOrder>(),
  },
}))

let app: ReturnType<typeof createApp> | undefined

afterEach(() => {
  app?.unmount()
  document.body.replaceChildren()
  vi.clearAllMocks()
  vi.useRealTimers()
  vi.unstubAllEnvs()
})

it('polls an open QR order and closes it when the channel confirms payment before posting', async () => {
  vi.stubEnv('VITE_DEMO_MODE', 'false')
  vi.useFakeTimers()
  const pending: RechargeOrder = {
    orderId: 'order-1', operationId: 'operation-1', amount: '0.01', currency: 'CNY', channelId: 'ALIPAY_TEST',
    status: 'PENDING', channelStatus: 'PENDING', accountStatus: 'PENDING', paymentPayload: 'sandbox-qr',
    expiresAt: '2027-01-01T00:00:00Z', updatedAt: '2026-12-29T00:00:00Z',
  }
  vi.mocked(portalApi.requestRecharge).mockResolvedValue(pending)
  vi.mocked(portalApi.refreshRechargeOrder)
    .mockResolvedValueOnce(pending)
    .mockResolvedValue({ ...pending, status: 'UNKNOWN', channelStatus: 'SUCCEEDED', accountStatus: 'UNKNOWN' })
  app = createApp(RechargeView).use(createPinia()).use(createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', alias: '/me/overview', component: { render: () => null } }],
  }))
  app.mount(document.body)
  await vi.advanceTimersByTimeAsync(0)

  document.querySelector<HTMLButtonElement>('.amount-option:first-child')?.click()
  const create = [...document.querySelectorAll('button')].find((button) => button.textContent?.trim() === '确认充值')
  expect(create).toBeDefined()
  create?.click()
  await vi.advanceTimersByTimeAsync(0)
  expect(portalApi.requestRecharge).toHaveBeenCalledWith(expect.objectContaining({ amount: '50.00', channelId: 'ALIPAY_TEST' }))
  expect(document.querySelector('[role="dialog"]')).not.toBeNull()

  await vi.advanceTimersByTimeAsync(5_000)
  expect(portalApi.refreshRechargeOrder).toHaveBeenCalledWith('order-1')
  expect(document.querySelector('[role="dialog"]')).not.toBeNull()

  await vi.advanceTimersByTimeAsync(5_000)
  expect(document.querySelector('[role="dialog"]')).toBeNull()
  expect(document.body.textContent).toContain('待入账')
  expect(document.body.textContent).not.toContain('查看付款二维码')
  expect(document.body.textContent).not.toContain('恢复付款二维码')

  await vi.advanceTimersByTimeAsync(10_000)
  expect(portalApi.refreshRechargeOrder).toHaveBeenCalledTimes(2)
})
