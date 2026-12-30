<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type AccountClosurePreview, type AccountClosureState } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { useSessionStore } from '@/stores/session'

const props = defineProps<{ accountId?: string }>()
const preview = ref<AccountClosurePreview>()
const loading = ref(false)
const error = ref('')
const account = ref<AccountClosureState>()
const session = useSessionStore()
const accountUnavailable = ref(false)
const confirming = ref(false)
const closing = ref(false)
const closeError = ref('')
const reason = ref('')
const operationId = ref('')
const submittedReason = ref('')
const readyToClose = computed(() => {
  const detail = account.value
  const settlement = preview.value
  return detail && detail.status !== 'CLOSED' && detail.cardCount === 0 && settlement
    && Number(settlement.bookBalance) === 0 && Number(settlement.reservedBalance) === 0
})
const page = ref(0)
const size = 5
const money = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })
const rows = computed(() => preview.value?.rechargeSources ?? [])
const pageRows = computed(() => rows.value.slice(page.value * size, (page.value + 1) * size))

let sequence = 0
watch(() => props.accountId, () => {
  confirming.value = false
  closing.value = false
  resetConfirmation()
  void load()
}, { immediate: true })

async function load(): Promise<void> {
  const version = ++sequence
  loading.value = true
  error.value = ''
  page.value = 0
  const id = props.accountId
  const [balance, detail] = await Promise.allSettled([
    portalApi.getAccountClosurePreview(id),
    id ? portalApi.getAdminAccount(id) : portalApi.getMyAccountClosureState(),
  ])
  if (sequence !== version) return
  preview.value = balance.status === 'fulfilled' ? balance.value : undefined
  if (balance.status === 'rejected') {
    error.value = balance.reason instanceof Error ? balance.reason.message : '结算预览加载失败。'
  }
  account.value = detail.status === 'fulfilled' ? detail.value : undefined
  accountUnavailable.value = detail.status === 'rejected'
  loading.value = false
}

function resetConfirmation(): void {
  reason.value = ''
  operationId.value = ''
  submittedReason.value = ''
  closeError.value = ''
}

async function finishClosure(): Promise<void> {
  const id = props.accountId
  if (session.isDemo || closing.value || !readyToClose.value || !reason.value.trim()) return
  if (!operationId.value) {
    operationId.value = crypto.randomUUID()
    submittedReason.value = reason.value.trim()
  }
  const operation = operationId.value
  closing.value = true
  closeError.value = ''
  try {
    const closed = id
      ? await portalApi.changeAdminAccountStatus(id, operation, 'CLOSED', submittedReason.value)
      : await portalApi.closeMyAccount(operation, submittedReason.value)
    if (operationId.value !== operation) return
    account.value = closed
    confirming.value = false
    resetConfirmation()
  } catch (cause) {
    if (operationId.value === operation) closeError.value = cause instanceof Error ? cause.message : '销户未完成，请重新核对后重试。'
  } finally {
    if (props.accountId === id) closing.value = false
  }
}
</script>

