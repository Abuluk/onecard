<script setup lang="ts">
import {
  ArrowRight,
  BadgeCheck,
  CalendarDays,
  ClipboardCheck,
  KeyRound,
  RefreshCw,
  WalletCards,
} from '@lucide/vue'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'

import PageHeading from '@/components/PageHeading.vue'
import SelfServiceActionDialog, {
  type ServiceAction,
} from '@/components/SelfServiceActionDialog.vue'
import SelfServicePickupPanel from '@/components/SelfServicePickupPanel.vue'
import VoucherWalletSection from '@/components/VoucherWalletSection.vue'
import { portalApi, type SelfServiceRequest, type SelfServiceRequestType, type SpendingLimits } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

interface RecentRequest {
  time: string
  name: string
  detail: string
  status: string
  resultNote?: string | null
  fulfilledCardId?: string | null
}

interface PendingRequest {
  operationId: string
  detail: string
}

const session = useSessionStore()
const route = useRoute()
const sections = [
  { key: 'limits', label: '消费限额' },
  { key: 'card', label: '卡务申请' },
  { key: 'pickup', label: '预约领卡' },
  { key: 'history', label: '办理进度' },
  ...(!session.isDemo ? [{ key: 'vouchers', label: '我的餐券' }] : []),
]
const section = computed(() => sections.find((item) => item.key === route.query.section)?.key ?? 'limits')
const limits = ref<SpendingLimits | null>(null)
const limitsLoading = ref(false)
const limitsError = ref('')
const historyPage = ref(0)
const historyPageSize = 5
const money = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })
const dialogAction = ref<ServiceAction>()
const message = ref('')
const error = ref('')
const actionError = ref('')
const submittingAction = ref(false)
const loadingRequests = ref(!session.isDemo)
const recentRequests = ref<RecentRequest[]>(session.isDemo ? [
  {
    time: '12 月 18 日 14:32',
    name: '消费限额调整',
    detail: '每日上限调整至 ¥500',
    status: '已受理',
  },
  {
    time: '12 月 12 日 09:16',
    name: '校园卡预约补办',
    detail: '东区一卡通服务中心',
    status: '待领取',
  },
] : [])
const pendingRequests = ref<Partial<Record<ServiceAction, PendingRequest>>>({})

const actionTitle: Record<ServiceAction, string> = {
  activation: '旧卡激活',
  correction: '卡片校正',
  limit: '消费限额',
  password: '修改交易密码',
}

watch(section, (selected) => {
  if (selected === 'limits') void loadLimits()
  if (selected === 'history' && !session.isDemo) void loadRequests()
}, { immediate: true })

async function loadLimits(): Promise<void> {
  limitsError.value = ''
  if (session.isDemo) {
    limits.value = {
      versionId: 1, businessDate: '2026-12-29', accountSingle: '100', accountDaily: '500',
      cardSingle: '100', cardDaily: '300', usedToday: '21.50', reservedToday: '0', remainingToday: '478.50',
    }
    return
  }
  limitsLoading.value = true
  try {
    limits.value = await portalApi.getSpendingLimits()
  } catch (cause) {
    limitsError.value = cause instanceof Error ? cause.message : '消费限额加载失败。'
  } finally {
    limitsLoading.value = false
  }
}

function addRequest(name: string, detail: string, status: string): void {
  recentRequests.value = [{ time: '刚刚', name, detail, status }, ...recentRequests.value]
}

function requestName(type: SelfServiceRequestType): string {
  return {
    CARD_ACTIVATION: '旧卡激活',
    CARD_CORRECTION: '卡片校正',
    SPENDING_LIMIT: '消费限额调整',
    TRADE_PASSWORD_CHANGE: '修改交易密码',
    CARD_PICKUP: '校园卡预约领卡',
  }[type]
}

function requestStatus(status: string): string {
  const labels: Record<string, string> = {
    RECEIVED: '已受理', PENDING_VERIFICATION: '待柜台核验', VERIFIED: '已核验 · 待办理',
    REJECTED: '已驳回', COMPLETED: '已办理',
  }
  return labels[status] ?? status
}

function toRecentRequest(request: SelfServiceRequest): RecentRequest {
  return {
    time: new Date(request.createdAt).toLocaleString('zh-CN', {
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    }),
    name: requestName(request.requestType),
    detail: request.pickupLocation
      ? `${request.detail} · ${request.pickupLocation} · ${request.pickupDate}`
      : request.detail,
    status: requestStatus(request.status),
    resultNote: request.resultNote,
    fulfilledCardId: request.fulfilledCardId,
  }
}

