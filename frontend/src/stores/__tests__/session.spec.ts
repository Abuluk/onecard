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
  })
})
