<script setup lang="ts">
import { Search } from '@lucide/vue'
import { computed, ref } from 'vue'

import type { CampaignStatus, VoucherCampaign } from '@/data/vouchers'

const props = defineProps<{ campaigns: VoucherCampaign[]; demo?: boolean }>()
const emit = defineEmits<{ toggle: [campaignId: string] }>()

const search = ref('')
const statusFilter = ref('all')
const filteredCampaigns = computed(() =>
  props.campaigns.filter((item) => {
    const searchMatch = `${item.name} ${item.id} ${item.audience} ${item.scene}`
      .toLowerCase()
      .includes(search.value.trim().toLowerCase())
    return searchMatch && (statusFilter.value === 'all' || item.status === statusFilter.value)
  }),
)

function statusLabel(status: CampaignStatus): string {
  return { ACTIVE: '进行中', PENDING: '待审批', DRAFT: '草稿', PAUSED: '已暂停' }[status]
}
</script>

<template>
  <section class="panel voucher-table-panel">
    <div class="voucher-table-toolbar">
      <div>
        <span class="eyebrow">券包与发放计划</span>
        <h2>发放方案</h2>
      </div>
      <label class="search-field"
        ><Search :size="15" /><input
          v-model="search"
          aria-label="搜索餐券方案"
          placeholder="搜索方案或适用范围"
      /></label>
      <select v-model="statusFilter" class="voucher-select" aria-label="按发放状态筛选">
        <option value="all">全部状态</option>
        <option value="ACTIVE">进行中</option>
        <option value="PENDING">待审批</option>
        <option value="DRAFT">草稿</option>
        <option value="PAUSED">已暂停</option>
      </select>
    </div>
    <div class="table-scroll">
      <table class="data-table voucher-table">
        <thead>
          <tr>
            <th>方案 / 编号</th>
            <th>券种与面值</th>
            <th>发放范围 / 场景</th>
            <th>领取 / 配额</th>
            <th>核销</th>
            <th>有效期</th>
            <th>状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="campaign in filteredCampaigns" :key="campaign.id">
            <td>
              <strong>{{ campaign.name }}</strong><small class="cell-subtext">{{
                campaign.id
              }}</small>
            </td>
            <td>
              <strong>{{ campaign.type }}</strong><small class="cell-subtext">{{
                campaign.faceValue
              }}</small>
            </td>
            <td>
              <strong>{{ campaign.audience }}</strong><small class="cell-subtext">{{
                campaign.scene
              }}</small>
            </td>
            <td>{{ campaign.claimed.toLocaleString() }} / {{ campaign.quota.toLocaleString() }}</td>
            <td>{{ campaign.redeemed.toLocaleString() }}</td>
            <td>{{ campaign.expires }}</td>
            <td>
              <span
                class="voucher-status"
                :class="`voucher-status--${campaign.status.toLowerCase()}`"
                >{{ statusLabel(campaign.status) }}</span
              >
            </td>
            <td>
              <button
                v-if="campaign.status !== 'PENDING'"
                class="table-action"
                type="button"
                @click="emit('toggle', campaign.id)"
              >
                {{ campaign.status === 'ACTIVE' ? '暂停' : '启用' }}</button><span
                v-else
                class="muted"
                >审批中</span
              >
            </td>
          </tr>
          <tr v-if="!filteredCampaigns.length">
            <td colspan="8" class="empty-state">没有符合条件的餐券方案。</td>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="table-footer">
      <span>{{ props.demo ? '演示数据 · 发放、暂停和审批仅影响当前页面' : '发放方案和审批结果已保存至服务端' }}</span
      ><span>{{ filteredCampaigns.length }} 个方案</span>
    </div>
  </section>
</template>
