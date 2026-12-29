import { createPinia } from 'pinia'
import { createApp, h, nextTick, ref } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'

import AdminOperationsView from '../AdminOperationsView.vue'

vi.mock('@/auth/keycloak', () => ({ hasRole: (role: string) => role === 'onecard-admin' }))
vi.mock('@/api/portal', () => ({
  portalApi: {
    getAdminReconciliationBatches: async () => ({ items: [], hasMore: false }),
    getClearingMerchants: async () => ({ items: [] }),
  },
}))

let app: ReturnType<typeof createApp> | undefined

afterEach(() => {
  app?.unmount()
  document.body.replaceChildren()
  vi.unstubAllEnvs()
})

it('shows each operation as its own page and reports unavailable interfaces on their own page', async () => {
  vi.stubEnv('VITE_DEMO_MODE', 'false')
  const section = ref<'settlement' | 'merchants' | 'permissions'>('settlement')
  app = createApp({ render: () => h(AdminOperationsView, { section: section.value }) }).use(createPinia())
  app.mount(document.body)
  await nextTick()

  expect(document.body.textContent).toContain('结算对账批次')
  expect(document.body.textContent).not.toContain('尚未接入')

  section.value = 'merchants'
  await nextTick()
  expect(document.body.textContent).toContain('商户目录')
  expect(document.body.textContent).not.toContain('结算对账批次')
  expect(document.body.textContent).not.toContain('尚未接入')

  section.value = 'permissions'
  await nextTick()
  expect(document.body.textContent).toContain('权限与子系统管理接口尚未接入')
  expect(document.body.textContent).not.toContain('商户目录')
})
