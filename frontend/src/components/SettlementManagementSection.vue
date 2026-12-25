<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { portalApi, type ReconciliationReportBatch } from '@/api/portal'

interface DemoSettlement {
  id: string
  unit: string
  business: string
  transactions: number
  amount: string
  difference: string
  status: string
}

const props = defineProps<{ demo?: boolean }>()
const emit = defineEmits<{ statusChange: [message: string] }>()
const settlements = ref<DemoSettlement[]>([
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
const batches = ref<ReconciliationReportBatch[]>([])
const loading = ref(false)
const error = ref('')
const hasMore = ref(false)
const registeredAtCutoff = ref<string>()
const nextCreatedAt = ref<string>()
const nextImportId = ref<string>()

const batchDifferenceCount = computed(() =>
  batches.value.reduce((total, item) => total + item.billDifferenceCount + item.sourceDifferenceCount, 0),
)

onMounted(() => {
  if (!props.demo) void loadNextPage()
})

function reconcile(batchId: string): void {
  const batch = settlements.value.find((item) => item.id === batchId)
  if (!batch) return
  settlements.value = settlements.value.map((item) =>
    item.id === batchId ? { ...item, difference: '¥ 0.00', status: '已核对' } : item,
  )
  emit('statusChange', `${batch.unit} · ${batch.business}的演示对账已核对。`)
}

async function loadNextPage(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const page = await portalApi.getAdminReconciliationBatches({
      limit: 100,
      registeredAtCutoff: registeredAtCutoff.value,
      afterCreatedAt: nextCreatedAt.value,
      afterImportId: nextImportId.value,
    })
    batches.value = [...batches.value, ...page.items]
    registeredAtCutoff.value = page.registeredAtCutoff
    nextCreatedAt.value = page.nextCreatedAt ?? undefined
    nextImportId.value = page.nextImportId ?? undefined
    hasMore.value = page.hasMore
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '清算对账批次加载失败。'
  } finally {
    loading.value = false
  }
}

function statusLabel(status: string): string {
  if (status === 'MATCHED') return '已核对'
  if (status === 'MANUAL_REVIEW') return '差异待复核'
  if (status === 'REGISTERED') return '待处理'
  return status
}

function exportReport(): void {
  const rows = [
    ['批次编号', '渠道', '业务日期', '来源流水', '已匹配', '渠道差异', '来源差异', '状态'],
    ...batches.value.map((item) => [
      item.batchId,
      item.channelId,
      item.businessDay,
      String(item.sourceRowCount),
      String(item.matchedCount),
      String(item.billDifferenceCount),
      String(item.sourceDifferenceCount),
      statusLabel(item.status),
    ]),
  ]
  const csv = rows
    .map((row) => row.map((value) => `"${value.replaceAll('"', '""')}"`).join(','))
    .join('\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = '清算对账批次.csv'
  anchor.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <template v-if="props.demo">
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
              <th>批次编号</th><th>业务单元</th><th>业务类型</th><th>流水笔数</th><th>结算金额</th>
              <th>账面差异</th><th>状态</th><th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in settlements" :key="row.id">
              <td><strong>{{ row.id }}</strong></td>
              <td>{{ row.unit }}</td>
              <td>{{ row.business }}</td>
              <td>{{ row.transactions.toLocaleString() }}</td>
              <td>{{ row.amount }}</td>
              <td>{{ row.difference }}</td>
              <td>
                <span
                  class="voucher-status"
                  :class="row.status === '已核对' ? 'voucher-status--active' : 'voucher-status--pending'"
                  >{{ row.status }}</span
                >
              </td>
              <td>
                <button v-if="row.status !== '已核对'" class="table-action" type="button" @click="reconcile(row.id)">
                  模拟复核
                </button><span v-else class="muted">完成</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="voucher-inline-hint">中心单元与业务单元分批核对。样例复核不会触发资金操作。</p>
    </section>
  </template>

  <template v-else>
    <section class="operations-summary">
      <article class="panel"><span>已载入对账批次</span><strong>{{ batches.length }}</strong><small>按批次登记时间倒序</small></article>
      <article class="panel"><span>待复核差异</span><strong>{{ batchDifferenceCount }}</strong><small>账单与平台来源差异合计</small></article>
      <article class="panel"><span>数据范围</span><strong>清算服务</strong><small>账单、流水匹配与差异统计</small></article>
    </section>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <section class="panel operations-table-panel">
      <div class="section-title">
        <div>
          <span class="eyebrow">清算服务对账数据</span>
          <h2>结算对账批次</h2>
        </div>
        <button class="button button--secondary" type="button" :disabled="!batches.length" @click="exportReport">
          导出已载入批次
        </button>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr>
              <th>批次编号</th><th>渠道</th><th>业务日期</th><th>来源流水</th><th>已匹配</th>
              <th>差异笔数</th><th>状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in batches" :key="row.importId">
              <td><strong>{{ row.batchId }}</strong></td>
              <td>{{ row.channelId }}</td>
              <td>{{ row.businessDay }}</td>
              <td>{{ row.sourceRowCount.toLocaleString() }}</td>
              <td>{{ row.matchedCount.toLocaleString() }}</td>
              <td>{{ (row.billDifferenceCount + row.sourceDifferenceCount).toLocaleString() }}</td>
              <td>
                <span
                  class="voucher-status"
                  :class="row.status === 'MATCHED' ? 'voucher-status--active' : 'voucher-status--pending'"
                  >{{ statusLabel(row.status) }}</span
                >
              </td>
            </tr>
            <tr v-if="!loading && !batches.length">
              <td colspan="7" class="empty-state">暂无清算对账批次。</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer">
        <span>{{ loading ? '正在加载对账数据…' : '清算服务登记的账单与平台流水核对结果。' }}</span>
        <button v-if="hasMore" class="table-action" type="button" :disabled="loading" @click="loadNextPage">
          {{ loading ? '正在加载' : '加载更多' }}
        </button>
      </div>
    </section>
  </template>
</template>
