<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type AdminAuditRecord } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const records = ref<AdminAuditRecord[]>([])
const loading = ref(true)
const error = ref('')
const doorAuditUnavailable = ref(false)
const doorAuditEnabled = import.meta.env.VITE_ACCESS_SERVICE_ENABLED === 'true'
const auditScope = ref<'all' | 'merchants'>('all')
const search = ref('')
const onlyAttention = ref(false)
const selected = ref<AdminAuditRecord>()
const date = new Intl.DateTimeFormat('zh-CN', {
  month: '2-digit', day: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
  second: '2-digit', hourCycle: 'h23', timeZone: 'Asia/Shanghai',
})

function resultTone(outcome: string): string {
  if (/FAIL|ERROR|DENIED|DECLINED|REJECT|TIMEOUT|失败|拒绝|超时/i.test(outcome)) return 'danger'
  if (/PENDING|DIFFERENCE|MANUAL_REVIEW|待处理|待复核|差异/i.test(outcome)) return 'pending'
  return 'neutral'
}

const filteredRecords = computed(() => {
  const query = search.value.trim().toLowerCase()
  return records.value.filter((record) => (
    (!onlyAttention.value || resultTone(record.outcome) !== 'neutral')
    && (!query || [record.actor, record.action, record.operationId, record.entityId, record.traceId]
      .some((value) => value?.toLowerCase().includes(query)))
  ))
})

function formatTime(value: string): string {
  const parsed = new Date(value)
  return Number.isNaN(parsed.getTime()) ? value : date.format(parsed)
}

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
      .sort((left, right) => Date.parse(right.occurredAt) - Date.parse(left.occurredAt))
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
    <PageHeading eyebrow="合规与追溯" title="操作记录" description="查询账户、支付、清算与门禁审计。按发生时间倒序，时间为 UTC+8。">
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
      <div class="filter-row">
        <div class="search-field">
          <input v-model="search" type="search" data-portal-search aria-label="搜索审计记录" aria-keyshortcuts="/" placeholder="操作人、编号或追踪 ID" />
          <kbd class="audit-key" aria-hidden="true">/</kbd>
        </div>
        <label class="audit-filter"><input v-model="onlyAttention" type="checkbox" /> 仅异常与待处理</label>
      </div>
      <div class="table-scroll" tabindex="0" role="region" aria-label="操作记录表格">
        <table class="data-table">
          <thead><tr><th scope="col">发生时间</th><th scope="col">操作人</th><th scope="col">操作 / 编号</th><th scope="col">业务对象</th><th scope="col">结果</th><th scope="col">详情</th></tr></thead>
          <tbody>
            <tr v-for="record in filteredRecords" :key="record.auditId">
              <td class="muted table-date">{{ formatTime(record.occurredAt) }}</td>
              <td class="file-reference">{{ record.actor }}</td>
              <td>{{ record.action }}<small v-if="record.operationId" class="cell-subtext file-reference">{{ record.operationId }}</small></td>
              <td>{{ record.entityType }}<small class="cell-subtext file-reference">{{ record.entityId }}</small></td>
              <td><span :class="['portal-status', 'portal-status--' + resultTone(record.outcome)]">{{ record.outcome }}</span></td>
              <td><button class="button button--quiet" type="button" @click="selected = record">查看详情</button></td>
            </tr>
            <tr v-if="!filteredRecords.length"><td colspan="6" class="empty-state">{{ records.length ? '没有符合筛选条件的记录。' : '暂无操作记录。' }}</td></tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer">
        <span>显示 {{ filteredRecords.length }} / {{ records.length }} 条</span>
        <span class="muted">在当前载入的审计记录中筛选</span>
      </div>
    </section>
    <PortalDialog v-if="selected" title="审计记录详情" @close="selected = undefined">
      <dl class="audit-facts">
        <div><dt>编号</dt><dd class="file-reference">{{ selected.auditId }}</dd></div>
        <div><dt>操作原因</dt><dd>{{ selected.reason || '未记录' }}</dd></div>
        <div v-if="selected.traceId"><dt>追踪 ID</dt><dd class="file-reference">{{ selected.traceId }}</dd></div>
        <div v-if="selected.integrityHash"><dt>审计哈希</dt><dd class="file-reference">{{ selected.integrityHash }}</dd></div>
      </dl>
      <pre v-if="selected.details" class="audit-payload">{{ selected.details }}</pre>
    </PortalDialog>
  </template>
</template>

<style scoped>
.audit-filter { display: inline-flex; align-items: center; gap: 6px; }
.audit-key { color: var(--muted); border: 1px solid var(--line); padding-inline: 4px; font-size: 11px; }
.audit-facts { margin: 0; }
.audit-facts > div { display: grid; grid-template-columns: 6em 1fr; gap: 8px; padding-block: 7px; border-bottom: 1px solid var(--line); }
.audit-facts dt { color: var(--muted); }
.audit-facts dd { margin: 0; overflow-wrap: anywhere; }
.audit-payload { max-height: 30vh; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; padding: 10px; background: var(--portal-rail); }
</style>
