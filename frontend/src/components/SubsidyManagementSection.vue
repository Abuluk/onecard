<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type SubsidyBatch, type SubsidyRecipient, type SubsidyScope } from '@/api/portal'

const props = withDefaults(defineProps<{ demo?: boolean }>(), { demo: true })
const emit = defineEmits<{ statusChange: [message: string] }>()

const demoSubsidies = ref([
  {
    id: 'SUB-202612-028',
    name: '冬季生活补助',
    department: '学生工作处',
    scope: '家庭经济困难学生',
    recipients: 860,
    amount: '¥ 172,000.00',
    status: '待审批',
  },
  {
    id: 'SUB-202612-026',
    name: '优秀学生奖学金',
    department: '教务处',
    scope: '2025-2026 学年获奖名单',
    recipients: 124,
    amount: '¥ 620,000.00',
    status: '已发放',
  },
  {
    id: 'SUB-202612-021',
    name: '教职工节日慰问',
    department: '工会办公室',
    scope: '在职教职工',
    recipients: 1_248,
    amount: '¥ 249,600.00',
    status: '审批中',
  },
])

const scopes = ref<SubsidyScope[]>([])
const batches = ref<SubsidyBatch[]>([])
const recipients = ref<SubsidyRecipient[]>([])
const totalRecipients = ref(0)
const recipientPage = ref(0)
const selectedBatchId = ref('')
const loading = ref(false)
const saving = ref(false)
const createOpen = ref(false)
const createError = ref('')
const error = ref('')
const message = ref('')
const approvalComment = ref('补助范围和预算已核验。')
const pendingOperationId = ref('')
const approvalOperationIds = ref<Record<string, string>>({})
const issuingAccountId = ref('')
const draft = reactive({
  name: '',
  department: '',
  scopeType: 'SUBJECT_SOURCE' as 'SUBJECT_SOURCE' | 'ACCOUNT_IDS',
  subjectSource: '',
  accountIds: '',
  amountPerRecipient: '',
  reason: '',
})

const selectedBatch = computed(() => batches.value.find((batch) => batch.batchId === selectedBatchId.value))

onMounted(() => {
  if (!props.demo) void loadWorkspace()
})

function issueDemo(subsidyId: string): void {
  const subsidy = demoSubsidies.value.find((item) => item.id === subsidyId)
  if (!subsidy) return
  demoSubsidies.value = demoSubsidies.value.map((item) =>
    item.id === subsidyId ? { ...item, status: '已发放' } : item,
  )
  emit('statusChange', `${subsidy.name}模拟发放完成，未发生真实入账。`)
}

async function loadWorkspace(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [scopeData, batchData] = await Promise.all([
      portalApi.getSubsidyScopes(),
      portalApi.getSubsidyBatches(),
    ])
    scopes.value = scopeData
    batches.value = batchData.items
    const firstScope = scopeData.at(0)
    if (!draft.subjectSource && firstScope) draft.subjectSource = firstScope.subjectSource
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '补助数据加载失败。'
  } finally {
    loading.value = false
  }
}

function accountIds(): string[] {
  return [...new Set(draft.accountIds.split(/[\s,，;；]+/).map((value) => value.trim()).filter(Boolean))]
}

async function createBatch(): Promise<void> {
  if (saving.value) return
  saving.value = true
  createError.value = ''
  message.value = ''
  pendingOperationId.value ||= crypto.randomUUID()
  try {
    const created = await portalApi.createSubsidyBatch({
      operationId: pendingOperationId.value,
      name: draft.name.trim(),
      department: draft.department.trim(),
      scopeType: draft.scopeType,
      ...(draft.scopeType === 'SUBJECT_SOURCE' ? { subjectSource: draft.subjectSource } : {}),
      accountIds: draft.scopeType === 'ACCOUNT_IDS' ? accountIds() : [],
      amountPerRecipient: String(draft.amountPerRecipient).trim(),
      reason: draft.reason.trim(),
    })
    pendingOperationId.value = ''
    message.value = `${created.name}已提交，固定收款人数 ${created.recipientCount} 人，等待两名不同管理员审批。`
    Object.assign(draft, {
      name: '',
      department: '',
      accountIds: '',
      amountPerRecipient: '',
      reason: '',
    })
    createOpen.value = false
    await loadWorkspace()
  } catch (cause) {
    createError.value = cause instanceof Error ? cause.message : '补助申请提交失败。'
  } finally {
    saving.value = false
  }
}

