<script setup lang="ts">
import {
  ArrowRightLeft,
  Activity,
  Bell,
  Building2,
  ChartNoAxesCombined,
  CircleDollarSign,
  ClipboardList,
  Cpu,
  CreditCard,
  DoorOpen,
  House,
  LogOut,
  ReceiptText,
  ShieldCheck,
  Settings2,
  UsersRound,
} from '@lucide/vue'
import { computed, type Component } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'

import DemoBanner from '@/components/DemoBanner.vue'
import { getUsername, logout } from '@/auth/keycloak'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const session = useSessionStore()
const feedback = useFeedbackStore()
const workspace = computed(() => route.path.startsWith('/access') ? 'access' : route.path.startsWith('/admin') ? 'admin' : 'user')
const isAdmin = computed(() => workspace.value !== 'user')
const isDemoWorkspace = computed(() => session.isDemo && workspace.value !== 'access')
const displayName = computed(() => workspace.value === 'access' ? getUsername() ?? '校园用户' : session.displayName)
const workspaceTitle = computed(() => workspace.value === 'access' ? '门禁管理' : workspace.value === 'admin' ? '综合管理' : '个人服务')
const workspaceRole = computed(() => workspace.value === 'access' ? '门禁管理员'
  : workspace.value === 'admin' ? session.canAccess('onecard-admin') ? '综合管理员' : '清算审计员'
    : '持卡人')

interface NavigationItem {
  label: string
  to: string
  icon: Component
}

interface WorkspaceItem {
  id: 'user' | 'admin' | 'access'
  label: string
  to: string
  role: 'onecard-user' | 'onecard-admin' | 'onecard-auditor' | 'onecard-access-admin'
}

const workspaces = computed<WorkspaceItem[]>(() => [
  ...(session.canAccess('onecard-user')
    ? [{ id: 'user' as const, label: '自助台', to: '/me/overview', role: 'onecard-user' as const }]
    : []),
  ...(session.canAccess('onecard-admin') || session.canAccess('onecard-auditor')
    ? [{ id: 'admin' as const, label: '综合管理', to: session.canAccess('onecard-admin') ? '/admin/overview' : '/admin/operations', role: session.canAccess('onecard-admin') ? 'onecard-admin' as const : 'onecard-auditor' as const }]
    : []),
  ...(session.canAccess('onecard-access-admin')
    ? [{ id: 'access' as const, label: '门禁管理', to: '/access/overview', role: 'onecard-access-admin' as const }]
    : []),
])

const userNavigation: NavigationItem[] = [
  { label: '服务总览', to: '/me/overview', icon: House },
  { label: '卡片服务', to: '/me/cards', icon: CreditCard },
  { label: '申请充值', to: '/me/recharge', icon: CircleDollarSign },
  { label: '消费记录', to: '/me/transactions', icon: ReceiptText },
  { label: '办事服务', to: '/me/services', icon: ClipboardList },
  { label: '通知偏好', to: '/me/notifications', icon: Bell },
]

const adminNavigation: NavigationItem[] = [
  { label: '运营总览', to: '/admin/overview', icon: ChartNoAxesCombined },
  { label: '账户管理', to: '/admin/accounts', icon: UsersRound },
  { label: '商户与窗口', to: '/admin/merchants', icon: Building2 },
  { label: '补助发放', to: '/admin/subsidies', icon: CircleDollarSign },
  { label: '餐券管理', to: '/admin/vouchers', icon: CircleDollarSign },
  { label: '消费折扣', to: '/admin/discounts', icon: CircleDollarSign },
  { label: '资金清算', to: '/admin/operations', icon: ReceiptText },
  { label: '退款处理', to: '/admin/refunds', icon: ArrowRightLeft },
  { label: '消费风控', to: '/admin/risk', icon: ShieldCheck },
  { label: '操作记录', to: '/admin/audit', icon: ClipboardList },
  { label: '支付渠道', to: '/admin/channels', icon: Settings2 },
]

