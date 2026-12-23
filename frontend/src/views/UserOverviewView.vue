<script setup lang="ts">
import { ArrowDownLeft, ArrowRight, ArrowUpRight, ClipboardList, CreditCard, Plus, WalletCards } from '@lucide/vue'
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type BalanceSummary } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const balance = ref<BalanceSummary>()
const loading = ref(true)
const error = ref('')

onMounted(async () => {
  if (session.isDemo) return
  try {
    balance.value = await portalApi.getBalance()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '余额读取失败，请稍后重试。'
  } finally {
    loading.value = false
  }
})

const transactions = [
  { merchant: '东区一食堂 · 一楼', category: '餐饮消费', time: '今天 12:06', amount: '−18.50', icon: ArrowUpRight },
  { merchant: '校园便利店', category: '生活消费', time: '今天 09:42', amount: '−6.80', icon: ArrowUpRight },
  { merchant: '校园卡充值', category: '账户充值', time: '12月15日 18:20', amount: '+200.00', icon: ArrowDownLeft },
]

</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="个人中心" title="服务总览" description="查看校园卡余额、近期消费与账户动态。">
      <RouterLink class="button button--primary" to="/me/recharge"><Plus :size="16" /> 申请充值</RouterLink>
    </PageHeading>

    <section class="overview-grid">
      <article class="balance-card">
        <div class="balance-card__top">
          <span class="balance-card__label"><WalletCards :size="16" /> 当前可用余额</span>
          <span class="balance-card__status"><span /> 使用中</span>
        </div>
        <div class="balance-amount"><span>¥</span> 286.50</div>
        <div class="balance-card__bottom">
          <span>校园卡 ···· 2086</span>
          <RouterLink to="/me/transactions">查看账单 <ArrowRight :size="14" /></RouterLink>
        </div>
      </article>

      <article class="quick-card panel">
        <div class="section-title"><div><span class="eyebrow">快捷服务</span><h2>常用功能</h2></div></div>
        <div class="quick-actions">
          <RouterLink class="quick-action" to="/me/recharge">
            <span class="quick-action__icon quick-action__icon--green"><Plus :size="19" /></span>
            <span><strong>申请充值</strong><small>为校园卡补充余额</small></span>
            <ArrowRight :size="16" />
          </RouterLink>
          <RouterLink class="quick-action" to="/me/transactions">
            <span class="quick-action__icon quick-action__icon--blue"><CreditCard :size="19" /></span>
            <span><strong>消费记录</strong><small>查看每一笔账户变动</small></span>
            <ArrowRight :size="16" />
          </RouterLink>
          <RouterLink class="quick-action" to="/me/cards">
            <span class="quick-action__icon quick-action__icon--blue"><WalletCards :size="19" /></span>
            <span><strong>卡片服务</strong><small>查询状态、挂失或申请补办</small></span>
            <ArrowRight :size="16" />
          </RouterLink>
          <RouterLink class="quick-action" to="/me/services">
            <span class="quick-action__icon quick-action__icon--green"><ClipboardList :size="19" /></span>
            <span><strong>办事服务</strong><small>预约领卡与自助业务办理</small></span>
            <ArrowRight :size="16" />
          </RouterLink>
        </div>
      </article>
    </section>

    <section class="content-grid content-grid--single">
      <article class="panel recent-panel">
        <div class="section-title">
          <div><span class="eyebrow">账户动态</span><h2>最近记录</h2></div>
          <RouterLink class="text-link" to="/me/transactions">全部记录 <ArrowRight :size="14" /></RouterLink>
        </div>
        <div class="transaction-list">
          <div v-for="item in transactions" :key="item.merchant + item.time" class="transaction-row">
            <span class="transaction-row__icon" :class="{ 'transaction-row__icon--credit': item.amount.startsWith('+') }"><component :is="item.icon" :size="16" /></span>
            <div class="transaction-row__detail"><strong>{{ item.merchant }}</strong><span>{{ item.category }} <i>·</i> {{ item.time }}</span></div>
            <strong class="transaction-row__amount" :class="{ 'amount-positive': item.amount.startsWith('+') }">{{ item.amount }}</strong>
          </div>
        </div>
      </article>
    </section>
  </template>
  <template v-else>
    <PageHeading eyebrow="个人中心" title="服务总览" description="查看校园卡余额和账户状态。" />
    <section v-if="loading" class="panel loading-state">正在读取账户信息…</section>
    <section v-else-if="error" class="panel error-state">{{ error }}</section>
    <section v-else-if="balance" class="real-balance-grid">
      <article class="balance-card">
        <div class="balance-card__top"><span class="balance-card__label"><WalletCards :size="16" /> 当前可用余额</span><span class="balance-card__status"><span /> {{ balance.availableBalance }}</span></div>
        <div class="balance-amount"><span>¥</span> {{ balance.availableBalance }}</div>
        <div class="balance-card__bottom"><span>{{ balance.currency }} 账户</span><RouterLink to="/me/transactions">查看账单 <ArrowRight :size="14" /></RouterLink></div>
      </article>
      <article class="panel real-balance-details"><span class="eyebrow">账户明细</span><h2>余额构成</h2><dl><div><dt>账面余额</dt><dd>¥ {{ balance.bookBalance }}</dd></div><div><dt>可用余额</dt><dd>¥ {{ balance.availableBalance }}</dd></div><div><dt>预留余额</dt><dd>¥ {{ balance.reservedBalance }}</dd></div></dl><RouterLink class="button button--primary" to="/me/transactions">查看消费记录</RouterLink></article>
    </section>
    <ApiPendingState v-else />
  </template>
</template>
