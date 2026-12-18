import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { getUsername, hasRole } from '@/auth/keycloak'

export type PortalRole = 'onecard-user' | 'onecard-admin'

export const useSessionStore = defineStore('session', () => {
  const isDemo = import.meta.env.VITE_DEMO_MODE !== 'false'
  const demoRole = ref<PortalRole>('onecard-user')

  const displayName = computed(() => {
    if (isDemo) {
      return demoRole.value === 'onecard-admin' ? '运营管理员' : '林同学'
    }

    return getUsername() ?? '校园用户'
  })

  function canAccess(role: PortalRole): boolean {
    return isDemo ? demoRole.value === role : hasRole(role)
  }

  function switchDemoRole(): PortalRole {
    demoRole.value = demoRole.value === 'onecard-user' ? 'onecard-admin' : 'onecard-user'
    return demoRole.value
  }

  return { isDemo, demoRole, displayName, canAccess, switchDemoRole }
})
