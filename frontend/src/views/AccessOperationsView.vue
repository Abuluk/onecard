<script setup lang="ts">
import { ArrowDownToLine, Plus, Search, ShieldCheck, SlidersHorizontal } from '@lucide/vue'
import { storeToRefs } from 'pinia'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

import { portalApi, type AccessSecurityAuditEvent } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'
import { useAccessDemoStore } from '@/stores/accessDemo'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const session = useSessionStore()
const accessDemo = useAccessDemoStore()
const { controllers, doors } = storeToRefs(accessDemo)
const section = computed(() => (route.meta.section === 'events' ? 'events' : 'doors'))
const search = ref('')
const eventFilter = ref('all')
const doorFilter = ref('all')
const doorPage = ref(1)
const doorPageSize = ref(10)
const assetTab = ref<'doors' | 'devices'>('doors')
const showDoorForm = ref(false)
const showDeviceForm = ref(false)
const assetMessage = ref('')
const assetError = ref('')
const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const realEvents = ref<AccessSecurityAuditEvent[]>([])
const realLoading = ref(false)
const realError = ref('')

const doorDraft = reactive({ id: '', name: '', area: '东校区 · 教学区', controller: '' })
const controllerDraft = reactive({ id: '', area: '东校区 · 教学区', model: 'AC-8000', protocol: 'OSDP' })

const events = [
  {
    time: '12-21 12:42:18',
    name: '林知远',
    identity: '2023201846',
    door: '图书馆东侧入口',
    method: '校园卡',
    result: '允许通行',
    reason: '授权有效',
    tone: 'ok',
  },
  {
    time: '12-21 12:40:31',
    name: '访客二维码',
    identity: '预约单 V-0938',
    door: '校史馆正门',
    method: '二维码',
    result: '拒绝通行',
    reason: '通行时段已结束',
    tone: 'warning',
  },
  {
    time: '12-21 12:39:04',
    name: '陈雨桐',
    identity: '2024100321',
    door: '实验楼西侧入口',
    method: '手机 NFC',
    result: '允许通行',
    reason: '授权有效',
    tone: 'ok',
  },
  {
    time: '12-21 12:36:52',
    name: '张老师',
    identity: '教职工 · 计算机学院',
    door: '实验楼西侧入口',
    method: '校园卡',
    result: '拒绝通行',
    reason: '不在授权名单',
    tone: 'warning',
  },
  {
    time: '12-21 12:34:16',
    name: '李明远',
    identity: '2022100872',
    door: '行政楼 1 号门',
    method: '校园卡',
    result: '允许通行',
    reason: '授权有效',
    tone: 'ok',
  },
  {
    time: '12-21 12:31:43',
    name: '教职工凭证',
    identity: 'T-003812',
    door: '图书馆东侧入口',
    method: '手机 NFC',
    result: '拒绝通行',
    reason: '凭证已挂失',
    tone: 'warning',
  },
]

