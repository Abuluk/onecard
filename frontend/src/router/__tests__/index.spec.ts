import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const auth = vi.hoisted(() => ({
  initializeAccessAuth: vi.fn<() => Promise<void>>(),
  isAuthenticated: vi.fn<() => boolean>(),
  hasRole: vi.fn<(role: string) => boolean>(),
  login: vi.fn<(redirectUri?: string) => Promise<void>>(),
}))

vi.mock('@/auth/keycloak', () => auth)

import router from '../index'
import { useSessionStore } from '@/stores/session'

describe('workspace routes', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.stubEnv('VITE_DEMO_MODE', 'true')
    auth.initializeAccessAuth.mockResolvedValue(undefined)
    auth.isAuthenticated.mockReturnValue(true)
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-access-admin')
    auth.login.mockResolvedValue(undefined)
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('opens a direct management route in the management demo workspace', async () => {
    await router.push('/admin/vouchers')

    expect(router.currentRoute.value.path).toBe('/admin/vouchers')
    expect(useSessionStore().demoRole).toBe('onecard-admin')
  })

  it('requires OIDC for direct access routes while portal demos are enabled', async () => {
    await router.push('/access/overview')

    expect(router.currentRoute.value.path).toBe('/access/overview')
    expect(auth.initializeAccessAuth).toHaveBeenCalledOnce()
    expect(auth.hasRole).toHaveBeenCalledWith('onecard-access-admin')
    expect(useSessionStore().demoRole).toBe('onecard-user')
  })

  it('returns to the requested access route after Keycloak login', async () => {
    auth.isAuthenticated.mockReturnValue(false)

    await router.push('/access/groups')

    expect(auth.login).toHaveBeenCalledWith(`${window.location.origin}/access/groups`)
  })
})
