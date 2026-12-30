<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import PortalDialog from '@/components/PortalDialog.vue'
import { portalApi, type ClearingMerchant, type ClearingMerchantTerminal } from '@/api/portal'

const props = withDefaults(defineProps<{ demo?: boolean}>(), { demo: true })
const emit = defineEmits<{ statusChange: [message: string] }>()

const demoMerchants = ref([
  { id: 'M-00218', name: '东区第一食堂', category: '餐饮 · 食堂', area: '东校区', windows: 12, turnover: '¥ 86,420.00', status: '营业中' },
  { id: 'M-00045', name: '校内便利店', category: '零售 · 商店', area: '图书馆北侧', windows: 2, turnover: '¥ 8,136.50', status: '营业中' },
  { id: 'M-00377', name: '校园摆渡车', category: '交通 · 乘车', area: '全校线路', windows: 3, turnover: '¥ 4,288.00', status: '营业中' },
  { id: 'M-00126', name: '西区浴室', category: '生活服务', area: '西校区', windows: 4, turnover: '¥ 2,908.00', status: '待复核' },
])

const merchants = ref<ClearingMerchant[]>([])
const terminals = ref<ClearingMerchantTerminal[]>([])
const selectedMerchantId = ref('')
const loading = ref(false)
const saving = ref(false)
const createOpen = ref(false)
const createError = ref('')
const error = ref('')
const message = ref('')
const pendingOperationId = ref('')
const terminalOperationId = ref('')
const statusOperationIds = ref<Record<string, string>>({})
const merchantDraft = reactive({
  merchantId: '',
  name: '',
  category: '',
  area: '',
  tenantId: '',
  terminalId: '',
  windowName: '',
})
const terminalDraft = reactive({ tenantId: '', terminalId: '', windowName: '', reason: '' })

onMounted(() => {
  if (!props.demo) void loadMerchants()
})

function toggleDemoMerchant(merchantId: string): void {
  const merchant = demoMerchants.value.find((item) => item.id === merchantId)
  if (!merchant) return
  const wasOpen = merchant.status === '营业中'
  demoMerchants.value = demoMerchants.value.map((item) =>
    item.id === merchantId ? { ...item, status: wasOpen ? '暂停营业' : '营业中' } : item,
  )
  emit('statusChange', `${merchant.name}的演示营业状态已更新。`)
}

async function loadMerchants(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    merchants.value = (await portalApi.getClearingMerchants()).items
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '商户目录读取失败。'
  } finally {
    loading.value = false
  }
}

async function createMerchant(): Promise<void> {
  if (saving.value) return
  saving.value = true
  createError.value = ''
  pendingOperationId.value ||= crypto.randomUUID()
  try {
    const merchant = await portalApi.createClearingMerchant({
      operationId: pendingOperationId.value,
      ...merchantDraft,
    })
    pendingOperationId.value = ''
    Object.assign(merchantDraft, { merchantId: '', name: '', category: '', area: '', tenantId: '', terminalId: '', windowName: '' })
    message.value = `商户“${merchant.name}”及首个窗口映射已登记。`
    createOpen.value = false
    await loadMerchants()
  } catch (cause) {
    createError.value = cause instanceof Error ? cause.message : '商户登记失败。'
  } finally {
    saving.value = false
  }
}

async function changeStatus(merchant: ClearingMerchant): Promise<void> {
  error.value = ''
  const target = merchant.status === 'ACTIVE' ? 'PAUSED' : 'ACTIVE'
  statusOperationIds.value[merchant.merchantId] ||= crypto.randomUUID()
  const operationId = statusOperationIds.value[merchant.merchantId] ?? crypto.randomUUID()
  try {
    await portalApi.changeClearingMerchantStatus(merchant.merchantId, {
      operationId,
      status: target,
      reason: target === 'PAUSED' ? '综合管理端暂停商户' : '综合管理端恢复商户',
    })
    const nextOperationIds = { ...statusOperationIds.value }
    delete nextOperationIds[merchant.merchantId]
    statusOperationIds.value = nextOperationIds
    await loadMerchants()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '商户状态更新失败。'
  }
}

