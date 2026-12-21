<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ statusChange: [message: string] }>()
const settlements = ref([
  {
    id: 'SET-20261221-01',
    unit: '中心单元',
    business: '东区食堂消费',
    transactions: 8_241,
    amount: '¥ 164,820.40',
    difference: '¥ 0.00',
    status: '待复核',
  },
  {
    id: 'SET-20261221-02',
    unit: '东校区业务单元',
    business: '校园卡充值',
    transactions: 1_206,
    amount: '¥ 241,200.00',
    difference: '¥ 0.00',
    status: '已核对',
  },
  {
    id: 'SET-20261221-03',
    unit: '西校区业务单元',
    business: '商户日结',
    transactions: 3_512,
    amount: '¥ 76,180.22',
    difference: '¥ 12.00',
    status: '差异待查',
  },
])

function reconcile(batchId: string): void {
  const batch = settlements.value.find((item) => item.id === batchId)
  if (!batch) return
  settlements.value = settlements.value.map((item) =>
    item.id === batchId ? { ...item, difference: '¥ 0.00', status: '已核对' } : item,
  )
  emit('statusChange', `${batch.unit} · ${batch.business}的演示对账已核对。`)
}
</script>

<template>
  <section class="operations-summary">
    <article class="panel">
      <span>日结进度</span><strong>7 / 8</strong><small>按业务单元分别结算</small>
    </article>
    <article class="panel">
      <span>待复核流水</span><strong>1</strong><small>需财务授权人员确认</small>
    </article>
    <article class="panel">
      <span>账面差异</span><strong>¥ 12.00</strong><small>西校区单元 · 商户日结</small>
    </article>
  </section>
  <section class="panel operations-table-panel">
    <div class="section-title">
      <div>
        <span class="eyebrow">资金清分与日结</span>
        <h2>结算批次</h2>
      </div>
      <button
        class="button button--secondary"
        type="button"
        @click="emit('statusChange', '日报已准备导出，样例文件未连接清算服务。')"
      >
        导出日结报表
      </button>
    </div>
    <div class="table-scroll">
      <table class="data-table">
        <thead>
          <tr>
            <th>批次编号</th>
            <th>业务单元</th>
            <th>业务类型</th>
            <th>流水笔数</th>
            <th>结算金额</th>
            <th>账面差异</th>
            <th>状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in settlements" :key="row.id">
            <td>
              <strong>{{ row.id }}</strong>
            </td>
            <td>{{ row.unit }}</td>
            <td>{{ row.business }}</td>
            <td>{{ row.transactions.toLocaleString() }}</td>
            <td>{{ row.amount }}</td>
            <td>{{ row.difference }}</td>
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
                v-if="row.status !== '已核对'"
                class="table-action"
                type="button"
                @click="reconcile(row.id)"
              >
                模拟复核</button
              ><span v-else class="muted">完成</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p class="voucher-inline-hint">
      中心单元与业务单元分批核对。此处的复核和金额来自样例数据，不会触发资金操作。
    </p>
  </section>
</template>
