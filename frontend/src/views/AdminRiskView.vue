<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'

import { portalApi, type AdminAccount, type AdminCard, type RiskBlacklistEntry, type RiskPolicy, type RiskPolicyDraft } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const session = useSessionStore()
const blacklist = computed(() => route.query.section === 'blacklist')
const policies = ref<RiskPolicy[]>([])
const entries = ref<RiskBlacklistEntry[]>([])
const page = ref(0)
const size = 5
const total = ref(0)
const loading = ref(false)
const error = ref('')
const actionError = ref('')
const busy = ref(false)
const message = ref('')
const accounts = ref<AdminAccount[]>([])
const cards = ref<AdminCard[]>([])
const accountSearch = ref('')
const accountId = ref('')
const subjectType = ref<'ACCOUNT' | 'CARD'>('ACCOUNT')
const cardId = ref('')
const expiry = ref('')
const reason = ref('')
const draft = ref<RiskPolicyDraft>(emptyDraft())
const operation = ref<{ fingerprint: string; key: string; start: string }>()
type Action = { kind: 'draft' } | { kind: 'add' } | { kind: 'activate'; version: number } | { kind: 'revoke'; entry: RiskBlacklistEntry }
const action = ref<Action>()
const titles = { draft: '保存消费限额规则', add: '加入消费黑名单', activate: '启用消费限额规则', revoke: '撤销黑名单记录' }
const states = { ACTIVE: '生效中', SCHEDULED: '待生效', EXPIRED: '已到期', REVOKED: '已撤销' }
const amountFields = [
  { key: 'accountSingle', label: '账户单笔金额（元）' }, { key: 'accountDaily', label: '账户每日金额（元）' },
  { key: 'cardSingle', label: '单卡单笔金额（元）' }, { key: 'cardDaily', label: '单卡每日金额（元）' },
] as const
const cny = new Intl.NumberFormat('zh-CN', { currency: 'CNY', style: 'currency' })
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Shanghai' })
let request = 0

function emptyDraft(): RiskPolicyDraft {
  return { accountSingle: '', accountDaily: '', accountCount: 1, cardSingle: '', cardDaily: '', cardCount: 1, reason: '' }
}

watch(blacklist, () => {
  page.value = 0
  message.value = ''
  void load()
}, { immediate: true })

async function load(): Promise<void> {
  const current = ++request
  error.value = ''
  if (session.isDemo) return
  loading.value = true
  try {
    if (blacklist.value) {
      const result = await portalApi.getRiskBlacklist(page.value, size)
      if (current !== request) return
      entries.value = result.items
      total.value = result.totalElements
    } else {
      const result = await portalApi.getRiskPolicies(page.value, size)
      if (current !== request) return
      policies.value = result.items
      total.value = result.totalElements
    }
  } catch (cause) {
    if (current === request) error.value = cause instanceof Error ? cause.message : '查询失败。'
  } finally {
    if (current === request) loading.value = false
  }
}

async function findAccounts(): Promise<void> {
  const search = accountSearch.value.trim()
  actionError.value = ''
  try {
    const result = await portalApi.getAdminAccounts(0, 20, search)
    if (action.value?.kind === 'add' && search === accountSearch.value.trim()) accounts.value = result.items
  } catch (cause) {
    actionError.value = cause instanceof Error ? cause.message : '账户查询失败。'
  }
}

watch([accountId, subjectType], async ([id, type]) => {
  cardId.value = ''
  cards.value = []
  if (!id || type !== 'CARD') return
  try {
    const result = await portalApi.getAdminAccountCards(id)
    if (id === accountId.value && subjectType.value === 'CARD') cards.value = result
  } catch (cause) {
    actionError.value = cause instanceof Error ? cause.message : '卡片查询失败。'
  }
})

function open(next: Action): void {
  actionError.value = ''
  reason.value = ''
  expiry.value = ''
  operation.value = undefined
  accountId.value = ''
  accountSearch.value = ''
  accounts.value = []
  subjectType.value = 'ACCOUNT'
  const active = policies.value.find((item) => item.active)
  draft.value = active ? {
    accountSingle: active.accountSingle, accountDaily: active.accountDaily, accountCount: active.accountCount,
    cardSingle: active.cardSingle, cardDaily: active.cardDaily, cardCount: active.cardCount, reason: '',
  } : emptyDraft()
  action.value = next
  if (next.kind === 'add') void findAccounts()
}

