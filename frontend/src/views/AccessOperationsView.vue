<script setup lang="ts">
import { ArrowDownToLine, Search, ShieldCheck, SlidersHorizontal } from '@lucide/vue'
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'

import PageHeading from '@/components/PageHeading.vue'
import ApiPendingState from '@/components/ApiPendingState.vue'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const session = useSessionStore()
const section = computed(() => (route.meta.section === 'events' ? 'events' : 'doors'))
const search = ref('')
const eventFilter = ref('all')
const doorFilter = ref('all')

const doors = ref([
  {
    id: 'LIB-E-01',
    name: '图书馆东侧入口',
    area: '图书馆',
    controller: 'AC-240318-01',
    status: '在线',
    policy: '师生通行 · 全天',
    lastSeen: '12:42:10',
    state: 'online',
  },
  {
    id: 'DORM-3-N',
    name: '3 号宿舍楼北门',
    area: '生活区',
    controller: 'AC-240112-07',
    status: '离线',
    policy: '本楼住宿人员',
    lastSeen: '12:21:04',
    state: 'offline',
  },
  {
    id: 'LAB-W-02',
    name: '实验楼西侧入口',
    area: '教学区',
    controller: 'AC-240425-03',
    status: '在线',
    policy: '实验室授权人员',
    lastSeen: '12:41:57',
    state: 'online',
  },
  {
    id: 'ADMIN-1',
    name: '行政楼 1 号门',
    area: '行政区',
    controller: 'AC-231208-11',
    status: '在线',
    policy: '教职工 · 工作日',
    lastSeen: '12:42:02',
    state: 'online',
  },
  {
    id: 'GYM-S-01',
    name: '体育馆南入口',
    area: '公共场馆',
    controller: 'AC-240901-02',
    status: '维护中',
    policy: '活动预约人员',
    lastSeen: '11:58:42',
    state: 'maintenance',
  },
  {
    id: 'CANTEEN-2',
    name: '二食堂员工通道',
    area: '生活区',
    controller: 'AC-240410-09',
    status: '在线',
    policy: '食堂工作人员',
    lastSeen: '12:39:18',
    state: 'online',
  },
])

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

function resetFilters(): void {
  search.value = ''
  doorFilter.value = 'all'
}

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
        description="按校区区域核对门点状态、控制器连接和当前通行策略。"
      >
        <button class="button button--secondary" type="button" @click="resetFilters">
          重置筛选
        </button>
      </PageHeading>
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
              <tr v-for="door in filteredDoors" :key="door.id">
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
                </td>
              </tr>
              <tr v-if="!filteredDoors.length">
                <td colspan="7" class="empty-state">没有符合条件的门点。</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="table-footer">
          <span>演示数据 · 变更只保存在当前页面</span
          ><span class="access-pagination">第 1 页 · 共 {{ filteredDoors.length }} 条</span>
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
    />
    <ApiPendingState />
  </template>
</template>
