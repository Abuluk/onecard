<script setup lang="ts">
import { Search } from '@lucide/vue'
import { computed, ref } from 'vue'

import type { RedemptionRecord } from '@/data/vouchers'

const props = defineProps<{ records: RedemptionRecord[] }>()
const search = ref('')
const filteredRecords = computed(() =>
  props.records.filter((item) =>
    `${item.holder} ${item.orderId} ${item.merchant}`
      .toLowerCase()
      .includes(search.value.trim().toLowerCase()),
  ),
)
</script>

<template>
  <section class="voucher-redemption-summary">
    <article class="panel">
      <span>今日领取</span><strong>1,286</strong><small>身份认证 1,102 · 定向名单 184</small>
    </article>
    <article class="panel">
      <span>今日核销</span><strong>2,745</strong><small>POS 2,531 · 车载终端 214</small>
    </article>
    <article class="panel">
      <span>核销金额</span><strong>¥ 38,420.00</strong><small>按券种和商户记录</small>
    </article>
  </section>
  <section class="panel voucher-table-panel">
    <div class="section-title voucher-section-heading">
      <div>
        <span class="eyebrow">券码与交易流水</span>
        <h2>领取与核销记录</h2>
      </div>
      <label class="search-field"
        ><Search :size="15" /><input
          v-model="search"
          aria-label="搜索领取核销记录"
          placeholder="搜索姓名、订单或商户"
      /></label>
    </div>
    <div class="table-scroll">
      <table class="data-table voucher-table">
        <thead>
          <tr>
            <th>时间 / 订单</th>
            <th>持券人</th>
            <th>餐券方案</th>
            <th>核销商户 / 窗口</th>
            <th>券抵扣</th>
            <th>用户支付</th>
            <th>受理终端</th>
            <th>结果</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="record in filteredRecords" :key="record.orderId">
            <td>
              <strong>{{ record.time }}</strong
              ><small class="cell-subtext">{{ record.orderId }}</small>
            </td>
            <td>{{ record.holder }}</td>
            <td>{{ record.campaign }}</td>
            <td>{{ record.merchant }}</td>
            <td>{{ record.faceValue }}</td>
            <td>{{ record.paid }}</td>
            <td>{{ record.channel }}</td>
            <td>
              <span
                class="voucher-status"
                :class="
                  record.status === '已核销' ? 'voucher-status--active' : 'voucher-status--paused'
                "
                >{{ record.status }}</span
              >
            </td>
          </tr>
          <tr v-if="!filteredRecords.length">
            <td colspan="8" class="empty-state">没有符合条件的领取或核销记录。</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