<template>
  <PageHeading :eyebrow="accountId ? '账户管理' : '自助服务'" title="销户结算预览"
    description="根据当前账簿核对余额来源。原支付渠道与订单的退款资格需另外核验。">
    <RouterLink class="button button--secondary"
      :to="accountId ? '/admin/accounts/' + accountId : '/me/services?section=card'">返回</RouterLink>
  </PageHeading>
  <section class="panel service-content">
    <div class="section-title"><h2>余额构成</h2></div>
    <p v-if="loading" class="muted" role="status">正在核对余额来源…</p>
    <div v-else-if="error">
      <p class="error-inline" role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="load">重新加载</button>
    </div>
    <template v-else-if="preview">
      <p v-if="account?.status === 'CLOSED'" class="success-inline" role="status">账户已销户。</p>
      <dl class="service-metrics">
        <div><dt>账面余额</dt><dd>{{ money.format(Number(preview.bookBalance)) }}</dd></div>
        <div><dt>终端资金预留</dt><dd>{{ money.format(Number(preview.reservedBalance)) }}</dd></div>
        <div><dt>可追溯的剩余充值</dt><dd>{{ money.format(Number(preview.traceableRecharge)) }}</dd></div>
        <div><dt>剩余补助</dt><dd>{{ money.format(Number(preview.subsidyBalance)) }}</dd></div>
        <div v-if="Number(preview.unclassifiedBalance) > 0"><dt>需人工核对</dt><dd>{{ money.format(Number(preview.unclassifiedBalance)) }}</dd></div>
      </dl>
      <p v-if="!preview.traceComplete" class="muted">部分余额来源或流水顺序无法确认，须人工核对。</p>
      <p v-if="Number(preview.reservedBalance) > 0" class="muted">先结清终端资金预留，再办理销户。</p>
      <p v-if="Number(preview.subsidyBalance) > 0" class="muted">剩余补助已核对来源，不计入原路退款。</p>
      <p v-if="Number(preview.crossOrderRefund) > 0" class="muted">
        历史退款使用了 {{ money.format(Number(preview.crossOrderRefund)) }} 的其他资金，已按补助优先、充值入账顺序计入退款扣减。
      </p>
      <div v-if="!session.isDemo && account?.status !== 'CLOSED'" class="closure-actions">
        <p v-if="accountUnavailable" class="muted">账户状态暂不可用，请先刷新结算预览。</p>
        <p v-else-if="account?.cardCount" class="muted">仍有关联卡片 {{ account.cardCount }} 张。请先完成卡务解绑。</p>
        <p v-else-if="Number(preview.bookBalance) > 0" class="muted">请先结清账户余额。</p>
        <button v-if="readyToClose" type="button" class="button button--danger" @click="confirming = true">办理销户</button>
        <button v-else type="button" class="button button--secondary" @click="load">刷新结算状态</button>
      </div>
      <template v-if="pageRows.length">
        <h3>逐笔充值资金</h3>
        <div class="table-scroll">
          <table class="data-table">
            <thead><tr><th>充值订单</th><th>充值金额</th><th>已消费</th><th>退款扣减</th><th>未使用</th><th v-if="accountId">操作</th></tr></thead>
            <tbody>
              <tr v-for="row in pageRows" :key="row.paymentId">
                <td class="file-reference">{{ row.paymentId }}</td>
                <td class="amount-cell">{{ money.format(Number(row.originalAmount)) }}</td>
                <td class="amount-cell">{{ money.format(Number(row.spentAmount)) }}</td>
                <td class="amount-cell">{{ money.format(Number(row.refundFundingAmount)) }}</td>
                <td class="amount-cell"><strong>{{ money.format(Number(row.remainingAmount)) }}</strong></td>
                <td v-if="accountId">
                  <RouterLink v-if="Number(row.remainingAmount) > 0" class="button button--secondary"
                    :to="{ path: '/admin/refunds', query: { section: 'recharge', payment: row.paymentId } }">核对原单</RouterLink>
                  <span v-else class="muted">无剩余</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="rows.length > size" class="portal-pages">
          <button class="button button--secondary" type="button" :disabled="page === 0" @click="page--">上一页</button>
          <span>第 {{ page + 1 }} 页 · 共 {{ rows.length }} 笔</span>
          <button class="button button--secondary" type="button" :disabled="(page + 1) * size >= rows.length" @click="page++">下一页</button>
        </div>
      </template>
    </template>
  </section>
  <PortalDialog v-if="confirming" title="确认办理销户" alert :busy="closing" @close="confirming = false">
    <form class="portal-dialog-form" @submit.prevent="finishClosure">
      <p>销户后账户无法恢复。系统提交时会再次核验余额、预留、关联卡片和未完成业务。</p>
      <label class="field-label">销户原因<textarea v-model="reason" class="real-select" required maxlength="256"
        :readonly="!!operationId" /></label>
      <p v-if="closeError" class="error-inline" role="alert">{{ closeError }}</p>
      <div class="portal-dialog-actions">
        <button type="button" class="button button--secondary" :disabled="closing" @click="confirming = false">取消</button>
        <button type="submit" class="button button--danger" :disabled="closing || !reason.trim()">确认销户</button>
      </div>
    </form>
  </PortalDialog>
</template>

<style scoped>
.closure-actions { margin-block: 12px; }
</style>
