<script setup lang="ts">
import { ArrowDownToLine, RefreshCw } from '@lucide/vue'
import { computed, ref } from 'vue'

import type { VoucherSettlement } from '@/data/vouchers'
import type { VoucherSettlementBatch, VoucherSettlementItem, VoucherSettlementPayment } from '@/api/portal'

const props = defineProps<{
  rows: VoucherSettlement[]
  demo?: boolean
  batches?: VoucherSettlementBatch[]
  items?: VoucherSettlementItem[]
  payments?: VoucherSettlementPayment[]
  selectedBatchId?: string
  businessDay?: string
  loading?: boolean
}>()
const emit = defineEmits<{
  reconcile: [row: VoucherSettlement]
  export: []
  'update:businessDay': [day: string]
  selectBatch: [batchId: string]
  generate: []
  recheck: [batch: VoucherSettlementBatch, reason: string]
  recordPayment: [payload: { item: VoucherSettlementItem; amount: string; paymentReference: string; paidAt: string; comment: string }]
}>()

const pendingCount = computed(() => props.rows.filter((item) => item.status === '待对账').length)
const recheckReason = ref('')
const paymentItemId = ref('')
const paymentAmount = ref('')
const paymentReference = ref('')
const paymentComment = ref('')
const paymentTime = ref(new Date().toISOString().slice(0, 16))
const activeBatch = computed(() => props.batches?.find((batch) => batch.batchId === props.selectedBatchId))

function submitPayment(item: VoucherSettlementItem): void {
  emit('recordPayment', {
    item,
    amount: paymentAmount.value,
    paymentReference: paymentReference.value,
    paidAt: new Date(paymentTime.value).toISOString(),
    comment: paymentComment.value,
  })
  paymentItemId.value = ''
}

function statusLabel(status: string): string {
  if (status === 'PAID') return '已付清'
  if (status === 'PARTIALLY_PAID') return '部分付款'
  if (status === 'OVERPAID') return '超额付款'
  return '待付款'
}
</script>

