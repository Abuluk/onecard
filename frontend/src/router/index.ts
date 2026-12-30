import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

import { initializeAccessAuth, isAuthenticated, login } from '@/auth/keycloak'
import { isAccessStandalonePortal, useSessionStore, type PortalRole } from '@/stores/session'
import PortalLayout from '@/layouts/PortalLayout.vue'

const userRoutes: RouteRecordRaw[] = [
  {
    path: '/me',
    component: PortalLayout,
    children: [
      { path: '', redirect: '/me/overview' },
      { path: 'overview', component: () => import('@/views/UserOverviewView.vue'), meta: { role: 'onecard-user' } },
      { path: 'transactions', component: () => import('@/views/TransactionsView.vue'), meta: { role: 'onecard-user' } },
      { path: 'cards', component: () => import('@/views/UserCardView.vue'), meta: { role: 'onecard-user' } },
      { path: 'services', component: () => import('@/views/UserServicesView.vue'), meta: { role: 'onecard-user' } },
      { path: 'closure', component: () => import('@/views/AccountClosureView.vue'), meta: { role: 'onecard-user' } },
      { path: 'recharge', component: () => import('@/views/RechargeView.vue'), meta: { role: 'onecard-user' } },
      { path: 'recharge/refunds', component: () => import('@/views/PaymentRecordsView.vue'), meta: { role: 'onecard-user' } },
      { path: 'notifications', component: () => import('@/views/NotificationsView.vue'), meta: { role: 'onecard-user' } },
    ],
  },
]

const adminRoutes: RouteRecordRaw[] = [
  {
    path: '/admin',
    component: PortalLayout,
    children: [
      { path: '', redirect: () => {
        const session = useSessionStore()
        return !session.canAccess('onecard-admin') && session.canAccess('onecard-auditor')
          ? '/admin/operations'
          : '/admin/overview'
      } },
      { path: 'overview', component: () => import('@/views/AdminOverviewView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'accounts', component: () => import('@/views/AdminAccountsView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'service-requests', component: () => import('@/views/AdminSelfServiceView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'accounts/:accountId', component: () => import('@/views/AdminAccountDetailView.vue'), props: true, meta: { role: 'onecard-admin' } },
      { path: 'accounts/:accountId/closure', component: () => import('@/views/AccountClosureView.vue'), props: true, meta: { role: 'onecard-admin' } },
      { path: 'vouchers', component: () => import('@/views/AdminVouchersView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'discounts', component: () => import('@/views/AdminDiscountsView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'operations', component: () => import('@/views/AdminOperationsView.vue'), meta: { roles: ['onecard-admin', 'onecard-auditor'] } },
      { path: 'merchants', component: () => import('@/views/AdminOperationsView.vue'), props: { section: 'merchants' }, meta: { role: 'onecard-admin' } },
      { path: 'subsidies', component: () => import('@/views/AdminOperationsView.vue'), props: { section: 'subsidies' }, meta: { role: 'onecard-admin' } },
      { path: 'permissions', component: () => import('@/views/AdminOperationsView.vue'), props: { section: 'permissions' }, meta: { role: 'onecard-admin' } },
      { path: 'platform', component: () => import('@/views/AdminOperationsView.vue'), props: { section: 'platform' }, meta: { role: 'onecard-admin' } },
      { path: 'refunds', component: () => import('@/views/AdminRefundsView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'recharge-orders', component: () => import('@/views/PaymentRecordsView.vue'), props: { admin: true }, meta: { role: 'onecard-admin' } },
      { path: 'risk', component: () => import('@/views/AdminRiskView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'audit', component: () => import('@/views/AdminAuditView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'channels', component: () => import('@/views/AdminChannelsView.vue'), meta: { role: 'onecard-admin' } },
      { path: 'doors', redirect: '/access/doors' },
      { path: 'devices', redirect: '/access/devices' },
    ],
  },
]

const accessRoutes: RouteRecordRaw[] = [
  {
    path: '/access',
    component: PortalLayout,
    children: [
      { path: '', redirect: '/access/overview' },
      { path: 'overview', component: () => import('@/views/AccessOverviewView.vue'), meta: { role: 'onecard-access-admin' } },
      { path: 'groups', component: () => import('@/views/AccessGroupsView.vue'), meta: { role: 'onecard-access-admin' } },
      { path: 'doors', component: () => import('@/views/AccessDoorsView.vue'), meta: { role: 'onecard-access-admin' } },
      { path: 'events', component: () => import('@/views/AccessOperationsView.vue'), meta: { role: 'onecard-access-admin', section: 'events' } },
      { path: 'devices', component: () => import('@/views/AccessDevicesView.vue'), meta: { role: 'onecard-access-admin' } },
      { path: 'simulator', component: () => import('@/views/DeviceSimulatorView.vue'), meta: { role: 'onecard-access-admin' } },
    ],
  },
]

const isAccessStandaloneBuild = import.meta.env.MODE === 'standalone'
const routeGroups = isAccessStandaloneBuild ? accessRoutes : [...userRoutes, ...adminRoutes, ...accessRoutes]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      redirect: () => isAccessStandalonePortal() ? '/access/overview' : '/me/overview',
    },
    ...routeGroups,
    {
      path: '/forbidden',
      component: () => import('@/views/ForbiddenView.vue'),
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: () => isAccessStandalonePortal() ? '/access/overview' : '/me/overview',
    },
  ],
})

router.beforeEach(async (to) => {
  if (isAccessStandalonePortal() && (to.path.startsWith('/me') || to.path.startsWith('/admin'))) {
    return '/access/overview'
  }

  const requiredRoles = to.meta.roles as PortalRole[] | undefined
  const requiredRole = to.meta.role as PortalRole | undefined
  if (!requiredRole && !requiredRoles?.length) return true

  const session = useSessionStore()
  const accessRoute = to.path.startsWith('/access')
  if (accessRoute) {
    await initializeAccessAuth()
    if (!isAuthenticated()) {
      await login(`${window.location.origin}${to.fullPath}`)
      return false
    }
    session.useAuthenticatedSession()
    if (!session.canAccess('onecard-access-admin')) return '/forbidden'
    return true
  }

  if (session.isDemo) {
    if (requiredRole === 'onecard-access-admin' || requiredRoles?.includes('onecard-access-admin')) return '/forbidden'
    session.setDemoRole(requiredRole === 'onecard-auditor' || requiredRoles?.includes('onecard-admin')
      ? 'onecard-admin'
      : requiredRole ?? 'onecard-user')
    return true
  }

  if (!isAuthenticated()) {
    await login(`${window.location.origin}${to.redirectedFrom?.fullPath ?? to.fullPath}`)
    return false
  }

  if (to.path === '/me/overview') {
    if (!session.canAccess('onecard-user')) {
      if (session.canAccess('onecard-admin')) return '/admin/overview'
      if (session.canAccess('onecard-access-admin')) return '/access/overview'
      if (session.canAccess('onecard-auditor')) return '/admin/operations'
      return '/forbidden'
    }
  }

  if (requiredRole === 'onecard-access-admin') {
    return session.canAccess('onecard-access-admin') ? true : '/forbidden'
  }

  const allowed = requiredRole
    ? session.canAccess(requiredRole)
    : requiredRoles?.some((role) => session.canAccess(role))
  return allowed ? true : '/forbidden'
})

export default router
