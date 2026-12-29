import { createApp, h, nextTick } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'

import VoucherRedemptionSection from '@/components/VoucherRedemptionSection.vue'
import type { RedemptionRecord } from '@/data/vouchers'

const mountedApps: Array<ReturnType<typeof createApp>> = []

afterEach(() => {
  mountedApps.splice(0).forEach((app) => app.unmount())
  document.body.replaceChildren()
})

describe('VoucherRedemptionSection', () => {
  it('summarizes the loaded redemption records instead of demo totals', async () => {
    const records: RedemptionRecord[] = [
      {
        time: '2026-12-28T08:00:00Z',
        orderId: 'redemption-1',
        holder: 'account-1',
        campaign: 'Meal voucher',
        merchant: 'Cafeteria / Window 1',
        faceValue: '¥10.00',
        paid: '¥20.00',
        channel: 'POS',
        status: '已核销',
      },
      {
        time: '2026-12-28T08:05:00Z',
        orderId: 'redemption-2',
        holder: 'account-2',
        campaign: 'Meal voucher',
        merchant: 'Cafeteria / Window 1',
        faceValue: '¥7.50',
        paid: '¥12.50',
        channel: 'POS',
        status: '已核销',
      },
    ]
    const app = createApp({
      render: () => h(VoucherRedemptionSection, { records }),
    })
    mountedApps.push(app)
    app.mount(document.body)
    await nextTick()

    const summary = document.querySelector('.voucher-redemption-summary')
    expect(summary?.textContent).toContain('当前载入核销2')
    expect(summary?.textContent).toContain('券抵扣合计¥ 17.50')
    expect(summary?.textContent).toContain('持卡人支付合计¥ 32.50')
    expect(summary?.textContent).not.toContain('1,286')
  })
})
