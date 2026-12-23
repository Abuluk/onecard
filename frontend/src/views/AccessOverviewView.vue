<script setup lang="ts">
import { ArrowRight, DoorOpen, RefreshCw } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type AccessOverview, type AccessSecurityAuditEvent, type DeviceConnection, type DeviceManagement, type DoorAsset } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const overview = ref<AccessOverview>()
const doors = ref<DoorAsset[]>([])
type DeviceListItem = DeviceManagement & Pick<DeviceConnection, 'connectionStatus' | 'lastHeartbeatAt'>

const devices = ref<DeviceListItem[]>([])
const events = ref<AccessSecurityAuditEvent[]>([])
const loading = ref(false)
const error = ref('')
const deviceTotal = ref(0)

const onlineDevices = computed(() => devices.value.filter((device) => device.connectionStatus === 'ONLINE').length)
const deniedEvents = computed(() => overview.value?.deniedEvents ?? 0)

onMounted(() => { void loadOverview() })

async function loadOverview(): Promise<void> {
  loading.value = true
  error.value = ''
  const to = new Date()
  const from = new Date(to.getTime() - 24 * 60 * 60 * 1000)
  try {
    const [summary, doorPage, devicePage, auditPage] = await Promise.all([
      portalApi.getAccessOverview(tenantId, from.toISOString(), to.toISOString()),
      portalApi.getDoorAssetPage(tenantId, 0, 6),
      portalApi.getDevicePage(tenantId, 0, 6),
      portalApi.getAccessAudit(tenantId, undefined, from.toISOString(), to.toISOString(), 0, 8),
    ])
    overview.value = summary
    doors.value = doorPage.items
    deviceTotal.value = devicePage.totalElements
    devices.value = await Promise.all(devicePage.items.map(async (device) => {
      const connection = await portalApi.getDeviceConnection(tenantId, device.terminalId)
      return { ...device, connectionStatus: connection.connectionStatus, lastHeartbeatAt: connection.lastHeartbeatAt }
    }))
    events.value = auditPage.events
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁概况加载失败。'
  } finally {
    loading.value = false
  }
}

function statusLabel(status: string): string {
  if (status === 'DRAFT') return '草稿'
  if (status === 'APPROVED') return '已批准'
  if (status === 'RETIRED') return '已退役'
  if (status === 'ACTIVE') return '启用中'
  if (status === 'SUSPENDED') return '已暂停'
  if (status === 'REGISTERED') return '已登记'
  if (status === 'ONLINE') return '在线'
  if (status === 'OFFLINE') return '离线'
  return status
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(value))
}

function isAccepted(outcome: string): boolean {
  return ['ACCEPTED', 'ALLOWED', 'GRANTED', 'SUCCESS'].includes(outcome)
}
</script>

<template>
  <div class="access-page access-overview-page">
    <PageHeading eyebrow="门禁管理 / 运行概况" title="门禁总览" description="查看近 24 小时通行记录、门点资产和设备连接状态。">
      <button class="button button--secondary" type="button" :disabled="loading" @click="loadOverview"><RefreshCw :size="15" />刷新数据</button>
    </PageHeading>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>

    <dl class="access-overview-summary" aria-label="门禁运行摘要">
      <div><dt>放行事件</dt><dd>{{ overview?.acceptedEvents ?? '—' }}</dd><small>近 24 小时</small></div>
      <div><dt>拒绝事件</dt><dd>{{ deniedEvents }}</dd><small>近 24 小时</small></div>
      <div><dt>门点资产</dt><dd>{{ overview?.activeDoors ?? '—' }}<span> / {{ overview?.totalDoors ?? '—' }}</span></dd><small>当前有效 / 全部</small></div>
      <div><dt>在线设备</dt><dd>{{ onlineDevices }}<span> / {{ deviceTotal || '—' }}</span></dd><small>按最近连接状态统计</small></div>
    </dl>

    <section class="access-overview-resources">
      <article class="panel access-overview-section">
        <header class="access-section-heading"><div><span class="eyebrow">门禁资产</span><h2>门点</h2></div><RouterLink class="text-link" to="/access/doors">管理门点<ArrowRight :size="15" /></RouterLink></header>
        <div class="access-resource-list">
          <RouterLink v-for="door in doors" :key="door.doorId" class="access-resource-row" to="/access/doors">
            <span class="access-resource-icon"><DoorOpen :size="17" /></span>
            <span class="access-resource-copy"><strong>{{ door.doorId }}</strong><small>{{ door.securityZone }} · {{ door.doorType }}</small></span>
            <span class="access-state" :class="`access-state--${door.status.toLowerCase()}`">{{ statusLabel(door.status) }}</span>
            <ArrowRight class="access-resource-arrow" :size="15" />
          </RouterLink>
          <p v-if="!loading && !doors.length" class="access-empty">当前租户没有门点资产。</p>
        </div>
        <RouterLink class="access-section-footer" to="/access/groups">配置门组授权<ArrowRight :size="15" /></RouterLink>
      </article>

      <article class="panel access-overview-section">
        <header class="access-section-heading"><div><span class="eyebrow">终端连接</span><h2>设备</h2></div><RouterLink class="text-link" to="/access/devices">管理设备<ArrowRight :size="15" /></RouterLink></header>
        <div class="access-resource-list">
          <RouterLink v-for="device in devices" :key="device.terminalId" class="access-resource-row" to="/access/devices">
            <span class="access-resource-icon"><span class="access-connection-mark" :class="`access-connection-mark--${device.connectionStatus.toLowerCase()}`" /></span>
            <span class="access-resource-copy"><strong>{{ device.terminalId }}</strong><small>{{ device.deviceType }} · {{ device.protocol }}</small></span>
            <span class="access-state" :class="`access-state--${device.connectionStatus.toLowerCase()}`">{{ statusLabel(device.connectionStatus) }}</span>
            <ArrowRight class="access-resource-arrow" :size="15" />
          </RouterLink>
          <p v-if="!loading && !devices.length" class="access-empty">当前租户没有登记设备。</p>
        </div>
        <RouterLink class="access-section-footer" to="/access/devices">查看设备登记与心跳<ArrowRight :size="15" /></RouterLink>
      </article>
    </section>

    <section class="panel access-audit-section">
      <header class="access-section-heading"><div><span class="eyebrow">安全审计 / 最近 24 小时</span><h2>最近通行事件</h2></div><RouterLink class="text-link" to="/access/events">查看全部记录<ArrowRight :size="15" /></RouterLink></header>
      <div class="access-table-scroll"><table class="access-table"><thead><tr><th>时间</th><th>人员 / 凭证</th><th>门点</th><th>结果</th><th>原因</th></tr></thead><tbody>
        <tr v-for="event in events" :key="event.eventId"><td class="access-mono">{{ formatDate(event.occurredAt) }}</td><td><strong>{{ event.subjectRef || '系统事件' }}</strong><small>{{ event.credentialRef || event.sourceId }}</small></td><td>{{ event.doorId || event.scopeRef || '—' }}</td><td><span class="access-state" :class="isAccepted(event.outcome) ? 'access-state--accepted' : 'access-state--denied'">{{ isAccepted(event.outcome) ? '放行' : '拒绝' }}</span></td><td>{{ event.reasonCode || '—' }}</td></tr>
        <tr v-if="!loading && !events.length"><td colspan="5" class="access-table__empty">当前时间范围内没有通行事件。</td></tr>
      </tbody></table></div>
    </section>
  </div>
</template>
