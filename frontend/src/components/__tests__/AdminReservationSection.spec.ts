import { createApp, h, nextTick } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'

import { portalApi, type AdminReservation } from '@/api/portal'
import AdminReservationSection from '../AdminReservationSection.vue'

vi.mock('@/api/portal', () => ({
  portalApi: {
    createAdminReservation: vi.fn<typeof portalApi.createAdminReservation>(),
    releaseAdminReservation: vi.fn<typeof portalApi.releaseAdminReservation>(),
  },
}))

let app: ReturnType<typeof createApp> | undefined

afterEach(() => {
  app?.unmount()
  document.body.replaceChildren()
  vi.resetAllMocks()
})

function fill(selector: string, value: string, event = 'input'): void {
  const field = document.querySelector<HTMLInputElement>(selector)!
  field.value = value
  field.dispatchEvent(new Event(event, { bubbles: true }))
}

it('creates a hold for a linked card and releases the reservation returned by the service', async () => {
  const reservation: AdminReservation = {
    reservationId: 'hold-1', accountId: 'account-1', cardId: 'card-1', terminalId: 'terminal-1',
    amount: '1.00', remainingAmount: '1.00', status: 'ACTIVE', tokenVersion: 1, expiresAt: null,
  }
  vi.mocked(portalApi.createAdminReservation)
    .mockRejectedValueOnce(new Error('连接暂时中断'))
    .mockResolvedValue(reservation)
  vi.mocked(portalApi.releaseAdminReservation).mockResolvedValue({ ...reservation, remainingAmount: '0.00' })
  app = createApp({ render: () => h(AdminReservationSection, {
    accountId: 'account-1', cards: [{ cardId: 'card-1', issuer: 'campus', status: 'ACTIVE' }],
  }) })
  app.mount(document.body)

  fill('select[name="cardId"]', 'card-1', 'change')
  fill('input[name="terminalId"]', 'terminal-1')
  fill('input[name="reserveAmount"]', '1.00')
  document.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }))
  await new Promise<void>((resolve) => queueMicrotask(resolve))
  await nextTick()

  expect(document.body.textContent).toContain('连接暂时中断')
  document.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }))
  await new Promise<void>((resolve) => queueMicrotask(resolve))
  await nextTick()

  expect(portalApi.createAdminReservation).toHaveBeenCalledWith('account-1', expect.objectContaining({
    cardId: 'card-1', terminalId: 'terminal-1', amount: '1.00', tokenVersion: 1, expiresAt: null,
  }))
  expect(vi.mocked(portalApi.createAdminReservation).mock.calls[1]).toEqual(vi.mocked(portalApi.createAdminReservation).mock.calls[0])
  expect(document.body.textContent).toContain('hold-1')

  fill('input[name="releaseReason"]', '结束联调')
  document.querySelector('input[name="releaseReason"]')?.closest('form')?.dispatchEvent(new Event('submit', { cancelable: true }))
  await new Promise<void>((resolve) => queueMicrotask(resolve))
  await nextTick()

  expect(portalApi.releaseAdminReservation).toHaveBeenCalledWith('hold-1', expect.objectContaining({ amount: '1.00', reason: '结束联调' }))
  expect(document.body.textContent).toContain('0.00')
})
