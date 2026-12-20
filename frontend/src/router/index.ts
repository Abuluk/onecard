import { createRouter, createWebHistory } from 'vue-router'

import { isAuthenticated, login } from '@/auth/keycloak'
import { useSessionStore, type PortalRole } from '@/stores/session'
import PortalLayout from '@/layouts/PortalLayout.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      redirect: '/me/overview',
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
          component: () => import('@/views/AdminDoorsView.vue'),
          meta: { role: 'onecard-admin' },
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
      redirect: '/me/overview',
    },
  ],
})

router.beforeEach(async (to) => {
  const requiredRole = to.meta.role as PortalRole | undefined
  if (!requiredRole) return true

  const session = useSessionStore()
  if (!session.isDemo && !isAuthenticated()) {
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

  return session.canAccess(requiredRole) ? true : '/forbidden'
})

export default router
