<script setup lang="ts">
import { Ticket } from '@lucide/vue'
import { onMounted, ref } from 'vue'

import { portalApi, type VoucherClaim, type VoucherRedemption } from '@/api/portal'
import type { VoucherCampaign } from '@/data/vouchers'

const section = ref<'owned' | 'claimable' | 'history'>('owned')
const campaigns = ref<VoucherCampaign[]>([])
const claims = ref<VoucherClaim[]>([])
const redemptions = ref<VoucherRedemption[]>([])
const loading = ref(false)
const pendingCampaignId = ref('')
const error = ref('')
const claimError = ref('')
const message = ref('')
const claimOperationIds = ref<Record<string, string>>({})

onMounted(() => void loadWallet())

async function loadWallet(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [available, owned, used] = await Promise.all([
      portalApi.getClaimableVouchers(),
      portalApi.getMyVoucherClaims(),
      portalApi.getMyVoucherRedemptions(),
    ])
    campaigns.value = available.items
    claims.value = owned.items
    redemptions.value = used.items
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '餐券加载失败。'
  } finally {
    loading.value = false
  }
}

async function claim(campaign: VoucherCampaign): Promise<void> {
  if (pendingCampaignId.value) return
  pendingCampaignId.value = campaign.id
  claimError.value = ''
  message.value = ''
  claimOperationIds.value[campaign.id] ||= crypto.randomUUID()
  const operationId = claimOperationIds.value[campaign.id] ?? crypto.randomUUID()
  try {
    await portalApi.claimVoucher(campaign.id, operationId)
    const nextOperationIds = { ...claimOperationIds.value }
    delete nextOperationIds[campaign.id]
    claimOperationIds.value = nextOperationIds
    message.value = `已领取“${campaign.name}”。`
    section.value = 'owned'
    await loadWallet()
  } catch (cause) {
    claimError.value = cause instanceof Error ? cause.message : '餐券领取失败。'
  } finally {
    pendingCampaignId.value = ''
  }
}
</script>

<template>
  <section class="panel self-service-history">
    <div class="section-title">
      <h2>餐券卡包</h2>
      <button class="button button--quiet" type="button" :disabled="loading" @click="loadWallet">刷新</button>
    </div>
    <p v-if="error || claimError" class="error-inline" role="alert">{{ error || claimError }}</p>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <nav class="voucher-tabs" aria-label="餐券卡包分类">
      <button type="button" class="voucher-tab" :class="{ 'voucher-tab--active': section === 'owned' }"
        :aria-pressed="section === 'owned'" @click="section = 'owned'">已领餐券<span v-if="!loading && !error"> · {{ claims.length }}</span></button>
      <button type="button" class="voucher-tab" :class="{ 'voucher-tab--active': section === 'claimable' }"
        :aria-pressed="section === 'claimable'" @click="section = 'claimable'">可领餐券<span v-if="!loading && !error"> · {{ campaigns.length }}</span></button>
      <button type="button" class="voucher-tab" :class="{ 'voucher-tab--active': section === 'history' }"
        :aria-pressed="section === 'history'" @click="section = 'history'">核销记录</button>
    </nav>
    <p v-if="loading" class="loading-state" role="status">正在读取餐券…</p>
    <template v-else-if="!error && section === 'claimable'">
      <div v-if="campaigns.length" class="self-service-request-list">
        <article v-for="campaign in campaigns" :key="campaign.id" class="self-service-request">
          <span class="self-service-request__icon"><Ticket :size="16" /></span>
          <div><strong>{{ campaign.name }}</strong><small>{{ campaign.faceValue }} · {{ campaign.scene }}</small><small>有效期至 {{ campaign.expires }}</small></div>
          <button class="table-action" type="button" :disabled="loading || !!pendingCampaignId" @click="claim(campaign)">{{ pendingCampaignId === campaign.id ? '正在领取' : '领取' }}</button>
        </article>
      </div>
      <p v-else class="empty-state">当前没有符合范围的可领取餐券。</p>
    </template>
    <template v-else-if="!error && section === 'owned'">
      <div v-if="claims.length" class="self-service-request-list">
        <article v-for="voucher in claims" :key="voucher.claimId" class="self-service-request">
          <span class="self-service-request__icon"><Ticket :size="16" /></span>
          <div><strong>{{ voucher.campaignName }}</strong><small>{{ voucher.faceValue }} · {{ voucher.scene }}</small><small>{{ voucher.type === '次卡券' ? `剩余 ${voucher.remainingUses} 次` : `剩余 ¥${voucher.remainingAmount}` }} · {{ voucher.status === 'ACTIVE' ? '可用' : '已用完' }}</small><small v-if="voucher.status === 'ACTIVE'" class="file-reference">领取编号 {{ voucher.claimId }}</small></div>
        </article>
      </div>
      <div v-else class="empty-state">
        <p>暂无已领取的餐券。</p>
        <button class="button button--secondary" type="button" @click="section = 'claimable'">查看可领餐券</button>
      </div>
    </template>
    <div v-else-if="!error" class="table-scroll">
      <table class="data-table">
        <thead><tr><th>核销时间</th><th>餐券</th><th>终端</th><th>券抵扣</th><th>持卡人支付</th></tr></thead>
        <tbody>
          <tr v-for="redemption in redemptions" :key="redemption.redemptionId">
            <td>{{ redemption.redeemedAt ?? '处理中' }}</td>
            <td>{{ redemption.campaignName }}</td>
            <td>{{ redemption.tenantId }} / {{ redemption.terminalId }}</td>
            <td>¥{{ redemption.voucherAmount }}</td>
            <td>¥{{ redemption.accountAmount }}</td>
          </tr>
          <tr v-if="!redemptions.length"><td colspan="5" class="empty-state">暂无餐券核销记录。</td></tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
