<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'

import { portalApi, type AdminAccount, type AdminCard } from '@/api/portal'
import AdminReservationSection from '@/components/AdminReservationSection.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import PaymentRecordsView from './PaymentRecordsView.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const { accountId } = defineProps<{ accountId: string }>()
const session = useSessionStore()
const route = useRoute()
const tabs = [
  { id: 'cards', label: '关联卡片' },
  { id: 'recharge', label: '充值订单' },
  { id: 'reservations', label: '资金预留' },
]
const section = computed(() => tabs.find((tab) => tab.id === route.query.section)?.id ?? 'cards')
const statusLabels: Record<string, string> = {
  ACTIVE: '正常', FROZEN: '已冻结', CLOSED: '已销户', LOST: '已挂失', INACTIVE: '未激活',
}
const issueOpen = ref(false)
const cardsError = ref('')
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
  cardsError.value = ''
  issueOpen.value = false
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
    const [detail, linkedCards] = await Promise.allSettled([portalApi.getAdminAccount(id), portalApi.getAdminAccountCards(id)])
    if (detail.status === 'rejected') throw detail.reason
    if (current) {
      account.value = detail.value
      if (linkedCards.status === 'fulfilled') cards.value = linkedCards.value
      else cardsError.value = '关联卡片读取失败，请重新打开页面。'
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
    <section class="panel service-content" aria-label="账户资料">
      <h2>账户资料</h2>
      <p v-if="balanceError" class="error-inline" role="alert">{{ balanceError }}</p>
      <dl class="service-metrics">
        <div><dt>可用余额</dt><dd>{{ account.availableBalance }} {{ account.currency }}</dd></div>
        <div><dt>账面余额</dt><dd>{{ account.bookBalance }} {{ account.currency }}</dd></div>
        <div><dt>预留余额</dt><dd>{{ account.reservedBalance }} {{ account.currency }}</dd></div>
        <div><dt>账户状态</dt><dd>{{ statusLabels[account.status] ?? account.status }}</dd></div>
      </dl>
      <p class="muted account-identity">账户编号 <span class="file-reference">{{ account.accountId }}</span> · {{ account.subjectSource }} / {{ account.subjectRef }}</p>
    </section>
    <nav class="portal-sections" aria-label="账户详情分类">
      <RouterLink v-for="tab in tabs" :key="tab.id" :to="{ query: tab.id === 'cards' ? {} : { section: tab.id } }"
        :aria-current="section === tab.id ? 'page' : undefined">{{ tab.label }}</RouterLink>
    </nav>
    <PaymentRecordsView v-if="section === 'recharge'" :key="accountId" admin :account-id="accountId" />
    <section v-if="section === 'cards'" class="panel table-panel" aria-label="关联卡片">
      <div class="section-title">
        <h2>关联卡片</h2>
        <button v-if="account.status === 'ACTIVE'" class="button button--primary" type="button" @click="issueOpen = true">登记卡片</button>
      </div>
      <p v-if="cardsError" class="error-inline" role="alert">{{ cardsError }}</p>
      <div v-else class="table-scroll">
        <table class="data-table">
          <thead><tr><th>关联卡片 UUID</th><th>发卡方</th><th>状态</th></tr></thead>
          <tbody>
            <tr v-for="card in cards" :key="card.cardId"><td class="file-reference">{{ card.cardId }}</td><td>{{ card.issuer }}</td><td>{{ statusLabels[card.status] ?? card.status }}</td></tr>
            <tr v-if="!cards.length"><td colspan="3" class="empty-state">暂无关联卡片。</td></tr>
          </tbody>
        </table>
      </div>
    </section>
    <PortalDialog v-if="issueOpen" title="登记并发放卡片" :busy="saving" @close="issueOpen = false">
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
    </PortalDialog>
    <AdminReservationSection v-if="section === 'reservations' && account.status === 'ACTIVE'" :key="account.accountId" :account-id="account.accountId" :cards="cards" @changed="refreshBalance" />
    <p v-else-if="section === 'reservations'" class="panel empty-state">当前账户状态不支持操作资金预留。</p>
  </template>
</template>

<style scoped>
.account-identity { overflow-wrap: anywhere; }
</style>
