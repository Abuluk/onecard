<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type AdminSelfServiceRequest, type SelfServiceHandlingAction, type SelfServiceRequestType } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const items = ref<AdminSelfServiceRequest[]>([])
const filter = ref('RECEIVED')
const search = ref('')
const appliedSearch = ref('')
const loading = ref(false)
const error = ref('')
const result = ref('')
const total = ref(0)
const page = ref(0)
const size = 12
const current = ref<AdminSelfServiceRequest>()
const action = ref<SelfServiceHandlingAction>()
const reason = ref('')
const issuer = ref('')
const cardToken = ref('')
const operationId = ref('')
const actionError = ref('')
const history = ref<Awaited<ReturnType<typeof portalApi.getAdminSelfServiceHistory>>>([])
const historyError = ref('')
const saving = ref(false)
let version = 0

const statusLabels: Record<string, string> = {
  RECEIVED: '已受理', PENDING_VERIFICATION: '待柜台核验', VERIFIED: '已核验 · 待办理',
  REJECTED: '已驳回', COMPLETED: '已办理',
}
const typeLabels: Record<SelfServiceRequestType, string> = {
  CARD_ACTIVATION: '旧卡激活', CARD_CORRECTION: '卡片校正', SPENDING_LIMIT: '消费限额调整',
  TRADE_PASSWORD_CHANGE: '交易密码变更', CARD_PICKUP: '预约领卡',
}
const actionLabels: Record<SelfServiceHandlingAction, string> = {
  VERIFY_AT_COUNTER: '通知到柜台核验', RECORD_VERIFICATION: '记录已现场核验',
  REJECT: '驳回申请', ISSUE_PICKUP_CARD: '登记并发放预约卡',
}
const shanghaiDate = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Shanghai' })
const dateParts = new Intl.DateTimeFormat('en-CA', {
  year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'Asia/Shanghai',
})
const availableActions = computed(() => {
  const request = current.value?.request
  if (!request) return []
  if (request.status === 'RECEIVED') return ['VERIFY_AT_COUNTER', 'REJECT'] as const
  if (request.status === 'PENDING_VERIFICATION') return ['RECORD_VERIFICATION', 'REJECT'] as const
  if (request.status === 'VERIFIED') {
    return request.requestType === 'CARD_PICKUP' && request.pickupDate === dateParts.format(new Date())
      ? ['ISSUE_PICKUP_CARD', 'REJECT'] as const : ['REJECT'] as const
  }
  return []
})

onMounted(() => { if (!session.isDemo) void load(0) })
watch(filter, () => { if (!session.isDemo && !appliedSearch.value) void load(0) })

function applySearch(): void {
  appliedSearch.value = search.value.trim()
  void load(0)
}

function clearSearch(): void {
  search.value = ''
  applySearch()
}

async function load(index: number): Promise<void> {
  const requestVersion = ++version
  loading.value = true
  error.value = ''
  try {
    const response = await portalApi.getAdminSelfServiceRequests(index, size, filter.value, appliedSearch.value)
    if (requestVersion !== version) return
    if (!response.items.length && response.totalElements > 0 && index > 0) {
      await load(Math.ceil(response.totalElements / size) - 1)
      return
    }
    items.value = response.items
    page.value = index
    total.value = response.totalElements
  } catch (cause) {
    if (requestVersion === version) error.value = cause instanceof Error ? cause.message : '申请列表读取失败。'
  } finally {
    if (requestVersion === version) loading.value = false
  }
}

async function open(item: AdminSelfServiceRequest): Promise<void> {
  current.value = item
  action.value = undefined
  reason.value = ''
  issuer.value = ''
  cardToken.value = ''
  operationId.value = ''
  actionError.value = ''
  history.value = []
  historyError.value = ''
  try {
    const entries = await portalApi.getAdminSelfServiceHistory(item.request.requestId)
    if (current.value === item) history.value = entries
  } catch {
    if (current.value === item) historyError.value = '历史办理记录暂不可用。'
  }
}

