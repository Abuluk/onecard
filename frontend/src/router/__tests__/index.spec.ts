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
    vi.clearAllMocks()
    setActivePinia(createPinia())
    vi.stubEnv('VITE_DEMO_MODE', 'true')
    vi.stubEnv('VITE_PORTAL_MODE', 'portal')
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

  it('opens the admin workspace by default for an account with user and admin roles', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-user' || role === 'onecard-admin')

    await router.push('/me/overview')

    expect(router.currentRoute.value.path).toBe('/admin/overview')
  })

  it('opens the access workspace for an access-only account', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-access-admin')

    await router.push('/me/overview')

    expect(router.currentRoute.value.path).toBe('/access/overview')
  })

  it('blocks a user account from the admin workspace', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-user')

    await router.push('/admin/overview')

    expect(router.currentRoute.value.path).toBe('/forbidden')
  })

  it('routes the standalone portal directly to access and keeps portal routes out', async () => {
    vi.stubEnv('VITE_PORTAL_MODE', 'access')
    await router.push('/forbidden')

    await router.push('/')

    expect(router.currentRoute.value.path).toBe('/access/overview')
    expect(auth.initializeAccessAuth).toHaveBeenCalled()

    await router.push('/admin/accounts')

    expect(router.currentRoute.value.path).toBe('/access/overview')
  })
})
