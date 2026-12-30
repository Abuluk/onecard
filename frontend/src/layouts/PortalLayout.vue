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
  Menu,
  ReceiptText,
  ShieldCheck,
  Settings2,
  UsersRound,
  X,
} from '@lucide/vue'
import { computed, nextTick, onMounted, onUnmounted, ref, useId, watch, type Component } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'

import DemoBanner from '@/components/DemoBanner.vue'
import { getUsername, logout } from '@/auth/keycloak'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'
import '@/assets/portal-workspace.css'

const route = useRoute()
const session = useSessionStore()
const feedback = useFeedbackStore()
const workspace = computed(() => route.path.startsWith('/access') ? 'access' : route.path.startsWith('/admin') ? 'admin' : 'user')
const isAdmin = computed(() => workspace.value !== 'user')
const isPortal = computed(() => workspace.value !== 'access')
const menuOpen = ref(false)
const menuButton = ref<HTMLButtonElement>()
const mainContent = ref<HTMLElement>()
const sidebarId = useId()
watch(() => route.fullPath, () => { menuOpen.value = false })
const isDemoWorkspace = computed(() => session.isDemo && workspace.value !== 'access')
const displayName = computed(() => workspace.value === 'access' ? getUsername() ?? '校园用户' : session.displayName)
const workspaceTitle = computed(() => workspace.value === 'access' ? '门禁管理' : workspace.value === 'admin' ? '综合管理' : '个人服务')
const workspaceRole = computed(() => workspace.value === 'access' ? '门禁管理员'
  : workspace.value === 'admin' ? session.canAccess('onecard-admin') ? '综合管理员' : '清算审计员'
    : '持卡人')

function focusPageSearch(event: KeyboardEvent): void {
  if (!isPortal.value || event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey || event.defaultPrevented) return
  if (event.target instanceof HTMLElement && event.target.closest('input, textarea, select, [contenteditable]')) return
  if (!mainContent.value || mainContent.value.querySelector('dialog[open]')) return
  const input = mainContent.value.querySelector<HTMLInputElement>('[data-portal-search]')
  if (!input || !input.getClientRects().length) return
  event.preventDefault()
  input.focus()
}

onMounted(() => window.addEventListener('keydown', focusPageSearch))
onUnmounted(() => window.removeEventListener('keydown', focusPageSearch))

interface NavigationItem {
  label: string
  to: string
  icon: Component
  group?: string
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
  { label: '卡片服务', to: '/me/cards', icon: CreditCard, group: '账户与资金' },
  { label: '申请充值', to: '/me/recharge', icon: CircleDollarSign, group: '账户与资金' },
  { label: '消费记录', to: '/me/transactions', icon: ReceiptText, group: '账户与资金' },
  { label: '办事服务', to: '/me/services', icon: ClipboardList, group: '服务与设置' },
  { label: '通知偏好', to: '/me/notifications', icon: Bell, group: '服务与设置' },
]

const adminNavigation: NavigationItem[] = [
  { label: '运营总览', to: '/admin/overview', icon: ChartNoAxesCombined },
  { label: '账户管理', to: '/admin/accounts', icon: UsersRound, group: '账户与经营' },
  { label: '自助申请办理', to: '/admin/service-requests', icon: ClipboardList, group: '账户与经营' },
  { label: '商户与窗口', to: '/admin/merchants', icon: Building2, group: '账户与经营' },
  { label: '补助发放', to: '/admin/subsidies', icon: CircleDollarSign, group: '账户与经营' },
  { label: '餐券管理', to: '/admin/vouchers', icon: CreditCard, group: '账户与经营' },
  { label: '消费折扣', to: '/admin/discounts', icon: CircleDollarSign, group: '账户与经营' },
  { label: '资金清算', to: '/admin/operations', icon: ReceiptText, group: '资金管理' },
  { label: '充值订单', to: '/admin/recharge-orders', icon: CircleDollarSign, group: '资金管理' },
  { label: '退款处理', to: '/admin/refunds', icon: ArrowRightLeft, group: '资金管理' },
  { label: '支付渠道', to: '/admin/channels', icon: Settings2, group: '资金管理' },
  { label: '消费风控', to: '/admin/risk', icon: ShieldCheck, group: '安全与审计' },
  { label: '操作记录', to: '/admin/audit', icon: ClipboardList, group: '安全与审计' },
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
        { label: '权限演示', to: '/admin/permissions', icon: ShieldCheck, group: '演示' },
        { label: '系统演示', to: '/admin/platform', icon: Settings2, group: '演示' },
      ] : adminNavigation)
      : adminNavigation.filter((item) => item.to === '/admin/operations')
    : userNavigation)

