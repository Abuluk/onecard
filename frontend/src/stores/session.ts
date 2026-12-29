import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { getUsername, hasRole } from '@/auth/keycloak'

export type PortalRole = 'onecard-user' | 'onecard-admin' | 'onecard-auditor' | 'onecard-access-admin'
type DemoRole = Extract<PortalRole, 'onecard-user' | 'onecard-admin'>

export function isAccessStandalonePortal(): boolean {
  return import.meta.env.VITE_PORTAL_MODE === 'access' || import.meta.env.MODE === 'standalone'
}

export const useSessionStore = defineStore('session', () => {
  const isDemo = ref(!isAccessStandalonePortal() && import.meta.env.VITE_DEMO_MODE !== 'false')
  const demoRole = ref<DemoRole>('onecard-user')

  const displayName = computed(() => {
    if (isDemo.value) {
      if (demoRole.value === 'onecard-admin') return '运营管理员'
      return '林同学'
    }

    return getUsername() ?? '校园用户'
  })

  function canAccess(role: PortalRole): boolean {
    if (isDemo.value) {
      return demoRole.value === role || demoRole.value === 'onecard-admin' && role === 'onecard-auditor'
    }
    return hasRole(role)
  }

  function setDemoRole(role: DemoRole): void {
    demoRole.value = role
  }

  function useAuthenticatedSession(): void {
    isDemo.value = false
  }

  return { isDemo, demoRole, displayName, canAccess, setDemoRole, useAuthenticatedSession }
})
