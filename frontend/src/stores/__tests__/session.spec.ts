import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { useSessionStore } from '../session'

describe('session workspace access', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.stubEnv('VITE_DEMO_MODE', 'true')
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('limits the demo session to the selected workspace', () => {
    const session = useSessionStore()

    expect(session.canAccess('onecard-user')).toBe(true)
    expect(session.canAccess('onecard-admin')).toBe(false)

    session.switchDemoRole()

    expect(session.canAccess('onecard-user')).toBe(false)
    expect(session.canAccess('onecard-admin')).toBe(true)

    session.setDemoRole('onecard-access-admin')

    expect(session.canAccess('onecard-admin')).toBe(false)
    expect(session.canAccess('onecard-access-admin')).toBe(true)
    expect(session.displayName).toBe('门禁管理员')
  })

  it('cycles through all three demo workspaces', () => {
    const session = useSessionStore()

    expect(session.switchDemoRole()).toBe('onecard-admin')
    expect(session.switchDemoRole()).toBe('onecard-access-admin')
    expect(session.switchDemoRole()).toBe('onecard-user')
  })
})
