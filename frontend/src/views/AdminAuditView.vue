<script setup lang="ts">
import { onMounted, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type AdminAuditRecord } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const records = ref<AdminAuditRecord[]>([])
const loading = ref(true)
const error = ref('')
const doorAuditUnavailable = ref(false)
const doorAuditEnabled = import.meta.env.VITE_ACCESS_SERVICE_ENABLED === 'true'
const auditScope = ref<'all' | 'merchants'>('all')
const demoRecords = [
  { time: '2026-12-21 12:18:42', actor: '陈雨桐', action: '发放餐券', entity: '冬至午餐券 · 陈雨桐', reason: '学生福利活动', outcome: '成功' },
  { time: '2026-12-21 11:46:09', actor: '运营管理员', action: '核对退款', entity: '充值退款 · RF-20261221-018', reason: '重复扣款复核', outcome: '已核对' },
  { time: '2026-12-21 10:32:17', actor: '门禁管理员', action: '调整门组授权', entity: '一号教学楼 · 周老师', reason: '教师教学时段授权', outcome: '成功' },
  { time: '2026-12-21 09:14:53', actor: '运营管理员', action: '暂停卡片', entity: '校园卡 ···· 2086', reason: '用户申请临时挂失', outcome: '成功' },
]

onMounted(() => {
  if (!session.isDemo) void loadAudit()
})

async function loadAudit(): Promise<void> {
  loading.value = true
  error.value = ''
  doorAuditUnavailable.value = false
  try {
    const merchantScope = auditScope.value === 'merchants'
    const [accountRecords, paymentRecords, clearingAudit] = await Promise.all([
      merchantScope ? [] : portalApi.getAccountAudit().then(({ items }) => items),
      merchantScope ? [] : portalApi.getPaymentAudit().then(({ items }) => items),
      merchantScope ? portalApi.getClearingMerchantAudit() : portalApi.getClearingAudit(),
    ])
    let doorRecords: AdminAuditRecord[] = []
    if (!merchantScope && doorAuditEnabled) {
      try {
        const doorAudit = await portalApi.getDoorPolicyAudit(import.meta.env.VITE_ACCESS_TENANT_ID || 'default')
        doorRecords = doorAudit.items.map((event) => ({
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
      } catch {
        doorAuditUnavailable.value = true
      }
    }
    const clearingRecords: AdminAuditRecord[] = clearingAudit.items.map((event) => ({
      auditId: event.auditId,
      operationId: event.operationId,
      actor: event.actorSubject,
      action: event.action,
      entityType: event.entityType,
      entityId: event.entityId,
      reason: event.reason,
      outcome: event.outcome,
      traceId: null,
      occurredAt: event.occurredAt,
      details: event.approverSubject
        ? `审批人 ${event.approverSubject}：${event.approverComment ?? ''}`
        : null,
    }))
    records.value = [...accountRecords, ...paymentRecords, ...doorRecords, ...clearingRecords]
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
    <section class="panel table-panel">
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>发生时间</th><th>操作人</th><th>操作</th><th>业务对象</th><th>操作原因</th><th>结果</th></tr></thead>
          <tbody>
            <tr v-for="record in demoRecords" :key="record.time + record.action">
              <td class="muted">{{ record.time }}</td>
              <td>{{ record.actor }}</td>
              <td>{{ record.action }}</td>
              <td>{{ record.entity }}</td>
              <td class="muted">{{ record.reason }}</td>
              <td><span class="type-pill">{{ record.outcome }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer"><span>共 {{ demoRecords.length }} 条记录 · 模拟数据</span><span class="muted">按发生时间倒序</span></div>
    </section>
  </template>
  <template v-else>
    <PageHeading eyebrow="合规与追溯" title="操作记录" description="查询账户、支付、清算、差异双人复核和门禁策略操作记录。">
      <select v-model="auditScope" class="real-select" aria-label="审计范围" :disabled="loading" @change="loadAudit">
        <option value="all">全部操作记录</option>
        <option value="merchants">商户与清算审计</option>
      </select>
      <button class="button button--quiet" type="button" :disabled="loading" @click="loadAudit">刷新</button>
    </PageHeading>
    <section v-if="loading" class="panel loading-state">正在读取操作记录…</section>
    <section v-else-if="error" class="panel error-state" role="alert">{{ error }}</section>
    <section v-else class="panel table-panel">
      <p v-if="auditScope === 'all' && doorAuditUnavailable" class="muted">门禁审计服务当前未连接，已显示账户、支付与清算记录。</p>
      <p v-else-if="auditScope === 'all' && !doorAuditEnabled" class="muted">门禁审计尚未启用，当前显示账户、支付与清算记录。</p>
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
      <div class="table-footer"><span>当前载入 {{ records.length }} 条记录</span><span class="muted">{{ auditScope === 'merchants' ? '最近 100 条商户与清算审计记录' : '账户、支付和清算服务各读取最近 100 条，门禁记录按服务可用性载入' }}</span></div>
    </section>
  </template>
</template>
