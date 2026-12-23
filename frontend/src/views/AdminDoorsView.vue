<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { X } from '@lucide/vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type DoorAsset, type DoorAssetRequest, type DoorPolicy, type DoorPolicyRequest, type DoorType } from '@/api/portal'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const doors = ref<DoorAsset[]>([])
const doorTotal = ref(0)
const doorPage = ref(0)
const doorPageSize = 12
const doorSearch = ref('')
const policies = ref<DoorPolicy[]>([])
const loading = ref(true)
const savingDoor = ref(false)
const savingPolicy = ref(false)
const savingDoorAction = ref(false)
const error = ref('')
const message = ref('')
const showDoorForm = ref(false)
const editingDoorId = ref('')
const showPolicyForm = ref(false)
const policyRequestKey = ref('')
const policyAction = ref<{ policy: DoorPolicy; action: 'publish' | 'revoke' }>()
const doorAction = ref<{ door: DoorAsset; action: 'retire' }>()

const doorDraft = reactive({
  doorId: '',
  securityZone: '',
  deviceId: '',
  doorType: 'EGRESS_ROUTE' as DoorType,
  status: 'DRAFT' as DoorAssetRequest['status'],
  lockType: 'POWER_FAILS_OPEN' as DoorAssetRequest['lockType'],
  fireInterface: 'DRY_CONTACT' as DoorAssetRequest['fireInterface'],
  antiPassback: false,
  interlock: false,
  highSecurity: false,
  nationalCryptoCredentialRequired: false,
  upsBackupSeconds: '',
  upsBackupTestPassed: false,
  approvalEvidenceReference: '',
  controllerModel: '',
  firmwareVersion: '',
  protocol: '',
  commMethod: '',
  readerProtocol: '',
  localCapacity: '',
  offlineEventCapacity: '0',
  offlineCacheTtlSeconds: '0',
})

const policyDraft = reactive({
  doorType: 'EGRESS_ROUTE' as DoorType,
  securityZone: '',
  fireAction: 'RELEASE',
  powerLossBehavior: 'FAIL_OPEN',
  fireReviewApproved: false,
  fireEvidenceReference: '',
  networkMode: 'ONLINE_ONLY',
  cacheCapacity: '',
  cacheTtlSeconds: '',
  revocationSlaSeconds: '300',
  maximumOfflineWindowSeconds: '',
  expectedOfflineEvents: '',
  offlineConsumptionCap: '',
  approvedOfflineConsumptionCeiling: '',
  consumptionCapEvidenceReference: '',
  recoveryOrder: ['SYNCHRONIZE_CLOCK', 'APPLY_ACCESS_SNAPSHOT', 'APPLY_CREDENTIAL_SNAPSHOT', 'APPLY_CONSUMPTION_SNAPSHOT', 'UPLOAD_EVENTS'],
  recoveryOrderApproved: false,
  permissionSnapshotTtlSeconds: '300',
  credentialSnapshotTtlSeconds: '300',
  consumptionSnapshotTtlSeconds: '300',
  peakPeople: '',
  capacityFactor: '1.20',
})

onMounted(() => {
  void loadDoorWorkspace()
})

async function loadDoorWorkspace(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [doorResult, policyResult] = await Promise.all([
      portalApi.getDoorAssetPage(tenantId, doorPage.value, doorPageSize, doorSearch.value),
      portalApi.getDoorPolicies(tenantId),
    ])
    doors.value = doorResult.items
    doorTotal.value = doorResult.totalElements
    policies.value = policyResult.items
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁配置读取失败。'
  } finally {
    loading.value = false
  }
}

const doorPageCount = computed(() => Math.max(1, Math.ceil(doorTotal.value / doorPageSize)))
const activeDoorCount = computed(() => doors.value.filter((door) => door.status === 'APPROVED').length)
const draftDoorCount = computed(() => doors.value.filter((door) => door.status === 'DRAFT' || door.status === 'PENDING_HARDWARE_SELECTION').length)
const publishedPolicyCount = computed(() => policies.value.filter((policy) => policy.status === 'PUBLISHED').length)

