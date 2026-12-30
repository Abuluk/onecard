<script setup lang="ts">
import { Search } from '@lucide/vue'
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'

import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type AdminClosureRefundQuote, type AdminPaymentRefund, type AdminRefundablePayment, type AdminTransaction, type AdminTransactionReversalRequest } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const route = useRoute()
const tabs = [
  { id: 'records', label: '充值退款记录' },
  { id: 'recharge', label: '发起原路退款' },
  { id: 'reversal', label: '消费冲正' },
] as const
const section = computed(() => tabs.find((tab) => tab.id === route.query.section)?.id ?? 'records')
const closurePayment = computed(() => section.value === 'recharge' && typeof route.query.payment === 'string'
  ? route.query.payment : '')
const closureQuote = ref<AdminClosureRefundQuote>()
const closureConfirm = ref(false)
const closureError = ref('')
const refundLabels: Record<string, string> = {
  REFUND_REQUESTED: '已登记', REFUND_SUBMITTED: '已提交渠道', REFUND_PENDING: '渠道处理中',
  REFUND_SUCCEEDED: '渠道已退款', REFUND_FAILED: '退款失败', REFUND_UNKNOWN: '待确认', REVERSED: '退款已完成',
}
const ledgerLabels: Record<string, string> = {
  NOT_SUBMITTED: '待提交', POSTED: '已入账', REJECTED: '入账失败', UNKNOWN: '待确认',
}
const refundTime = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai' })

function refundTone(status: string): string {
  if (status === 'REVERSED') return 'positive'
  if (status === 'REFUND_FAILED') return 'danger'
  return 'pending'
}

const blockedReasons: Record<string, string> = {
  ACCOUNT_HAS_RESERVATIONS: '此账户仍有终端资金预留，请先结清。',
  CLOSURE_REFUND_BLOCKED: '此账户有退款正在处理。',
  PAYMENT_NOT_REFUNDABLE: '原单当前不支持退款。',
}
const pageSize = 6
const searchText = ref('')
const paymentRefunds = ref<AdminPaymentRefund[]>([])
const refundablePayments = ref<AdminRefundablePayment[]>([])
const total = ref(0)
const currentPage = ref(0)
const refundablePaymentSearch = ref('')
const transactions = ref<AdminTransaction[]>([])
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const reversalError = ref('')
const message = ref('')
const paymentRefundDraft = reactive({ paymentId: '', refundRequestNo: '', amount: '', reason: '' })
const transactionRefund = ref<{ original: AdminTransaction; operationId: string; amount: string; reason: string }>()
const transactionSearch = ref('')
const refunds = [
  { id: 'RF-20261217-031', name: '陈思远', account: '2024100862', reason: '重复扣款', amount: '18.00', status: '待核对', time: '12-17 12:32' },
  { id: 'RF-20261217-028', name: '周雨桐', account: '2023100241', reason: '支付后未到账', amount: '50.00', status: '待核对', time: '12-17 11:48' },
  { id: 'RF-20261217-019', name: '李明哲', account: '2025101137', reason: '商户撤销交易', amount: '12.50', status: '待核对', time: '12-17 10:15' },
]

let loadVersion = 0
watch([section, () => route.query.payment], ([selected, payment]) => {
  message.value = ''
  closureQuote.value = undefined
  closureConfirm.value = false
  closureError.value = ''
  if (selected === 'recharge' && typeof payment === 'string') {
    Object.assign(paymentRefundDraft, { paymentId: '', refundRequestNo: '', amount: '', reason: '' })
  }
  if (!session.isDemo) void loadRefundWorkspace(0)
}, { immediate: true })

