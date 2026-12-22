<script setup lang="ts">
import { ArrowRight, CircleAlert, DoorOpen, Radio, ShieldCheck, UsersRound } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type AccessOverview, type AccessSecurityAuditEvent, type DeviceManagement, type DoorAsset } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const overview = ref<AccessOverview>()
const doors = ref<DoorAsset[]>([])
const devices = ref<DeviceManagement[]>([])
const events = ref<AccessSecurityAuditEvent[]>([])
const loading = ref(false)
const error = ref('')

const onlineDevices = computed(() => devices.value.filter((device) => device.status === 'ACTIVE').length)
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
      portalApi.getDoorAssetPage(tenantId, 0, 8),
      portalApi.getDevicePage(tenantId, 0, 100),
      portalApi.getAccessAudit(tenantId, undefined, from.toISOString(), to.toISOString(), 0, 8),
    ])
    overview.value = summary
    doors.value = doorPage.items
    const additionalDevicePages = Math.ceil(devicePage.totalElements / 100) - 1
    const remainingDevices = additionalDevicePages > 0
      ? await Promise.all(Array.from({ length: additionalDevicePages }, (_, index) =>
        portalApi.getDevicePage(tenantId, index + 1, 100),
      ))
      : []
    devices.value = [...devicePage.items, ...remainingDevices.flatMap((result) => result.items)]
    events.value = auditPage.events
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁概况加载失败。'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <PageHeading eyebrow="门禁管理 / 今日概况" title="校园通行" description="查看门点、设备和通行审计的实时数据。">
    <button class="button button--secondary" type="button" :disabled="loading" @click="loadOverview">刷新概况</button>
  </PageHeading>
  <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
  <section class="access-stat-grid" aria-label="通行数据摘要">
    <article class="access-stat access-stat--primary"><span class="access-stat__label"><UsersRound :size="16" /> 放行事件</span><strong>{{ overview?.acceptedEvents ?? '—' }}</strong><small>近 24 小时</small></article>
    <article class="access-stat"><span class="access-stat__label"><CircleAlert :size="16" /> 拒绝事件</span><strong>{{ deniedEvents }}</strong><small>需要关注的异常判定</small></article>
    <article class="access-stat"><span class="access-stat__label"><Radio :size="16" /> 在线设备</span><strong>{{ onlineDevices }} / {{ devices.length || '—' }}</strong><small>设备注册目录</small></article>
    <article class="access-stat"><span class="access-stat__label"><DoorOpen :size="16" /> 门点资产</span><strong>{{ overview?.totalDoors ?? '—' }}</strong><small>有效 {{ overview?.activeDoors ?? '—' }} 个</small></article>
  </section>
  <section class="access-overview-grid">
    <article class="panel access-area-panel">
      <div class="section-title"><div><span class="eyebrow">门点资产</span><h2>最近登记的门点</h2></div><RouterLink class="text-link" to="/access/doors">全部门点 <ArrowRight :size="15" /></RouterLink></div>
      <div class="access-area-list">
        <div v-for="door in doors" :key="door.doorId" class="access-area-row"><span class="access-area-icon"><DoorOpen :size="18" /></span><div class="access-area-copy"><strong>{{ door.doorId }}</strong><small>{{ door.securityZone }}</small></div><div class="access-area-status"><strong>{{ door.status }}</strong><small>{{ door.deviceId || '未绑定设备' }}</small></div></div>
        <p v-if="!loading && !doors.length" class="empty-state">暂无门点资产。</p>
      </div>
      <RouterLink class="access-text-action" to="/access/groups">管理门组与人员授权 <ArrowRight :size="15" /></RouterLink>
    </article>
    <article class="panel access-note-panel"><div class="section-title"><div><span class="eyebrow">实时审计</span><h2>最近事件</h2></div><RouterLink class="text-link" to="/access/events">全部记录 <ArrowRight :size="15" /></RouterLink></div><div class="access-notice" v-for="event in events" :key="event.eventId"><span class="access-notice__icon access-notice__icon--blue"><ShieldCheck :size="17" /></span><div><strong>{{ event.subjectRef || '系统事件' }}</strong><p>{{ event.doorId || event.scopeRef || '全局' }}</p><small>{{ event.outcome }} · {{ event.reasonCode || '无附加说明' }}</small></div></div><p v-if="!loading && !events.length" class="empty-state">暂无审计事件。</p></article>
  </section>
</template>