async function decide(batch: SubsidyBatch, decision: 'APPROVE' | 'REJECT'): Promise<void> {
  error.value = ''
  message.value = ''
  const key = `${batch.batchId}:${decision}`
  approvalOperationIds.value[key] ||= crypto.randomUUID()
  try {
    const updated = await portalApi.decideSubsidyBatch(batch.batchId, {
      operationId: approvalOperationIds.value[key],
      decision,
      comment: approvalComment.value.trim(),
    })
    const nextOperationIds = { ...approvalOperationIds.value }
    delete nextOperationIds[key]
    approvalOperationIds.value = nextOperationIds
    message.value = decision === 'APPROVE'
      ? `${updated.name}已记录一名管理员的批准。`
      : `${updated.name}已驳回。`
    await loadWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '补助审批提交失败。'
  }
}

async function openRecipients(batch: SubsidyBatch, page = 0): Promise<void> {
  error.value = ''
  loading.value = true
  selectedBatchId.value = batch.batchId
  recipientPage.value = page
  try {
    const data = await portalApi.getSubsidyRecipients(batch.batchId, page, 20)
    recipients.value = data.items
    totalRecipients.value = data.totalElements
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '收款账户读取失败。'
  } finally {
    loading.value = false
  }
}

async function disburse(accountId: string): Promise<void> {
  if (!selectedBatchId.value) return
  issuingAccountId.value = accountId
  error.value = ''
  try {
    await portalApi.disburseSubsidyRecipient(selectedBatchId.value, accountId)
    await Promise.all([openRecipients(selectedBatch.value!, recipientPage.value), loadWorkspace()])
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '补助入账失败。重试时会复用同一笔账户操作标识。'
  } finally {
    issuingAccountId.value = ''
  }
}

async function disbursePage(): Promise<void> {
  if (!selectedBatchId.value || !selectedBatch.value) return
  const pending = recipients.value.filter((recipient) => recipient.status === 'PENDING')
  for (const recipient of pending) {
    await disburse(recipient.accountId)
    if (error.value) return
  }
}

function statusLabel(status: string): string {
  return ({
    PENDING_APPROVAL: '待双人审批',
    APPROVED: '已批准待发放',
    REJECTED: '已驳回',
    PARTIALLY_ISSUED: '部分入账',
    ISSUED: '已全部入账',
  } as Record<string, string>)[status] ?? status
}
</script>