async function submit(): Promise<void> {
  const next = action.value
  if (!next || busy.value) return
  const subjectId = subjectType.value === 'ACCOUNT' ? accountId.value : cardId.value
  const explanation = reason.value.trim()
  if (!explanation || (next.kind === 'add' && !subjectId)) {
    actionError.value = next.kind === 'add' ? '请选择对象并填写原因。' : '请填写原因。'
    return
  }
  const fingerprint = JSON.stringify([next, explanation, draft.value, subjectType.value, subjectId, expiry.value])
  if (operation.value?.fingerprint !== fingerprint) {
    operation.value = { fingerprint, key: crypto.randomUUID(), start: new Date().toISOString() }
  }
  const { key, start } = operation.value
  busy.value = true
  actionError.value = ''
  try {
    if (next.kind === 'draft') await portalApi.saveRiskPolicy(key, { ...draft.value, reason: explanation })
    if (next.kind === 'activate') await portalApi.activateRiskPolicy(next.version, key, explanation)
    if (next.kind === 'add') await portalApi.addRiskBlacklistEntry(key, {
      subjectType: subjectType.value, subjectId, activeFrom: start,
      activeUntil: expiry.value ? new Date(expiry.value).toISOString() : null, reason: explanation,
    })
    if (next.kind === 'revoke') await portalApi.revokeRiskBlacklistEntry(next.entry.entryId, key, explanation)
    action.value = undefined
    message.value = titles[next.kind] + '成功。'
    page.value = 0
    await load()
  } catch (cause) {
    actionError.value = cause instanceof Error ? cause.message : '提交失败。'
  } finally {
    busy.value = false
  }
}

function move(offset: number): void {
  page.value += offset
  void load()
}
</script>

