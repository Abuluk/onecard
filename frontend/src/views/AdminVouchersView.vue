<script setup lang="ts">
import { Check, ClipboardList, Clock3, UsersRound } from '@lucide/vue'
import { computed, onMounted, ref, watch } from 'vue'

import VoucherApprovalSection from '@/components/VoucherApprovalSection.vue'
import VoucherCampaignSection from '@/components/VoucherCampaignSection.vue'
import VoucherCreateDialog from '@/components/VoucherCreateDialog.vue'
import VoucherRedemptionSection from '@/components/VoucherRedemptionSection.vue'
import VoucherSettlementSection from '@/components/VoucherSettlementSection.vue'
import PageHeading from '@/components/PageHeading.vue'
import {
  portalApi,
  type SubsidyScope,
  type VoucherSettlementBatch,
  type VoucherSettlementItem,
  type VoucherSettlementPayment,
} from '@/api/portal'
import {
  demoVoucherApprovals,
  demoVoucherCampaigns,
  demoVoucherRedemptions,
  demoVoucherSettlements,
  type ApprovalRequest,
  type CampaignStatus,
  type VoucherCampaign,
  type VoucherDraftInput,
  type VoucherSettlement,
} from '@/data/vouchers'
import { useSessionStore } from '@/stores/session'

type VoucherSection = 'campaigns' | 'approvals' | 'redemptions' | 'settlement'

const session = useSessionStore()
const activeSection = ref<VoucherSection>('campaigns')
const createDialogOpen = ref(false)
const message = ref('')
const error = ref('')
const loading = ref(!session.isDemo)
const saving = ref(false)
const pendingOperationId = ref<string>()
const campaigns = ref([...demoVoucherCampaigns])
const approvalRequests = ref([...demoVoucherApprovals])
const settlements = ref([...demoVoucherSettlements])
const redemptions = ref([...demoVoucherRedemptions])
const voucherScopes = ref<SubsidyScope[]>([])
const settlementDay = ref(new Date().toLocaleDateString('en-CA'))
const settlementBatches = ref<VoucherSettlementBatch[]>([])
const selectedSettlementBatchId = ref('')
const settlementItems = ref<VoucherSettlementItem[]>([])
const settlementPayments = ref<VoucherSettlementPayment[]>([])

if (!session.isDemo) {
  campaigns.value = []
  approvalRequests.value = []
  settlements.value = []
  redemptions.value = []
}

watch(createDialogOpen, (isOpen) => {
  if (!isOpen) pendingOperationId.value = undefined
})

const sections: { id: VoucherSection; label: string }[] = [
  { id: 'campaigns', label: '券包与发放' },
  { id: 'approvals', label: '部门审批' },
  { id: 'redemptions', label: '领取与核销' },
  { id: 'settlement', label: '结算与报表' },
]

const pendingApprovals = computed(
  () => approvalRequests.value.filter((item) => item.status === '待审核').length,
)
const claimedTotal = computed(() =>
  campaigns.value.reduce((total, item) => total + item.claimed, 0),
)
const redeemedTotal = computed(() =>
  campaigns.value.reduce((total, item) => total + item.redeemed, 0),
)

onMounted(() => {
  if (!session.isDemo) void loadVoucherData()
})

async function loadVoucherData(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [campaignPage, approvals, redemptionPage, scopeData, batchPage] = await Promise.all([
      portalApi.getVoucherCampaigns(),
      portalApi.getVoucherApprovals(),
      portalApi.getVoucherRedemptions(),
      portalApi.getSubsidyScopes(),
      portalApi.getVoucherSettlementBatches(settlementDay.value),
    ])
    campaigns.value = campaignPage.items
    approvalRequests.value = approvals.items
    redemptions.value = redemptionPage.items.map((item) => ({
      time: item.redeemedAt ?? '',
      orderId: item.operationId,
      holder: item.accountId,
      campaign: item.campaignName,
      merchant: `${item.tenantId} / ${item.terminalId}`,
      faceValue: `¥${item.voucherAmount}`,
      paid: `¥${item.accountAmount}`,
      channel: item.tenantId,
      status: '已核销',
    }))
    voucherScopes.value = scopeData
    settlementBatches.value = batchPage.items
    selectedSettlementBatchId.value = batchPage.items[0]?.batchId ?? ''
    await loadSettlementItems(selectedSettlementBatchId.value)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '餐券数据加载失败。'
  } finally {
    loading.value = false
  }
}

