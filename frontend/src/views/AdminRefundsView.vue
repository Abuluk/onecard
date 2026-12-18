<script setup lang="ts">
import { Search } from '@lucide/vue'
import { ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const searchText = ref('')
const refunds = [
  { id: 'RF-20261217-031', name: '陈思远', account: '2024100862', reason: '重复扣款', amount: '18.00', status: '待核对', time: '12-17 12:32' },
  { id: 'RF-20261217-028', name: '周雨桐', account: '2023100241', reason: '支付后未到账', amount: '50.00', status: '待核对', time: '12-17 11:48' },
  { id: 'RF-20261217-019', name: '李明哲', account: '2025101137', reason: '商户撤销交易', amount: '12.50', status: '待核对', time: '12-17 10:15' },
]
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户服务" title="退款处理" description="核对原交易与支付渠道后，按授权流程处理退款。" />
    <div class="refund-warning"><span>!</span><div><strong>退款会影响账户与原支付渠道</strong><p>正式操作需校验原订单状态、累计退款金额和审批权限，并保留审计记录。</p></div></div>
    <section class="panel table-panel">
      <div class="filter-row"><div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索退款申请" placeholder="申请编号、姓名或学号" /></div><button class="button button--quiet" type="button">待核对 <span class="chevron-down">⌄</span></button></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>申请编号</th><th>申请人</th><th>退款原因</th><th class="align-right">金额</th><th>申请时间</th><th>处理状态</th></tr></thead><tbody>
        <tr v-for="row in refunds.filter((item) => `${item.id} ${item.name} ${item.account}`.includes(searchText))" :key="row.id"><td class="muted">{{ row.id }}</td><td><strong>{{ row.name }}</strong><small class="cell-subtext">{{ row.account }}</small></td><td class="muted">{{ row.reason }}</td><td class="align-right amount-cell">¥ {{ row.amount }}</td><td class="muted">{{ row.time }}</td><td><span class="type-pill type-pill--pending">{{ row.status }}</span></td></tr>
      </tbody></table></div>
      <div class="table-footer"><span>共 3 条待核对申请 · 演示数据</span><span class="muted">审批操作待服务端接口接入</span></div>
    </section>
  </template>
  <template v-else><ApiPendingState /></template>
</template>