function doorTypeLabel(type: DoorType): string {
  if (type === 'EGRESS_ROUTE') return '疏散通道'
  if (type === 'DINING_CONSUMPTION') return '餐饮消费'
  if (type === 'KITCHEN') return '厨房'
  if (type === 'STORAGE') return '仓储'
  if (type === 'HIGH_SECURITY') return '高安全区域'
  return type
}

function statusLabel(status: string): string {
  if (status === 'DRAFT') return '草稿'
  if (status === 'PENDING_HARDWARE_SELECTION') return '待选硬件'
  if (status === 'APPROVED') return '已启用'
  if (status === 'RETIRED') return '已退役'
  if (status === 'PUBLISHED') return '已发布'
  if (status === 'REVOKED') return '已撤销'
  return status
}

function networkLabel(networkMode: string | null | undefined): string {
  return networkMode === 'LOCAL_CACHE' ? '本地缓存' : networkMode === 'ONLINE_ONLY' ? '仅在线' : networkMode || '—'
}

async function searchDoors(): Promise<void> {
  doorPage.value = 0
  await loadDoorWorkspace()
}

function editDoor(door: DoorAsset): void {
  editingDoorId.value = door.doorId
  Object.assign(doorDraft, {
    doorId: door.doorId,
    securityZone: door.securityZone,
    deviceId: door.deviceId || '',
    doorType: door.doorType,
    status: door.status === 'RETIRED' ? 'DRAFT' : door.status,
    lockType: door.lockType || 'POWER_FAILS_OPEN',
    fireInterface: door.fireInterface || 'DRY_CONTACT',
    antiPassback: door.antiPassback ?? false,
    interlock: door.interlock ?? false,
    highSecurity: door.highSecurity ?? false,
    nationalCryptoCredentialRequired: door.nationalCryptoCredentialRequired ?? false,
    upsBackupSeconds: door.upsBackupSeconds?.toString() || '',
    upsBackupTestPassed: door.upsBackupTestPassed ?? false,
    approvalEvidenceReference: door.approvalEvidenceReference || '',
    controllerModel: door.controllerModel || '',
    firmwareVersion: door.firmwareVersion || '',
    protocol: door.protocol || '',
    commMethod: door.commMethod || '',
    readerProtocol: door.readerProtocol || '',
    localCapacity: door.localCapacity?.toString() || '',
    offlineEventCapacity: door.offlineEventCapacity?.toString() || '0',
    offlineCacheTtlSeconds: door.offlineCacheTtlSeconds?.toString() || '0',
  })
  showDoorForm.value = true
  showPolicyForm.value = false
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function openDoorForm(): void {
  editingDoorId.value = ''
  Object.assign(doorDraft, {
    doorId: '',
    securityZone: '',
    deviceId: '',
    doorType: 'EGRESS_ROUTE',
    status: 'DRAFT',
    lockType: 'POWER_FAILS_OPEN',
    fireInterface: 'DRY_CONTACT',
    antiPassback: false,
    interlock: false,
    highSecurity: false,
    nationalCryptoCredentialRequired: false,
    upsBackupSeconds: '',
    upsBackupTestPassed: false,
    approvalEvidenceReference: '',
    controllerModel: '',
    firmwareVersion: '',
    protocol: '',
    commMethod: '',
    readerProtocol: '',
    localCapacity: '',
    offlineEventCapacity: '0',
    offlineCacheTtlSeconds: '0',
  })
  showDoorForm.value = true
  showPolicyForm.value = false
}

function retireDoor(door: DoorAsset): void {
  doorAction.value = { door, action: 'retire' }
}

async function applyDoorAction(): Promise<void> {
  if (!doorAction.value) return
  savingDoorAction.value = true
  error.value = ''
  message.value = ''
  try {
    await portalApi.retireDoorAsset(tenantId, doorAction.value.door.doorId, '门禁管理端停用')
    message.value = `门点“${doorAction.value.door.doorId}”已停用。`
    doorAction.value = undefined
    await loadDoorWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门点停用失败。'
  } finally {
    savingDoorAction.value = false
  }
}

function numeric(value: string | number): number | null {
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  return value.trim() ? Number(value) : null
}

async function saveDoor(): Promise<void> {
  savingDoor.value = true
  error.value = ''
  message.value = ''
  try {
    const request: DoorAssetRequest = {
      deviceId: doorDraft.deviceId.trim() || null,
      doorType: doorDraft.doorType,
      status: doorDraft.status,
      lockType: doorDraft.lockType,
      fireInterface: doorDraft.fireInterface,
      antiPassback: doorDraft.antiPassback,
      interlock: doorDraft.interlock,
      highSecurity: doorDraft.highSecurity,
      nationalCryptoCredentialRequired: doorDraft.nationalCryptoCredentialRequired,
      upsBackupSeconds: numeric(doorDraft.upsBackupSeconds),
      upsBackupTestPassed: doorDraft.upsBackupTestPassed,
      approvalEvidenceReference: doorDraft.approvalEvidenceReference || null,
      controllerModel: doorDraft.controllerModel || null,
      firmwareVersion: doorDraft.firmwareVersion || null,
      protocol: doorDraft.protocol || null,
      commMethod: doorDraft.commMethod || null,
      readerProtocol: doorDraft.readerProtocol || null,
      localCapacity: numeric(doorDraft.localCapacity),
      offlineEventCapacity: numeric(doorDraft.offlineEventCapacity) ?? 0,
      offlineCacheTtlSeconds: numeric(doorDraft.offlineCacheTtlSeconds) ?? 0,
    }
    await portalApi.saveDoorAsset(tenantId, doorDraft.doorId, doorDraft.securityZone, request)
    message.value = '门禁资产已保存。'
    showDoorForm.value = false
    editingDoorId.value = ''
    await loadDoorWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁资产保存失败。'
  } finally {
    savingDoor.value = false
  }
}

async function createPolicy(): Promise<void> {
  savingPolicy.value = true
  error.value = ''
  message.value = ''
  try {
    const request: DoorPolicyRequest = {
      doorType: policyDraft.doorType,
      securityZone: policyDraft.securityZone,
      fireAction: policyDraft.fireAction,
      powerLossBehavior: policyDraft.powerLossBehavior,
      fireReviewApproved: policyDraft.fireReviewApproved,
      fireEvidenceReference: policyDraft.fireEvidenceReference || null,
      networkMode: policyDraft.networkMode,
      cacheCapacity: numeric(policyDraft.cacheCapacity),
      cacheTtlSeconds: numeric(policyDraft.cacheTtlSeconds),
      revocationSlaSeconds: numeric(policyDraft.revocationSlaSeconds),
      maximumOfflineWindowSeconds: numeric(policyDraft.maximumOfflineWindowSeconds),
      expectedOfflineEvents: numeric(policyDraft.expectedOfflineEvents),
      offlineConsumptionCap: numeric(policyDraft.offlineConsumptionCap),
      approvedOfflineConsumptionCeiling: numeric(policyDraft.approvedOfflineConsumptionCeiling),
      consumptionCapEvidenceReference: policyDraft.consumptionCapEvidenceReference || null,
      recoveryOrder: policyDraft.recoveryOrder,
      recoveryOrderApproved: policyDraft.recoveryOrderApproved,
      permissionSnapshotTtlSeconds: numeric(policyDraft.permissionSnapshotTtlSeconds),
      credentialSnapshotTtlSeconds: numeric(policyDraft.credentialSnapshotTtlSeconds),
      consumptionSnapshotTtlSeconds: numeric(policyDraft.consumptionSnapshotTtlSeconds),
      peakPeople: numeric(policyDraft.peakPeople),
      capacityFactor: numeric(policyDraft.capacityFactor),
    }
    if (!policyRequestKey.value) policyRequestKey.value = crypto.randomUUID()
    await portalApi.createDoorPolicy(tenantId, policyRequestKey.value, request)
    message.value = '门禁策略草稿已保存。发布时系统会执行安全配置和控制器能力校验。'
    showPolicyForm.value = false
    policyRequestKey.value = ''
    await loadDoorWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁策略草稿保存失败。'
  } finally {
    savingPolicy.value = false
  }
}

function togglePolicyForm(): void {
  showPolicyForm.value = !showPolicyForm.value
  if (showPolicyForm.value && !policyRequestKey.value) policyRequestKey.value = crypto.randomUUID()
  if (showPolicyForm.value) {
    showDoorForm.value = false
  } else {
    policyRequestKey.value = ''
  }
}

async function applyPolicyAction(): Promise<void> {
  if (!policyAction.value) return
  savingPolicy.value = true
  error.value = ''
  try {
    if (policyAction.value.action === 'publish') {
      await portalApi.publishDoorPolicy(tenantId, policyAction.value.policy)
      message.value = '门禁策略已发布，相关快照进入设备下发流程。'
    } else {
      await portalApi.revokeDoorPolicy(tenantId, policyAction.value.policy)
      message.value = '门禁策略已撤销。'
    }
    policyAction.value = undefined
    await loadDoorWorkspace()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '门禁策略操作失败。'
  } finally {
    savingPolicy.value = false
  }
}
</script>

<template>
  <div class="access-page access-doors-page">
    <PageHeading eyebrow="设备与门禁" title="门禁配置" description="按租户维护门禁资产、策略草稿和已发布版本。">
      <button class="button button--quiet" type="button" :disabled="loading" @click="loadDoorWorkspace">刷新</button>
    </PageHeading>
    <section class="panel door-tenant-bar"><span>当前租户</span><strong>{{ tenantId }}</strong><span class="muted">由前端公开配置与服务端管理员租户限制共同确定</span></section>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <section v-if="loading" class="panel loading-state">正在读取门禁配置…</section>
    <template v-else>
    <dl class="door-overview-strip" aria-label="门禁配置摘要">
      <div><dt>门点资产</dt><dd>{{ doorTotal }}</dd><small>当前租户登记数量</small></div>
      <div><dt>已启用</dt><dd>{{ activeDoorCount }}</dd><small>已完成硬件配置</small></div>
      <div><dt>待处理</dt><dd>{{ draftDoorCount }}</dd><small>草稿或待选硬件</small></div>
      <div><dt>已发布策略</dt><dd>{{ publishedPolicyCount }}</dd><small>当前策略版本</small></div>
    </dl>
    <section class="panel table-panel">
      <div class="section-title door-section-heading"><div><span class="eyebrow">门与控制器</span><h2>门禁资产</h2><p>登记门点、绑定控制器，并维护当前资产状态。</p></div><button class="button button--primary" type="button" @click="openDoorForm">登记门</button></div>
      <div class="access-toolbar door-table-toolbar"><label class="search-field"><input v-model="doorSearch" aria-label="搜索门点" placeholder="搜索门编号、设备或安全区域" @keyup.enter="searchDoors" /></label><button class="button button--quiet" type="button" @click="searchDoors">搜索</button><span class="access-toolbar-count">共 {{ doorTotal }} 个门点</span></div>
      <div class="table-scroll"><table class="data-table door-data-table"><thead><tr><th>门点</th><th>设备</th><th>类型</th><th>区域</th><th>状态</th><th>控制器</th><th>操作</th></tr></thead><tbody>
        <tr v-for="door in doors" :key="door.doorId"><td><strong>{{ door.doorId }}</strong><small class="cell-subtext">{{ door.protocol || '协议未填' }}</small></td><td>{{ door.deviceId || '未绑定' }}</td><td>{{ doorTypeLabel(door.doorType) }}</td><td>{{ door.securityZone }}</td><td><span class="door-status" :class="`door-status--${door.status.toLowerCase()}`">{{ statusLabel(door.status) }}</span></td><td><strong>{{ door.controllerModel || '—' }}</strong><small class="cell-subtext">{{ door.firmwareVersion || '固件未填' }}</small></td><td><button v-if="door.status !== 'RETIRED'" class="table-action" type="button" @click="editDoor(door)">编辑</button><button v-if="door.status !== 'RETIRED'" class="table-action table-action--quiet" type="button" @click="retireDoor(door)">停用</button></td></tr>
        <tr v-if="!doors.length"><td colspan="7" class="empty-state">当前租户还没有门禁资产。</td></tr>
      </tbody></table></div>
      <div class="table-footer"><span>当前页显示 {{ doors.length }} 个门点，最多每页 {{ doorPageSize }} 个</span><div class="pagination"><button type="button" :disabled="doorPage <= 0" @click="doorPage--; loadDoorWorkspace()">上一页</button><span class="muted">第 {{ doorPage + 1 }} / {{ doorPageCount }} 页</span><button type="button" :disabled="doorPage + 1 >= doorPageCount" @click="doorPage++; loadDoorWorkspace()">下一页</button></div></div>
    </section>

    <section class="panel table-panel">
      <div class="section-title door-section-heading"><div><span class="eyebrow">权限与安全规则</span><h2>门禁策略</h2><p>创建策略草稿，检查通过后再发布到设备。</p></div><button class="button button--primary" type="button" @click="togglePolicyForm">新建策略草稿</button></div>
      <div class="table-scroll"><table class="data-table door-data-table"><thead><tr><th>策略范围</th><th>版本</th><th>状态</th><th>网络模式</th><th>峰值人数</th><th>操作</th></tr></thead><tbody>
        <tr v-for="policy in policies" :key="`${policy.doorType}:${policy.securityZone}:${policy.policyVersion}`"><td><strong>{{ doorTypeLabel(policy.doorType) }}</strong><small class="cell-subtext">{{ policy.securityZone }}</small></td><td>v{{ policy.policyVersion }}</td><td><span class="door-status" :class="`door-status--${policy.status.toLowerCase()}`">{{ statusLabel(policy.status) }}</span></td><td>{{ networkLabel(policy.offlineSettings?.networkMode) }}</td><td>{{ policy.capacityPlan?.peakPeople ?? '—' }}</td><td><button v-if="policy.status === 'DRAFT'" class="table-action" type="button" @click="policyAction = { policy, action: 'publish' }">发布</button><button v-else-if="policy.status === 'PUBLISHED'" class="table-action table-action--quiet" type="button" @click="policyAction = { policy, action: 'revoke' }">撤销</button></td></tr>
        <tr v-if="!policies.length"><td colspan="6" class="empty-state">当前租户还没有策略版本。</td></tr>
      </tbody></table></div>
    </section>
    </template>

    <section v-if="showDoorForm || showPolicyForm || policyAction || doorAction" class="door-modal-backdrop">
    <section v-if="showDoorForm" class="door-modal panel" role="dialog" aria-modal="true" aria-labelledby="door-form-title">
      <header class="door-modal__header"><div><span class="eyebrow">{{ editingDoorId ? '编辑门点' : '门与控制器' }}</span><h2 id="door-form-title">{{ editingDoorId ? '编辑门禁资产' : '登记门点' }}</h2><p>填写门点信息及其控制器能力。</p></div><button class="door-modal__close" type="button" aria-label="关闭门点表单" @click="showDoorForm = false"><X :size="19" /></button></header>
      <form class="door-form access-configuration-form" @submit.prevent="saveDoor">
        <div class="door-form__section">
          <header><span class="door-form__step">01</span><div><h3>门点身份</h3><p>确定门点编号、所属区域和基本状态。</p></div></header>
          <div class="door-form__grid">
            <label class="field-label">门编号<input v-model="doorDraft.doorId" class="real-select" required maxlength="128" :readonly="Boolean(editingDoorId)" /></label>
            <label class="field-label">安全区域<input v-model="doorDraft.securityZone" class="real-select" required maxlength="128" /></label>
            <label class="field-label">设备编号<input v-model="doorDraft.deviceId" class="real-select" maxlength="128" placeholder="可稍后绑定" /></label>
            <label class="field-label">门类型<select v-model="doorDraft.doorType" class="real-select"><option value="EGRESS_ROUTE">疏散通道</option><option value="DINING_CONSUMPTION">餐饮消费</option><option value="KITCHEN">厨房</option><option value="STORAGE">仓储</option><option value="HIGH_SECURITY">高安全区域</option></select></label>
            <label class="field-label">资产状态<select v-model="doorDraft.status" class="real-select"><option value="DRAFT">草稿</option><option value="PENDING_HARDWARE_SELECTION">待选硬件</option><option value="APPROVED">已审批</option></select></label>
          </div>
        </div>
        <div class="door-form__section">
          <header><span class="door-form__step">02</span><div><h3>安全规则</h3><p>设置断电行为、消防联动和门点安全要求。</p></div></header>
          <div class="door-form__grid">
            <label class="field-label">断电行为<select v-model="doorDraft.lockType" class="real-select"><option value="POWER_FAILS_OPEN">断电开锁</option><option value="POWER_FAILS_SECURE">断电保持安全</option></select></label>
            <label class="field-label">消防接口<select v-model="doorDraft.fireInterface" class="real-select"><option value="DRY_CONTACT">干接点</option><option value="FIRE_SIGNAL_INPUT">消防信号输入</option><option value="NONE">无</option></select></label>
            <label class="field-label door-form__field-wide">审批证据编号<input v-model="doorDraft.approvalEvidenceReference" class="real-select" maxlength="256" placeholder="填写审批或验收记录编号" /></label>
          </div>
          <div class="door-form__checks">
            <label><input v-model="doorDraft.antiPassback" type="checkbox" /> 防反潜</label><label><input v-model="doorDraft.interlock" type="checkbox" /> 双门互锁</label><label><input v-model="doorDraft.highSecurity" type="checkbox" /> 高安全等级</label><label><input v-model="doorDraft.nationalCryptoCredentialRequired" type="checkbox" /> 要求国密凭证</label>
          </div>
        </div>
        <div class="door-form__section">
          <header><span class="door-form__step">03</span><div><h3>控制器与读卡器</h3><p>记录设备型号和通信协议，便于后续联调。</p></div></header>
          <div class="door-form__grid">
            <label class="field-label">控制器型号<input v-model="doorDraft.controllerModel" class="real-select" maxlength="128" /></label><label class="field-label">固件版本<input v-model="doorDraft.firmwareVersion" class="real-select" maxlength="128" /></label><label class="field-label">设备协议<input v-model="doorDraft.protocol" class="real-select" maxlength="64" /></label><label class="field-label">通信方式<input v-model="doorDraft.commMethod" class="real-select" maxlength="64" /></label><label class="field-label">读卡协议<input v-model="doorDraft.readerProtocol" class="real-select" maxlength="64" /></label>
          </div>
        </div>
        <div class="door-form__section">
          <header><span class="door-form__step">04</span><div><h3>容量与离线能力</h3><p>只在设备支持离线运行时填写对应容量。</p></div></header>
          <div class="door-form__grid"><label class="field-label">本地容量<input v-model="doorDraft.localCapacity" class="real-select" type="number" min="1" /></label><label class="field-label">离线事件容量<input v-model="doorDraft.offlineEventCapacity" class="real-select" type="number" min="0" /></label><label class="field-label">离线缓存 TTL 秒<input v-model="doorDraft.offlineCacheTtlSeconds" class="real-select" type="number" min="0" /></label></div>
        </div>
        <footer class="door-form__footer"><span>保存后门点会进入当前租户的资产列表。</span><div><button class="button button--secondary" type="button" @click="showDoorForm = false">取消</button><button class="button button--primary" type="submit" :disabled="savingDoor">{{ savingDoor ? '正在保存…' : '保存门资产' }}</button></div></footer>
      </form>
    </section>

    <section v-else-if="showPolicyForm" class="door-modal door-modal--policy panel" role="dialog" aria-modal="true" aria-labelledby="policy-form-title">
      <header class="door-modal__header"><div><span class="eyebrow">权限与安全规则</span><h2 id="policy-form-title">新建策略草稿</h2><p>保存后生成新版本，发布前可继续检查安全规则。</p></div><button class="door-modal__close" type="button" aria-label="关闭策略表单" @click="togglePolicyForm"><X :size="19" /></button></header>
      <form class="door-form access-configuration-form" @submit.prevent="createPolicy">
        <div class="door-form__section"><header><span class="door-form__step">01</span><div><h3>策略适用范围</h3><p>确定策略针对的门类型、区域和网络模式。</p></div></header><div class="door-form__grid"><label class="field-label">门类型<select v-model="policyDraft.doorType" class="real-select"><option value="EGRESS_ROUTE">疏散通道</option><option value="DINING_CONSUMPTION">餐饮消费</option><option value="KITCHEN">厨房</option><option value="STORAGE">仓储</option><option value="HIGH_SECURITY">高安全区域</option></select></label><label class="field-label">安全区域<input v-model="policyDraft.securityZone" class="real-select" required maxlength="128" /></label><label class="field-label">网络模式<select v-model="policyDraft.networkMode" class="real-select"><option value="ONLINE_ONLY">仅在线</option><option value="LOCAL_CACHE">本地缓存离线运行</option></select></label></div></div>
        <div class="door-form__section"><header><span class="door-form__step">02</span><div><h3>安全响应</h3><p>配置火警、断电和权限撤销时的系统行为。</p></div></header><div class="door-form__grid"><label class="field-label">火警动作<select v-model="policyDraft.fireAction" class="real-select"><option value="RELEASE">释放门锁</option><option value="RELEASE_AND_ALERT">释放并告警</option><option value="ALLOW_PASSAGE_FREEZE_DEBIT">允许通行并冻结扣款</option><option value="PENDING_APPROVAL">待审批</option></select></label><label class="field-label">断电策略<select v-model="policyDraft.powerLossBehavior" class="real-select"><option value="FAIL_OPEN">断电开放</option><option value="FAIL_SECURE_WITH_UPS">UPS 供电保持安全</option><option value="PENDING_APPROVAL">待审批</option></select></label><label class="field-label">撤销时限秒<input v-model="policyDraft.revocationSlaSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">火警审批证据<input v-model="policyDraft.fireEvidenceReference" class="real-select" maxlength="256" placeholder="填写审批记录编号" /></label></div><div class="door-form__checks"><label><input v-model="policyDraft.fireReviewApproved" type="checkbox" /> 消防方案已审批</label><label><input v-model="policyDraft.recoveryOrderApproved" type="checkbox" /> 恢复顺序已审批</label></div></div>
        <div class="door-form__section"><header><span class="door-form__step">03</span><div><h3>快照与容量</h3><p>设置权限快照有效期和区域容量计划。</p></div></header><div class="door-form__grid"><label class="field-label">权限快照 TTL 秒<input v-model="policyDraft.permissionSnapshotTtlSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">凭证快照 TTL 秒<input v-model="policyDraft.credentialSnapshotTtlSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">消费快照 TTL 秒<input v-model="policyDraft.consumptionSnapshotTtlSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">峰值人数<input v-model="policyDraft.peakPeople" class="real-select" type="number" min="1" /></label><label class="field-label">容量系数<input v-model="policyDraft.capacityFactor" class="real-select" type="number" min="1.2" max="1.5" step="0.01" /></label></div></div>
        <div v-if="policyDraft.networkMode === 'LOCAL_CACHE'" class="door-form__section door-form__section--offline"><header><span class="door-form__step">04</span><div><h3>离线运行限制</h3><p>设置缓存窗口、事件容量和离线消费额度。</p></div></header><div class="door-form__grid"><label class="field-label">离线缓存容量<input v-model="policyDraft.cacheCapacity" class="real-select" type="number" min="1" /></label><label class="field-label">缓存 TTL 秒<input v-model="policyDraft.cacheTtlSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">最大离线窗口秒<input v-model="policyDraft.maximumOfflineWindowSeconds" class="real-select" type="number" min="1" /></label><label class="field-label">预期离线事件数<input v-model="policyDraft.expectedOfflineEvents" class="real-select" type="number" min="1" /></label><label class="field-label">离线消费额度<input v-model="policyDraft.offlineConsumptionCap" class="real-select" type="number" min="0.01" step="0.01" /></label><label class="field-label">批准额度上限<input v-model="policyDraft.approvedOfflineConsumptionCeiling" class="real-select" type="number" min="0.01" step="0.01" /></label><label class="field-label door-form__field-wide">离线消费证据<input v-model="policyDraft.consumptionCapEvidenceReference" class="real-select" maxlength="256" /></label></div></div>
        <footer class="door-form__footer"><span>保存后会生成新的策略草稿，发布前仍可继续编辑。</span><div><button class="button button--secondary" type="button" @click="togglePolicyForm">取消</button><button class="button button--primary" type="submit" :disabled="savingPolicy">{{ savingPolicy ? '正在保存…' : '保存策略草稿' }}</button></div></footer>
      </form>
    </section>

    <section v-else-if="doorAction" class="door-modal door-modal--confirm panel" role="alertdialog" aria-modal="true" aria-labelledby="door-action-title">
      <header class="door-modal__header"><div><span class="eyebrow">门禁资产</span><h2 id="door-action-title">停用门点</h2><p>{{ doorAction.door.doorId }} · {{ doorAction.door.securityZone }}</p></div><button class="door-modal__close" type="button" aria-label="关闭确认框" @click="doorAction = undefined"><X :size="19" /></button></header>
      <p class="door-modal__message">停用后，该门点将从有效授权范围中移除。</p>
      <footer class="door-form__footer"><span>此操作会记录在管理审计中。</span><div><button class="button button--secondary" type="button" :disabled="savingDoorAction" @click="doorAction = undefined">取消</button><button class="button button--primary" type="button" :disabled="savingDoorAction" @click="applyDoorAction">{{ savingDoorAction ? '正在停用…' : '确认停用' }}</button></div></footer>
    </section>
    <section v-else-if="policyAction" class="door-modal door-modal--confirm panel" role="alertdialog" aria-modal="true" aria-labelledby="policy-action-title">
      <header class="door-modal__header"><div><span class="eyebrow">策略版本 {{ policyAction.policy.policyVersion }}</span><h2 id="policy-action-title">{{ policyAction.action === 'publish' ? '发布门禁策略' : '撤销门禁策略' }}</h2><p>{{ policyAction.policy.doorType }} · {{ policyAction.policy.securityZone }}</p></div><button class="door-modal__close" type="button" aria-label="关闭确认框" @click="policyAction = undefined"><X :size="19" /></button></header>
      <p class="door-modal__message">{{ policyAction.action === 'publish' ? '发布将触发相关设备的策略快照刷新。' : '撤销将更新该区域的有效策略。' }}</p>
      <footer class="door-form__footer"><span>此操作会记录在管理审计中。</span><div><button class="button button--secondary" type="button" @click="policyAction = undefined">取消</button><button class="button button--primary" type="button" :disabled="savingPolicy" @click="applyPolicyAction">{{ savingPolicy ? '正在处理…' : '确认操作' }}</button></div></footer>
    </section>
    </section>
  </div>
</template>
