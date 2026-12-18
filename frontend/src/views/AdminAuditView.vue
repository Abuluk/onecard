<script setup lang="ts">
import { ClipboardList } from '@lucide/vue'
import { onMounted, ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type AdminAuditRecord } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const records = ref<AdminAuditRecord[]>([])
const loading = ref(true)
const error = ref('')

onMounted(() => {
  if (!session.isDemo) void loadAudit()
})

async function loadAudit(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [accountAudit, paymentAudit] = await Promise.all([
      portalApi.getAccountAudit(),
      portalApi.getPaymentAudit(),
    ])
    const doorAudit = await portalApi.getDoorPolicyAudit(import.meta.env.VITE_ACCESS_TENANT_ID || 'default')
    const doorRecords: AdminAuditRecord[] = doorAudit.items.map((event) => ({
      auditId: event.eventId,
      operationId: `序号 ${event.eventSequence} · 策略版本 ${event.policyVersion}`,
      actor: event.actorId,
      action: event.eventType,
      entityType: '门禁策略',
      entityId: `${event.tenantId}/${event.doorType}/${event.securityZone}`,
      reason: null,
      outcome: '已记录',
      traceId: null,
      occurredAt: event.occurredAt,
      details: event.eventPayload,
      integrityHash: event.eventHash,
    }))
    records.value = [...accountAudit.items, ...paymentAudit.items, ...doorRecords]
      .sort((left, right) => right.occurredAt.localeCompare(left.occurredAt))
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '操作记录读取失败。'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="合规与追溯" title="操作记录" description="按操作人、业务对象和时间范围追溯管理行为。" />
    <ApiPendingState><template #icon><ClipboardList :size="23" /></template></ApiPendingState>
  </template>
  <template v-else>
    <PageHeading eyebrow="合规与追溯" title="操作记录" description="查询账户、支付和门禁策略操作及门禁审计哈希链记录。">
      <button class="button button--quiet" type="button" :disabled="loading" @click="loadAudit">刷新</button>
    </PageHeading>
    <section v-if="loading" class="panel loading-state">正在读取操作记录…</section>
    <section v-else-if="error" class="panel error-state" role="alert">{{ error }}</section>
    <section v-else class="panel table-panel">
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>发生时间</th><th>操作人</th><th>操作</th><th>业务对象</th><th>操作原因 / 载荷</th><th>结果</th><th>审计哈希</th><th>追踪 ID</th></tr></thead>
          <tbody>
            <tr v-for="record in records" :key="record.auditId">
              <td class="muted">{{ record.occurredAt }}</td>
              <td>{{ record.actor }}</td>
              <td>{{ record.action }}<small v-if="record.operationId" class="cell-subtext">{{ record.operationId }}</small></td>
              <td>{{ record.entityType }}<small class="cell-subtext">{{ record.entityId }}</small></td>
              <td class="muted">{{ record.reason || '—' }}<details v-if="record.details" class="audit-details"><summary>查看载荷</summary><pre>{{ record.details }}</pre></details></td>
              <td><span class="type-pill">{{ record.outcome }}</span></td>
              <td class="muted">{{ record.integrityHash || '—' }}</td>
              <td class="muted">{{ record.traceId || '—' }}</td>
            </tr>
            <tr v-if="!records.length"><td colspan="8" class="empty-state">暂无操作记录。</td></tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer"><span>当前载入 {{ records.length }} 条记录</span><span class="muted">账户、支付和门禁服务各读取最近 100 条</span></div>
    </section>
  </template>
</template>
