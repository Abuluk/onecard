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

  it('keeps the self-service workspace as the default for an account with user and admin roles', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-user' || role === 'onecard-admin')

    await router.push('/me/overview')

    expect(router.currentRoute.value.path).toBe('/me/overview')
    await router.push('/admin/accounts')
    expect(router.currentRoute.value.path).toBe('/admin/accounts')
  })

  it('keeps both user and access workspaces available to an account with both identities', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-user' || role === 'onecard-access-admin')

    await router.push('/me/overview')
    expect(router.currentRoute.value.path).toBe('/me/overview')

    await router.push('/access/overview')
    expect(router.currentRoute.value.path).toBe('/access/overview')
  })

  it('opens the access workspace for an access-only account', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-access-admin')

    await router.push('/me/overview')

    expect(router.currentRoute.value.path).toBe('/access/overview')
  })

  it('keeps the access workspace separate from the comprehensive admin role', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-admin')

    await router.push('/forbidden')
    await router.push('/access/overview')

    expect(router.currentRoute.value.path).toBe('/forbidden')
  })

  it('opens the reconciliation workspace from the portal and admin entrances for an auditor', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.hasRole.mockImplementation((role: string) => role === 'onecard-auditor')

    await router.push('/')
    expect(router.currentRoute.value.path).toBe('/admin/operations')

    await router.push('/admin/accounts')
    expect(router.currentRoute.value.path).toBe('/forbidden')

    await router.push('/admin')
    expect(router.currentRoute.value.path).toBe('/admin/operations')
  })

  it('keeps the admin landing route as the return URL before the role is known', async () => {
    vi.stubEnv('VITE_DEMO_MODE', 'false')
    auth.isAuthenticated.mockReturnValue(false)
    auth.hasRole.mockReturnValue(false)

    await router.push('/admin')

    expect(auth.login).toHaveBeenCalledWith(`${window.location.origin}/admin`)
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
