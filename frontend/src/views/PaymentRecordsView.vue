<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type AdminRechargeOrder, type OwnRechargeRefund } from '@/api/portal'
import AccountActivityNav from '@/components/AccountActivityNav.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const { admin = false, accountId = '' } = defineProps<{ admin?: boolean; accountId?: string }>()
const session = useSessionStore()
const page = ref(0)
const size = 8
const total = ref(0)
const status = ref('')
const rows = ref<(AdminRechargeOrder | OwnRechargeRefund)[]>([])
const loading = ref(false)
const selected = ref<AdminRechargeOrder | OwnRechargeRefund>()
const error = ref('')
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })
const orderStatuses: Record<string, string> = {
  CREATED: '待提交', SUBMITTING: '提交中', PENDING: '待支付', SUCCEEDED: '已支付',
  FAILED: '支付失败', UNKNOWN: '待确认', CLOSED: '已关闭',
}
const refundStatuses: Record<string, string> = {
  REFUND_REQUESTED: '已登记', REFUND_SUBMITTED: '已提交渠道', REFUND_PENDING: '渠道处理中',
  REFUND_SUCCEEDED: '渠道已退款', REFUND_FAILED: '退款失败', REFUND_UNKNOWN: '待确认', REVERSED: '退款已完成',
}
const accountStatuses: Record<string, string> = {
  NOT_SUBMITTED: '未入账', POSTED: '已入账', REJECTED: '入账失败', UNKNOWN: '待确认',
}

type SortColumn = 'amount' | 'createdAt'
const sortColumn = ref<SortColumn>('createdAt')
const descending = ref(true)
const displayRows = computed(() => [...rows.value].sort((left, right) => {
  const difference = sortColumn.value === 'amount'
    ? Number(left.amount) - Number(right.amount)
    : Date.parse(left.createdAt) - Date.parse(right.createdAt)
  return descending.value ? -difference : difference
}))

function sort(column: SortColumn): void {
  descending.value = sortColumn.value === column ? !descending.value : true
  sortColumn.value = column
}

function sortOrder(column: SortColumn): 'ascending' | 'descending' | 'none' {
  if (sortColumn.value !== column) return 'none'
  return descending.value ? 'descending' : 'ascending'
}

let sequence = 0
async function load(): Promise<void> {
  if (session.isDemo) return
  const version = ++sequence
  loading.value = true
  error.value = ''
  try {
    const result = admin
      ? await portalApi.getAdminRechargeOrders(page.value, size, status.value, accountId)
      : await portalApi.getOwnRechargeRefunds(page.value, size)
    if (version !== sequence) return
    rows.value = result.items
    total.value = result.totalElements
  } catch (cause) {
    if (version === sequence) error.value = cause instanceof Error ? cause.message : '记录读取失败。'
  } finally {
    if (version === sequence) loading.value = false
  }
}
function tone(value: string): string {
  if (['SUCCEEDED', 'REVERSED', 'REFUND_SUCCEEDED'].includes(value)) return 'positive'
  if (['FAILED', 'REFUND_FAILED'].includes(value)) return 'danger'
  return value === 'CLOSED' ? 'neutral' : 'pending'
}

function filter(): void {
  if (page.value === 0) void load()
  else page.value = 0
}
watch(() => accountId, filter)
watch(page, load, { immediate: true })
</script>