const filteredDoors = computed(() =>
  doors.value.filter((door) => {
    const matchesSearch = `${door.name} ${door.id} ${door.area} ${door.controller}`
      .toLowerCase()
      .includes(search.value.trim().toLowerCase())
    return matchesSearch && (doorFilter.value === 'all' || door.state === doorFilter.value)
  }),
)
const doorPageCount = computed(() => Math.max(1, Math.ceil(filteredDoors.value.length / doorPageSize.value)))
const pagedDoors = computed(() => {
  const start = (doorPage.value - 1) * doorPageSize.value
  return filteredDoors.value.slice(start, start + doorPageSize.value)
})
const doorRangeStart = computed(() => filteredDoors.value.length ? (doorPage.value - 1) * doorPageSize.value + 1 : 0)
const doorRangeEnd = computed(() => Math.min(doorPage.value * doorPageSize.value, filteredDoors.value.length))
const filteredEvents = computed(() =>
  events.filter((event) => {
    const matchesSearch = `${event.name} ${event.identity} ${event.door} ${event.reason}`
      .toLowerCase()
      .includes(search.value.trim().toLowerCase())
    return (
      matchesSearch &&
      (eventFilter.value === 'all' ||
        (eventFilter.value === 'denied' ? event.tone === 'warning' : event.tone === 'ok'))
    )
  }),
)
const filteredControllers = computed(() =>
  controllers.value.filter((controller) =>
    `${controller.id} ${controller.area} ${controller.model}`
      .toLowerCase()
      .includes(search.value.trim().toLowerCase()),
  ),
)
const realFilteredEvents = computed(() => realEvents.value.filter((event) => {
  const text = `${event.subjectRef ?? ''} ${event.credentialRef ?? ''} ${event.doorId ?? ''} ${event.reasonCode ?? ''}`.toLowerCase()
  const matchesSearch = text.includes(search.value.trim().toLowerCase())
  const denied = event.outcome !== 'ALLOWED' && event.outcome !== 'SUCCESS' && event.outcome !== 'GRANTED'
  return matchesSearch && (eventFilter.value === 'all' || (eventFilter.value === 'denied' ? denied : !denied))
}))

onMounted(() => {
  if (!session.isDemo && section.value === 'events') void loadRealEvents()
})

async function loadRealEvents(): Promise<void> {
  realLoading.value = true
  realError.value = ''
  const occurredTo = new Date()
  const occurredFrom = new Date(occurredTo.getTime() - 7 * 24 * 60 * 60 * 1000)
  try {
    const eventTypes = ['PASSAGE_DECISION', 'REVOCATION', 'FIRE_RELEASE', 'SNAPSHOT_EXPIRY', 'CONSUMPTION_FREEZE', 'KEY_ROTATION']
    const pages = await Promise.all(eventTypes.map((eventType) => portalApi.getAccessAudit(
      tenantId,
      eventType,
      occurredFrom.toISOString(),
      occurredTo.toISOString(),
    )))
    realEvents.value = pages.flatMap((page) => page.events).sort((left, right) =>
      right.occurredAt.localeCompare(left.occurredAt),
    )
  } catch (requestError) {
    realError.value = requestError instanceof Error ? requestError.message : '通行记录加载失败。'
  } finally {
    realLoading.value = false
  }
}

function addDoor(): void {
  const doorId = doorDraft.id.trim()
  if (doors.value.some((door) => door.id === doorId)) {
    assetError.value = `门点编号 ${doorId} 已存在。`
    return
  }
  const controller = controllers.value.find((item) => item.id === doorDraft.controller)
  doors.value.unshift({
    id: doorId,
    name: doorDraft.name.trim(),
    area: doorDraft.area,
    controller: controller?.id ?? '未绑定',
    status: controller?.state === 'online' ? '在线' : '待连接',
    policy: '未配置策略',
    lastSeen: '—',
    state: controller?.state === 'online' ? 'online' : 'offline',
  })
  assetMessage.value = `门点“${doorDraft.name.trim()}”已添加。`
  assetError.value = ''
  Object.assign(doorDraft, { id: '', name: '', area: '东校区 · 教学区', controller: '' })
  showDoorForm.value = false
}

function addController(): void {
  const controllerId = controllerDraft.id.trim()
  if (controllers.value.some((controller) => controller.id === controllerId)) {
    assetError.value = `设备编号 ${controllerId} 已存在。`
    return
  }
  controllers.value.unshift({ ...controllerDraft, id: controllerId, state: 'offline' })
  assetMessage.value = `控制器 ${controllerId} 已登记，可关联到门点。`
  assetError.value = ''
  Object.assign(controllerDraft, { id: '', area: '东校区 · 教学区', model: 'AC-8000', protocol: 'OSDP' })
  showDeviceForm.value = false
}