<template>
  <PageHeading eyebrow="综合管理" title="消费风控" description="管理账户与卡片的消费限额和黑名单。" />
  <nav class="portal-sections" aria-label="消费风控分类">
    <RouterLink to="/admin/risk" :aria-current="!blacklist ? 'page' : undefined">限额规则</RouterLink>
    <RouterLink to="/admin/risk?section=blacklist" :aria-current="blacklist ? 'page' : undefined">消费黑名单</RouterLink>
  </nav>
  <p v-if="message" class="success-inline" role="status">{{ message }}</p>
  <section class="panel service-content">
    <div class="section-title">
      <h2>{{ blacklist ? '消费黑名单' : '限额规则列表' }}</h2>
      <button v-if="!session.isDemo && !error" class="button button--primary" type="button" :disabled="loading"
        @click="open(blacklist ? { kind: 'add' } : { kind: 'draft' })">{{ blacklist ? '加入黑名单' : '新建规则' }}</button>
    </div>
    <p v-if="session.isDemo" class="empty-state">登录管理端后可查看并配置消费风控。</p>
    <p v-else-if="loading" class="muted" role="status">正在加载…</p>
    <div v-else-if="error">
      <p class="error-inline" role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="load">重新加载</button>
    </div>
    <p v-else-if="!total" class="empty-state">{{ blacklist ? '暂无黑名单记录。' : '暂无限额规则。' }}</p>
    <ul v-else-if="blacklist" class="risk-list">
      <li v-for="entry in entries" :key="entry.entryId">
        <div>
          <strong>{{ entry.subjectType === 'ACCOUNT' ? '账户' : '卡片' }} {{ entry.subjectId }}</strong>
          <small>{{ date.format(new Date(entry.activeFrom)) }} 至 {{ entry.activeUntil ? date.format(new Date(entry.activeUntil)) : '长期' }}</small>
          <small>{{ entry.reason }}</small>
        </div>
        <span class="portal-status" :class="{ 'portal-status--positive': entry.status === 'ACTIVE', 'portal-status--pending': entry.status === 'SCHEDULED' }">{{ states[entry.status] }}</span>
        <button v-if="entry.status === 'ACTIVE' || entry.status === 'SCHEDULED'" class="button button--secondary"
          type="button" @click="open({ kind: 'revoke', entry })">撤销</button>
      </li>
    </ul>
    <ul v-else class="risk-list">
      <li v-for="policy in policies" :key="policy.versionId">
        <div>
          <strong>版本 {{ policy.versionId }}</strong>
          <small>账户单笔 {{ cny.format(Number(policy.accountSingle)) }} · 每日 {{ cny.format(Number(policy.accountDaily)) }} / {{ policy.accountCount }} 笔</small>
          <small>单卡单笔 {{ cny.format(Number(policy.cardSingle)) }} · 每日 {{ cny.format(Number(policy.cardDaily)) }} / {{ policy.cardCount }} 笔</small>
          <small>{{ date.format(new Date(policy.createdAt)) }} · {{ policy.reason }}</small>
        </div>
        <span class="portal-status" :class="{ 'portal-status--positive': policy.active }">{{ policy.active ? '当前生效' : '未启用' }}</span>
        <button v-if="!policy.active" class="button button--secondary" type="button"
          :aria-label="`启用版本 ${policy.versionId}`" @click="open({ kind: 'activate', version: policy.versionId })">启用</button>
      </li>
    </ul>
    <div v-if="!error && total > size" class="portal-pages">
      <button class="button button--secondary" type="button" :disabled="loading || page === 0" @click="move(-1)">上一页</button>
      <span>第 {{ page + 1 }} 页 · 共 {{ total }} 条</span>
      <button class="button button--secondary" type="button" :disabled="loading || (page + 1) * size >= total" @click="move(1)">下一页</button>
    </div>
  </section>

  <PortalDialog v-if="action" :title="titles[action.kind]" :busy="busy" @close="action = undefined">
    <form class="risk-form" @submit.prevent="submit">
      <template v-if="action.kind === 'draft'">
        <label v-for="field in amountFields" :key="field.key">{{ field.label }}
          <input :value="draft[field.key]" inputmode="decimal" pattern="[0-9]+(\.[0-9]{1,2})?"
            @input="draft[field.key] = ($event.target as HTMLInputElement).value" required />
        </label>
        <label>账户每日笔数<input v-model.number="draft.accountCount" type="number" min="0" step="1" required /></label>
        <label>单卡每日笔数<input v-model.number="draft.cardCount" type="number" min="0" step="1" required /></label>
      </template>
      <template v-else-if="action.kind === 'add'">
        <label>对象类型<select v-model="subjectType"><option value="ACCOUNT">账户</option><option value="CARD">卡片</option></select></label>
        <label>查找账户<input v-model="accountSearch" type="search" placeholder="输入身份标识或账户 ID" @keydown.enter.prevent="findAccounts" /></label>
        <button type="button" class="button button--secondary" @click="findAccounts">查询账户</button>
        <label>账户<select v-model="accountId" required>
          <option disabled value="">{{ accounts.length ? '请选择' : '暂无匹配账户' }}</option>
          <option v-for="account in accounts" :key="account.accountId" :value="account.accountId">{{ account.subjectRef }} · {{ account.accountId.slice(-8) }}</option>
        </select></label>
        <label v-if="subjectType === 'CARD'">卡片<select v-model="cardId" required>
          <option disabled value="">{{ cards.length ? '请选择' : '暂无可选卡片' }}</option>
          <option v-for="card in cards" :key="card.cardId" :value="card.cardId">{{ card.issuer }} · {{ card.cardId.slice(-8) }} · {{ card.status }}</option>
        </select></label>
        <label>到期时间（留空则长期生效）<input v-model="expiry" type="datetime-local" /></label>
      </template>
      <p v-else-if="action.kind === 'activate'" class="muted">启用版本 {{ action.version }} 后，持卡人将使用此版本的限额。</p>
      <p v-else class="muted">撤销 {{ action.entry.subjectType === 'ACCOUNT' ? '账户' : '卡片' }} {{ action.entry.subjectId }} 的黑名单限制。</p>
      <label>原因<textarea v-model="reason" maxlength="256" rows="2" required></textarea></label>
      <p v-if="actionError" class="error-inline" role="alert">{{ actionError }}</p>
      <button type="submit" class="button button--primary" :disabled="busy">{{ busy ? '提交中…' : action.kind === 'draft' ? '保存规则' : '确认' }}</button>
    </form>
  </PortalDialog>
</template>

<style scoped>
.risk-list { list-style: none; padding: 0; margin: 0; }
.risk-list > li { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 10px 0; border-top: 1px solid var(--line); }
.risk-list > li > div { flex: 1 1 240px; overflow-wrap: anywhere; }
.risk-list small { display: block; }
.risk-form { display: grid; gap: 10px; }
.risk-form label { display: grid; gap: 4px; }
.risk-form input, .risk-form select, .risk-form textarea { min-width: 0; padding: 8px; border: 1px solid var(--line); border-radius: 8px; }
</style>