async function loadSettlementItems(batchId: string): Promise<void> {
  if (!batchId) {
    settlementItems.value = []
    settlementPayments.value = []
    return
  }
  const [items, payments] = await Promise.all([
    portalApi.getVoucherSettlementItems(batchId),
    portalApi.getVoucherSettlementPayments(batchId),
  ])
  settlementItems.value = items.items
  settlementPayments.value = payments
}

async function loadSettlementBatches(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    settlementBatches.value = (await portalApi.getVoucherSettlementBatches(settlementDay.value)).items
    selectedSettlementBatchId.value = settlementBatches.value[0]?.batchId ?? ''
    await loadSettlementItems(selectedSettlementBatchId.value)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '餐券应结报表读取失败。'
  } finally {
    loading.value = false
  }
}

async function generateSettlement(): Promise<void> {
  error.value = ''
  loading.value = true
  try {
    await portalApi.createVoucherSettlementBatch({
      operationId: crypto.randomUUID(),
      businessDay: settlementDay.value,
    })
    await loadSettlementBatches()
    message.value = '餐券应结报表已生成。'
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '餐券应结报表生成失败。'
  } finally {
    loading.value = false
  }
}

async function recheckSettlement(batch: VoucherSettlementBatch, reason: string): Promise<void> {
  error.value = ''
  loading.value = true
  try {
    await portalApi.createVoucherSettlementBatch({
      operationId: crypto.randomUUID(),
      businessDay: batch.businessDay,
      supersedesBatchId: batch.batchId,
      recheckReason: reason,
    })
    await loadSettlementBatches()
    message.value = `餐券应结报表已生成新修订。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '餐券应结报表重算失败。'
  } finally {
    loading.value = false
  }
}

async function recordSettlementPayment(payload: {
  item: VoucherSettlementItem
  amount: string
  paymentReference: string
  paidAt: string
  comment: string
}): Promise<void> {
  error.value = ''
  try {
    await portalApi.recordVoucherSettlementPayment(payload.item.itemId, {
      operationId: crypto.randomUUID(),
      amount: payload.amount,
      paymentReference: payload.paymentReference,
      paidAt: payload.paidAt,
      comment: payload.comment,
    })
    await loadSettlementBatches()
    message.value = `已登记 ${payload.amount} 元线下付款凭证。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '线下付款凭证登记失败。'
  }
}

async function toggleCampaign(campaignId: string): Promise<void> {
  if (!session.isDemo) {
    const campaign = campaigns.value.find((item) => item.id === campaignId)
    if (!campaign) return
    error.value = ''
    try {
      const updated = await portalApi.updateVoucherCampaignStatus(
        campaignId,
        campaign.status === 'ACTIVE' ? 'PAUSED' : 'ACTIVE',
      )
      campaigns.value = campaigns.value.map((item) => (item.id === campaignId ? updated : item))
      message.value = `${updated.name}已${updated.status === 'ACTIVE' ? '启用' : '暂停'}。`
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '餐券状态更新失败。'
    }
    return
  }
  campaigns.value = campaigns.value.map((item) => {
    if (item.id !== campaignId) return item
    const status: CampaignStatus = item.status === 'ACTIVE' ? 'PAUSED' : 'ACTIVE'
    message.value = `${item.name}已${status === 'ACTIVE' ? '启用' : '暂停'}。此变更仅作用于当前演示数据。`
    return { ...item, status }
  })
}

async function decideApproval(request: ApprovalRequest, approved: boolean): Promise<void> {
  if (!session.isDemo) {
    error.value = ''
    try {
      await portalApi.decideVoucherApproval(request.id, approved)
      await loadVoucherData()
      message.value = `${request.packageName}申请已${approved ? '通过' : '退回'}。`
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '餐券审批处理失败。'
    }
    return
  }
  approvalRequests.value = approvalRequests.value.map((item) =>
    item.id === request.id ? { ...item, status: approved ? '已通过' : '已退回' } : item,
  )
  message.value = `${request.packageName}申请已${approved ? '通过' : '退回'}。审批结果仅保存在当前演示页面。`
  const nextCampaignStatus: CampaignStatus = approved ? 'ACTIVE' : 'DRAFT'
  campaigns.value = campaigns.value.map((item) =>
    item.name === request.packageName && item.status === 'PENDING'
      ? { ...item, status: nextCampaignStatus }
      : item,
  )
}

