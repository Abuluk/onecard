<script setup lang="ts">
import { Check, CircleDollarSign, ClipboardList, Clock3, UsersRound } from '@lucide/vue'
import { computed, ref } from 'vue'

import VoucherApprovalSection from '@/components/VoucherApprovalSection.vue'
import VoucherCampaignSection from '@/components/VoucherCampaignSection.vue'
import VoucherCreateDialog from '@/components/VoucherCreateDialog.vue'
import VoucherRedemptionSection from '@/components/VoucherRedemptionSection.vue'
import VoucherSettlementSection from '@/components/VoucherSettlementSection.vue'
import PageHeading from '@/components/PageHeading.vue'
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
const campaigns = ref([...demoVoucherCampaigns])
const approvalRequests = ref([...demoVoucherApprovals])
const settlements = ref([...demoVoucherSettlements])
const redemptions = demoVoucherRedemptions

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

function toggleCampaign(campaignId: string): void {
  campaigns.value = campaigns.value.map((item) => {
    if (item.id !== campaignId) return item
    const status: CampaignStatus = item.status === 'ACTIVE' ? 'PAUSED' : 'ACTIVE'
    message.value = `${item.name}已${status === 'ACTIVE' ? '启用' : '暂停'}。此变更仅作用于当前演示数据。`
    return { ...item, status }
  })
}

function decideApproval(request: ApprovalRequest, approved: boolean): void {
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

function saveDraft(draft: VoucherDraftInput): void {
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
  settlements.value = settlements.value.map((item) =>
    item.merchant === row.merchant ? { ...item, status: '已核对' } : item,
  )
  message.value = `${row.merchant}的模拟结算已核对。`
}

function exportSettlement(): void {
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
  <template v-if="session.isDemo">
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
      @toggle="toggleCampaign"
    />
    <VoucherApprovalSection
      v-else-if="activeSection === 'approvals'"
      :requests="approvalRequests"
      @decide="decideApproval"
    />
    <VoucherRedemptionSection v-else-if="activeSection === 'redemptions'" :records="redemptions" />
    <VoucherSettlementSection
      v-else
      :rows="settlements"
      @reconcile="reconcileSettlement"
      @export="exportSettlement"
    />
    <VoucherCreateDialog v-model:open="createDialogOpen" @submit="saveDraft" />
  </template>

  <template v-else>
    <PageHeading
      eyebrow="综合管理 / 餐券业务"
      title="餐券管理"
      description="管理券种、发放、审批、核销和商户结算。"
    />
    <section class="panel api-pending-state">
      <CircleDollarSign :size="20" />
      <h2>餐券服务尚未接入</h2>
      <p>当前页面提供本地演示流程。正式身份下不会展示模拟券包、领取量或结算结果。</p>
    </section>
  </template>
</template>