const accessNavigation: NavigationItem[] = [
  { label: '通行概览', to: '/access/overview', icon: Activity },
  { label: '门组授权', to: '/access/groups', icon: UsersRound },
  { label: '门与控制器', to: '/access/doors', icon: DoorOpen },
  { label: '设备管理', to: '/access/devices', icon: Cpu },
  { label: '通行记录', to: '/access/events', icon: ClipboardList },
  { label: '开发模拟器', to: '/access/simulator', icon: Settings2 },
]
const navigation = computed(() => workspace.value === 'access'
  ? accessNavigation
  : workspace.value === 'admin'
    ? session.canAccess('onecard-admin')
      ? (isDemoWorkspace.value ? [
        ...adminNavigation,
        { label: '权限演示', to: '/admin/permissions', icon: ShieldCheck },
        { label: '系统演示', to: '/admin/platform', icon: Settings2 },
      ] : adminNavigation)
      : adminNavigation.filter((item) => item.to === '/admin/operations')
    : userNavigation)
</script>

<template>
  <div class="app-shell">
    <a class="skip-link" href="#main-content">跳至主要内容</a>
    <header class="topbar">
      <RouterLink class="brand" to="/" aria-label="一卡通首页">
        <span class="brand-mark">1</span>
        <span class="brand-name">一卡通<span>服务平台</span></span>
      </RouterLink>

      <div class="topbar__right">
        <nav v-if="workspaces.length > 1" class="workspace-switcher" aria-label="切换工作区">
          <RouterLink
            v-for="item in workspaces"
            :key="item.role"
            :to="item.to"
            :class="['workspace-switcher__item', { 'workspace-switcher__item--active': workspace === item.id }]"
            :aria-current="workspace === item.id ? 'page' : undefined"
          >
            {{ item.label }}
          </RouterLink>
        </nav>
        <span v-else class="workspace-context">{{ workspaceTitle }}</span>
        <div class="profile-chip">
          <span class="avatar">{{ displayName.slice(0, 1) }}</span>
          <span class="profile-chip__name">{{ displayName }}</span>
          <span class="profile-chip__role">{{ workspaceRole }}</span>
        </div>
        <button v-if="!isDemoWorkspace" class="icon-button topbar__logout" type="button" aria-label="退出登录" title="退出登录" @click="logout">
          <LogOut :size="17" /><span>退出</span>
        </button>
      </div>
    </header>

    <div class="shell-body">
      <aside class="sidebar">
        <div class="sidebar__intro">
          <span class="sidebar__eyebrow">{{ workspace === 'access' ? '校园通行' : isAdmin ? '运营管理' : '校园生活' }}</span>
          <p>{{ workspace === 'access' ? '安全与通行' : isAdmin ? '业务管理' : '你好，' + session.displayName }}</p>
        </div>

        <nav class="side-nav" :aria-label="workspace === 'access' ? '门禁管理导航' : isAdmin ? '管理导航' : '用户服务导航'">
          <RouterLink
            v-for="item in navigation"
            :key="item.to"
            :to="item.to"
            class="side-nav__item"
            :aria-label="item.label"
            :title="item.label"
            active-class="side-nav__item--active"
          >
            <component :is="item.icon" :size="18" :stroke-width="1.8" />
            <span>{{ item.label }}</span>
            <span v-if="item.to === '/admin/refunds' && isDemoWorkspace" class="nav-count">3</span>
          </RouterLink>
        </nav>

        <div class="sidebar__bottom">
          <div class="help-card">
            <span class="help-card__icon"><ShieldCheck :size="18" /></span>
            <div><strong>账户安全</strong><span>身份信息受保护</span></div>
          </div>
          <div class="sidebar__campus"><Building2 :size="15" /> 校园一卡通</div>
        </div>
      </aside>

      <main id="main-content" class="main-content" tabindex="-1">
        <DemoBanner v-if="isDemoWorkspace" />
        <RouterView />
        <footer class="page-footer">
          <span>校园一卡通服务平台</span>
          <span>帮助中心 <span class="footer-dot">·</span> 隐私与安全</span>
        </footer>
      </main>
    </div>

    <Transition name="toast">
      <div v-if="feedback.message" class="toast-message" role="status">{{ feedback.message }}</div>
    </Transition>
  </div>
</template>