async function saveDraft(draft: VoucherDraftInput): Promise<void> {
  const faceValue =
    draft.type === '满减券'
      ? `满 ¥${draft.threshold || '0'} 减 ¥${draft.value}`
      : draft.type === '次卡券'
        ? `${draft.value} 次`
        : `¥${draft.value}`
  const campaign: VoucherCampaign = {
    id: `VCH-${Date.now().toString().slice(-8)}`,
    name: draft.name.trim(),
    type: draft.type,
    faceValue,
    audience: draft.audience,
    scene: draft.scene,
    claimed: 0,
    quota: Number(draft.quantity),
    redeemed: 0,
    expires: draft.validUntil,
    status: draft.approvalDepartment ? 'PENDING' : 'DRAFT',
  }
  if (!session.isDemo) {
    saving.value = true
    error.value = ''
    pendingOperationId.value ??= crypto.randomUUID()
    try {
      await portalApi.createVoucherCampaign({
        operationId: pendingOperationId.value,
        name: draft.name.trim(),
        type: draft.type,
        value: draft.value,
        threshold: draft.type === '满减券' ? draft.threshold : null,
        quantity: Number(draft.quantity),
        audience: draft.audience,
        scene: draft.scene,
        validUntil: draft.validUntil,
        approvalDepartment: draft.approvalDepartment || null,
        scopeType: draft.scopeType,
        ...(draft.scopeType === 'SUBJECT_SOURCE' ? { subjectSource: draft.subjectSource } : {}),
        accountIds: draft.scopeType === 'ACCOUNT_IDS'
          ? [...new Set(draft.accountIds.split(/[\s,，;；]+/).map((value) => value.trim()).filter(Boolean))]
          : [],
      })
      pendingOperationId.value = undefined
      await loadVoucherData()
      message.value = draft.approvalDepartment
        ? `发放方案已提交至${draft.approvalDepartment}审批。`
        : '发放方案已保存为草稿。'
      activeSection.value = draft.approvalDepartment ? 'approvals' : 'campaigns'
      createDialogOpen.value = false
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '餐券方案保存失败。'
    } finally {
      saving.value = false
    }
    return
  }
  campaigns.value = [campaign, ...campaigns.value]

  if (draft.approvalDepartment) {
    const budget = new Intl.NumberFormat('zh-CN', {
      style: 'currency',
      currency: 'CNY',
    }).format(Number(draft.value) * Number(draft.quantity))
    approvalRequests.value = [
      {
        id: `AP-${Date.now().toString().slice(-8)}`,
        department: draft.approvalDepartment,
        applicant: session.displayName,
        packageName: campaign.name,
        type: `${draft.type} · ${faceValue}`,
        quantity: campaign.quota,
        amount: budget,
        submittedAt: '刚刚',
        status: '待审核',
      },
      ...approvalRequests.value,
    ]
    message.value = `发放方案已提交至${draft.approvalDepartment}审批。`
  } else {
    message.value = '发放方案已保存为草稿。'
  }

  activeSection.value = draft.approvalDepartment ? 'approvals' : 'campaigns'
  createDialogOpen.value = false
}

function reconcileSettlement(row: VoucherSettlement): void {
  if (!session.isDemo) return
  settlements.value = settlements.value.map((item) =>
    item.merchant === row.merchant ? { ...item, status: '已核对' } : item,
  )
  message.value = `${row.merchant}的模拟结算已核对。`
}

