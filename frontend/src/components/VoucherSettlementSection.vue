<script setup lang="ts">
import { ArrowDownToLine } from '@lucide/vue'
import { computed } from 'vue'

import type { VoucherSettlement } from '@/data/vouchers'

const props = defineProps<{ rows: VoucherSettlement[]; demo?: boolean }>()
const emit = defineEmits<{
  reconcile: [row: VoucherSettlement]
  export: []
}>()
const pendingCount = computed(() => props.rows.filter((item) => item.status === '待对账').length)
</script>

<template>
  <section class="voucher-redemption-summary">
    <article class="panel">
      <span>待对账商户</span><strong>{{ pendingCount }}</strong
      ><small>按商户与营业窗口拆分</small>
    </article>
    <article class="panel">
      <span>今日券抵扣</span><strong>¥ 14,252.00</strong><small>消费核销汇总</small>
    </article>
    <article class="panel">
      <span>待结算金额</span><strong>¥ 38,660.00</strong><small>校验后进入结算流程</small>
    </article>
  </section>
  <section class="panel voucher-table-panel">
    <div class="section-title voucher-section-heading">
      <div>
        <span class="eyebrow">独立清分与对账</span>
        <h2>商户结算</h2>
      </div>
      <button class="button button--secondary" type="button" @click="emit('export')">
        <ArrowDownToLine :size="15" /> 导出报表
      </button>
    </div>
    <div class="voucher-report-filters">
      <span>统计日期 <strong>2026-12-21</strong></span
      ><span>维度 <strong>时间 · 商户 · 券种</strong></span
      ><span>范围 <strong>全校消费终端</strong></span>
    </div>
    <div class="table-scroll">
      <table class="data-table voucher-table">
        <thead>
          <tr>
            <th>商户</th>
            <th>营业窗口</th>
            <th>核销笔数</th>
            <th>券抵扣金额</th>
            <th>应结金额</th>
            <th>对账状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.merchant">
            <td>
              <strong>{{ row.merchant }}</strong>
            </td>
            <td>{{ row.windows }} 个</td>
            <td>{{ row.orders.toLocaleString() }}</td>
            <td>{{ row.discount }}</td>
            <td>
              <strong>{{ row.payable }}</strong>
            </td>
            <td>
              <span
                class="voucher-status"
                :class="
                  row.status === '已核对' ? 'voucher-status--active' : 'voucher-status--pending'
                "
                >{{ row.status }}</span
              >
            </td>
            <td>
              <button
                v-if="row.status === '待对账'"
                class="table-action"
                type="button"
                @click="emit('reconcile', row)"
              >
                模拟核对</button
              ><span v-else class="muted">已完成</span>
            </td>
          </tr>
          <tr v-if="!rows.length">
            <td colspan="7" class="empty-state">暂无已导入的餐券核销结算记录。</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p class="voucher-inline-hint">
      {{
        props.demo
          ? '按时间、商户和券种查看消费与核销报表。核对状态为演示操作，不会触发真实资金结算。'
          : '结算数据由餐券核销流水生成，商户资金划付状态在独立清算流程跟踪。'
      }}
    </p>
  </section>
</template>
