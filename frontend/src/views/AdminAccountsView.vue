<script setup lang="ts">
import { Plus, Search, UserRound } from '@lucide/vue'
import { onMounted, reactive, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type AdminAccountCreateRequest, type AdminAccountPage, type AdminAccountSummary, type AdminIdentityCapabilities, type AccountStatus } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const searchText = ref('')
const statusFilter = ref<AccountStatus | ''>('')
const accountPage = ref<AdminAccountPage>()
const accountSummary = ref<AdminAccountSummary>()
const identityCapabilities = ref<AdminIdentityCapabilities>()
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const saveMessage = ref('')
const createOpen = ref(false)
const createError = ref('')
const capabilityError = ref('')
let listRequest = 0
const statusError = ref('')
const pageSize = 8
const statusLabels: Record<AccountStatus, string> = { ACTIVE: '正常', FROZEN: '已冻结', CLOSED: '已关闭' }
const createDraft = reactive({ username: '', email: '', subjectSource: 'LOCAL', subjectRef: '', temporaryPassword: '' })
const createRequest = ref<AdminAccountCreateRequest>()
const statusChange = ref<{ accountId: string; operationId: string; targetStatus: AccountStatus; reason: string }>()
const statusSaving = ref(false)
const accounts = [
  { name: '陈思远', id: '2024100862', department: '计算机学院', balance: '286.50', status: '正常' },
  { name: '周雨桐', id: '2023100241', department: '经济管理学院', balance: '48.00', status: '正常' },
  { name: '李明哲', id: '2025101137', department: '建筑学院', balance: '0.00', status: '待激活' },
  { name: '林同学', id: '2024102086', department: '人文学院', balance: '286.50', status: '正常' },
]

onMounted(() => {
  if (!session.isDemo) void loadWorkspace()
})

async function loadWorkspace(): Promise<void> {
  const summary = portalApi.getAdminAccountSummary()
    .then((value) => { accountSummary.value = value })
    .catch(() => { accountSummary.value = undefined })
  const capability = portalApi.getAdminIdentityCapabilities()
    .then((value) => { identityCapabilities.value = value })
    .catch(() => { capabilityError.value = '开户配置读取失败，请刷新后重试。' })
  await Promise.all([summary, capability, loadAccounts(0)])
}

async function loadAccounts(page: number): Promise<void> {
  const version = ++listRequest
  loading.value = true
  error.value = ''
  try {
    const result = await portalApi.getAdminAccounts(page, pageSize, searchText.value, statusFilter.value)
    if (version === listRequest) accountPage.value = result
  } catch (cause) {
    if (version === listRequest) {
      accountPage.value = undefined
      error.value = cause instanceof Error ? cause.message : '账户列表读取失败。'
    }
  } finally {
    if (version === listRequest) loading.value = false
  }
}

async function submitCreateAccount(): Promise<void> {
  if (saving.value || !identityCapabilities.value?.accountProvisioningEnabled) return
  if (!createRequest.value) {
    createRequest.value = { ...createDraft, operationId: crypto.randomUUID() }
  }

  saving.value = true
  createError.value = ''
  saveMessage.value = ''
  try {
    await portalApi.createAdminAccount(createRequest.value)
    saveMessage.value = '账户和 Keycloak 登录身份已创建，首次登录需要修改临时密码。'
    Object.assign(createDraft, { username: '', email: '', subjectSource: 'LOCAL', subjectRef: '', temporaryPassword: '' })
    createRequest.value = undefined
    createOpen.value = false
    await loadAccounts(0)
  } catch (cause) {
    createError.value = cause instanceof Error ? cause.message : '账户创建失败。可使用相同请求重试。'
  } finally {
    saving.value = false
  }
}

function beginStatusChange(accountId: string, currentStatus: AccountStatus): void {
  statusError.value = ''
  statusChange.value = {
    accountId,
    operationId: crypto.randomUUID(),
    targetStatus: currentStatus === 'ACTIVE' ? 'FROZEN' : 'ACTIVE',
    reason: '',
  }
}

async function submitStatusChange(): Promise<void> {
  if (!statusChange.value) return

  statusSaving.value = true
  statusError.value = ''
  try {
    await portalApi.changeAdminAccountStatus(statusChange.value.accountId, statusChange.value.operationId,
      statusChange.value.targetStatus, statusChange.value.reason)
    statusChange.value = undefined
    await loadAccounts(accountPage.value?.page ?? 0)
    accountSummary.value = await portalApi.getAdminAccountSummary().catch(() => undefined)
  } catch (cause) {
    statusError.value = cause instanceof Error ? cause.message : '账户状态变更失败。'
  } finally {
    statusSaving.value = false
  }
}

