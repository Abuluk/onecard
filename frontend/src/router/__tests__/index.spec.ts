import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import router from '../index'
import { useSessionStore } from '@/stores/session'

describe('demo workspace routes', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.stubEnv('VITE_DEMO_MODE', 'true')
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('opens a direct management route in the management demo workspace', async () => {
    await router.push('/admin/vouchers')

    expect(router.currentRoute.value.path).toBe('/admin/vouchers')
    expect(useSessionStore().demoRole).toBe('onecard-admin')
  })

  it('opens a direct access route in the separate access demo workspace', async () => {
    await router.push('/access/overview')

    expect(router.currentRoute.value.path).toBe('/access/overview')
    expect(useSessionStore().demoRole).toBe('onecard-access-admin')
  })
})
