import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { getUsername, hasRole } from '@/auth/keycloak'

export type PortalRole = 'onecard-user' | 'onecard-admin' | 'onecard-access-admin'

export const useSessionStore = defineStore('session', () => {
  const isDemo = import.meta.env.VITE_DEMO_MODE !== 'false'
  const demoRole = ref<PortalRole>('onecard-user')

  const displayName = computed(() => {
    if (isDemo) {
      if (demoRole.value === 'onecard-admin') return '运营管理员'
      if (demoRole.value === 'onecard-access-admin') return '门禁管理员'
      return '林同学'
    }

    return getUsername() ?? '校园用户'
  })

  function canAccess(role: PortalRole): boolean {
    return isDemo ? demoRole.value === role : hasRole(role)
  }

  function switchDemoRole(): PortalRole {
    const workspaces: PortalRole[] = ['onecard-user', 'onecard-admin', 'onecard-access-admin']
    const currentIndex = workspaces.indexOf(demoRole.value)
    demoRole.value = workspaces[(currentIndex + 1) % workspaces.length] ?? 'onecard-user'
    return demoRole.value
  }

  function setDemoRole(role: PortalRole): void {
    demoRole.value = role
  }

  return { isDemo, demoRole, displayName, canAccess, switchDemoRole, setDemoRole }
})