function exportSettlement(): void {
  if (!session.isDemo) {
    const rows = [
      ['商户', '营业窗口', 'tenantId', 'terminalId', '核销笔数', '消费总额', '券应结', '持卡人支付', '已付', '未付', '付款凭证'],
      ...settlementItems.value.map((item) => [item.merchantName, item.windowName, item.tenantId, item.terminalId,
        String(item.redemptionCount), item.purchaseAmount, item.voucherAmount, item.accountAmount,
        item.paidAmount, item.outstandingAmount,
        settlementPayments.value.filter((payment) => payment.originItemId === item.originItemId)
          .map((payment) => `${payment.paymentReference} ${payment.amount} ${payment.paidAt}`).join(' | ')]),
    ]
    const csv = rows.map((row) => row.map((value) => `"${value.replaceAll('"', '""')}"`).join(',')).join('\n')
    const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `餐券应结-${settlementDay.value}.csv`
    anchor.click()
    URL.revokeObjectURL(url)
    return
  }
  const rows = [
    ['商户', '窗口数', '核销笔数', '券抵扣', '应结金额', '状态'],
    ...settlements.value.map((item) => [
      item.merchant,
      String(item.windows),
      String(item.orders),
      item.discount,
      item.payable,
      item.status,
    ]),
  ]
  const csv = rows
    .map((row) => row.map((value) => `"${value.replaceAll('"', '""')}"`).join(','))
    .join('\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = '餐券结算报表.csv'
  anchor.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
    <PageHeading
      eyebrow="综合管理 / 餐券业务"
      title="餐券管理"
      description="管理部门申请、券包发放、领取核销和商户结算。"
    >
      <button class="button button--primary" type="button" @click="createDialogOpen = true">
        新建发放方案
      </button>
    </PageHeading>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <p v-if="loading" class="muted" role="status">正在加载餐券数据…</p>

    <section class="voucher-summary-grid">
      <article class="voucher-summary-card">
        <span class="voucher-summary-label"><ClipboardList :size="15" /> 进行中方案</span>
        <strong>{{ campaigns.filter((item) => item.status === 'ACTIVE').length }}</strong>
        <small>覆盖食堂、窗口与乘车</small>
      </article>
      <article class="voucher-summary-card">
        <span class="voucher-summary-label"><UsersRound :size="15" /> 累计领取</span>
        <strong>{{ claimedTotal.toLocaleString() }}</strong>
        <small>来自统一身份与定向发放</small>
      </article>
      <article class="voucher-summary-card">
        <span class="voucher-summary-label"><Check :size="15" /> 已核销</span>
        <strong>{{ redeemedTotal.toLocaleString() }}</strong>
        <small>POS 与车载终端合计</small>
      </article>
      <article class="voucher-summary-card voucher-summary-card--attention">
        <span class="voucher-summary-label"><Clock3 :size="15" /> 待审批申请</span>
        <strong>{{ pendingApprovals }}</strong>
        <small>分级审批队列</small>
      </article>
    </section>

    <section class="voucher-lifecycle" aria-label="餐券业务流程">
      <span class="voucher-lifecycle-step"
        ><i>1</i><span><strong>部门申请</strong><small>用途与预算</small></span></span
      ><b aria-hidden="true">›</b>
      <span class="voucher-lifecycle-step"
        ><i>2</i><span><strong>分级审批</strong><small>额度与范围</small></span></span
      ><b aria-hidden="true">›</b>
      <span class="voucher-lifecycle-step"
        ><i>3</i><span><strong>发放领取</strong><small>名单或身份认证</small></span></span
      ><b aria-hidden="true">›</b>
      <span class="voucher-lifecycle-step"
        ><i>4</i><span><strong>核销结算</strong><small>商户对账留痕</small></span></span
      >
    </section>

    <nav class="voucher-tabs" aria-label="餐券管理模块">
      <button
        v-for="item in sections"
        :key="item.id"
        :class="['voucher-tab', { 'voucher-tab--active': activeSection === item.id }]"
        type="button"
        @click="activeSection = item.id"
      >
        {{ item.label }}
        <span v-if="item.id === 'approvals' && pendingApprovals">{{ pendingApprovals }}</span>
      </button>
    </nav>

    <VoucherCampaignSection
      v-if="activeSection === 'campaigns'"
      :campaigns="campaigns"
      :demo="session.isDemo"
      @toggle="toggleCampaign"
    />
    <VoucherApprovalSection
      v-else-if="activeSection === 'approvals'"
      :requests="approvalRequests"
      :demo="session.isDemo"
      @decide="decideApproval"
    />
    <VoucherRedemptionSection v-else-if="activeSection === 'redemptions'" :records="redemptions" />
    <VoucherSettlementSection
      v-else
      :rows="settlements"
      :demo="session.isDemo"
      :batches="settlementBatches"
      :items="settlementItems"
      :payments="settlementPayments"
      :selected-batch-id="selectedSettlementBatchId"
      :business-day="settlementDay"
      :loading="loading"
      @reconcile="reconcileSettlement"
      @export="exportSettlement"
      @update:business-day="settlementDay = $event; void loadSettlementBatches()"
      @select-batch="selectedSettlementBatchId = $event; void loadSettlementItems($event)"
      @generate="generateSettlement"
      @recheck="recheckSettlement"
      @record-payment="recordSettlementPayment"
    />
    <VoucherCreateDialog
      v-model:open="createDialogOpen"
      :saving="saving"
      :demo="session.isDemo"
      :scope-sources="voucherScopes"
      @submit="saveDraft"
    />
</template>
