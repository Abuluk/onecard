<script setup lang="ts">
import {
  ArrowRightLeft,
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
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'

import DemoBanner from '@/components/DemoBanner.vue'
import { logout } from '@/auth/keycloak'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const feedback = useFeedbackStore()
const isAdmin = computed(() => route.path.startsWith('/admin'))
const canSwitchWorkspace = computed(
  () => session.canAccess('onecard-user') && session.canAccess('onecard-admin'),
)
const workspaceActionLabel = computed(() => {
  if (session.isDemo || canSwitchWorkspace.value) {
    return isAdmin.value ? '用户视图' : '管理员视图'
  }

  return '退出登录'
})

interface NavigationItem {
  label: string
  to: string
  icon: Component
}

const userNavigation: NavigationItem[] = [
  { label: '服务总览', to: '/me/overview', icon: House },
  { label: '消费记录', to: '/me/transactions', icon: ReceiptText },
  { label: '申请充值', to: '/me/recharge', icon: CircleDollarSign },
  { label: '通知偏好', to: '/me/notifications', icon: Bell },
]

const adminNavigation: NavigationItem[] = [
  { label: '运营总览', to: '/admin/overview', icon: ChartNoAxesCombined },
  { label: '账户管理', to: '/admin/accounts', icon: UsersRound },
  { label: '退款处理', to: '/admin/refunds', icon: ArrowRightLeft },
  { label: '操作记录', to: '/admin/audit', icon: ClipboardList },
  { label: '支付渠道', to: '/admin/channels', icon: Settings2 },
  { label: '门禁配置', to: '/admin/doors', icon: DoorOpen },
  { label: '设备模拟器', to: '/admin/devices', icon: Cpu },
]

const navigation = computed(() => (isAdmin.value ? adminNavigation : userNavigation))

async function switchWorkspace(): Promise<void> {
  if (session.isDemo) {
    const role = session.switchDemoRole()
    await router.push(role === 'onecard-admin' ? '/admin/overview' : '/me/overview')
    return
  }

  if (canSwitchWorkspace.value) {
    await router.push(isAdmin.value ? '/me/overview' : '/admin/overview')
    return
  }

  await logout()
}
</script>

<template>
  <div class="app-shell">
    <header class="topbar">
      <RouterLink class="brand" :to="isAdmin ? '/admin/overview' : '/me/overview'" aria-label="一卡通首页">
        <span class="brand-mark">1</span>
        <span class="brand-name">一卡通<span>服务平台</span></span>
      </RouterLink>

      <div class="topbar__right">
        <span class="workspace-label">
          <component :is="isAdmin ? Building2 : CreditCard" :size="16" />
          {{ isAdmin ? '管理工作台' : '个人服务' }}
        </span>
        <span class="topbar__divider" />
        <div class="profile-chip">
          <span class="avatar">{{ isAdmin ? '管' : '林' }}</span>
          <span class="profile-chip__name">{{ session.displayName }}</span>
          <span class="profile-chip__role">{{ isAdmin ? '管理员' : '持卡人' }}</span>
        </div>
        <button class="icon-button topbar__logout" type="button" title="切换工作台" @click="switchWorkspace">
          <LogOut :size="17" />
          <span>{{ workspaceActionLabel }}</span>
        </button>
      </div>
    </header>

    <div class="shell-body">
      <aside class="sidebar">
        <div class="sidebar__intro">
          <span class="sidebar__eyebrow">{{ isAdmin ? '运营管理' : '校园生活' }}</span>
          <p>{{ isAdmin ? '业务管理' : '你好，' + session.displayName }}</p>
        </div>

        <nav class="side-nav" :aria-label="isAdmin ? '管理导航' : '用户服务导航'">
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
            <span v-if="item.to === '/admin/refunds' && session.isDemo" class="nav-count">3</span>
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

      <main class="main-content">
        <DemoBanner v-if="session.isDemo" />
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
