import { createRouter, createWebHistory } from 'vue-router'

import { isAuthenticated, login } from '@/auth/keycloak'
import { useSessionStore, type PortalRole } from '@/stores/session'
import PortalLayout from '@/layouts/PortalLayout.vue'

const standaloneAccessMode = import.meta.env.VITE_STANDALONE_ACCESS_MODE === 'true'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      redirect: standaloneAccessMode ? '/access/doors' : '/me/overview',
    },
    {
      path: '/me',
      component: PortalLayout,
      children: [
        { path: '', redirect: '/me/overview' },
        {
          path: 'overview',
          component: () => import('@/views/UserOverviewView.vue'),
          meta: { role: 'onecard-user' },
        },
        {
          path: 'transactions',
          component: () => import('@/views/TransactionsView.vue'),
          meta: { role: 'onecard-user' },
        },
        {
          path: 'cards',
          component: () => import('@/views/UserCardView.vue'),
          meta: { role: 'onecard-user' },
        },
        {
          path: 'services',
          component: () => import('@/views/UserServicesView.vue'),
          meta: { role: 'onecard-user' },
        },
        {
          path: 'recharge',
          component: () => import('@/views/RechargeView.vue'),
          meta: { role: 'onecard-user' },
        },
        {
          path: 'notifications',
          component: () => import('@/views/NotificationsView.vue'),
          meta: { role: 'onecard-user' },
        },
      ],
    },
    {
      path: '/admin',
      component: PortalLayout,
      children: [
        { path: '', redirect: '/admin/overview' },
        {
          path: 'overview',
          component: () => import('@/views/AdminOverviewView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'accounts',
          component: () => import('@/views/AdminAccountsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'vouchers',
          component: () => import('@/views/AdminVouchersView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'operations',
          component: () => import('@/views/AdminOperationsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'refunds',
          component: () => import('@/views/AdminRefundsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'audit',
          component: () => import('@/views/AdminAuditView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'channels',
          component: () => import('@/views/AdminChannelsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'doors',
          redirect: '/access/doors',
        },
        {
          path: 'devices',
          redirect: '/access/devices',
        },
      ],
    },
    {
      path: '/access',
      component: PortalLayout,
      children: [
        { path: '', redirect: standaloneAccessMode ? '/access/doors' : '/access/overview' },
        {
          path: 'overview',
          component: () => import('@/views/AccessOverviewView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'groups',
          component: () => import('@/views/AccessGroupsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'doors',
          component: () => import('@/views/AccessDoorsView.vue'),
          meta: { role: 'onecard-admin' },
        },
        {
          path: 'events',
          component: () => import('@/views/AccessOperationsView.vue'),
          meta: { role: 'onecard-admin', section: 'events' },
        },
        {
          path: 'devices',
          component: () => import('@/views/DeviceSimulatorView.vue'),
          meta: { role: 'onecard-admin' },
        },
      ],
    },
    {
      path: '/forbidden',
      component: () => import('@/views/ForbiddenView.vue'),
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: standaloneAccessMode ? '/access/doors' : '/me/overview',
    },
  ],
})

router.beforeEach(async (to) => {
  if (standaloneAccessMode && to.path !== '/access/doors') {
    return '/access/doors'
  }

  const requiredRole = to.meta.role as PortalRole | undefined
  if (!requiredRole) return true

  const session = useSessionStore()
  if (session.isDemo) {
    session.setDemoRole(to.path.startsWith('/access') ? 'onecard-access-admin' : requiredRole)
    return true
  }

  if (!isAuthenticated()) {
    await login()
    return false
  }

  if (
    to.path === '/me/overview' &&
    !session.canAccess('onecard-user') &&
    session.canAccess('onecard-admin')
  ) {
    return '/admin/overview'
  }

  if (to.path === '/me/overview' && !session.canAccess('onecard-user') && session.canAccess('onecard-access-admin')) {
    return '/access/overview'
  }

  return session.canAccess(requiredRole) ? true : '/forbidden'
})

export default router