<template>
  <template v-if="props.demo">
    <section class="operations-summary">
      <article class="panel">
        <span>本学期已发放</span><strong>¥ 3,426,800</strong><small>24 个部门批次</small>
      </article>
      <article class="panel">
        <span>覆盖师生</span><strong>8,416</strong><small>按名单或身份类别下发</small>
      </article>
      <article class="panel">
        <span>待处理申请</span><strong>2</strong><small>部门审批与名单校验中</small>
      </article>
    </section>
    <section class="panel operations-table-panel">
      <div class="section-title">
        <div><span class="eyebrow">分级申请与发放</span><h2>补助批次</h2></div>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>批次 / 项目</th><th>申请部门</th><th>发放范围</th><th>人数</th><th>预算金额</th><th>批次状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in demoSubsidies" :key="row.id">
              <td><strong>{{ row.name }}</strong><small class="cell-subtext">{{ row.id }}</small></td>
              <td>{{ row.department }}</td><td>{{ row.scope }}</td><td>{{ row.recipients.toLocaleString() }}</td>
              <td>{{ row.amount }}</td>
              <td><span class="voucher-status" :class="row.status === '已发放' ? 'voucher-status--active' : 'voucher-status--pending'">{{ row.status }}</span></td>
              <td><button v-if="row.status !== '已发放'" class="table-action" type="button" @click="issueDemo(row.id)">模拟审批并发放</button><span v-else class="muted">已完成</span></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </template>

  <template v-else>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <PortalDialog v-if="createOpen" title="申请补助批次" :busy="saving" @close="createOpen = false">
      <form class="admin-form-grid" @submit.prevent="createBatch">
        <label class="field-label">项目名称<input v-model="draft.name" class="real-select" required maxlength="128" /></label>
        <label class="field-label">申请部门<input v-model="draft.department" class="real-select" required maxlength="128" /></label>
        <label class="field-label">发放范围
          <select v-model="draft.scopeType" class="real-select"><option value="SUBJECT_SOURCE">按身份来源</option><option value="ACCOUNT_IDS">指定账户</option></select>
        </label>
        <label v-if="draft.scopeType === 'SUBJECT_SOURCE'" class="field-label">身份来源
          <select v-model="draft.subjectSource" class="real-select" required><option v-for="scope in scopes" :key="scope.subjectSource" :value="scope.subjectSource">{{ scope.subjectSource }} · {{ scope.activeAccounts }} 个在用账户</option></select>
        </label>
        <label v-else class="field-label admin-form-grid__wide">账户 UUID
          <textarea v-model="draft.accountIds" class="real-select" rows="3" placeholder="每行填写一个账户 UUID" required />
        </label>
        <label class="field-label">人均金额<input v-model="draft.amountPerRecipient" class="real-select" type="number" min="0.01" step="0.01" required /></label>
        <label class="field-label admin-form-grid__wide">申请原因<input v-model="draft.reason" class="real-select" required maxlength="256" /></label>
        <div class="admin-form-actions"><button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '正在提交' : '提交审批' }}</button></div>
      </form>
      <p class="voucher-inline-hint">提交时会固定符合范围的在用账户快照。批次需由两名不同管理员批准后才能逐账户入账。</p>
      <p v-if="createError" class="error-inline" role="alert">{{ createError }}</p>
    </PortalDialog>

    <section class="panel operations-table-panel">
      <div class="section-title"><div><span class="eyebrow">双人审批与入账追踪</span><h2>补助批次</h2></div><div class="voucher-row-actions">
        <button class="button button--quiet" type="button" :disabled="loading" @click="loadWorkspace">刷新</button>
        <button class="button button--primary" type="button" @click="createOpen = true; createError = ''">申请补助</button>
      </div></div>
      <label class="field-label">审批意见<input v-model="approvalComment" class="real-select" maxlength="2000" /></label>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>批次 / 项目</th><th>申请部门 / 范围</th><th>人数</th><th>人均 / 预算</th><th>审批</th><th>入账进度</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="batch in batches" :key="batch.batchId">
              <td><strong>{{ batch.name }}</strong><small class="cell-subtext">{{ batch.batchId }}</small></td>
              <td>{{ batch.department }}<small class="cell-subtext">{{ batch.scopeType === 'SUBJECT_SOURCE' ? batch.scopeValue : '指定账户' }}</small></td>
              <td>{{ batch.recipientCount.toLocaleString() }}</td>
              <td>¥ {{ batch.amountPerRecipient }}<small class="cell-subtext">合计 ¥ {{ batch.totalAmount }}</small></td>
              <td>{{ batch.approvedCount }} / 2</td>
              <td>{{ batch.issuedCount }} / {{ batch.recipientCount }}</td>
              <td><span class="voucher-status" :class="batch.status === 'ISSUED' ? 'voucher-status--active' : 'voucher-status--pending'">{{ statusLabel(batch.status) }}</span></td>
              <td class="voucher-row-actions">
                <button v-if="batch.status === 'PENDING_APPROVAL'" class="table-action" type="button" @click="decide(batch, 'APPROVE')">批准</button>
                <button v-if="batch.status === 'PENDING_APPROVAL'" class="table-action table-action--quiet" type="button" @click="decide(batch, 'REJECT')">驳回</button>
                <button class="table-action table-action--quiet" type="button" @click="openRecipients(batch)">收款账户</button>
              </td>
            </tr>
            <tr v-if="!loading && !batches.length"><td colspan="8" class="empty-state">暂无补助批次。</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <section v-if="selectedBatch" class="panel operations-table-panel">
      <div class="section-title"><div><span class="eyebrow">{{ selectedBatch.name }}</span><h2>收款账户</h2></div><button class="button button--quiet" type="button" :disabled="loading || selectedBatch.approvedCount < 2 || selectedBatch.status === 'ISSUED'" @click="disbursePage">批量发放本页</button></div>
      <div class="table-scroll">
        <table class="data-table"><thead><tr><th>账户 UUID</th><th>补助金额</th><th>状态</th><th>账本 Journal</th><th>操作</th></tr></thead>
          <tbody><tr v-for="recipient in recipients" :key="recipient.accountId"><td>{{ recipient.accountId }}</td><td>¥ {{ recipient.amount }}</td><td>{{ recipient.status === 'ISSUED' ? '已入账' : '待入账' }}</td><td>{{ recipient.journalId || '—' }}</td><td><button v-if="recipient.status === 'PENDING'" class="table-action" type="button" :disabled="issuingAccountId === recipient.accountId || selectedBatch.approvedCount < 2" @click="disburse(recipient.accountId)">{{ issuingAccountId === recipient.accountId ? '正在入账' : '入账' }}</button><span v-else class="muted">已完成</span></td></tr>
          <tr v-if="!recipients.length"><td colspan="5" class="empty-state">没有收款账户。</td></tr></tbody>
        </table>
      </div>
      <div class="table-footer"><span>第 {{ recipientPage + 1 }} / {{ Math.max(1, Math.ceil(totalRecipients / 20)) }} 页</span><div class="voucher-row-actions"><button class="table-action table-action--quiet" type="button" :disabled="recipientPage === 0 || loading" @click="openRecipients(selectedBatch, recipientPage - 1)">上一页</button><button class="table-action table-action--quiet" type="button" :disabled="(recipientPage + 1) * 20 >= totalRecipients || loading" @click="openRecipients(selectedBatch, recipientPage + 1)">下一页</button></div></div>
    </section>
  </template>
</template>