async function loadRefundWorkspace(page = currentPage.value): Promise<void> {
  const version = ++loadVersion
  loading.value = true
  error.value = ''
  try {
    if (closurePayment.value) {
      const quote = await portalApi.getAdminClosureRefundQuote(closurePayment.value)
      if (version !== loadVersion) return
      closureQuote.value = quote
      total.value = 0
    } else if (section.value === 'recharge') {
      const data = await portalApi.getAdminRefundablePayments(page, pageSize, refundablePaymentSearch.value)
      if (version !== loadVersion) return
      refundablePayments.value = data.items
      if (!data.items.some((payment) => payment.paymentId === paymentRefundDraft.paymentId)) {
        paymentRefundDraft.paymentId = ''
      }
      total.value = data.totalElements
    } else if (section.value === 'reversal') {
      const data = await portalApi.getAdminTransactions(page, pageSize, transactionSearch.value)
      if (version !== loadVersion) return
      transactions.value = data.items
      total.value = data.totalElements
    } else {
      const data = await portalApi.getAdminPaymentRefunds(page, pageSize)
      if (version !== loadVersion) return
      paymentRefunds.value = data.items
      total.value = data.totalElements
    }
    currentPage.value = page
  } catch (cause) {
    if (version === loadVersion) error.value = cause instanceof Error ? cause.message : '记录读取失败。'
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

async function submitClosureRefund(): Promise<void> {
  const quote = closureQuote.value
  if (saving.value || !quote || Number(quote.refundableAmount) <= 0 || !paymentRefundDraft.reason.trim()) return
  if (!paymentRefundDraft.refundRequestNo) paymentRefundDraft.refundRequestNo = crypto.randomUUID()
  saving.value = true
  closureError.value = ''
  try {
    const refund = await portalApi.createAdminClosureRefund({
      paymentId: quote.paymentId, refundRequestNo: paymentRefundDraft.refundRequestNo,
      amount: quote.refundableAmount, currency: quote.currency, reason: paymentRefundDraft.reason.trim(),
    })
    closureConfirm.value = false
    Object.assign(paymentRefundDraft, { refundRequestNo: '', reason: '' })
    await loadRefundWorkspace(0)
    if (refund.refundStatus === 'REFUND_FAILED') error.value = '本次退款未完成。请查阅退款记录并核对最新可退金额。'
    else message.value = '销户退款已提交，请在退款记录查看渠道和账户处理结果。'
  } catch (cause) {
    closureError.value = cause instanceof Error ? cause.message : '销户退款请求失败。'
  } finally {
    saving.value = false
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
    message.value = '退款已发起，可在充值退款记录中查看渠道与账务状态。'
    await loadRefundWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值原路退款请求失败。相同请求重试时会沿用退款请求编号。'
  } finally {
    saving.value = false
  }
}

function beginTransactionRefund(original: AdminTransaction): void {
  reversalError.value = ''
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
  reversalError.value = ''
  try {
    const request: AdminTransactionReversalRequest = {
      operationId: transactionRefund.value.operationId,
      amount: transactionRefund.value.amount,
      reason: transactionRefund.value.reason,
    }
    await portalApi.reverseAdminTransaction(transactionRefund.value.original.operationId, request)
    transactionRefund.value = undefined
    message.value = '冲正请求已提交。'
    await loadRefundWorkspace()
  } catch (cause) {
    reversalError.value = cause instanceof Error ? cause.message : '消费交易冲正失败。重试时请保持同一请求内容。'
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
      <div class="table-footer"><span>共 3 条待核对申请 · 演示数据</span><span class="muted">按申请时间倒序</span></div>
    </section>
  </template>
  <template v-else>
    <PageHeading eyebrow="资金处理" title="退款处理" description="充值退款按原支付渠道退回，消费退款通过账户账务冲正。" />
    <nav class="portal-sections" aria-label="退款处理分类">
      <RouterLink v-for="tab in tabs" :key="tab.id" :to="{ path: '/admin/refunds', query: tab.id === 'records' ? {} : { section: tab.id } }"
        :aria-current="section === tab.id ? 'page' : undefined">{{ tab.label }}</RouterLink>
    </nav>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <section v-if="closurePayment" class="panel service-content">
      <div class="section-title"><h2>核对销户退款原单</h2></div>
      <p v-if="loading" role="status">正在核对可退款金额…</p>
      <template v-else-if="closureQuote && !error">
        <p>商户订单号 {{ closureQuote.merchantOrderNo }} · {{ closureQuote.channelId }}</p>
        <dl class="service-metrics">
          <div><dt>原充值金额</dt><dd>¥{{ closureQuote.originalAmount }}</dd></div>
          <div><dt>原单未使用金额</dt><dd>¥{{ closureQuote.unusedAmount }}</dd></div>
          <div><dt>渠道剩余可退</dt><dd>¥{{ closureQuote.channelRemainingAmount }}</dd></div>
          <div class="portal-metric-focus"><dt>本次最多可退</dt><dd>¥{{ closureQuote.refundableAmount }}</dd></div>
        </dl>
        <p v-if="closureQuote.unavailableReason">{{ blockedReasons[closureQuote.unavailableReason] ?? '暂不可退款。' }}</p>
        <p v-else-if="Number(closureQuote.refundableAmount) <= 0">此单当前没有可退的未使用余额。</p>
        <button v-else type="button" class="button button--primary" :disabled="saving" @click="closureConfirm = true">核对并退款</button>
      </template>
      <button v-else type="button" class="button button--secondary" @click="loadRefundWorkspace(0)">重新核对</button>
    </section>
    <section v-else-if="section === 'recharge'" class="panel admin-create-panel">
      <h2>发起充值原路退款</h2>
      <div class="search-field admin-refund-payment-search"><Search :size="17" /><input v-model="refundablePaymentSearch" aria-label="搜索可退款充值" placeholder="支付单 UUID、账户 UUID 或商户订单号" @keyup.enter="searchRefundablePayments" /><button class="button button--quiet" type="button" @click="searchRefundablePayments">查询</button></div>
      <form class="admin-form-grid" @submit.prevent="createPaymentRefund">
        <label class="field-label">可退款充值<select :value="paymentRefundDraft.paymentId" class="real-select" required @change="selectRefundablePayment(($event.target as HTMLSelectElement).value)"><option value="" disabled>选择已入账充值</option><option v-for="payment in refundablePayments" :key="payment.paymentId" :value="payment.paymentId">{{ payment.merchantOrderNo }} · {{ payment.channelId }} · 可退 ¥ {{ payment.refundableAmount }} · {{ payment.paymentId }}</option></select></label>
        <label class="field-label">退款金额<input v-model="paymentRefundDraft.amount" class="real-select" required type="number" min="0.01" :max="refundablePayments.find((payment) => payment.paymentId === paymentRefundDraft.paymentId)?.refundableAmount" step="0.01" /></label>
        <label class="field-label">处理原因<input v-model="paymentRefundDraft.reason" class="real-select" required maxlength="256" /></label>
        <button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '处理中…' : '发起退款' }}</button>
      </form>
      <p class="muted">仅支持已支付且已入账的充值。服务端按累计退款上限校验，并在渠道确认后冲正账户入账。</p>
    </section>

    <section v-else-if="section === 'records'" class="panel table-panel">
      <div class="section-title"><div><span class="eyebrow">渠道退款</span><h2>充值退款记录</h2></div><button class="button button--quiet" type="button" :disabled="loading" @click="refreshRefundWorkspace">刷新列表</button></div>
      <div v-if="loading" class="loading-state">正在读取退款记录…</div>
      <div v-else class="table-scroll">
        <table class="data-table">
          <thead><tr><th>支付单 / 退款单</th><th>账户</th><th>支付渠道</th><th>退款金额</th><th>渠道状态</th><th>账务状态</th><th>处理时间（UTC+8）</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="refund in paymentRefunds" :key="refund.refundId">
              <td><strong class="file-reference">{{ refund.merchantOrderNo }}</strong><small class="cell-subtext file-reference">{{ refund.refundId }}</small></td>
              <td class="muted file-reference">{{ refund.accountId }}</td>
              <td>{{ refund.channelId }}</td>
              <td class="amount-cell">¥ {{ refund.amount }}</td>
              <td><span :class="['portal-status', 'portal-status--' + refundTone(refund.refundStatus)]">{{ refundLabels[refund.refundStatus] ?? refund.refundStatus }}</span></td>
              <td><span class="portal-status" :class="{ 'portal-status--danger': refund.accountStatus === 'REJECTED' }">{{ ledgerLabels[refund.accountStatus] ?? refund.accountStatus }}</span></td>
              <td class="muted table-date">{{ refundTime.format(new Date(refund.updatedAt)) }}</td>
              <td><button class="button button--quiet" type="button" @click="refreshRefund(refund.refundId)">刷新状态</button></td>
            </tr>
            <tr v-if="!paymentRefunds.length"><td colspan="8" class="empty-state">暂无充值退款记录。</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <section v-else class="panel table-panel">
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

    <div v-if="!loading && total > pageSize" class="portal-pages">
      <button class="button button--secondary" type="button" :disabled="currentPage === 0" @click="loadRefundWorkspace(currentPage - 1)">上一页</button>
      <span>第 {{ currentPage + 1 }} 页 · 共 {{ total }} 条</span>
      <button class="button button--secondary" type="button" :disabled="(currentPage + 1) * pageSize >= total" @click="loadRefundWorkspace(currentPage + 1)">下一页</button>
    </div>
    <PortalDialog v-if="closureConfirm && closureQuote" title="确认销户原路退款" :busy="saving" @close="closureConfirm = false">
      <form class="transaction-reversal-form" @submit.prevent="submitClosureRefund">
        <p>订单 {{ closureQuote.merchantOrderNo }} 将原路退回 <strong>¥{{ closureQuote.refundableAmount }}</strong>。</p>
        <label class="field-label">处理原因<textarea v-model="paymentRefundDraft.reason" class="real-select" required maxlength="256" :readonly="!!paymentRefundDraft.refundRequestNo" /></label>
        <p v-if="closureError" class="error-inline" role="alert">{{ closureError }}</p>
        <button type="submit" class="button button--danger" :disabled="saving">确认原路退款</button>
      </form>
    </PortalDialog>
    <PortalDialog v-if="transactionRefund" title="冲正消费交易" :busy="saving" @close="transactionRefund = undefined">
      <form class="transaction-reversal-form" @submit.prevent="createTransactionReversal">
      <p class="muted">{{ transactionRefund.original.operationId }}</p>
      <p>原交易金额 ¥ {{ transactionRefund.original.amount }}，账户 {{ transactionRefund.original.accountId }}</p>
      <label class="field-label">冲正金额<input v-model="transactionRefund.amount" class="real-select" required type="number" min="0.01" :max="transactionRefund.original.amount" step="0.01" /></label>
      <label class="field-label">处理原因<textarea v-model="transactionRefund.reason" class="real-select" required maxlength="256" rows="3" /></label>
      <p v-if="reversalError" class="error-inline" role="alert">{{ reversalError }}</p>
      <button class="button button--primary" type="submit" :disabled="saving || !transactionRefund.reason.trim()">{{ saving ? '处理中…' : '确认冲正' }}</button>
      </form>
    </PortalDialog>
  </template>
</template>

<style scoped>
.transaction-reversal-form { display: grid; gap: 10px; overflow-wrap: anywhere; }
</style>