<template>
  <PageHeading v-if="!accountId" :title="admin ? '充值订单' : '充值退款记录'"
    :description="admin ? '查看充值订单的支付和入账状态。' : '查询原充值订单的退款金额与处理进度。'" />
  <AccountActivityNav v-if="!admin" />
  <section class="panel table-panel" :aria-label="admin ? '充值订单' : '退款记录'">
    <div class="section-title">
      <h2>{{ admin ? '订单列表' : '退款列表' }}</h2>
      <div class="record-actions">
        <select v-if="admin" v-model="status" aria-label="支付状态" class="real-select" @change="filter">
          <option value="">全部支付状态</option>
          <option v-for="(label, key) in orderStatuses" :key="key" :value="key">{{ label }}</option>
        </select>
        <button type="button" class="button button--secondary" :disabled="loading || session.isDemo" @click="load">刷新</button>
      </div>
    </div>
    <p v-if="session.isDemo" class="empty-state">请登录后查看真实订单。</p>
    <p v-else-if="loading" class="loading-state" role="status">正在读取记录…</p>
    <p v-else-if="error" class="error-inline" role="alert">{{ error }}</p>
    <template v-else>
      <div v-if="rows.length" class="table-scroll" tabindex="0" role="region" :aria-label="admin ? '充值订单表格' : '退款记录表格'">
        <table class="data-table record-table">
          <thead><tr>
            <th scope="col">原充值订单</th>
            <th scope="col" :aria-sort="sortOrder('amount')">
              <button class="table-sort" type="button" @click="sort('amount')">{{ admin ? '订单金额' : '退款金额' }}<span aria-hidden="true">{{ sortColumn === 'amount' ? (descending ? ' ↓' : ' ↑') : ' ↕' }}</span></button>
            </th>
            <th scope="col">处理状态</th>
            <th scope="col" :aria-sort="sortOrder('createdAt')">
              <button class="table-sort" type="button" @click="sort('createdAt')">创建时间<span aria-hidden="true">{{ sortColumn === 'createdAt' ? (descending ? ' ↓' : ' ↑') : ' ↕' }}</span></button>
            </th>
            <th scope="col">操作</th>
          </tr></thead>
          <tbody>
            <tr v-for="row in displayRows" :key="'refundId' in row ? row.refundId : row.paymentId">
              <td>
                <strong class="file-reference">{{ row.merchantOrderNo }}</strong>
                <div class="muted">{{ row.channelId }}</div>
              </td>
              <td class="amount-cell">{{ row.currency }} {{ row.amount }}</td>
              <td v-if="'platformStatus' in row">
                <span :class="['portal-status', 'portal-status--' + tone(row.platformStatus)]">{{ orderStatuses[row.platformStatus] ?? row.platformStatus }}</span>
                <div class="muted">{{ accountStatuses[row.accountStatus] ?? row.accountStatus }}</div>
              </td>
              <td v-else>
                <span :class="['portal-status', 'portal-status--' + tone(row.refundStatus)]">{{ refundStatuses[row.refundStatus] ?? row.refundStatus }}</span>
                <div v-if="row.refundStatus === 'REFUND_SUCCEEDED'" class="muted">账户账务待确认</div>
              </td>
              <td class="table-date">{{ date.format(new Date(row.createdAt)) }}</td>
              <td><button type="button" class="button button--quiet" :aria-label="`查看订单 ${row.merchantOrderNo} 详情`"
                @click="selected = row">查看详情</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty-state">{{ admin ? '暂无符合条件的充值订单。' : '暂无充值退款记录。' }}</p>
      <div v-if="total > size" class="portal-pages">
        <button class="button button--secondary" type="button" :disabled="page === 0" @click="page--">上一页</button>
        <span>第 {{ page + 1 }} 页 · 共 {{ total }} 笔 · 表头排序作用于本页</span>
        <button class="button button--secondary" type="button" :disabled="(page + 1) * size >= total" @click="page++">下一页</button>
      </div>
    </template>
  </section>
  <PortalDialog v-if="selected" :title="admin ? '充值订单详情' : '充值退款详情'" @close="selected = undefined">
    <dl class="record-detail">
      <div><dt>{{ admin ? '订单金额' : '退款金额' }}</dt><dd>{{ selected.currency }} {{ selected.amount }}</dd></div>
      <div><dt>商户订单号</dt><dd class="file-reference">{{ selected.merchantOrderNo }}</dd></div>
      <div><dt>充值订单编号</dt><dd class="file-reference">{{ selected.paymentId }}</dd></div>
      <div v-if="'refundId' in selected"><dt>退款编号</dt><dd class="file-reference">{{ selected.refundId }}</dd></div>
      <div v-if="'platformStatus' in selected"><dt>支付状态</dt><dd>{{ orderStatuses[selected.platformStatus] ?? selected.platformStatus }}</dd></div>
      <div v-else><dt>退款状态</dt><dd>{{ refundStatuses[selected.refundStatus] ?? selected.refundStatus }}</dd></div>
      <div><dt>支付渠道</dt><dd>{{ selected.channelId }}</dd></div>
      <div><dt>创建时间</dt><dd>{{ date.format(new Date(selected.createdAt)) }}</dd></div>
      <div v-if="'updatedAt' in selected"><dt>最近更新</dt><dd>{{ date.format(new Date(selected.updatedAt)) }}</dd></div>
    </dl>
    <RouterLink v-if="'accountId' in selected && !accountId" class="button button--secondary"
      :to="`/admin/accounts/${selected.accountId}?section=recharge`" @click="selected = undefined">查看所属账户</RouterLink>
  </PortalDialog>
</template>

<style scoped>
.record-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.record-actions select { width: auto; min-height: 34px; }
.record-table tbody td { padding-block: 5px; }
.record-table td .muted { font-size: 11px; }
.table-sort { border: 0; background: transparent; color: inherit; font: inherit; padding: 3px 0; cursor: pointer; white-space: nowrap; }
.record-detail { display: grid; gap: 10px; margin: 0 0 16px; }
.record-detail > div { display: grid; grid-template-columns: 7em 1fr; gap: 8px; }
.record-detail dt { color: var(--muted); }
.record-detail dd { margin: 0; overflow-wrap: anywhere; }
</style>