function toggleController(controllerId: string): void {
  const state = accessDemo.toggleControllerState(controllerId)
  if (!state) return
  assetMessage.value = `${controllerId}已${state === 'online' ? '恢复在线' : '模拟离线'}。`
}

function toggleMaintenance(doorId: string): void {
  doors.value = doors.value.map((door) =>
    door.id === doorId
      ? {
          ...door,
          state: door.state === 'maintenance' ? 'online' : 'maintenance',
          status: door.state === 'maintenance' ? '在线' : '维护中',
        }
      : door,
  )
}

function deleteDoor(doorId: string, doorName: string): void {
  if (!window.confirm(`确定删除门点“${doorName}”吗？相关门组中的该门点也会移除。`)) return
  accessDemo.removeDoor(doorId)
  assetMessage.value = `门点“${doorName}”已删除。`
}

function deleteController(controllerId: string): void {
  const linkedDoors = doors.value.filter((door) => door.controller === controllerId).length
  if (!window.confirm(`确定删除控制器 ${controllerId} 吗？${linkedDoors} 个关联门点将改为未绑定。`)) return
  accessDemo.removeController(controllerId)
  assetMessage.value = `控制器 ${controllerId} 已删除，关联门点已解除绑定。`
}

function resetFilters(): void {
  search.value = ''
  doorFilter.value = 'all'
  doorPage.value = 1
}

watch([search, doorFilter, doorPageSize, assetTab], () => {
  doorPage.value = 1
})

