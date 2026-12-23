import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { useSessionStore } from '../session'

describe('session workspace access', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.stubEnv('VITE_DEMO_MODE', 'true')
    vi.stubEnv('VITE_PORTAL_MODE', 'portal')
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('keeps a demo session in its selected workspace', () => {
    const session = useSessionStore()

    expect(session.canAccess('onecard-user')).toBe(true)
    expect(session.canAccess('onecard-admin')).toBe(false)

    session.setDemoRole('onecard-admin')

    expect(session.canAccess('onecard-user')).toBe(false)
    expect(session.canAccess('onecard-admin')).toBe(true)

    expect(session.canAccess('onecard-access-admin')).toBe(false)
    expect(session.displayName).toBe('运营管理员')
  })

  it('disables portal demos in the standalone access portal', () => {
    vi.stubEnv('VITE_PORTAL_MODE', 'access')
    const session = useSessionStore()

    expect(session.isDemo).toBe(false)
    expect(session.canAccess('onecard-access-admin')).toBe(false)
  })
})