async function loadRequests(): Promise<void> {
  loadingRequests.value = true
  historyPage.value = 0
  error.value = ''
  try {
    recentRequests.value = (await portalApi.getSelfServiceRequests()).map(toRecentRequest)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '自助服务申请加载失败。'
  } finally {
    loadingRequests.value = false
  }
}

async function addReservation(detail: string): Promise<void> {
  if (session.isDemo) {
    addRequest('校园卡预约领卡', detail, '待核验')
    message.value = '预约码已生成。请在有效期内到所选自助终端出示二维码并完成身份核验。'
    return
  }
  await loadRequests()
  if (!error.value) message.value = '领卡预约已提交，办理进度已更新。'
}

function verifyPickup(): void {
  recentRequests.value = recentRequests.value.map((item) =>
    item.name === '校园卡预约领卡' && item.status === '待核验'
      ? { ...item, status: '已核验' }
      : item,
  )
}

function closeActionDialog(): void {
  if (submittingAction.value) return
  if (dialogAction.value) delete pendingRequests.value[dialogAction.value]
  actionError.value = ''
  dialogAction.value = undefined
}

async function completeAction(result: { action: ServiceAction; detail: string }): Promise<void> {
  const title = actionTitle[result.action]
  if (!session.isDemo) {
    if (submittingAction.value) return
    actionError.value = ''
    const requestType: Record<ServiceAction, SelfServiceRequestType> = {
      activation: 'CARD_ACTIVATION',
      correction: 'CARD_CORRECTION',
      limit: 'SPENDING_LIMIT',
      password: 'TRADE_PASSWORD_CHANGE',
    }
    const currentPending = pendingRequests.value[result.action]
    const operationId = currentPending?.detail === result.detail
      ? currentPending.operationId
      : crypto.randomUUID()
    pendingRequests.value[result.action] = { operationId, detail: result.detail }
    submittingAction.value = true
    try {
      const created = await portalApi.createSelfServiceRequest({
        operationId,
        requestType: requestType[result.action],
        detail: result.detail,
      })
      delete pendingRequests.value[result.action]
      recentRequests.value = [toRecentRequest(created), ...recentRequests.value]
      message.value = `${title}申请已提交。`
    } catch (cause) {
      actionError.value = cause instanceof Error ? cause.message : '自助服务申请提交失败。'
      return
    } finally {
      submittingAction.value = false
    }
    dialogAction.value = undefined
    return
  }
  addRequest(title, result.detail, '模拟受理')
  message.value = `${title}已提交，样例状态更新为“模拟受理”。`
  dialogAction.value = undefined
}
</script>