async function submit(): Promise<void> {
  if (!current.value || !action.value || !reason.value.trim() || saving.value) return
  if (action.value === 'ISSUE_PICKUP_CARD' && (!issuer.value.trim() || cardToken.value.trim().length < 16)) return
  operationId.value ||= crypto.randomUUID()
  actionError.value = ''
  saving.value = true
  try {
    const response = await portalApi.handleAdminSelfServiceRequest(current.value.request.requestId, {
      operationId: operationId.value,
      action: action.value,
      note: reason.value.trim(),
      ...(action.value === 'ISSUE_PICKUP_CARD' ? { issuer: issuer.value.trim(), opaqueToken: cardToken.value.trim() } : {}),
    })
    result.value = `已记录处理结果：${statusLabels[response.request.status] ?? response.request.status}`
    current.value = undefined
    cardToken.value = ''
    await load(page.value)
  } catch (cause) {
    actionError.value = cause instanceof Error ? cause.message : '提交失败，请重试。'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <PageHeading eyebrow="账户与经营" title="自助申请办理"
    description="按受理状态查找申请，记录柜台核验、驳回及预约发卡结果。" />
  <section class="panel table-panel">
    <form class="filter-row" @submit.prevent="applySearch">
      <div class="search-field">
        <input v-model="search" type="search" data-portal-search aria-keyshortcuts="/"
          aria-label="申请编号" placeholder="输入申请编号"
          pattern="[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}" />
      </div>
      <button class="button button--secondary" type="submit" :disabled="loading || session.isDemo">查询编号</button>
      <button v-if="appliedSearch" class="button button--quiet" type="button" :disabled="loading" @click="clearSearch">清除编号</button>
      <label class="request-filter">办理状态
        <select v-model="filter" class="real-select" :disabled="!!appliedSearch">
          <option value="">全部状态</option>
          <option v-for="(label, key) in statusLabels" :key="key" :value="key">{{ label }}</option>
        </select>
      </label>
      <button class="button button--secondary" type="button" :disabled="loading || session.isDemo" @click="load(page)">刷新</button>
    </form>
    <p v-if="result" class="success-inline" role="status">{{ result }}</p>
    <p v-if="session.isDemo" class="empty-state">请登录管理员账户查看真实申请。</p>
    <p v-else-if="loading" class="loading-state" role="status">正在读取申请…</p>
    <p v-else-if="error" class="error-inline" role="alert">{{ error }}</p>
    <template v-else>
      <div class="table-scroll" tabindex="0" role="region" aria-label="自助申请列表">
        <table class="data-table">
          <thead><tr><th scope="col">申请 / 编号</th><th scope="col">账户</th><th scope="col">申请时间（UTC+8）</th><th scope="col">状态</th><th scope="col">操作</th></tr></thead>
          <tbody>
            <tr v-for="item in items" :key="item.request.requestId">
              <td><strong>{{ typeLabels[item.request.requestType] }}</strong><small class="cell-subtext file-reference">{{ item.request.requestId }}</small></td>
              <td><RouterLink class="text-link file-reference" :to="`/admin/accounts/${item.accountId}`">{{ item.accountId }}</RouterLink></td>
              <td class="table-date">{{ shanghaiDate.format(new Date(item.request.createdAt)) }}</td>
              <td><span class="portal-status" :class="{ 'portal-status--positive': item.request.status === 'COMPLETED',
                'portal-status--danger': item.request.status === 'REJECTED',
                'portal-status--pending': item.request.status.startsWith('PENDING') }">{{ statusLabels[item.request.status] ?? item.request.status }}</span></td>
              <td><button type="button" class="button button--quiet" @click="open(item)">查看办理</button></td>
            </tr>
            <tr v-if="!items.length"><td colspan="5" class="empty-state">暂无符合条件的申请。</td></tr>
          </tbody>
        </table>
      </div>
      <div v-if="total > size" class="portal-pages">
        <button type="button" class="button button--secondary" :disabled="page <= 0" @click="load(page - 1)">上一页</button>
        <span>第 {{ page + 1 }} 页 · 共 {{ total }} 笔</span>
        <button type="button" class="button button--secondary" :disabled="(page + 1) * size >= total" @click="load(page + 1)">下一页</button>
      </div>
    </template>
  </section>
  <PortalDialog v-if="current" :title="typeLabels[current.request.requestType]" :busy="saving" @close="current = undefined">
    <dl class="request-facts">
      <div><dt>申请编号</dt><dd class="file-reference">{{ current.request.requestId }}</dd></div>
      <div><dt>申请内容</dt><dd>{{ current.request.detail }}</dd></div>
      <div v-if="current.request.pickupDate"><dt>预约信息</dt><dd>{{ current.request.pickupDate }} · {{ current.request.pickupLocation }}</dd></div>
      <div v-if="current.request.resultNote"><dt>处理说明</dt><dd>{{ current.request.resultNote }}</dd></div>
      <div v-if="current.request.fulfilledCardId"><dt>已发卡</dt><dd class="file-reference">{{ current.request.fulfilledCardId }}</dd></div>
    </dl>
    <p v-if="current.request.status === 'VERIFIED' && current.request.requestType !== 'CARD_PICKUP'" class="muted">
      柜台核验已记录，业务处理尚未完成。
    </p>
    <p v-else-if="current.request.requestType === 'CARD_PICKUP' && current.request.status === 'VERIFIED'
      && !availableActions.some(item => item === 'ISSUE_PICKUP_CARD')" class="muted">已核验，预约当天可办理发卡。</p>
    <p v-if="historyError" class="error-inline">{{ historyError }}</p>
    <details v-if="history.length" class="handling-history">
      <summary>办理记录（{{ history.length }}）</summary>
      <ol>
        <li v-for="(entry, index) in history" :key="index">
          <strong>{{ actionLabels[entry.action] }}</strong> · <time>{{ shanghaiDate.format(new Date(entry.createdAt)) }}</time>
          <p>{{ entry.note }}<small class="cell-subtext file-reference">{{ entry.actor }}</small></p>
        </li>
      </ol>
    </details>
    <form v-if="availableActions.length" class="portal-dialog-form" @submit.prevent="submit">
      <label class="field-label">办理动作
        <select v-model="action" class="real-select" :disabled="!!operationId" required>
          <option :value="undefined" disabled>请选择</option>
          <option v-for="item in availableActions" :key="item" :value="item">{{ actionLabels[item] }}</option>
        </select>
      </label>
      <p v-if="action === 'RECORD_VERIFICATION'" class="muted">请在柜台核对申请人身份后记录结果。</p>
      <template v-if="action === 'ISSUE_PICKUP_CARD'">
        <label class="field-label">发卡方<input v-model="issuer" class="real-select" required maxlength="64" :readonly="!!operationId" /></label>
        <label class="field-label">卡介质凭证<input v-model="cardToken" class="real-select" type="password" required
          minlength="16" maxlength="255" autocomplete="off" :readonly="!!operationId" /></label>
      </template>
      <label class="field-label">办理说明（持卡人可见）<textarea v-model="reason" class="real-select"
        required maxlength="256" :readonly="!!operationId" /></label>
      <p class="muted">请勿记录身份证号、密码或其他凭证。</p>
      <p v-if="actionError" class="error-inline" role="alert">{{ actionError }}</p>
      <div class="portal-dialog-actions">
        <button class="button" :class="action === 'REJECT' ? 'button--danger' : 'button--primary'" type="submit"
          :disabled="saving || !action || !reason.trim()">{{ operationId ? '重试办理' : '提交办理结果' }}</button>
      </div>
    </form>
  </PortalDialog>
</template>

<style scoped>
.handling-history { margin-block: 10px; }
.handling-history li + li { border-top: 1px solid var(--line); padding-top: 7px; }
.request-filter { display: flex; align-items: center; gap: 8px; }
.request-facts { display: grid; gap: 8px; margin: 0 0 14px; }
.request-facts > div { display: grid; grid-template-columns: 6em 1fr; gap: 8px; }
.request-facts dd { margin: 0; overflow-wrap: anywhere; }
</style>
