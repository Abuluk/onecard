<script setup lang="ts">
import { ArrowRight, ArrowUpRight, CircleDollarSign, Clock3, CreditCard, UsersRound } from '@lucide/vue'
import { RouterLink } from 'vue-router'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const pendingRows = [
  { name: '陈同学', id: '2024100862', reason: '重复扣款', amount: '¥ 18.00', time: '12:32' },
  { name: '周同学', id: '2023100241', reason: '支付后未到账', amount: '¥ 50.00', time: '11:48' },
  { name: '李同学', id: '2025101137', reason: '商户撤销交易', amount: '¥ 12.50', time: '10:15' },
]
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="管理工作台" title="运营总览" description="查看账户运营情况和待处理事项。">
      <span class="date-chip"><Clock3 :size="15" /> 2026年12月17日</span>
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
        <RouterLink to="/admin/refunds" class="shortcut-link"><span class="shortcut-icon shortcut-icon--amber"><CircleDollarSign :size="17" /></span><span><strong>退款处理</strong><small>核对并处理退款申请</small></span><ArrowRight :size="16" /></RouterLink>
      </article>
    </section>
    <p class="admin-safety-note"><span /> 退款处理需核对原支付订单，并记录操作原因。</p>
  </template>
  <template v-else><ApiPendingState /></template>
</template>