async function openTerminals(merchant: ClearingMerchant): Promise<void> {
  selectedMerchantId.value = merchant.merchantId
  terminalDraft.tenantId = ''
  terminalDraft.terminalId = ''
  terminalDraft.windowName = ''
  terminalDraft.reason = ''
  loading.value = true
  try {
    terminals.value = await portalApi.getClearingMerchantTerminals(merchant.merchantId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '窗口映射读取失败。'
  } finally {
    loading.value = false
  }
}

async function saveTerminal(): Promise<void> {
  if (!selectedMerchantId.value) return
  saving.value = true
  error.value = ''
  terminalOperationId.value ||= crypto.randomUUID()
  try {
    await portalApi.saveClearingMerchantTerminal(selectedMerchantId.value, {
      operationId: terminalOperationId.value,
      ...terminalDraft,
    })
    terminalOperationId.value = ''
    await openTerminals(merchants.value.find((merchant) => merchant.merchantId === selectedMerchantId.value)!)
    await loadMerchants()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '窗口映射保存失败。'
  } finally {
    saving.value = false
  }
}

function statusLabel(status: string): string {
  return status === 'ACTIVE' ? '营业中' : '暂停'
}
</script>

<template>
  <template v-if="props.demo">
    <section class="operations-summary">
      <article class="panel"><span>签约商户</span><strong>128</strong><small>含食堂、商店与交通</small></article>
      <article class="panel"><span>营业窗口</span><strong>486</strong><small>分布 8 个校区区域</small></article>
      <article class="panel"><span>今日消费</span><strong>¥ 286,914.50</strong><small>8,241 笔已记账</small></article>
    </section>
    <section class="panel operations-table-panel">
      <div class="section-title"><div><span class="eyebrow">商户与窗口</span><h2>签约商户</h2></div><button class="button button--secondary" type="button" @click="emit('statusChange', '演示商户登记不会保存或转移资金。')">登记商户</button></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>商户 / 编号</th><th>经营类型</th><th>所属区域</th><th>营业窗口</th><th>今日交易额</th><th>运营状态</th><th>操作</th></tr></thead><tbody>
        <tr v-for="row in demoMerchants" :key="row.id"><td><strong>{{ row.name }}</strong><small class="cell-subtext">{{ row.id }}</small></td><td>{{ row.category }}</td><td>{{ row.area }}</td><td>{{ row.windows }}</td><td>{{ row.turnover }}</td><td><span class="voucher-status" :class="row.status === '营业中' ? 'voucher-status--active' : 'voucher-status--pending'">{{ row.status }}</span></td><td><button class="table-action" type="button" @click="toggleDemoMerchant(row.id)">{{ row.status === '营业中' ? '暂停营业' : '恢复营业' }}</button></td></tr>
      </tbody></table></div>
    </section>
  </template>

  <template v-else>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <PortalDialog v-if="createOpen" title="登记商户和首个窗口" :busy="saving" @close="createOpen = false">
      <form class="admin-form-grid" @submit.prevent="createMerchant">
        <label class="field-label">商户编号<input v-model.trim="merchantDraft.merchantId" class="real-select" required maxlength="64" /></label>
        <label class="field-label">商户名称<input v-model.trim="merchantDraft.name" class="real-select" required maxlength="128" /></label>
        <label class="field-label">经营类型<input v-model.trim="merchantDraft.category" class="real-select" required maxlength="64" /></label>
        <label class="field-label">所属区域<input v-model.trim="merchantDraft.area" class="real-select" required maxlength="128" /></label>
        <label class="field-label">Tenant ID<input v-model.trim="merchantDraft.tenantId" class="real-select" required maxlength="64" /></label>
        <label class="field-label">Terminal ID<input v-model.trim="merchantDraft.terminalId" class="real-select" required maxlength="128" /></label>
        <label class="field-label">窗口名称<input v-model.trim="merchantDraft.windowName" class="real-select" required maxlength="128" /></label>
        <div class="admin-form-actions"><button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '正在登记' : '登记商户' }}</button></div>
      </form>
      <p class="voucher-inline-hint">设备事件按 tenantId 和 terminalId 映射到应结商户。登记和映射操作会写入清算审计记录。</p>
      <p v-if="createError" class="error-inline" role="alert">{{ createError }}</p>
    </PortalDialog>
    <section class="panel operations-table-panel">
      <div class="section-title"><div><span class="eyebrow">餐券清算主体</span><h2>商户目录</h2></div><div class="voucher-row-actions">
        <button class="button button--quiet" type="button" :disabled="loading" @click="loadMerchants">刷新</button>
        <button class="button button--primary" type="button" @click="createOpen = true; createError = ''">登记商户</button>
      </div></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>商户 / 编号</th><th>经营类型</th><th>区域</th><th>窗口</th><th>状态</th><th>操作</th></tr></thead><tbody>
        <tr v-for="merchant in merchants" :key="merchant.merchantId"><td><strong>{{ merchant.name }}</strong><small class="cell-subtext">{{ merchant.merchantId }}</small></td><td>{{ merchant.category }}</td><td>{{ merchant.area }}</td><td>{{ merchant.windowCount }}</td><td><span class="voucher-status" :class="merchant.status === 'ACTIVE' ? 'voucher-status--active' : 'voucher-status--pending'">{{ statusLabel(merchant.status) }}</span></td><td class="voucher-row-actions"><button class="table-action table-action--quiet" type="button" @click="openTerminals(merchant)">窗口映射</button><button class="table-action" type="button" @click="changeStatus(merchant)">{{ merchant.status === 'ACTIVE' ? '暂停' : '恢复' }}</button></td></tr>
        <tr v-if="!loading && !merchants.length"><td colspan="6" class="empty-state">暂无商户。</td></tr>
      </tbody></table></div>
    </section>
    <section v-if="selectedMerchantId" class="panel operations-table-panel">
      <div class="section-title"><div><span class="eyebrow">{{ selectedMerchantId }}</span><h2>窗口映射</h2></div></div>
      <form class="admin-form-grid" @submit.prevent="saveTerminal">
        <label class="field-label">Tenant ID<input v-model.trim="terminalDraft.tenantId" class="real-select" required maxlength="64" /></label>
        <label class="field-label">Terminal ID<input v-model.trim="terminalDraft.terminalId" class="real-select" required maxlength="128" /></label>
        <label class="field-label">窗口名称<input v-model.trim="terminalDraft.windowName" class="real-select" required maxlength="128" /></label>
        <label class="field-label">变更原因<input v-model.trim="terminalDraft.reason" class="real-select" required maxlength="512" /></label>
        <div class="admin-form-actions"><button class="button button--primary" type="submit" :disabled="saving">保存映射</button></div>
      </form>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>Tenant ID</th><th>Terminal ID</th><th>窗口</th><th>状态</th></tr></thead><tbody>
        <tr v-for="terminal in terminals" :key="terminal.tenantId + terminal.terminalId"><td>{{ terminal.tenantId }}</td><td>{{ terminal.terminalId }}</td><td>{{ terminal.windowName }}</td><td>{{ statusLabel(terminal.status) }}</td></tr>
      </tbody></table></div>
    </section>
  </template>
</template>
