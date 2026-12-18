<script setup lang="ts">
import { Search } from '@lucide/vue'
import { onMounted, reactive, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type AdminPaymentRefund, type AdminRefundablePayment, type AdminTransaction, type AdminTransactionReversalRequest } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const searchText = ref('')
const paymentRefunds = ref<AdminPaymentRefund[]>([])
const refundablePayments = ref<AdminRefundablePayment[]>([])
const refundablePaymentTotal = ref(0)
const refundablePaymentPage = ref(0)
const refundablePaymentSearch = ref('')
const transactions = ref<AdminTransaction[]>([])
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const paymentRefundDraft = reactive({ paymentId: '', refundRequestNo: '', amount: '', reason: '' })
const transactionRefund = ref<{ original: AdminTransaction; operationId: string; amount: string; reason: string }>()
const transactionSearch = ref('')
const refunds = [
  { id: 'RF-20261217-031', name: '陈思远', account: '2024100862', reason: '重复扣款', amount: '18.00', status: '待核对', time: '12-17 12:32' },
  { id: 'RF-20261217-028', name: '周雨桐', account: '2023100241', reason: '支付后未到账', amount: '50.00', status: '待核对', time: '12-17 11:48' },
  { id: 'RF-20261217-019', name: '李明哲', account: '2025101137', reason: '商户撤销交易', amount: '12.50', status: '待核对', time: '12-17 10:15' },
]

onMounted(() => {
  if (!session.isDemo) void loadRefundWorkspace()
})

async function loadRefundWorkspace(page = refundablePaymentPage.value): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [paymentData, candidateData, transactionData] = await Promise.all([
      portalApi.getAdminPaymentRefunds(),
      portalApi.getAdminRefundablePayments(page, 20, refundablePaymentSearch.value),
      portalApi.getAdminTransactions(0, 20, transactionSearch.value),
    ])
    paymentRefunds.value = paymentData.items
    refundablePayments.value = candidateData.items
    refundablePaymentTotal.value = candidateData.totalElements
    refundablePaymentPage.value = candidateData.page
    if (!candidateData.items.some((payment) => payment.paymentId === paymentRefundDraft.paymentId)) {
      paymentRefundDraft.paymentId = ''
    }
    transactions.value = transactionData.items
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '退款和交易记录读取失败。'
  } finally {
    loading.value = false
  }
}

function selectRefundablePayment(paymentId: string): void {
  paymentRefundDraft.paymentId = paymentId
  const selected = refundablePayments.value.find((payment) => payment.paymentId === paymentId)
  paymentRefundDraft.amount = selected?.refundableAmount ?? ''
}

function searchRefundablePayments(): void {
  void loadRefundWorkspace(0)
}

function refreshRefundWorkspace(): void {
  void loadRefundWorkspace()
}

async function createPaymentRefund(): Promise<void> {
  if (!paymentRefundDraft.refundRequestNo) paymentRefundDraft.refundRequestNo = crypto.randomUUID()
  saving.value = true
  error.value = ''
  try {
    await portalApi.createAdminPaymentRefund({
      paymentId: paymentRefundDraft.paymentId,
      refundRequestNo: paymentRefundDraft.refundRequestNo,
      amount: paymentRefundDraft.amount,
      currency: 'CNY',
      reason: paymentRefundDraft.reason,
    })
    Object.assign(paymentRefundDraft, { paymentId: '', refundRequestNo: '', amount: '', reason: '' })
    await loadRefundWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值原路退款请求失败。相同请求重试时会沿用退款请求编号。'
  } finally {
    saving.value = false
  }
}

function beginTransactionRefund(original: AdminTransaction): void {
  transactionRefund.value = {
    original,
    operationId: crypto.randomUUID(),
    amount: original.amount,
    reason: '',
  }
}