function totalPages(data: AdminAccountPage): number {
  return Math.max(1, Math.ceil(data.totalElements / data.size))
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户管理" title="账户列表" description="查询账户、余额与关联卡片状态。">
      <button class="button button--primary" type="button" disabled><Plus :size="16" /> 新增账户</button>
    </PageHeading>
    <section class="panel table-panel">
      <div class="filter-row"><div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索账户" placeholder="姓名、学号或卡号" /></div><button class="button button--quiet" type="button">全部状态 <span class="chevron-down">⌄</span></button></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>持卡人</th><th>学号</th><th>所属院系</th><th class="align-right">可用余额</th><th>账户状态</th></tr></thead><tbody>
        <tr v-for="row in accounts.filter((item) => `${item.name} ${item.id} ${item.department}`.includes(searchText))" :key="row.id"><td><div class="merchant-cell"><span class="avatar avatar--soft"><UserRound :size="15" /></span><strong>{{ row.name }}</strong></div></td><td class="muted">{{ row.id }}</td><td class="muted">{{ row.department }}</td><td class="align-right amount-cell">¥ {{ row.balance }}</td><td><span class="status-pill" :class="row.status === '正常' ? 'status-pill--active' : ''"><i /> {{ row.status }}</span></td></tr>
      </tbody></table></div>
      <div class="table-footer"><span>共 7,842 个账户 · 当前展示 4 条样例</span><div class="pagination"><button disabled>上一页</button><button class="pagination__active">1</button><button>2</button><button>3</button><button>下一页</button></div></div>
    </section>
    <p class="privacy-note">演示数据仅展示管理列表结构，新增、冻结和余额调整操作尚未接入。</p>
  </template>
  <template v-else>
    <PageHeading eyebrow="账户管理" title="账户列表" description="查询账户余额、身份和关联卡片。">
      <button class="button button--primary" type="button" @click="createOpen = true"><Plus :size="16" /> 新增账户</button>
    </PageHeading>
    <section v-if="accountSummary" class="admin-stat-grid">
      <article class="admin-stat panel"><div class="admin-stat__top"><span>全部账户</span></div><strong>{{ accountSummary.totalAccounts }}</strong></article>
      <article class="admin-stat panel"><div class="admin-stat__top"><span>正常账户</span></div><strong>{{ accountSummary.activeAccounts }}</strong></article>
      <article class="admin-stat panel"><div class="admin-stat__top"><span>冻结账户</span></div><strong>{{ accountSummary.frozenAccounts }}</strong></article>
      <article class="admin-stat panel"><div class="admin-stat__top"><span>可用余额合计</span></div><strong>¥ {{ accountSummary.totalAvailableBalance }}</strong></article>
    </section>

    <PortalDialog v-if="createOpen" title="新增账户" :busy="saving" @close="createOpen = false">
      <p v-if="capabilityError" class="error-inline" role="alert">{{ capabilityError }}</p>
      <p v-else-if="identityCapabilities && !identityCapabilities.accountProvisioningEnabled" class="error-inline">
        账户开通需要配置 Keycloak 专用服务身份，当前环境尚未启用。
      </p>
      <form class="admin-form-grid" @submit.prevent="submitCreateAccount">
        <label class="field-label">登录用户名<input v-model="createDraft.username" class="real-select" required minlength="3" maxlength="128" autocomplete="off" :disabled="!!createRequest" /></label>
        <label class="field-label">邮箱<input v-model="createDraft.email" class="real-select" required type="email" maxlength="254" autocomplete="off" :disabled="!!createRequest" /></label>
        <label class="field-label">身份来源<input v-model="createDraft.subjectSource" class="real-select" required maxlength="64" :disabled="!!createRequest" /></label>
        <label class="field-label">外部身份编号<input v-model="createDraft.subjectRef" class="real-select" required maxlength="128" :disabled="!!createRequest" /></label>
        <label class="field-label">临时密码<input v-model="createDraft.temporaryPassword" class="real-select" required type="password" minlength="12" maxlength="128" autocomplete="new-password" :disabled="!!createRequest" /></label>
        <div class="admin-form-actions">
          <button class="button button--primary" type="submit" :disabled="saving || !identityCapabilities?.accountProvisioningEnabled">
            {{ saving ? '正在创建…' : createRequest ? '使用相同请求重试' : '创建账户' }}
          </button>
          <button v-if="createRequest" class="button button--quiet" type="button" :disabled="saving" @click="createRequest = undefined">编辑开户信息</button>
        </div>
      </form>
      <p class="muted">服务端创建禁用的 Keycloak 用户、建立同 UUID 账户并启用身份。首次登录需要修改临时密码。</p>
      <p v-if="createError" class="error-inline" role="alert">{{ createError }}</p>
    </PortalDialog>

    <section class="panel table-panel">
      <form class="filter-row" @submit.prevent="loadAccounts(0)">
        <div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索账户" aria-keyshortcuts="/" data-portal-search placeholder="账户 UUID、身份来源或外部身份编号" /><kbd class="search-shortcut" aria-hidden="true">/</kbd></div>
        <select v-model="statusFilter" class="real-select" aria-label="账户状态" @change="loadAccounts(0)">
          <option value="">全部状态</option><option value="ACTIVE">正常</option><option value="FROZEN">冻结</option><option value="CLOSED">已关闭</option>
        </select>
        <button class="button button--secondary" type="submit" :disabled="loading">查询</button>
      </form>
      <p v-if="saveMessage" class="success-inline" role="status">{{ saveMessage }}</p>
      <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
      <div v-if="loading" class="loading-state">正在读取账户…</div>
      <div v-else-if="accountPage" class="table-scroll">
        <table class="data-table">
          <thead><tr><th>账户 UUID</th><th>身份来源 / 外部编号</th><th>状态</th><th class="align-right">可用余额</th><th class="align-right">账面余额</th><th>关联卡数</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="account in accountPage.items" :key="account.accountId">
              <td class="muted file-reference">{{ account.accountId }}</td>
              <td><strong>{{ account.subjectSource }}</strong><small class="cell-subtext">{{ account.subjectRef }}</small></td>
              <td><span class="status-pill" :class="account.status === 'ACTIVE' ? 'status-pill--active' : ''"><i /> {{ statusLabels[account.status] }}</span></td>
              <td class="align-right amount-cell">¥ {{ account.availableBalance }}</td>
              <td class="align-right muted">¥ {{ account.bookBalance }}</td>
              <td>{{ account.cardCount }}</td>
              <td><div class="voucher-row-actions">
                <RouterLink class="button button--quiet" :to="`/admin/accounts/${account.accountId}`">详情</RouterLink>
                <button v-if="account.status !== 'CLOSED'" class="button button--quiet" type="button" @click="beginStatusChange(account.accountId, account.status)">{{ account.status === 'ACTIVE' ? '冻结' : '恢复' }}</button>
              </div></td>
            </tr>
            <tr v-if="!accountPage.items.length"><td colspan="7" class="empty-state">没有符合条件的账户。</td></tr>
          </tbody>
        </table>
      </div>
      <div v-if="accountPage && !loading" class="table-footer">
        <span>共 {{ accountPage.totalElements }} 个账户</span>
        <div class="pagination">
          <button type="button" :disabled="accountPage.page === 0" @click="loadAccounts(accountPage.page - 1)">上一页</button>
          <span class="muted">第 {{ accountPage.page + 1 }} / {{ totalPages(accountPage) }} 页</span>
          <button type="button" :disabled="accountPage.page + 1 >= totalPages(accountPage)" @click="loadAccounts(accountPage.page + 1)">下一页</button>
        </div>
      </div>
    </section>

    <PortalDialog v-if="statusChange" :title="statusChange.targetStatus === 'FROZEN' ? '冻结账户' : '恢复账户'"
      :busy="statusSaving" :alert="statusChange.targetStatus === 'FROZEN'" @close="statusChange = undefined">
      <form class="portal-dialog-form" @submit.prevent="submitStatusChange">
        <label class="field-label">操作原因<textarea v-model="statusChange.reason" class="real-select" required maxlength="256" rows="3" /></label>
        <p v-if="statusError" class="error-inline" role="alert">{{ statusError }}</p>
        <div class="portal-dialog-actions">
          <button class="button button--secondary" type="button" :disabled="statusSaving" @click="statusChange = undefined">取消</button>
          <button class="button" :class="statusChange.targetStatus === 'FROZEN' ? 'button--danger' : 'button--primary'" type="submit" :disabled="statusSaving || !statusChange.reason.trim()">
            {{ statusSaving ? '正在保存…' : statusChange.targetStatus === 'FROZEN' ? '确认冻结' : '确认恢复' }}
          </button>
        </div>
      </form>
    </PortalDialog>
  </template>
</template>

<style scoped>
.search-shortcut { color: var(--muted); border: 1px solid var(--line); padding-inline: 4px; font-size: 11px; }
</style>