<template>
  <template v-if="props.demo">
    <section class="voucher-redemption-summary">
      <article class="panel">
        <span>待对账商户</span><strong>{{ pendingCount }}</strong><small>按商户与营业窗口拆分</small>
      </article>
      <article class="panel">
        <span>今日券抵扣</span><strong>¥ 14,252.00</strong><small>消费核销汇总</small>
      </article>
      <article class="panel">
        <span>待结算金额</span><strong>¥ 38,660.00</strong><small>校验后进入结算流程</small>
      </article>
    </section>
    <section class="panel voucher-table-panel">
      <div class="section-title voucher-section-heading">
        <div><span class="eyebrow">独立清分与对账</span><h2>商户结算</h2></div>
        <button class="button button--secondary" type="button" @click="emit('export')"><ArrowDownToLine :size="15" /> 导出报表</button>
      </div>
      <div class="voucher-report-filters"><span>统计日期 <strong>2026-12-21</strong></span><span>维度 <strong>时间 · 商户 · 券种</strong></span><span>范围 <strong>全校消费终端</strong></span></div>
      <div class="table-scroll">
        <table class="data-table voucher-table">
          <thead><tr><th>商户</th><th>营业窗口</th><th>核销笔数</th><th>券抵扣金额</th><th>应结金额</th><th>对账状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.merchant">
              <td><strong>{{ row.merchant }}</strong></td><td>{{ row.windows }} 个</td><td>{{ row.orders.toLocaleString() }}</td>
              <td>{{ row.discount }}</td><td><strong>{{ row.payable }}</strong></td>
              <td><span class="voucher-status" :class="row.status === '已核对' ? 'voucher-status--active' : 'voucher-status--pending'">{{ row.status }}</span></td>
              <td><button v-if="row.status === '待对账'" class="table-action" type="button" @click="emit('reconcile', row)">模拟核对</button><span v-else class="muted">已完成</span></td>
            </tr>
            <tr v-if="!rows.length"><td colspan="7" class="empty-state">暂无已导入的餐券核销结算记录。</td></tr>
          </tbody>
        </table>
      </div>
      <p class="voucher-inline-hint">按时间、商户和券种查看消费与核销报表。核对状态为演示操作，不会触发真实资金结算。</p>
    </section>
  </template>

  <template v-else>
    <section class="panel voucher-table-panel">
      <div class="section-title voucher-section-heading">
        <div><span class="eyebrow">清算与审计</span><h2>餐券商户应结</h2></div>
        <div class="voucher-row-actions">
          <button class="button button--secondary" type="button" :disabled="!items?.length" @click="emit('export')"><ArrowDownToLine :size="15" /> 导出报表</button>
          <button class="button button--quiet" type="button" :disabled="loading || !!activeBatch" @click="emit('generate')"><RefreshCw :size="15" /> {{ activeBatch ? '报表已生成' : '生成当日报表' }}</button>
        </div>
      </div>
      <div class="voucher-report-filters voucher-settlement-controls">
        <label>营业日 <input type="date" :value="businessDay" @change="emit('update:businessDay', ($event.target as HTMLInputElement).value)" /></label>
        <label v-if="batches?.length">报表版本
          <select :value="selectedBatchId" @change="emit('selectBatch', ($event.target as HTMLSelectElement).value)">
            <option v-for="batch in batches" :key="batch.batchId" :value="batch.batchId">第 {{ batch.revision + 1 }} 版 · {{ batch.batchId.slice(0, 8) }}</option>
          </select>
        </label>
        <span v-if="activeBatch">来源 {{ activeBatch.sourceCount }} 笔 · 摘要 {{ activeBatch.sourceSha256.slice(0, 16) }}…</span>
      </div>
      <div v-if="activeBatch" class="voucher-redemption-summary">
        <article class="panel"><span>消费总额</span><strong>¥{{ activeBatch.totalPurchaseAmount }}</strong><small>{{ activeBatch.merchantCount }} 个商户 / 窗口</small></article>
        <article class="panel"><span>券抵扣应结</span><strong>¥{{ activeBatch.totalVoucherAmount }}</strong><small>由核销流水快照生成</small></article>
        <article class="panel"><span>持卡人支付</span><strong>¥{{ activeBatch.totalAccountAmount }}</strong><small>不计入商户券应结付款</small></article>
        <article class="panel"><span>已登记付款</span><strong>¥{{ activeBatch.totalPaidAmount }}</strong><small>{{ statusLabel(activeBatch.status) }}</small></article>
      </div>
      <div v-if="activeBatch" class="voucher-recheck-row">
        <span>快照时间 {{ activeBatch.snapshotAt }} · 创建人 {{ activeBatch.createdBy }}</span>
        <div><input v-model="recheckReason" aria-label="重算原因" placeholder="重算原因" /><button class="button button--secondary" type="button" :disabled="!recheckReason.trim() || loading || activeBatch.batchId !== batches?.[0]?.batchId" @click="emit('recheck', activeBatch, recheckReason.trim())">生成新版本</button></div>
      </div>
      <div class="table-scroll">
        <table class="data-table voucher-table">
          <thead><tr><th>商户 / 窗口</th><th>终端</th><th>核销笔数</th><th>消费总额</th><th>券应结</th><th>已付 / 未付</th><th>付款凭证</th></tr></thead>
          <tbody>
            <tr v-for="item in items" :key="item.itemId">
              <td><strong>{{ item.merchantName }}</strong><small class="cell-subtext">{{ item.windowName }}</small></td>
              <td>{{ item.tenantId }} / {{ item.terminalId }}</td><td>{{ item.redemptionCount }}</td>
              <td>¥{{ item.purchaseAmount }}</td><td><strong>¥{{ item.voucherAmount }}</strong></td>
              <td>¥{{ item.paidAmount }} / ¥{{ item.outstandingAmount }}<small class="cell-subtext">{{ statusLabel(item.status) }}</small></td>
              <td>
                <details v-if="payments?.some((payment) => payment.originItemId === item.originItemId)" class="voucher-payment-history">
                  <summary>查看 {{ payments?.filter((payment) => payment.originItemId === item.originItemId).length ?? 0 }} 条凭证</summary>
                  <article v-for="payment in payments?.filter((candidate) => candidate.originItemId === item.originItemId)" :key="payment.paymentId">
                    <strong>¥{{ payment.amount }} · {{ payment.paymentReference }}</strong>
                    <small>{{ payment.paidAt }} · {{ payment.paidBy }}</small>
                    <small>{{ payment.comment }}</small>
                  </article>
                </details>
                <button v-if="item.outstandingAmount !== '0.00' && item.outstandingAmount !== '0' && activeBatch?.batchId === batches?.[0]?.batchId" class="table-action" type="button" @click="paymentItemId = paymentItemId === item.itemId ? '' : item.itemId">登记付款</button>
                <span v-else-if="item.outstandingAmount !== '0.00' && item.outstandingAmount !== '0'" class="muted">旧修订只读</span>
                <form v-if="paymentItemId === item.itemId" class="voucher-payment-form" @submit.prevent="submitPayment(item)">
                  <input v-model="paymentAmount" required inputmode="decimal" aria-label="付款金额" placeholder="金额" />
                  <input v-model="paymentReference" required aria-label="付款凭证编号" placeholder="凭证编号" />
                  <input v-model="paymentTime" required type="datetime-local" aria-label="付款时间" />
                  <input v-model="paymentComment" required aria-label="付款备注" placeholder="付款备注" />
                  <button class="button button--secondary" type="submit">保存凭证</button>
                </form>
                <span v-else-if="item.status === 'PAID'" class="muted">已登记</span>
              </td>
            </tr>
            <tr v-if="!items?.length"><td colspan="7" class="empty-state">{{ loading ? '正在读取应结明细…' : '当前营业日没有应结明细。生成批次前请确认商户与终端窗口映射已维护。' }}</td></tr>
          </tbody>
        </table>
      </div>
      <p class="voucher-inline-hint">付款凭证只记录线下已完成付款，不会调用银行或支付渠道。重算会生成新修订并保留原付款凭证关联。</p>
    </section>
  </template>
</template>
