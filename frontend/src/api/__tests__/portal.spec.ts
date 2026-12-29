import { expect, it, vi } from 'vitest'

import { request } from '@/api/http'
import { portalApi } from '@/api/portal'

vi.mock('@/api/http', () => ({ request: vi.fn<typeof request>() }))

it('uses the single-account and dedicated merchant audit endpoints', async () => {
  await portalApi.getAdminAccount('account/id')
  await portalApi.getClearingMerchantAudit(2, 25)

  expect(request).toHaveBeenCalledWith('/account/v1/admin/accounts/account%2Fid')
  expect(request).toHaveBeenCalledWith('/clearing/v1/admin/merchants/audit-records?page=2&size=25')
})