<template>
  <PageHeading eyebrow="个人中心" title="办事服务" description="查看当前限额、提交卡务申请和跟进办理进度。">
    <RouterLink v-if="!session.isDemo" class="button button--secondary" to="/me/recharge/refunds">充值退款记录</RouterLink>
  </PageHeading>
  <nav class="portal-sections" aria-label="办事服务分类">
    <RouterLink
      v-for="item in sections" :key="item.key"
      :to="{ path: '/me/services', query: item.key === 'limits' ? {} : { section: item.key } }"
      :aria-current="section === item.key ? 'page' : undefined"
    >{{ item.label }}</RouterLink>
  </nav>
  <p v-if="message" class="success-inline" role="status">{{ message }}</p>

  <section v-if="section === 'limits'" class="panel service-content limit-overview">
    <div class="section-title">
      <h2>当前消费限额</h2>
      <button class="button button--primary" type="button" @click="dialogAction = 'limit'">申请调整限额</button>
    </div>
    <p v-if="limitsLoading" class="muted" role="status">正在加载消费限额…</p>
    <div v-else-if="limitsError">
      <p class="error-inline" role="alert">{{ limitsError }}</p>
      <button class="button button--secondary" type="button" @click="loadLimits">重新加载</button>
    </div>
    <template v-else-if="limits">
      <p class="muted">{{ limits.businessDate }} · 本账户所有卡片共用账户限额</p>
      <dl class="service-metrics limit-overview__today" aria-label="今日账户额度">
        <div class="portal-metric-focus"><dt>今日剩余额度</dt><dd>{{ money.format(Number(limits.remainingToday)) }}</dd></div>
        <div><dt>账户每日上限</dt><dd>{{ money.format(Number(limits.accountDaily)) }}</dd></div>
        <div><dt>今日已消费</dt><dd>{{ money.format(Number(limits.usedToday)) }}</dd></div>
        <div><dt>今日预留占用</dt><dd>{{ money.format(Number(limits.reservedToday)) }}</dd></div>
      </dl>
      <h3>账户与单卡限制</h3>
      <dl class="service-metrics limit-overview__rule">
        <div><dt>账户单笔上限</dt><dd>{{ money.format(Number(limits.accountSingle)) }}</dd></div>
        <div><dt>每张卡单笔上限</dt><dd>{{ money.format(Number(limits.cardSingle)) }}</dd></div>
        <div><dt>每张卡每日上限</dt><dd>{{ money.format(Number(limits.cardDaily)) }}</dd></div>
      </dl>
    </template>
    <p v-else class="empty-state">暂无生效的消费限额可供查询。</p>
  </section>

  <section v-else-if="section === 'card'" class="panel service-content">
    <div class="section-title"><h2>卡务申请</h2></div>
    <div class="self-service-action-grid">
      <button class="self-service-action" type="button" @click="dialogAction = 'activation'">
        <span class="self-service-action-icon"><RefreshCw :size="18" /></span>
        <span><strong>申请旧卡激活</strong></span><ArrowRight :size="15" />
      </button>
      <button class="self-service-action" type="button" @click="dialogAction = 'correction'">
        <span class="self-service-action-icon"><ClipboardCheck :size="18" /></span>
        <span><strong>申请卡片校正</strong></span><ArrowRight :size="15" />
      </button>
      <button class="self-service-action" type="button" @click="dialogAction = 'password'">
        <span class="self-service-action-icon"><KeyRound :size="18" /></span>
        <span><strong>申请修改交易密码</strong></span><ArrowRight :size="15" />
      </button>
      <RouterLink class="self-service-action" to="/me/cards">
        <span class="self-service-action-icon"><WalletCards :size="18" /></span>
        <span><strong>挂失与补办</strong></span><ArrowRight :size="15" />
      </RouterLink>
      <RouterLink v-if="!session.isDemo" class="self-service-action" to="/me/closure">
        <span class="self-service-action-icon"><ClipboardCheck :size="18" /></span>
        <span><strong>预览销户结算</strong></span><ArrowRight :size="15" />
      </RouterLink>
    </div>
  </section>

  <SelfServicePickupPanel
    v-else-if="section === 'pickup'"
    @reservation-created="addReservation"
    @pickup-verified="verifyPickup"
  />
  <VoucherWalletSection v-else-if="section === 'vouchers'" />
  <section v-else class="panel self-service-history">
    <div class="section-title"><h2>最近申请</h2><CalendarDays :size="17" /></div>
    <div v-if="error">
      <p class="error-inline" role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="loadRequests">重新加载</button>
    </div>
    <p v-else-if="loadingRequests" class="muted" role="status">正在加载申请记录…</p>
    <p v-else-if="!recentRequests.length" class="empty-state">暂无自助服务申请记录。</p>
    <div v-else class="self-service-request-list">
      <div
        v-for="item in recentRequests.slice(historyPage * historyPageSize, (historyPage + 1) * historyPageSize)"
        :key="item.name + item.time + item.detail" class="self-service-request"
      >
        <span class="self-service-request__icon"><BadgeCheck :size="16" /></span>
        <div><strong>{{ item.name }}</strong><small>{{ item.detail }} · {{ item.time }}</small>
          <small v-if="item.resultNote">{{ item.resultNote }}</small>
          <small v-if="item.fulfilledCardId" class="file-reference">已发卡 {{ item.fulfilledCardId }}</small>
        </div>
        <span class="portal-status" :class="{
          'portal-status--pending': item.status.includes('待') || item.status === '已受理',
          'portal-status--danger': item.status === '已驳回',
          'portal-status--positive': item.status === '已办理',
        }">{{ item.status }}</span>
      </div>
    </div>
    <div v-if="recentRequests.length > historyPageSize" class="portal-pages">
      <button class="button button--secondary" type="button" :disabled="historyPage === 0" @click="historyPage--">上一页</button>
      <span>第 {{ historyPage + 1 }} 页</span>
      <button class="button button--secondary" type="button" :disabled="(historyPage + 1) * historyPageSize >= recentRequests.length" @click="historyPage++">下一页</button>
    </div>
  </section>

    <SelfServiceActionDialog
      v-if="dialogAction"
      :action="dialogAction"
      :demo="session.isDemo"
      :submitting="submittingAction"
      :submit-error="actionError"
      @close="closeActionDialog"
      @submit="completeAction"
    />
</template>
