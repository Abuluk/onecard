<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type DeviceConnection, type DeviceManagement, type DeviceType, type DoorAssetPage } from '@/api/portal'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const pageSize = 12
type DeviceListItem = DeviceManagement & Pick<DeviceConnection, 'connectionStatus' | 'lastHeartbeatAt'>

const devices = ref<DeviceListItem[]>([])
const total = ref(0)
const page = ref(0)
const search = ref('')
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const message = ref('')
const showForm = ref(false)
const selected = ref<DeviceListItem>()
const linkedDoors = ref<DoorAssetPage['items']>([])
const linkedDoorTotal = ref(0)
const linkedDoorPage = ref(0)

const draft = reactive({
  terminalId: '',
  deviceType: 'ACCESS' as DeviceType,
  protocol: 'HTTP_JSON' as 'HTTP_JSON' | 'VENDOR_GATEWAY',
  certificateFingerprint: '',
  certificateSerialNumber: '',
  certificateNotAfter: '',
})

const pageCount = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const linkedDoorPageCount = computed(() => Math.max(1, Math.ceil(linkedDoorTotal.value / pageSize)))

onMounted(() => {
  void loadDevices()
})

async function loadDevices(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const result = await portalApi.getDevicePage(tenantId, page.value, pageSize, search.value)
    devices.value = await Promise.all(result.items.map(async (item) => {
      const connection = await portalApi.getDeviceConnection(tenantId, item.terminalId)
      return { ...item, connectionStatus: connection.connectionStatus, lastHeartbeatAt: connection.lastHeartbeatAt }
    }))
    total.value = result.totalElements
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备注册表读取失败。'
  } finally {
    loading.value = false
  }
}

async function selectDevice(item: DeviceListItem): Promise<void> {
  selected.value = item
  linkedDoorPage.value = 0
  await loadLinkedDoors(item.terminalId)
}

async function loadLinkedDoors(terminalId = selected.value?.terminalId): Promise<void> {
  if (!terminalId) return
  try {
    const result = await portalApi.getDeviceDoors(tenantId, terminalId, linkedDoorPage.value, pageSize)
    linkedDoors.value = result.items
    linkedDoorTotal.value = result.totalElements
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备关联门点读取失败。'
  }
}

async function registerDevice(): Promise<void> {
  saving.value = true
  error.value = ''
  message.value = ''
  try {
    await portalApi.registerDevice(tenantId, {
      terminalId: draft.terminalId.trim(),
      deviceType: draft.deviceType,
      protocol: draft.protocol,
      certificateFingerprint: draft.certificateFingerprint.trim(),
      certificateSerialNumber: draft.certificateSerialNumber.trim(),
      certificateNotAfter: new Date(draft.certificateNotAfter).toISOString(),
    })
    message.value = `设备“${draft.terminalId.trim()}”已登记。`
    showForm.value = false
    resetDraft()
    await loadDevices()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备登记失败。'
  } finally {
    saving.value = false
  }
}

function resetDraft(): void {
  Object.assign(draft, {
    terminalId: '',
    deviceType: 'ACCESS',
    protocol: 'HTTP_JSON',
    certificateFingerprint: '',
    certificateSerialNumber: '',
    certificateNotAfter: '',
  })
}

