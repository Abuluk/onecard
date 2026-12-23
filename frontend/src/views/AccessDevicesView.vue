<script setup lang="ts">
import { Plus, RefreshCw, X } from '@lucide/vue'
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
const pendingLifecycle = ref<{ device: DeviceListItem; action: 'revoke' }>()
const changingLifecycle = ref(false)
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
const onlineCount = computed(() => devices.value.filter((device) => device.connectionStatus === 'ONLINE').length)
const offlineCount = computed(() => devices.value.filter((device) => device.connectionStatus === 'OFFLINE').length)
const unconnectedCount = computed(() => devices.value.filter((device) => device.connectionStatus === 'UNKNOWN').length)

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
  if (action === 'revoke') {
    pendingLifecycle.value = { device: item, action }
    return
  }
  await applyLifecycle(item, action)
}

async function applyLifecycle(item: DeviceListItem, action: 'suspend' | 'resume' | 'revoke'): Promise<void> {
  changingLifecycle.value = true
  error.value = ''
  message.value = ''
  try {
    await portalApi.changeDeviceLifecycle(tenantId, item.terminalId, action, action === 'revoke' ? 'DECOMMISSIONED' : 'MAINTENANCE')
    message.value = `设备“${item.terminalId}”状态已更新。`
    await loadDevices()
    if (selected.value?.terminalId === item.terminalId) selected.value = devices.value.find((current) => current.terminalId === item.terminalId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备状态更新失败。'
  } finally {
    changingLifecycle.value = false
  }
}

async function confirmLifecycleChange(): Promise<void> {
  if (!pendingLifecycle.value) return
  const { device, action } = pendingLifecycle.value
  await applyLifecycle(device, action)
  if (!error.value) pendingLifecycle.value = undefined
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

function statusLabel(status: string): string {
  if (status === 'ONLINE') return '在线'
  if (status === 'OFFLINE') return '离线'
  if (status === 'UNKNOWN') return '未连接'
  if (status === 'ACTIVE') return '启用中'
  if (status === 'REGISTERED') return '已登记'
  if (status === 'SUSPENDED') return '已暂停'
  if (status === 'REVOKED') return '已撤销'
  return status
}

function deviceTypeLabel(type: string): string {
  if (type === 'ACCESS') return '门禁控制器'
  if (type === 'CONSUMPTION') return '消费终端'
  if (type === 'VERIFICATION') return '核验终端'
  return type
}

function formatHeartbeat(value: string | null): string {
  if (!value) return '暂无心跳'
  return new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(value))
}
</script>

<template>
  <div class="access-page access-devices-page">
    <PageHeading eyebrow="门禁管理 / 设备注册表" title="设备管理" description="登记控制器与终端，检查最近心跳，并查看各设备负责的门点。">
      <button class="button button--secondary" type="button" :disabled="loading" @click="loadDevices"><RefreshCw :size="15" />刷新</button>
      <button class="button button--primary" type="button" @click="showForm = true"><Plus :size="15" />登记设备</button>
    </PageHeading>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p><p v-if="error" class="error-inline" role="alert">{{ error }}</p>

    <dl class="access-device-summary">
      <div><dt>登记设备</dt><dd>{{ total }}</dd><small>当前租户</small></div>
      <div><dt>在线</dt><dd>{{ onlineCount }}</dd><small>最近连接正常</small></div>
      <div><dt>离线</dt><dd>{{ offlineCount }}</dd><small>超过心跳期限</small></div>
      <div><dt>连接未知</dt><dd>{{ unconnectedCount }}</dd><small>尚无连接状态</small></div>
    </dl>

    <section class="panel access-device-registry">
      <header class="access-section-heading"><div><span class="eyebrow">租户 {{ tenantId }}</span><h2>终端列表 <span class="access-heading-count">{{ total }}</span></h2></div><span class="muted">每页 {{ pageSize }} 台</span></header>
      <form class="access-search access-search--registry" @submit.prevent="searchDevices"><label for="device-search">按终端编号搜索</label><div><input id="device-search" v-model="search" type="search" placeholder="设备编号" /><button class="button button--quiet" type="submit">搜索</button></div></form>
      <div v-if="loading" class="access-loading">正在读取设备注册表…</div>
      <div v-else class="access-table-scroll"><table class="access-table"><thead><tr><th>终端</th><th>用途 / 协议</th><th>连接</th><th>最近心跳</th><th>登记状态</th><th>操作</th></tr></thead><tbody>
        <tr v-for="item in devices" :key="item.terminalId">
          <td><strong>{{ item.terminalId }}</strong><small>登记于 {{ formatHeartbeat(item.registeredAt) }}</small></td>
          <td>{{ deviceTypeLabel(item.deviceType) }}<small>{{ item.protocol }}</small></td>
          <td><span class="access-state" :class="`access-state--${item.connectionStatus.toLowerCase()}`">{{ statusLabel(item.connectionStatus) }}</span></td>
          <td>{{ formatHeartbeat(item.lastHeartbeatAt) }}</td>
          <td><span class="access-state" :class="`access-state--${item.status.toLowerCase()}`">{{ statusLabel(item.status) }}</span></td>
          <td><div class="access-row-actions"><button type="button" @click="selectDevice(item)">查看门点</button><button v-if="item.status === 'ACTIVE'" type="button" @click="changeLifecycle(item, 'suspend')">暂停</button><button v-if="item.status === 'SUSPENDED'" type="button" @click="changeLifecycle(item, 'resume')">恢复</button><button v-if="item.status !== 'REVOKED'" type="button" @click="changeLifecycle(item, 'revoke')">撤销</button></div></td>
        </tr>
        <tr v-if="!devices.length"><td colspan="6" class="access-table__empty">当前租户还没有登记设备。</td></tr>
      </tbody></table></div>
      <footer class="access-list-footer"><span>第 {{ page + 1 }} / {{ pageCount }} 页</span><div class="pagination"><button type="button" :disabled="page <= 0 || loading" @click="nextPage(-1)">上一页</button><button type="button" :disabled="page + 1 >= pageCount || loading" @click="nextPage(1)">下一页</button></div></footer>
    </section>

    <section v-if="selected" class="panel access-device-doors">
      <header class="access-section-heading"><div><span class="eyebrow">设备关联 / {{ selected.terminalId }}</span><h2>管理门点</h2></div><span class="access-state" :class="`access-state--${selected.connectionStatus.toLowerCase()}`">{{ statusLabel(selected.connectionStatus) }}</span></header>
      <dl class="access-device-facts"><div><dt>设备用途</dt><dd>{{ deviceTypeLabel(selected.deviceType) }}</dd></div><div><dt>登记状态</dt><dd>{{ statusLabel(selected.status) }}</dd></div><div><dt>最近心跳</dt><dd>{{ formatHeartbeat(selected.lastHeartbeatAt) }}</dd></div><div><dt>关联门点</dt><dd>{{ linkedDoorTotal }}</dd></div></dl>
      <div class="access-table-scroll"><table class="access-table"><thead><tr><th>门点编号</th><th>安全区域</th><th>资产状态</th><th>控制器型号</th></tr></thead><tbody><tr v-for="door in linkedDoors" :key="door.doorId"><td><strong>{{ door.doorId }}</strong></td><td>{{ door.securityZone }}</td><td>{{ door.status }}</td><td>{{ door.controllerModel || '—' }}</td></tr><tr v-if="!linkedDoors.length"><td colspan="4" class="access-table__empty">该设备当前没有关联门点。</td></tr></tbody></table></div>
      <footer class="access-list-footer"><span>第 {{ linkedDoorPage + 1 }} / {{ linkedDoorPageCount }} 页</span><div class="pagination"><button type="button" :disabled="linkedDoorPage <= 0" @click="nextLinkedDoorPage(-1)">上一页</button><button type="button" :disabled="linkedDoorPage + 1 >= linkedDoorPageCount" @click="nextLinkedDoorPage(1)">下一页</button></div></footer>
    </section>
  </div>

  <section v-if="showForm" class="access-dialog-backdrop">
    <section class="access-dialog access-device-dialog panel" role="dialog" aria-modal="true" aria-labelledby="device-registration-title">
      <header class="access-device-dialog__header"><div><span class="eyebrow">设备注册 · 租户 {{ tenantId }}</span><h2 id="device-registration-title">登记设备身份</h2><p>登记后仍需完成设备激活与首次心跳。</p></div><button type="button" aria-label="关闭设备登记" @click="showForm = false"><X :size="18" /></button></header>
      <form class="access-device-form" @submit.prevent="registerDevice">
        <label class="field-label">终端编号<input v-model="draft.terminalId" class="real-select" required maxlength="128" pattern="[A-Za-z0-9][A-Za-z0-9._:-]*" /></label>
        <label class="field-label">设备用途<select v-model="draft.deviceType" class="real-select"><option value="ACCESS">门禁控制器</option><option value="CONSUMPTION">消费终端</option><option value="VERIFICATION">核验终端</option></select></label>
        <label class="field-label">连接协议<select v-model="draft.protocol" class="real-select"><option value="HTTP_JSON">HTTP JSON</option><option value="VENDOR_GATEWAY">厂商网关</option></select></label>
        <label class="field-label access-device-form__wide">证书 SHA-256 指纹<input v-model="draft.certificateFingerprint" class="real-select" required minlength="64" maxlength="64" pattern="[A-Fa-f0-9]{64}" /></label>
        <label class="field-label">证书序列号<input v-model="draft.certificateSerialNumber" class="real-select" required maxlength="128" pattern="[A-Za-z0-9:-]+" /></label>
        <label class="field-label">证书有效期<input v-model="draft.certificateNotAfter" class="real-select" required type="datetime-local" /></label>
        <footer><button class="button button--secondary" type="button" @click="showForm = false">取消</button><button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '正在登记…' : '保存设备登记' }}</button></footer>
      </form>
    </section>
  </section>

  <section v-if="pendingLifecycle" class="access-dialog-backdrop">
    <section class="access-dialog access-confirm-dialog panel" role="alertdialog" aria-modal="true" aria-labelledby="device-lifecycle-title">
      <header class="access-device-dialog__header"><div><span class="eyebrow">设备生命周期</span><h2 id="device-lifecycle-title">撤销设备</h2><p>{{ pendingLifecycle.device.terminalId }}</p></div><button type="button" aria-label="关闭确认框" :disabled="changingLifecycle" @click="pendingLifecycle = undefined"><X :size="18" /></button></header>
      <p>撤销后该设备将无法继续接入协议服务。相关设备连接和命令将不再可用。</p>
      <footer><button class="button button--secondary" type="button" :disabled="changingLifecycle" @click="pendingLifecycle = undefined">取消</button><button class="button button--primary access-button--danger" type="button" :disabled="changingLifecycle" @click="confirmLifecycleChange">{{ changingLifecycle ? '正在撤销…' : '确认撤销设备' }}</button></footer>
    </section>
  </section>
</template>