const navigationGroups = computed(() => {
  const groups = new Map<string, NavigationItem[]>()
  for (const item of navigation.value) {
    const name = item.group ?? ''
    const group = groups.get(name)
    if (group) group.push(item)
    else groups.set(name, [item])
  }
  return Array.from(groups, ([name, items]) => ({ name, items }))
})

function inSection(target: string): boolean {
  return route.path === target || route.path.startsWith(target + '/')
    || (target === '/me/services' && route.path === '/me/closure')
}

async function closeMenu(destination: 'content' | 'toggle'): Promise<void> {
  if (!menuOpen.value) return
  menuOpen.value = false
  await nextTick()
  if (destination === 'content') mainContent.value?.focus()
  else menuButton.value?.focus()
}
</script>

<template>
  <div class="app-shell" :class="{ 'portal-workspace': isPortal }" @keydown.esc="closeMenu('toggle')">
    <a class="skip-link" href="#main-content">跳至主要内容</a>
    <header class="topbar">
      <div class="portal-brand-area">
      <button v-if="isPortal" ref="menuButton" class="icon-button portal-menu-button" type="button"
        :aria-expanded="menuOpen" :aria-controls="sidebarId" :aria-label="menuOpen ? '关闭导航菜单' : '打开导航菜单'"
        @click="menuOpen = !menuOpen">
        <component :is="menuOpen ? X : Menu" :size="21" aria-hidden="true" />
      </button>
      <RouterLink class="brand" to="/" aria-label="一卡通首页">
        <span class="brand-mark"><CreditCard v-if="isPortal" :size="16" aria-hidden="true" /><template v-else>1</template></span>
        <span class="brand-name">一卡通<span>服务平台</span></span>
      </RouterLink>
      </div>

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
      <button v-if="isPortal && menuOpen" class="portal-menu-backdrop" type="button" tabindex="-1"
        aria-label="关闭导航菜单" @click="closeMenu('toggle')" />
      <aside :id="sidebarId" class="sidebar" :class="{ 'sidebar--menu-open': menuOpen }">
        <div v-if="isPortal" class="portal-nav-heading">{{ workspaceTitle }}</div>
        <div v-else class="sidebar__intro">
          <span class="sidebar__eyebrow">{{ workspace === 'access' ? '校园通行' : isAdmin ? '运营管理' : '校园生活' }}</span>
          <p>{{ workspace === 'access' ? '安全与通行' : isAdmin ? '业务管理' : '你好，' + session.displayName }}</p>
        </div>

        <nav class="side-nav" :aria-label="workspace === 'access' ? '门禁管理导航' : isAdmin ? '管理导航' : '用户服务导航'">
          <div v-for="group in navigationGroups" :key="group.name" class="portal-nav-group" :class="{ 'portal-nav-group--flat': !isPortal }">
          <p v-if="group.name" class="portal-nav-label">{{ group.name }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.to"
            :to="item.to"
            class="side-nav__item"
            :aria-label="item.label"
            :title="item.label"
            active-class="side-nav__item--active"
            :class="{ 'side-nav__item--active': isPortal && inSection(item.to) }"
            :aria-current="isPortal && inSection(item.to) ? 'page' : undefined"
            @click="closeMenu('content')"
          >
            <component :is="item.icon" v-if="!isPortal" :size="18" :stroke-width="1.8" aria-hidden="true" />
            <span>{{ item.label }}</span>
            <span v-if="item.to === '/admin/refunds' && isDemoWorkspace" class="nav-count">3</span>
          </RouterLink>
          </div>
        </nav>

        <div v-if="!isPortal" class="sidebar__bottom">
          <div class="help-card">
            <span class="help-card__icon"><ShieldCheck :size="18" /></span>
            <div><strong>账户安全</strong><span>身份信息受保护</span></div>
          </div>
          <div class="sidebar__campus"><Building2 :size="15" /> 校园一卡通</div>
        </div>
      </aside>

      <main id="main-content" ref="mainContent" class="main-content" tabindex="-1">
        <DemoBanner v-if="isDemoWorkspace" />
        <RouterView />
        <footer v-if="!isPortal" class="page-footer">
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