async function changeLifecycle(item: DeviceListItem, action: 'suspend' | 'resume' | 'revoke'): Promise<void> {
  if (action === 'revoke' && !window.confirm(`撤销设备“${item.terminalId}”后将无法继续接入协议服务，确定继续吗？`)) return
  error.value = ''
  message.value = ''
  try {
    await portalApi.changeDeviceLifecycle(tenantId, item.terminalId, action, action === 'revoke' ? 'DECOMMISSIONED' : 'MAINTENANCE')
    message.value = `设备“${item.terminalId}”状态已更新。`
    await loadDevices()
    if (selected.value?.terminalId === item.terminalId) selected.value = devices.value.find((current) => current.terminalId === item.terminalId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备状态更新失败。'
  }
}

async function searchDevices(): Promise<void> {
  page.value = 0
  await loadDevices()
}

function nextPage(delta: number): void {
  page.value += delta
  void loadDevices()
}

function nextLinkedDoorPage(delta: number): void {
  linkedDoorPage.value += delta
  void loadLinkedDoors()
}
</script>

<template>
  <PageHeading eyebrow="门禁设备" title="设备管理" description="登记门禁控制器和终端，查看连接状态、最近心跳以及设备关联的门点。">
    <button class="button button--quiet" type="button" :disabled="loading" @click="loadDevices">刷新</button>
    <button class="button button--primary" type="button" @click="showForm = !showForm">{{ showForm ? '收起登记' : '登记设备' }}</button>
  </PageHeading>
  <section class="panel door-tenant-bar"><span>当前租户</span><strong>{{ tenantId }}</strong><span class="muted">设备登记、生命周期和关联门点均由门禁管理员操作</span></section>
  <p v-if="message" class="success-inline" role="status">{{ message }}</p>
  <p v-if="error" class="error-inline" role="alert">{{ error }}</p>

  <section v-if="showForm" class="panel table-panel">
    <div class="section-title"><div><span class="eyebrow">新建设备</span><h2>登记设备身份</h2></div></div>
    <form class="admin-form-grid door-form" @submit.prevent="registerDevice">
      <label class="field-label">终端编号<input v-model="draft.terminalId" class="real-select" required maxlength="128" pattern="[A-Za-z0-9][A-Za-z0-9._:-]*" /></label>
      <label class="field-label">设备用途<select v-model="draft.deviceType" class="real-select"><option value="ACCESS">门禁控制器</option><option value="CONSUMPTION">消费终端</option><option value="VERIFICATION">核验终端</option></select></label>
      <label class="field-label">协议<select v-model="draft.protocol" class="real-select"><option value="HTTP_JSON">HTTP JSON</option><option value="VENDOR_GATEWAY">厂商网关</option></select></label>
      <label class="field-label">证书 SHA-256 指纹<input v-model="draft.certificateFingerprint" class="real-select" required minlength="64" maxlength="64" pattern="[A-Fa-f0-9]{64}" /></label>
      <label class="field-label">证书序列号<input v-model="draft.certificateSerialNumber" class="real-select" required maxlength="128" pattern="[A-Za-z0-9:-]+" /></label>
      <label class="field-label">证书有效期<input v-model="draft.certificateNotAfter" class="real-select" required type="datetime-local" /></label>
      <button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '正在登记…' : '保存设备登记' }}</button>
    </form>
  </section>

  <section class="panel table-panel">
    <div class="section-title"><div><span class="eyebrow">设备注册表</span><h2>门禁控制器与终端</h2></div><span class="muted">共 {{ total }} 台</span></div>
    <div class="access-toolbar"><label class="search-field"><input v-model="search" aria-label="搜索设备" placeholder="搜索终端编号、类型或状态" @keyup.enter="searchDevices" /></label><button class="button button--quiet" type="button" @click="searchDevices">搜索</button></div>
    <div v-if="loading" class="loading-state">正在读取设备注册表…</div>
    <div v-else class="table-scroll"><table class="data-table"><thead><tr><th>终端编号</th><th>设备用途</th><th>协议</th><th>连接状态</th><th>最近心跳</th><th>登记状态</th><th>操作</th></tr></thead><tbody><tr v-for="item in devices" :key="item.terminalId"><td><strong>{{ item.terminalId }}</strong></td><td>{{ item.deviceType }}</td><td>{{ item.protocol }}</td><td>{{ item.connectionStatus }}</td><td>{{ item.lastHeartbeatAt || '—' }}</td><td>{{ item.status }}</td><td><button class="table-action" type="button" @click="selectDevice(item)">关联门点</button><button v-if="item.status === 'ACTIVE'" class="table-action" type="button" @click="changeLifecycle(item, 'suspend')">暂停</button><button v-if="item.status === 'SUSPENDED'" class="table-action" type="button" @click="changeLifecycle(item, 'resume')">恢复</button><button v-if="item.status !== 'REVOKED'" class="table-action" type="button" @click="changeLifecycle(item, 'revoke')">撤销</button></td></tr><tr v-if="!devices.length"><td colspan="7" class="empty-state">当前租户还没有登记设备。</td></tr></tbody></table></div>
    <div class="table-footer"><span>每页显示 {{ pageSize }} 台设备</span><div class="pagination"><button type="button" :disabled="page <= 0 || loading" @click="nextPage(-1)">上一页</button><span class="muted">第 {{ page + 1 }} / {{ pageCount }} 页</span><button type="button" :disabled="page + 1 >= pageCount || loading" @click="nextPage(1)">下一页</button></div></div>
  </section>

  <section v-if="selected" class="panel table-panel">
    <div class="section-title"><div><span class="eyebrow">设备关联</span><h2>{{ selected.terminalId }} 的门点</h2></div><span class="muted">共 {{ linkedDoorTotal }} 个</span></div>
    <div class="simulator-facts"><div><dt>设备用途</dt><dd>{{ selected.deviceType }}</dd></div><div><dt>连接状态</dt><dd>{{ selected.connectionStatus }}</dd></div><div><dt>最近心跳</dt><dd>{{ selected.lastHeartbeatAt || '—' }}</dd></div></div>
    <div class="table-scroll"><table class="data-table"><thead><tr><th>门编号</th><th>安全区域</th><th>资产状态</th><th>控制器</th></tr></thead><tbody><tr v-for="door in linkedDoors" :key="door.doorId"><td><strong>{{ door.doorId }}</strong></td><td>{{ door.securityZone }}</td><td>{{ door.status }}</td><td>{{ door.controllerModel || '—' }}</td></tr><tr v-if="!linkedDoors.length"><td colspan="4" class="empty-state">该设备当前没有关联门点。</td></tr></tbody></table></div>
    <div class="table-footer"><span>每页最多显示 {{ pageSize }} 个门点</span><div class="pagination"><button type="button" :disabled="linkedDoorPage <= 0" @click="nextLinkedDoorPage(-1)">上一页</button><span class="muted">第 {{ linkedDoorPage + 1 }} / {{ linkedDoorPageCount }} 页</span><button type="button" :disabled="linkedDoorPage + 1 >= linkedDoorPageCount" @click="nextLinkedDoorPage(1)">下一页</button></div></div>
  </section>
</template>