async function createTransactionReversal(): Promise<void> {
  if (!transactionRefund.value) return
  saving.value = true
  error.value = ''
  try {
    const request: AdminTransactionReversalRequest = {
      operationId: transactionRefund.value.operationId,
      amount: transactionRefund.value.amount,
      reason: transactionRefund.value.reason,
    }
    await portalApi.reverseAdminTransaction(transactionRefund.value.original.operationId, request)
    transactionRefund.value = undefined
    await loadRefundWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '消费交易冲正失败。重试时请保持同一请求内容。'
  } finally {
    saving.value = false
  }
}

async function refreshRefund(refundId: string): Promise<void> {
  error.value = ''
  try {
    const updated = await portalApi.refreshAdminPaymentRefund(refundId)
    paymentRefunds.value = paymentRefunds.value.map((item) => item.refundId === refundId ? updated : item)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值退款状态刷新失败。'
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户服务" title="退款处理" description="核对原交易与支付渠道后，按授权流程处理退款。" />
    <div class="refund-warning"><span>!</span><div><strong>退款会影响账户与原支付渠道</strong><p>正式操作需校验原订单状态、累计退款金额和审批权限，并保留审计记录。</p></div></div>
    <section class="panel table-panel">
      <div class="filter-row"><div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索退款申请" placeholder="申请编号、姓名或学号" /></div><button class="button button--quiet" type="button">待核对 <span class="chevron-down">⌄</span></button></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>申请编号</th><th>申请人</th><th>退款原因</th><th class="align-right">金额</th><th>申请时间</th><th>处理状态</th></tr></thead><tbody>
        <tr v-for="row in refunds.filter((item) => `${item.id} ${item.name} ${item.account}`.includes(searchText))" :key="row.id"><td class="muted">{{ row.id }}</td><td><strong>{{ row.name }}</strong><small class="cell-subtext">{{ row.account }}</small></td><td class="muted">{{ row.reason }}</td><td class="align-right amount-cell">¥ {{ row.amount }}</td><td class="muted">{{ row.time }}</td><td><span class="type-pill type-pill--pending">{{ row.status }}</span></td></tr>
      </tbody></table></div>
      <div class="table-footer"><span>共 3 条待核对申请 · 演示数据</span><span class="muted">审批操作待服务端接口接入</span></div>
    </section>
  </template>
  <template v-else>
    <PageHeading eyebrow="资金处理" title="退款处理" description="充值退款按原支付渠道退回，消费退款通过账户账务冲正。" />
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <section class="panel admin-create-panel">
      <h2>发起充值原路退款</h2>
      <div class="search-field admin-refund-payment-search"><Search :size="17" /><input v-model="refundablePaymentSearch" aria-label="搜索可退款充值" placeholder="支付单 UUID、账户 UUID 或商户订单号" @keyup.enter="searchRefundablePayments" /><button class="button button--quiet" type="button" @click="searchRefundablePayments">查询</button></div>
      <form class="admin-form-grid" @submit.prevent="createPaymentRefund">
        <label class="field-label">可退款充值<select :value="paymentRefundDraft.paymentId" class="real-select" required @change="selectRefundablePayment(($event.target as HTMLSelectElement).value)"><option value="" disabled>选择已入账充值</option><option v-for="payment in refundablePayments" :key="payment.paymentId" :value="payment.paymentId">{{ payment.merchantOrderNo }} · {{ payment.channelId }} · 可退 ¥ {{ payment.refundableAmount }} · {{ payment.paymentId }}</option></select></label>
        <label class="field-label">退款金额<input v-model="paymentRefundDraft.amount" class="real-select" required type="number" min="0.01" :max="refundablePayments.find((payment) => payment.paymentId === paymentRefundDraft.paymentId)?.refundableAmount" step="0.01" /></label>
        <label class="field-label">处理原因<input v-model="paymentRefundDraft.reason" class="real-select" required maxlength="256" /></label>
        <button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '处理中…' : '发起退款' }}</button>
      </form>
      <p class="muted">仅支持已支付且已入账的充值。服务端按累计退款上限校验，并在渠道确认后冲正账户入账。</p>
      <div class="table-footer"><span>共 {{ refundablePaymentTotal }} 笔可退款充值</span><div class="pagination"><button type="button" :disabled="loading || refundablePaymentPage === 0" @click="loadRefundWorkspace(refundablePaymentPage - 1)">上一页</button><span class="muted">第 {{ refundablePaymentPage + 1 }} / {{ Math.max(1, Math.ceil(refundablePaymentTotal / 20)) }} 页</span><button type="button" :disabled="loading || (refundablePaymentPage + 1) * 20 >= refundablePaymentTotal" @click="loadRefundWorkspace(refundablePaymentPage + 1)">下一页</button></div></div>
    </section>

    <section class="panel table-panel">
      <div class="section-title"><div><span class="eyebrow">渠道退款</span><h2>充值退款记录</h2></div><button class="button button--quiet" type="button" :disabled="loading" @click="refreshRefundWorkspace">刷新列表</button></div>
      <div v-if="loading" class="loading-state">正在读取退款记录…</div>
      <div v-else class="table-scroll">
        <table class="data-table">
          <thead><tr><th>支付单 / 退款单</th><th>账户</th><th>支付渠道</th><th>退款金额</th><th>渠道状态</th><th>账务状态</th><th>处理时间</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="refund in paymentRefunds" :key="refund.refundId">
              <td><strong>{{ refund.merchantOrderNo }}</strong><small class="cell-subtext">{{ refund.refundId }}</small></td>
              <td class="muted">{{ refund.accountId }}</td>
              <td>{{ refund.channelId }}</td>
              <td class="amount-cell">¥ {{ refund.amount }}</td>
              <td><span class="type-pill">{{ refund.refundStatus }}</span></td>
              <td><span class="type-pill">{{ refund.accountStatus }}</span></td>
              <td class="muted">{{ refund.updatedAt }}</td>
              <td><button class="button button--quiet" type="button" @click="refreshRefund(refund.refundId)">刷新状态</button></td>
            </tr>
            <tr v-if="!paymentRefunds.length"><td colspan="8" class="empty-state">暂无充值退款记录。</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <section class="panel table-panel">
      <div class="section-title"><div><span class="eyebrow">账户冲正</span><h2>已完成消费</h2></div>
        <div class="search-field"><Search :size="17" /><input v-model="transactionSearch" aria-label="搜索交易" placeholder="交易号、账户 UUID 或来源" @keyup.enter="refreshRefundWorkspace" /></div>
        <button class="button button--quiet" type="button" @click="refreshRefundWorkspace">查询</button>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>交易号</th><th>账户</th><th>来源</th><th>金额</th><th>完成时间</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="transaction in transactions" :key="transaction.operationId">
              <td class="muted">{{ transaction.operationId }}</td><td class="muted">{{ transaction.accountId }}</td>
              <td>{{ transaction.sourceType }}<small class="cell-subtext">{{ transaction.sourceRef }}</small></td>
              <td class="amount-cell">¥ {{ transaction.amount }}</td><td class="muted">{{ transaction.occurredAt }}</td>
              <td><button class="button button--quiet" type="button" @click="beginTransactionRefund(transaction)">发起冲正</button></td>
            </tr>
            <tr v-if="!transactions.length"><td colspan="6" class="empty-state">没有可冲正的已完成交易。</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <section v-if="transactionRefund" class="panel admin-status-panel">
      <h2>冲正交易 {{ transactionRefund.original.operationId }}</h2>
      <p>原交易金额 ¥ {{ transactionRefund.original.amount }}，账户 {{ transactionRefund.original.accountId }}</p>
      <label class="field-label">冲正金额<input v-model="transactionRefund.amount" class="real-select" required type="number" min="0.01" :max="transactionRefund.original.amount" step="0.01" /></label>
      <label class="field-label">处理原因<textarea v-model="transactionRefund.reason" class="real-select" required maxlength="256" rows="3" /></label>
      <button class="button button--primary" type="button" :disabled="saving || !transactionRefund.reason.trim()" @click="createTransactionReversal">{{ saving ? '处理中…' : '确认冲正' }}</button>
      <button class="button button--quiet" type="button" @click="transactionRefund = undefined">取消</button>
    </section>
  </template>
</template>