function exportEvents(): void {
  const rows = [
    ['时间', '人员', '凭证', '门点', '方式', '结果', '原因'],
    ...filteredEvents.value.map((event) => [
      event.time,
      event.name,
      event.identity,
      event.door,
      event.method,
      event.result,
      event.reason,
    ]),
  ]
  const csv = rows
    .map((row) => row.map((value) => `"${value.replaceAll('"', '""')}"`).join(','))
    .join('\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = '门禁通行记录.csv'
  anchor.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <template v-if="session.isDemo">
    <template v-if="section === 'doors'">
      <PageHeading
        eyebrow="门禁管理 / 设备资产"
        title="门与控制器"
        description="登记门点和控制器设备，查看校区内的连接状态与当前通行策略。"
      >
        <button class="button button--secondary" type="button" @click="resetFilters">
          重置筛选
        </button>
      </PageHeading>
      <section class="panel access-asset-tabs">
        <div class="voucher-tabs">
          <button :class="['voucher-tab', { 'voucher-tab--active': assetTab === 'doors' }]" type="button" @click="assetTab = 'doors'">门点 <span>{{ doors.length }}</span></button>
          <button :class="['voucher-tab', { 'voucher-tab--active': assetTab === 'devices' }]" type="button" @click="assetTab = 'devices'">控制器设备 <span>{{ controllers.length }}</span></button>
        </div>
        <button class="button button--primary" type="button" @click="assetTab === 'doors' ? showDoorForm = !showDoorForm : showDeviceForm = !showDeviceForm">
          <Plus :size="15" />{{ assetTab === 'doors' ? (showDoorForm ? '收起' : '添加门点') : (showDeviceForm ? '收起' : '登记设备') }}
        </button>
      </section>
      <p v-if="assetMessage" class="success-inline" role="status">{{ assetMessage }}</p>
      <p v-if="assetError" class="error-inline" role="alert">{{ assetError }}</p>

      <form v-if="assetTab === 'doors' && showDoorForm" class="panel access-asset-form" @submit.prevent="addDoor">
        <div class="section-title"><div><span class="eyebrow">门禁资产</span><h2>添加门点</h2></div></div>
        <label class="field-label">门点编号<input v-model.trim="doorDraft.id" class="real-select" required maxlength="128" /></label>
        <label class="field-label">门点名称<input v-model.trim="doorDraft.name" class="real-select" required maxlength="128" /></label>
        <label class="field-label">所属区域<input v-model.trim="doorDraft.area" class="real-select" required maxlength="128" /></label>
        <label class="field-label">关联控制器<select v-model="doorDraft.controller" class="real-select"><option value="">暂不绑定</option><option v-for="controller in controllers" :key="controller.id" :value="controller.id">{{ controller.id }} · {{ controller.area }}</option></select></label>
        <button class="button button--primary" type="submit">保存门点</button>
      </form>

      <form v-if="assetTab === 'devices' && showDeviceForm" class="panel access-asset-form" @submit.prevent="addController">
        <div class="section-title"><div><span class="eyebrow">设备管理</span><h2>登记门禁控制器</h2></div></div>
        <label class="field-label">设备编号<input v-model.trim="controllerDraft.id" class="real-select" required maxlength="128" /></label>
        <label class="field-label">所属区域<input v-model.trim="controllerDraft.area" class="real-select" required maxlength="128" /></label>
        <label class="field-label">控制器型号<input v-model.trim="controllerDraft.model" class="real-select" required maxlength="128" /></label>
        <label class="field-label">设备协议<input v-model.trim="controllerDraft.protocol" class="real-select" required maxlength="64" /></label>
        <button class="button button--primary" type="submit">登记设备</button>
      </form>

      <template v-if="assetTab === 'doors'">
      <section class="access-toolbar panel">
        <label class="search-field"
          ><Search :size="16" /><input
            v-model="search"
            aria-label="搜索门点或控制器"
            placeholder="搜索门名称、编号或控制器"
        /></label>
        <label class="access-filter-label"
          ><SlidersHorizontal :size="15" /><span>设备状态</span
          ><select v-model="doorFilter" aria-label="按设备状态筛选">
            <option value="all">全部状态</option>
            <option value="online">在线</option>
            <option value="offline">离线</option>
            <option value="maintenance">维护中</option>
          </select></label
        >
        <label class="access-filter-label">每页
          <select v-model.number="doorPageSize" aria-label="每页门点数量"><option :value="10">10 条</option><option :value="20">20 条</option><option :value="50">50 条</option></select>
        </label>
        <span class="access-toolbar-count">{{ filteredDoors.length }} 个门点</span>
      </section>
      <section class="panel table-panel access-management-table">
        <div class="table-scroll">
          <table class="data-table">
            <thead>
              <tr>
                <th>门点</th>
                <th>区域</th>
                <th>控制器</th>
                <th>运行状态</th>
                <th>当前策略</th>
                <th>最近心跳</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="door in pagedDoors" :key="door.id">
                <td>
                  <strong>{{ door.name }}</strong><small class="cell-subtext">{{ door.id }}</small>
                </td>
                <td>{{ door.area }}</td>
                <td class="access-controller-id">{{ door.controller }}</td>
                <td>
                  <span
                    class="access-result"
                    :class="
                      door.state === 'online'
                        ? 'access-result--ok'
                        : door.state === 'offline'
                          ? 'access-result--warning'
                          : 'access-result--muted'
                    "
                    ><i />{{ door.status }}</span
                  >
                </td>
                <td>{{ door.policy }}</td>
                <td>{{ door.lastSeen }}</td>
                <td>
                  <button class="table-action" type="button" @click="toggleMaintenance(door.id)">
                    {{ door.state === 'maintenance' ? '恢复运行' : '设为维护' }}
                  </button>
                  <button class="table-action table-action--quiet" type="button" @click="deleteDoor(door.id, door.name)">删除</button>
                </td>
              </tr>
              <tr v-if="!filteredDoors.length">
                <td colspan="7" class="empty-state">没有符合条件的门点。</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="table-footer">
          <span>显示 {{ doorRangeStart }}–{{ doorRangeEnd }} 条，共 {{ filteredDoors.length }} 个门点</span>
          <div class="pagination">
            <button type="button" :disabled="doorPage <= 1" @click="doorPage--">上一页</button>
            <span class="muted">第 {{ doorPage }} / {{ doorPageCount }} 页</span>
            <button type="button" :disabled="doorPage >= doorPageCount" @click="doorPage++">下一页</button>
          </div>
        </div>
      </section>
      <section class="panel access-policy-summary">
        <span class="access-policy-icon"><ShieldCheck :size="19" /></span>
        <div>
          <strong>门禁策略摘要</strong>
          <p>已启用 12 条通行策略，覆盖师生、访客与场馆预约。高安全区域采用分时授权。</p>
        </div>
        <span class="access-policy-version">策略版本 24.12.18</span>
      </section>
      </template>

      <section v-else class="panel table-panel access-management-table">
        <div class="access-toolbar panel">
          <label class="search-field"><Search :size="16" /><input v-model="search" aria-label="搜索控制器" placeholder="搜索设备编号、区域或型号" /></label>
          <span class="access-toolbar-count">{{ filteredControllers.length }} 台控制器</span>
        </div>
        <div class="table-scroll">
          <table class="data-table">
            <thead><tr><th>设备编号</th><th>所属区域</th><th>控制器型号</th><th>设备协议</th><th>关联门点</th><th>设备状态</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="controller in filteredControllers" :key="controller.id">
                <td><strong>{{ controller.id }}</strong></td><td>{{ controller.area }}</td><td>{{ controller.model }}</td><td>{{ controller.protocol }}</td>
                <td>{{ doors.filter((door) => door.controller === controller.id).length }} 个</td>
                <td><span :class="['access-result', controller.state === 'online' ? 'access-result--ok' : 'access-result--warning']"><i />{{ controller.state === 'online' ? '在线' : '离线' }}</span></td>
                <td><button class="table-action" type="button" @click="toggleController(controller.id)">{{ controller.state === 'online' ? '模拟离线' : '恢复在线' }}</button><button class="table-action table-action--quiet" type="button" @click="deleteController(controller.id)">删除</button></td>
              </tr>
              <tr v-if="!filteredControllers.length"><td colspan="7" class="empty-state">没有符合条件的控制器。</td></tr>
            </tbody>
          </table>
        </div>
        <div class="table-footer"><span>控制器登记与连接状态 · 模拟数据</span><span class="access-pagination">共 {{ filteredControllers.length }} 台</span></div>
      </section>
    </template>

    <template v-else>
      <PageHeading
        eyebrow="门禁管理 / 事件查询"
        title="通行记录"
        description="查询人员凭证在各门点的判定结果与原因，异常事件可按条件筛选导出。"
      >
        <button class="button button--secondary" type="button" @click="exportEvents">
          <ArrowDownToLine :size="16" /> 导出当前结果
        </button>
      </PageHeading>
      <section class="access-toolbar panel access-event-toolbar">
        <label class="search-field"
          ><Search :size="16" /><input
            v-model="search"
            aria-label="搜索通行记录"
            placeholder="搜索人员、凭证、门点或原因"
        /></label>
        <label class="access-filter-label"
          ><span>通行结果</span
          ><select v-model="eventFilter" aria-label="按通行结果筛选">
            <option value="all">全部结果</option>
            <option value="denied">拒绝通行</option>
            <option value="accepted">允许通行</option>
          </select></label
        >
        <label class="access-filter-label"
          ><span>发生时间</span
          ><select aria-label="发生时间">
            <option>今天</option>
            <option>近 7 天</option>
          </select></label
        >
        <span class="access-toolbar-count">{{ filteredEvents.length }} 条记录</span>
      </section>
      <section class="panel table-panel access-management-table">
        <div class="table-scroll">
          <table class="data-table">
            <thead>
              <tr>
                <th>发生时间</th>
                <th>人员 / 凭证</th>
                <th>门点</th>
                <th>识别方式</th>
                <th>判定结果</th>
                <th>判定说明</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="event in filteredEvents" :key="event.time + event.identity">
                <td class="access-event-time">{{ event.time }}</td>
                <td>
                  <strong>{{ event.name }}</strong><small class="cell-subtext">{{
                    event.identity
                  }}</small>
                </td>
                <td>{{ event.door }}</td>
                <td>{{ event.method }}</td>
                <td>
                  <span class="access-result" :class="`access-result--${event.tone}`"
                    ><i />{{ event.result }}</span
                  >
                </td>
                <td>{{ event.reason }}</td>
              </tr>
              <tr v-if="!filteredEvents.length">
                <td colspan="6" class="empty-state">没有符合条件的通行记录。</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="table-footer">
          <span>示例范围 12 月 21 日 00:00 至当前</span
          ><span class="access-pagination">第 1 页 · 共 {{ filteredEvents.length }} 条</span>
        </div>
      </section>
    </template>
  </template>
  <template v-else>
    <PageHeading
      eyebrow="门禁管理 / 事件查询"
      title="通行记录"
      description="按人员、门点和判定结果查询门禁事件。"
    >
      <button class="button button--secondary" type="button" :disabled="realLoading" @click="loadRealEvents">刷新记录</button>
    </PageHeading>
    <p v-if="realError" class="error-inline" role="alert">{{ realError }}</p>
    <section class="access-toolbar panel access-event-toolbar">
      <label class="search-field"><Search :size="16" /><input v-model="search" aria-label="搜索通行记录" placeholder="搜索人员、凭证、门点或原因" /></label>
      <label class="access-filter-label"><span>通行结果</span><select v-model="eventFilter" aria-label="按通行结果筛选"><option value="all">全部结果</option><option value="denied">拒绝通行</option><option value="accepted">允许通行</option></select></label>
      <span class="access-toolbar-count">{{ realFilteredEvents.length }} 条记录</span>
    </section>
    <section class="panel table-panel access-management-table">
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>发生时间</th><th>人员 / 凭证</th><th>门点</th><th>事件类型</th><th>判定结果</th><th>判定说明</th></tr></thead>
          <tbody>
            <tr v-for="event in realFilteredEvents" :key="event.eventId">
              <td class="access-event-time">{{ new Date(event.occurredAt).toLocaleString('zh-CN', { hour12: false }) }}</td>
              <td><strong>{{ event.subjectRef || '系统事件' }}</strong><small class="cell-subtext">{{ event.credentialRef || event.sourceId }}</small></td>
              <td>{{ event.doorId || event.scopeRef || '—' }}</td>
              <td>{{ event.eventType }}</td>
              <td><span class="access-result" :class="event.outcome === 'ALLOWED' || event.outcome === 'SUCCESS' || event.outcome === 'GRANTED' ? 'access-result--ok' : 'access-result--warning'"><i />{{ event.outcome }}</span></td>
              <td>{{ event.reasonCode || '—' }}</td>
            </tr>
            <tr v-if="!realLoading && !realFilteredEvents.length"><td colspan="6" class="empty-state">暂无门禁审计记录。</td></tr>
          </tbody>
        </table>
      </div>
      <div class="table-footer"><span>{{ realLoading ? '正在加载…' : '近 7 天审计记录' }}</span><span class="access-pagination">共 {{ realFilteredEvents.length }} 条</span></div>
    </section>
  </template>
</template>

<style scoped>
.access-asset-tabs {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin-bottom: 12px;
  padding: 10px 14px;
}

.access-asset-form {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  align-items: end;
  gap: 12px;
  margin-bottom: 12px;
  padding: 16px;
}

.access-asset-form .section-title {
  grid-column: 1 / -1;
  margin-bottom: 0;
}

.access-asset-form .field-label {
  display: grid;
  gap: 7px;
}

@media (max-width: 760px) {
  .access-asset-tabs {
    align-items: flex-start;
    flex-direction: column;
  }

  .access-asset-form {
    grid-template-columns: 1fr;
  }
}
</style>
