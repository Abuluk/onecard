<script setup lang="ts">
import { ref, watch } from 'vue'

import { portalApi, type AdminAccount, type AdminCard } from '@/api/portal'
import AdminReservationSection from '@/components/AdminReservationSection.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const { accountId } = defineProps<{ accountId: string }>()
const session = useSessionStore()
const account = ref<AdminAccount>()
const cards = ref<AdminCard[]>([])
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const issueError = ref('')
const balanceError = ref('')
const issuer = ref('')
const opaqueToken = ref('')
const operationId = ref('')
const issued = ref(false)
let balanceRefresh = 0

watch(() => accountId, async (id, _, onCleanup) => {
  if (session.isDemo) return
  let current = true
  onCleanup(() => { current = false })
  account.value = undefined
  cards.value = []
  issuer.value = ''
  opaqueToken.value = ''
  operationId.value = ''
  issued.value = false
  saving.value = false
  issueError.value = ''
  balanceError.value = ''
  loadError.value = ''
  loading.value = true
  try {
    const [detail, linkedCards] = await Promise.all([portalApi.getAdminAccount(id), portalApi.getAdminAccountCards(id)])
    if (current) {
      account.value = detail
      cards.value = linkedCards
    }
  } catch (cause) {
    if (current) loadError.value = cause instanceof Error ? cause.message : '账户详情读取失败。'
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })

async function refreshBalance(): Promise<void> {
  const detail = account.value
  if (!detail) return
  const refresh = ++balanceRefresh
  balanceError.value = ''
  try {
    const updated = await portalApi.getAdminAccount(detail.accountId)
    if (refresh === balanceRefresh && account.value === detail) Object.assign(detail, updated)
  } catch {
    if (refresh === balanceRefresh && account.value === detail) balanceError.value = '预留状态已更新，余额暂未刷新。'
  }
}

async function issueCard(): Promise<void> {
  if (!account.value || saving.value || !issuer.value.trim() || !opaqueToken.value.trim()) return
  const detail = account.value
  const key = operationId.value ||= crypto.randomUUID()
  saving.value = true
  issueError.value = ''
  issued.value = false
  try {
    const card = await portalApi.issueAdminCard(detail.accountId, key, issuer.value.trim(), opaqueToken.value)
    if (operationId.value === key) {
      if (!cards.value.some(({ cardId }) => cardId === card.cardId)) cards.value.push(card)
      opaqueToken.value = ''
      operationId.value = ''
      issued.value = true
    }
  } catch (cause) {
    if (operationId.value === key) issueError.value = cause instanceof Error ? cause.message : '卡片发放失败。'
  } finally {
    if (account.value === detail) saving.value = false
  }
}
</script>

<template>
  <PageHeading eyebrow="账户管理" title="账户详情" description="查询账户资料、余额与关联卡片。">
    <RouterLink v-if="account" class="button button--secondary" :to="`/admin/accounts/${account.accountId}/closure`">预览销户结算</RouterLink>
    <RouterLink class="button button--quiet" to="/admin/accounts">返回账户列表</RouterLink>
  </PageHeading>
  <p v-if="session.isDemo" class="panel empty-state">请使用真实账户查看详情。</p>
  <p v-else-if="loading" class="panel loading-state">正在读取账户详情…</p>
  <p v-else-if="loadError" class="panel error-state" role="alert">{{ loadError }}</p>
  <template v-else-if="account">
    <section class="panel admin-status-panel" aria-label="账户资料">
      <h2>账户资料</h2>
      <p v-if="balanceError" class="error-inline" role="alert">{{ balanceError }}</p>
      <dl>
        <dt>账户 UUID</dt><dd>{{ account.accountId }}</dd>
        <dt>身份来源与外部编号</dt><dd>{{ account.subjectSource }} / {{ account.subjectRef }}</dd>
        <dt>账户状态</dt><dd>{{ account.status }}</dd>
        <dt>账面余额</dt><dd>{{ account.bookBalance }} {{ account.currency }}</dd>
        <dt>可用余额</dt><dd>{{ account.availableBalance }} {{ account.currency }}</dd>
        <dt>预留余额</dt><dd>{{ account.reservedBalance }} {{ account.currency }}</dd>
      </dl>
    </section>
    <section class="panel table-panel" aria-label="关联卡片">
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>关联卡片 UUID</th><th>发卡方</th><th>状态</th></tr></thead>
          <tbody>
            <tr v-for="card in cards" :key="card.cardId"><td>{{ card.cardId }}</td><td>{{ card.issuer }}</td><td>{{ card.status }}</td></tr>
            <tr v-if="!cards.length"><td colspan="3" class="empty-state">暂无关联卡片。</td></tr>
          </tbody>
        </table>
      </div>
    </section>
    <details v-if="account.status === 'ACTIVE'" class="panel admin-create-panel">
      <summary>登记并发放卡片</summary>
      <p v-if="issued" class="success-inline" role="status">卡片已登记到该账户。</p>
      <p v-if="issueError" class="error-inline" role="alert">{{ issueError }}</p>
      <form class="admin-form-grid" @submit.prevent="issueCard">
        <label class="field-label">发卡方<input v-model="issuer" class="real-select" maxlength="64" required :disabled="!!operationId" /></label>
        <label class="field-label">卡介质凭证<input v-model="opaqueToken" class="real-select" type="password" autocomplete="off" minlength="16" maxlength="255" required :disabled="!!operationId" /></label>
        <div class="admin-form-actions">
          <button class="button button--primary" type="submit" :disabled="saving">{{ operationId ? '重试发放' : '发放卡片' }}</button>
          <button v-if="operationId" class="button button--quiet" type="button" :disabled="saving" @click="operationId = ''">编辑卡片资料</button>
        </div>
      </form>
    </details>
    <AdminReservationSection v-if="account.status === 'ACTIVE'" :key="account.accountId" :account-id="account.accountId" :cards="cards" @changed="refreshBalance" />
  </template>
</template>
