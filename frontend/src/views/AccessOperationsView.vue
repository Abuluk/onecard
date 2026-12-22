<script setup lang="ts">
import { ArrowDownToLine, Search } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'

import { portalApi, type AccessSecurityAuditEvent } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const events = ref<AccessSecurityAuditEvent[]>([])
const page = ref(0)
const total = ref(0)
const pageSize = 100
const search = ref('')
const resultFilter = ref('all')
const loading = ref(false)
const error = ref('')

const filteredEvents = computed(() => events.value.filter((event) => {
  const text = `${event.subjectRef ?? ''} ${event.credentialRef ?? ''} ${event.doorId ?? ''} ${event.reasonCode ?? ''}`.toLowerCase()
  const matchesSearch = text.includes(search.value.trim().toLowerCase())
  const accepted = ['ACCEPTED', 'ALLOWED', 'GRANTED', 'SUCCESS'].includes(event.outcome)
  return matchesSearch && (resultFilter.value === 'all' || (resultFilter.value === 'accepted' ? accepted : !accepted))
}))

onMounted(() => { void loadEvents() })

async function loadEvents(): Promise<void> {
  loading.value = true
  error.value = ''
  const to = new Date()
  const from = new Date(to.getTime() - 7 * 24 * 60 * 60 * 1000)
  try {
    const result = await portalApi.getAccessAudit(tenantId, undefined, from.toISOString(), to.toISOString(), page.value, pageSize)
    events.value = result.events
    total.value = result.total
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '通行记录加载失败。'
  } finally {
    loading.value = false
  }
}

function exportEvents(): void {
  const rows = [['时间', '人员', '凭证', '门点', '事件类型', '结果', '原因'], ...filteredEvents.value.map((event) => [
    new Date(event.occurredAt).toLocaleString('zh-CN', { hour12: false }), event.subjectRef || '', event.credentialRef || '', event.doorId || event.scopeRef || '', event.eventType, event.outcome, event.reasonCode || '',
  ])]
  const csv = rows.map((row) => row.map((value) => `"${value.replaceAll('"', '""')}"`).join(',')).join('\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = '门禁通行记录.csv'
  anchor.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <PageHeading eyebrow="门禁管理 / 事件查询" title="通行记录" description="按人员、门点和判定结果查询门禁事件。">
    <button class="button button--secondary" type="button" @click="exportEvents"><ArrowDownToLine :size="16" /> 导出当前结果</button>
    <button class="button button--quiet" type="button" :disabled="loading" @click="loadEvents">刷新</button>
  </PageHeading>
  <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
  <section class="access-toolbar panel access-event-toolbar"><label class="search-field"><Search :size="16" /><input v-model="search" aria-label="搜索通行记录" placeholder="搜索人员、凭证、门点或原因" /></label><label class="access-filter-label"><span>通行结果</span><select v-model="resultFilter"><option value="all">全部结果</option><option value="accepted">允许通行</option><option value="denied">拒绝通行</option></select></label><span class="access-toolbar-count">{{ filteredEvents.length }} 条记录</span></section>
  <section class="panel table-panel access-management-table"><div class="table-scroll"><table class="data-table"><thead><tr><th>发生时间</th><th>人员 / 凭证</th><th>门点</th><th>事件类型</th><th>判定结果</th><th>判定说明</th></tr></thead><tbody><tr v-for="event in filteredEvents" :key="event.eventId"><td class="access-event-time">{{ new Date(event.occurredAt).toLocaleString('zh-CN', { hour12: false }) }}</td><td><strong>{{ event.subjectRef || '系统事件' }}</strong><small class="cell-subtext">{{ event.credentialRef || event.sourceId }}</small></td><td>{{ event.doorId || event.scopeRef || '—' }}</td><td>{{ event.eventType }}</td><td><span class="access-result" :class="['ACCEPTED', 'ALLOWED', 'GRANTED', 'SUCCESS'].includes(event.outcome) ? 'access-result--ok' : 'access-result--warning'"><i />{{ event.outcome }}</span></td><td>{{ event.reasonCode || '—' }}</td></tr><tr v-if="!loading && !filteredEvents.length"><td colspan="6" class="empty-state">暂无门禁审计记录。</td></tr></tbody></table></div><div class="table-footer"><span>{{ loading ? '正在加载…' : `共 ${total} 条 · 第 ${page + 1} 页` }}</span><div class="pagination"><button type="button" :disabled="page <= 0" @click="page--; loadEvents()">上一页</button><button type="button" :disabled="(page + 1) * pageSize >= total" @click="page++; loadEvents()">下一页</button></div></div></section>
</template>
