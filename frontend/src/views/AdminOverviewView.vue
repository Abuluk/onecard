<script setup lang="ts">
import { ArrowRight, ArrowUpRight, CircleDollarSign, Clock3, CreditCard, UsersRound } from '@lucide/vue'
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type AdminAccountSummary, type AdminPaymentRefund, type AdminPaymentSummary, type AdminTransactionSummary } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const accountSummary = ref<AdminAccountSummary>()
const paymentSummary = ref<AdminPaymentSummary>()
const transactionSummary = ref<AdminTransactionSummary>()
const recentRefunds = ref<AdminPaymentRefund[]>([])
const loading = ref(true)
const error = ref('')
const currentDate = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }).format(new Date())
const pendingRows = [
  { name: '陈同学', id: '2024100862', reason: '重复扣款', amount: '¥ 18.00', time: '12:32' },
  { name: '周同学', id: '2023100241', reason: '支付后未到账', amount: '¥ 50.00', time: '11:48' },
  { name: '李同学', id: '2025101137', reason: '商户撤销交易', amount: '¥ 12.50', time: '10:15' },
]

onMounted(() => {
  if (!session.isDemo) void loadOverview()
})

async function loadOverview(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [accounts, payments, transactions, refunds] = await Promise.all([
      portalApi.getAdminAccountSummary(),
      portalApi.getAdminPaymentSummary(),
      portalApi.getAdminTransactionSummary(),
      portalApi.getAdminPaymentRefunds(0, 20),
    ])
    accountSummary.value = accounts
    paymentSummary.value = payments
    transactionSummary.value = transactions
    recentRefunds.value = refunds.items
      .filter((item) => ['REFUND_REQUESTED', 'REFUND_PENDING', 'REFUND_SUBMITTED', 'REFUND_UNKNOWN', 'REFUND_SUCCEEDED'].includes(item.refundStatus))
      .slice(0, 5)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '运营汇总读取失败。'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="管理工作台" title="运营总览" description="查看账户运营情况和待处理事项。">
      <span class="date-chip"><Clock3 :size="15" /> {{ currentDate }}</span>
    </PageHeading>

    <section class="admin-stat-grid">
      <article class="admin-stat panel"><div class="admin-stat__top"><span>在用账户</span><span class="admin-stat__icon admin-stat__icon--green"><UsersRound :size="18" /></span></div><strong>7,842</strong><small><span class="stat-up"><ArrowUpRight :size="13" /> 2.4%</span> 较上月</small></article>
      <article class="admin-stat panel"><div class="admin-stat__top"><span>今日交易额</span><span class="admin-stat__icon admin-stat__icon--blue"><CreditCard :size="18" /></span></div><strong>¥ 86,420</strong><small><span class="stat-up"><ArrowUpRight :size="13" /> 6.8%</span> 较昨日</small></article>
      <article class="admin-stat panel"><div class="admin-stat__top"><span>待处理退款</span><span class="admin-stat__icon admin-stat__icon--amber"><CircleDollarSign :size="18" /></span></div><strong>3</strong><small>建议及时核对原支付流水</small></article>
    </section>

    <section class="admin-content-grid">
      <article class="panel pending-panel">
        <div class="section-title"><div><span class="eyebrow">需要关注</span><h2>待处理退款申请</h2></div><RouterLink class="text-link" to="/admin/refunds">查看全部 <ArrowRight :size="14" /></RouterLink></div>
        <div class="refund-list">
          <div v-for="row in pendingRows" :key="row.id" class="refund-row">
            <div class="refund-person"><span class="avatar avatar--soft">{{ row.name[0] }}</span><div><strong>{{ row.name }}</strong><span>{{ row.id }} <i>·</i> {{ row.reason }}</span></div></div>
            <div class="refund-value"><strong>{{ row.amount }}</strong><span>{{ row.time }}</span></div>
            <RouterLink class="row-arrow" to="/admin/refunds" :aria-label="`查看 ${row.name} 的申请`"><ArrowRight :size="16" /></RouterLink>
          </div>
        </div>
      </article>
      <article class="panel admin-shortcuts">
        <div class="section-title"><div><span class="eyebrow">快捷入口</span><h2>管理功能</h2></div></div>
        <RouterLink to="/admin/accounts" class="shortcut-link"><span class="shortcut-icon shortcut-icon--green"><UsersRound :size="17" /></span><span><strong>账户管理</strong><small>查询账户和卡片状态</small></span><ArrowRight :size="16" /></RouterLink>
        <RouterLink to="/admin/vouchers" class="shortcut-link"><span class="shortcut-icon shortcut-icon--amber"><CircleDollarSign :size="17" /></span><span><strong>餐券管理</strong><small>发放、审批、核销与结算</small></span><ArrowRight :size="16" /></RouterLink>
        <RouterLink to="/admin/refunds" class="shortcut-link"><span class="shortcut-icon shortcut-icon--amber"><CircleDollarSign :size="17" /></span><span><strong>退款处理</strong><small>核对并处理退款申请</small></span><ArrowRight :size="16" /></RouterLink>
        <RouterLink to="/admin/operations" class="shortcut-link"><span class="shortcut-icon shortcut-icon--green"><UsersRound :size="17" /></span><span><strong>业务与平台</strong><small>商户、补助、清算和授权</small></span><ArrowRight :size="16" /></RouterLink>
      </article>
    </section>
    <p class="admin-safety-note"><span /> 退款处理需核对原支付订单，并记录操作原因。</p>
  </template>
  <template v-else>
    <PageHeading eyebrow="管理工作台" title="运营总览" description="账户、消费、支付和退款汇总按服务端 UTC 日期统计。">
      <button class="button button--quiet" type="button" :disabled="loading" @click="loadOverview">刷新</button>
    </PageHeading>
    <section v-if="loading" class="panel loading-state">正在读取运营汇总…</section>
    <section v-else-if="error" class="panel error-state" role="alert">{{ error }}</section>
    <template v-else-if="accountSummary && paymentSummary && transactionSummary">
      <section class="admin-stat-grid">
        <article class="admin-stat panel"><div class="admin-stat__top"><span>在用账户</span><span class="admin-stat__icon admin-stat__icon--green"><UsersRound :size="18" /></span></div><strong>{{ accountSummary.activeAccounts }}</strong><small>共 {{ accountSummary.totalAccounts }} 个账户</small></article>
        <article class="admin-stat panel"><div class="admin-stat__top"><span>今日消费</span><span class="admin-stat__icon admin-stat__icon--blue"><CreditCard :size="18" /></span></div><strong>¥ {{ transactionSummary.todayCompletedAmount }}</strong><small>{{ transactionSummary.todayCompletedCount }} 笔已完成</small></article>
        <article class="admin-stat panel"><div class="admin-stat__top"><span>今日充值</span><span class="admin-stat__icon admin-stat__icon--green"><ArrowUpRight :size="18" /></span></div><strong>¥ {{ paymentSummary.todaySucceededAmount }}</strong><small>{{ paymentSummary.todaySucceededPayments }} 笔支付成功</small></article>
        <article class="admin-stat panel"><div class="admin-stat__top"><span>待收敛退款</span><span class="admin-stat__icon admin-stat__icon--amber"><CircleDollarSign :size="18" /></span></div><strong>{{ paymentSummary.refundsAwaitingConvergence }}</strong><small>渠道状态或账户冲正待确认</small></article>
      </section>
      <section class="admin-content-grid">
        <article class="panel pending-panel">
          <div class="section-title"><div><span class="eyebrow">待跟踪</span><h2>充值退款</h2></div><RouterLink class="text-link" to="/admin/refunds">查看退款 <ArrowRight :size="14" /></RouterLink></div>
          <div v-if="recentRefunds.length" class="refund-list">
            <div v-for="refund in recentRefunds" :key="refund.refundId" class="refund-row">
              <div class="refund-person"><span class="avatar avatar--soft"><CircleDollarSign :size="16" /></span><div><strong>{{ refund.refundStatus }}</strong><span>{{ refund.accountId }} <i>·</i> {{ refund.reason }}</span></div></div>
              <div class="refund-value"><strong>¥ {{ refund.amount }}</strong><span>{{ refund.channelId }}</span></div>
              <RouterLink class="row-arrow" to="/admin/refunds" :aria-label="`查看退款 ${refund.refundId}`"><ArrowRight :size="16" /></RouterLink>
            </div>
          </div>
          <p v-else class="muted">当前没有待跟踪的充值退款。</p>
        </article>
        <article class="panel admin-shortcuts">
          <div class="section-title"><div><span class="eyebrow">快捷入口</span><h2>管理功能</h2></div></div>
          <RouterLink to="/admin/accounts" class="shortcut-link"><span class="shortcut-icon shortcut-icon--green"><UsersRound :size="17" /></span><span><strong>账户管理</strong><small>查询、开户和冻结账户</small></span><ArrowRight :size="16" /></RouterLink>
          <RouterLink to="/admin/refunds" class="shortcut-link"><span class="shortcut-icon shortcut-icon--amber"><CircleDollarSign :size="17" /></span><span><strong>退款处理</strong><small>充值原路退款和消费冲正</small></span><ArrowRight :size="16" /></RouterLink>
        </article>
      </section>
      <p class="admin-safety-note"><span /> 可用余额合计 ¥ {{ accountSummary.totalAvailableBalance }}。退款状态以支付渠道与账户账务确认结果为准。</p>
    </template>
    <ApiPendingState v-else />
  </template>
</template>
