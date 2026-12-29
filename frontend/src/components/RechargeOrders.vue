<script setup lang="ts">
import { ChevronRight, History, RefreshCw } from '@lucide/vue'
import { ref } from 'vue'

import type { RechargeOrder } from '@/api/portal'

const props = defineProps<{
  items: RechargeOrder[]
  page: number
  pages: number
  channelLabels: Record<string, string>
  order?: RechargeOrder
  loading?: boolean
  opening?: boolean
  demo?: boolean
  error?: string
  orderError?: string
}>()
const emit = defineEmits<{ open: [orderId: string]; page: [page: number] }>()
const orderId = ref('')
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })

function channelLabel(channelId: string): string {
  return props.channelLabels[channelId] ?? (channelId.startsWith('ALIPAY') ? '支付宝' : '充值订单')
}

function updatedAt(value: string): string {
  const time = new Date(value)
  return Number.isNaN(time.getTime()) ? '更新时间未知' : date.format(time)
}

function status(order: RechargeOrder): { label: string; tone: string } {
  if (order.status === 'FAILED' || order.accountStatus === 'REJECTED') return { label: '处理失败', tone: 'danger' }
  if (order.status === 'CLOSED') return { label: '已关闭', tone: 'neutral' }
  if (order.accountStatus === 'POSTED') return { label: '已到账', tone: 'success' }
  if (order.channelStatus === 'SUCCEEDED') return { label: '待入账', tone: 'pending' }
  if (order.status === 'PENDING') return { label: '待支付', tone: 'pending' }
  return { label: '确认中', tone: 'pending' }
}
</script>

<template>
  <section class="panel recharge-records" aria-labelledby="recharge-records-title">
    <header class="recharge-records__heading">
      <h2 id="recharge-records-title"><History :size="17" aria-hidden="true" /> 充值记录</h2>
      <button
        v-if="!demo"
        class="icon-button"
        type="button"
        aria-label="刷新记录"
        title="刷新记录"
        :disabled="loading"
        @click="emit('page', page)"
      >
        <RefreshCw :size="16" aria-hidden="true" />
      </button>
    </header>

    <p v-if="orderError" class="error-inline" role="alert">{{ orderError }}</p>
    <section v-if="order" id="recharge-order-detail" class="recharge-records__detail" tabindex="-1" aria-labelledby="recharge-detail-title">
      <div class="recharge-records__line">
        <h3 id="recharge-detail-title">订单详情</h3>
        <span :class="['recharge-badge', 'recharge-badge--' + status(order).tone]" role="status">{{ status(order).label }}</span>
      </div>
      <p class="recharge-records__amount">¥{{ order.amount }}</p>
      <dl>
        <div><dt>支付方式</dt><dd>{{ channelLabel(order.channelId) }}</dd></div>
        <div><dt>订单号</dt><dd>{{ order.orderId }}</dd></div>
      </dl>
      <p v-if="order.channelStatus === 'SUCCEEDED' && order.accountStatus !== 'POSTED' && order.accountStatus !== 'REJECTED'" class="recharge-records__hint">支付已确认，账户入账处理中。</p>
      <slot />
    </section>

    <div :aria-busy="loading">
      <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
      <p v-else-if="loading && !items.length" class="recharge-records__empty" role="status">正在读取充值记录…</p>
      <p v-else-if="!items.length" class="recharge-records__empty">暂无充值记录。</p>
      <ul v-else class="recharge-records__list">
        <li v-for="item in items" :key="item.orderId">
          <button
            class="recharge-records__item"
            type="button"
            :aria-current="item.orderId === order?.orderId || undefined"
            :disabled="opening"
            @click="emit('open', item.orderId)"
          >
            <span>
              <strong>¥{{ item.amount }}</strong>
              <small>{{ channelLabel(item.channelId) }} · {{ updatedAt(item.updatedAt) }}</small>
            </span>
            <span :class="['recharge-badge', 'recharge-badge--' + status(item).tone]">{{ status(item).label }}</span>
            <ChevronRight :size="15" aria-hidden="true" />
          </button>
        </li>
      </ul>
    </div>

    <nav v-if="pages > 1" class="recharge-records__pagination" aria-label="充值记录分页">
      <button class="button button--quiet" type="button" :disabled="page === 0 || loading" @click="emit('page', page - 1)">上一页</button>
      <span>{{ page + 1 }} / {{ pages }}</span>
      <button class="button button--quiet" type="button" :disabled="page + 1 >= pages || loading" @click="emit('page', page + 1)">下一页</button>
    </nav>
    <details v-if="!demo" class="recharge-records__lookup">
      <summary>按订单号查找</summary>
      <form @submit.prevent="orderId && emit('open', orderId)">
        <input v-model.trim="orderId" class="real-select" aria-label="订单号" placeholder="输入订单 UUID" autocomplete="off" required />
        <button class="button button--secondary" type="submit" :disabled="opening || !orderId">查询订单</button>
      </form>
    </details>
  </section>
</template>

<style scoped>
.recharge-records { min-width: 0; padding: 20px; }
.recharge-records__heading, .recharge-records__line, .recharge-records__pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.recharge-records__heading h2 { display: flex; align-items: center; gap: 8px; margin: 0; font-size: 17px; }
.recharge-records__heading svg { color: var(--green); }
.recharge-records__detail {
  margin: 12px 0;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--canvas);
  scroll-margin-top: 80px;
}
.recharge-records__detail h3 { margin: 0; font-size: 14px; }
.recharge-records__amount { margin: 4px 0 10px; font-size: 24px; font-weight: 700; line-height: 1.2; }
.recharge-records__detail dl { display: grid; gap: 5px; margin: 0 0 10px; font-size: 13px; }
.recharge-records__detail dl div { display: grid; grid-template-columns: 64px minmax(0, 1fr); gap: 8px; }
.recharge-records__detail dd { margin: 0; overflow-wrap: anywhere; }
.recharge-records__detail dt, .recharge-records__empty, .recharge-records__hint { color: var(--ink-soft); }
.recharge-records__hint, .recharge-records__empty { margin: 10px 0 0; font-size: 13px; }
.recharge-records__list { padding: 0; margin: 8px 0 0; list-style: none; }
.recharge-records__list li + li { border-top: 1px solid var(--line); }
.recharge-records__item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 10px 4px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.recharge-records__item:hover, .recharge-records__item[aria-current='true'] { background: var(--green-soft); }
.recharge-records__item strong { display: block; overflow-wrap: anywhere; }
.recharge-records__item small { display: block; color: var(--ink-soft); font-size: 12px; }
.recharge-records__item > svg { color: var(--ink-soft); }
.recharge-badge { padding: 3px 8px; border-radius: 6px; font-size: 12px; font-weight: 600; white-space: nowrap; }
.recharge-badge--success { background: var(--green-soft); color: var(--green-dark); }
.recharge-badge--pending { background: #f8efe0; color: #795020; }
.recharge-badge--danger { background: #f8e9e5; color: #8e3b2d; }
.recharge-badge--neutral { background: #eef1ef; color: var(--ink-soft); }
.recharge-records__pagination { margin-top: 8px; font-size: 13px; color: var(--ink-soft); }
.recharge-records__lookup { margin-top: 12px; border-top: 1px solid var(--line); padding-top: 12px; }
.recharge-records__lookup summary { width: fit-content; color: var(--green); font-size: 13px; cursor: pointer; }
.recharge-records__lookup form { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; margin-top: 12px; }
.recharge-records__lookup input { width: 100%; min-width: 0; margin: 0; }
</style>
