<script setup lang="ts">
import { ArrowDownLeft, ArrowUpRight, Download, Search } from '@lucide/vue'
import { onMounted, ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import AccountActivityNav from '@/components/AccountActivityNav.vue'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { useSessionStore } from '@/stores/session'
import { portalApi, type TransactionPage, type TransactionRecord } from '@/api/portal'

const session = useSessionStore()
const pageSize = 6
const requestedPage = ref(0)
const pageData = ref<TransactionPage>()
const loading = ref(true)
const error = ref('')
const selected = ref<TransactionRecord>()
const searchText = ref('')
const selectedType = ref('全部类型')
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai' })
const sourceNames: Record<string, string> = {
  DEVICE_CONSUMPTION: '终端消费',
  VOUCHER_REDEMPTION: '餐券消费',
}

onMounted(() => {
  if (!session.isDemo) void loadPage(0)
})

async function loadPage(page: number): Promise<void> {
  requestedPage.value = page
  loading.value = true
  error.value = ''
  try {
    pageData.value = await portalApi.getTransactions(page, pageSize)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '消费记录读取失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}

const totalPages = (data: TransactionPage) => Math.max(1, Math.ceil(data.totalElements / data.size))

const rows = [
  { date: '2026-12-17 12:06:32', merchant: '东区一食堂 · 一楼', type: '消费', card: '校园卡 ···· 2086', amount: '−18.50', balance: '286.50' },
  { date: '2026-12-17 09:42:08', merchant: '校园便利店', type: '消费', card: '校园卡 ···· 2086', amount: '−6.80', balance: '305.00' },
  { date: '2026-12-15 18:20:44', merchant: '校园卡充值', type: '充值', card: '微信支付', amount: '+200.00', balance: '311.80' },
  { date: '2026-12-15 12:15:09', merchant: '图书馆咖啡吧', type: '消费', card: '校园卡 ···· 2086', amount: '−16.00', balance: '111.80' },
  { date: '2026-12-14 20:11:51', merchant: '南区食堂 · 二楼', type: '消费', card: '校园卡 ···· 2086', amount: '−12.50', balance: '127.80' },
]
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户明细" title="消费记录" description="按时间查看校园卡消费、充值和退款流水。">
      <button class="button button--secondary" type="button"><Download :size="16" /> 导出记录</button>
    </PageHeading>

    <section class="summary-strip panel">
      <div><span>本月消费</span><strong>¥ 482.30</strong></div>
      <div><span>本月充值</span><strong>¥ 500.00</strong></div>
      <div><span>记录笔数</span><strong>26 <small>笔</small></strong></div>
      <div class="summary-strip__hint">账单按交易完成时间展示</div>
    </section>

    <section class="panel table-panel">
      <div class="filter-row">
        <div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索商户" placeholder="搜索商户或交易摘要" /></div>
        <select v-model="selectedType" aria-label="交易类型"><option>全部类型</option><option>消费</option><option>充值</option><option>退款</option></select>
        <button class="button button--quiet" type="button">近 30 天 <span class="chevron-down">⌄</span></button>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>交易时间</th><th>商户 / 摘要</th><th>类型</th><th>支付方式</th><th class="align-right">金额</th><th class="align-right">交易后余额</th></tr></thead>
          <tbody>
            <tr v-for="row in rows.filter((item) => (selectedType === '全部类型' || item.type === selectedType) && item.merchant.includes(searchText))" :key="row.date">
              <td class="muted table-date">{{ row.date }}</td>
              <td><div class="merchant-cell"><span class="merchant-cell__icon" :class="row.type === '充值' ? 'merchant-cell__icon--credit' : ''"><component :is="row.type === '充值' ? ArrowDownLeft : ArrowUpRight" :size="15" /></span><strong>{{ row.merchant }}</strong></div></td>
              <td><span class="type-pill" :class="row.type === '充值' ? 'type-pill--credit' : ''">{{ row.type }}</span></td>
              <td class="muted">{{ row.card }}</td>
              <td class="align-right amount-cell" :class="row.amount.startsWith('+') ? 'amount-positive' : ''">{{ row.amount }}</td>
              <td class="align-right muted">¥ {{ row.balance }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer"><span>共 26 条记录 · 当前展示 5 条样例</span><div class="pagination"><button disabled>上一页</button><button class="pagination__active">1</button><button>2</button><button>3</button><button>下一页</button></div></div>
    </section>
  </template>
  <template v-else>
    <PageHeading eyebrow="账户明细" title="消费记录" description="按时间查看校园卡已完成的消费记录。" />
    <AccountActivityNav />
    <section v-if="loading" class="panel loading-state">正在读取消费记录…</section>
    <section v-else-if="error" class="panel error-state">{{ error }} <button class="button button--quiet" type="button" @click="loadPage(requestedPage)">重试</button></section>
    <section v-else-if="pageData" class="panel table-panel">
      <div v-if="pageData.items.length" class="table-scroll">
        <table class="data-table">
          <thead><tr><th>交易时间</th><th>来源</th><th class="align-right">实扣金额</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in pageData.items" :key="row.operationId">
              <td class="muted table-date">{{ date.format(new Date(row.occurredAt)) }}</td>
              <td>{{ sourceNames[row.sourceType] ?? row.sourceType }}</td>
              <td class="align-right amount-cell">{{ row.currency === 'CNY' ? '¥' : row.currency }} {{ row.amount }}</td>
              <td><button class="button button--quiet" type="button" @click="selected = row">查看详情</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty-state">暂无消费记录。</p>
      <div class="table-footer"><span>共 {{ pageData.totalElements }} 条记录</span><div class="pagination"><button type="button" :disabled="pageData.page === 0" @click="loadPage(pageData.page - 1)">上一页</button><span class="muted">第 {{ pageData.page + 1 }} / {{ totalPages(pageData) }} 页</span><button type="button" :disabled="pageData.page + 1 >= totalPages(pageData)" @click="loadPage(pageData.page + 1)">下一页</button></div></div>
    </section>
    <ApiPendingState v-else />
    <PortalDialog v-if="selected" title="消费详情" @close="selected = undefined">
      <dl class="service-metrics">
        <div><dt>实扣金额</dt><dd>{{ selected.currency === 'CNY' ? '¥' : selected.currency }} {{ selected.amount }}</dd></div>
        <div><dt>消费来源</dt><dd>{{ sourceNames[selected.sourceType] ?? selected.sourceType }}</dd></div>
      </dl>
      <p class="muted">交易时间 {{ date.format(new Date(selected.occurredAt)) }}</p>
      <p class="muted transaction-identifier">流水编号 <span class="file-reference">{{ selected.operationId }}</span></p>
    </PortalDialog>
  </template>
</template>

<style scoped>
.transaction-identifier { overflow-wrap: anywhere; }
</style>
