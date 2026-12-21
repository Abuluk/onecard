<script setup lang="ts">
import {
  ArrowRight,
  CircleAlert,
  CircleCheck,
  Clock3,
  DoorOpen,
  Radio,
  ShieldCheck,
  UsersRound,
} from '@lucide/vue'
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const selectedPeriod = ref<'today' | 'week'>('today')
const summary = computed(() =>
  selectedPeriod.value === 'today'
    ? { accepted: '12,486', denied: '23', peak: '08:12', online: '46 / 48' }
    : { accepted: '84,209', denied: '196', peak: '08:05', online: '46 / 48' },
)

const latestEvents = [
  {
    time: '12:42:18',
    person: '林知远',
    identity: '2023201846',
    door: '图书馆 · 东侧入口',
    result: '允许通行',
    tone: 'ok',
    method: '校园卡',
  },
  {
    time: '12:41:56',
    person: '周老师',
    identity: '教职工 · 人文学院',
    door: '行政楼 · 1 号门',
    result: '允许通行',
    tone: 'ok',
    method: '手机 NFC',
  },
  {
    time: '12:40:31',
    person: '访客二维码',
    identity: '访客预约 · 0938',
    door: '校史馆 · 正门',
    result: '权限已过期',
    tone: 'warning',
    method: '二维码',
  },
  {
    time: '12:39:04',
    person: '陈雨桐',
    identity: '2024100321',
    door: '实验楼 · 西侧入口',
    result: '允许通行',
    tone: 'ok',
    method: '校园卡',
  },
]

const areas = [
  {
    name: '教学区',
    detail: '东区 18 个门点',
    online: 18,
    total: 18,
    activity: '通行正常',
    tone: 'normal',
  },
  {
    name: '生活区',
    detail: '宿舍与食堂 14 个门点',
    online: 13,
    total: 14,
    activity: '3 号宿舍楼离线',
    tone: 'attention',
  },
  {
    name: '图书馆与场馆',
    detail: '公共场馆 16 个门点',
    online: 15,
    total: 16,
    activity: '1 个门点需检查',
    tone: 'attention',
  },
]
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading
      eyebrow="门禁管理 / 今日概况"
      title="校园通行"
      description="监看门区运行状态、通行趋势与异常事件。"
    >
      <div class="segmented-control" role="group" aria-label="统计周期">
        <button
          :class="{ 'is-selected': selectedPeriod === 'today' }"
          type="button"
          @click="selectedPeriod = 'today'"
        >
          今日
        </button>
        <button
          :class="{ 'is-selected': selectedPeriod === 'week' }"
          type="button"
          @click="selectedPeriod = 'week'"
        >
          近 7 天
        </button>
      </div>
    </PageHeading>

    <section class="access-stat-grid" aria-label="通行数据摘要">
      <article class="access-stat access-stat--primary">
        <span class="access-stat__label"><UsersRound :size="16" /> 放行人次</span>
        <strong>{{ summary.accepted }}</strong>
        <small>同比上一周期 <b>+4.8%</b></small>
        <div class="access-sparkline" aria-hidden="true">
          <i
            v-for="height in [28, 46, 35, 58, 42, 74, 55, 86, 62, 78, 54, 68]"
            :key="height"
            :style="{ height: `${height}%` }"
          />
        </div>
      </article>
      <article class="access-stat">
        <span class="access-stat__label"><CircleAlert :size="16" /> 拒绝通行</span>
        <strong>{{ summary.denied }}<small> 次</small></strong>
        <small>主要为权限时段不符</small>
        <div class="access-stat__foot">
          <span class="status-dot status-dot--amber" /> 已自动记录原因
        </div>
      </article>
      <article class="access-stat">
        <span class="access-stat__label"><Radio :size="16" /> 在线控制器</span>
        <strong>{{ summary.online }}</strong>
        <small>最近心跳 12:42:10</small>
        <div class="access-stat__foot"><span class="status-dot" /> 设备连接正常</div>
      </article>
      <article class="access-stat">
        <span class="access-stat__label"><Clock3 :size="16" /> 今日高峰</span>
        <strong>{{ summary.peak }}</strong>
        <small>教学楼 · 上午入校</small>
        <div class="access-stat__foot"><DoorOpen :size="14" /> 通行集中在东区入口</div>
      </article>
    </section>

    <section class="access-overview-grid">
      <article class="panel access-area-panel">
        <div class="section-title">
          <div>
            <span class="eyebrow">设备运行</span>
            <h2>门区状态</h2>
          </div>
          <RouterLink class="text-link" to="/access/doors"
            >全部门点 <ArrowRight :size="15"
          /></RouterLink>
        </div>
        <div class="access-area-list">
          <div v-for="area in areas" :key="area.name" class="access-area-row">
            <span class="access-area-icon"><DoorOpen :size="18" /></span>
            <div class="access-area-copy">
              <strong>{{ area.name }}</strong><small>{{ area.detail }}</small>
            </div>
            <div
              class="access-area-meter"
              :aria-label="`${area.online} 个在线，共 ${area.total} 个`"
            >
              <span :style="{ width: `${(area.online / area.total) * 100}%` }" />
            </div>
            <div class="access-area-status" :class="`access-area-status--${area.tone}`">
              <strong>{{ area.online }} / {{ area.total }}</strong
              ><small>{{ area.activity }}</small>
            </div>
          </div>
        </div>
        <RouterLink class="access-text-action" to="/access/doors"
          >查看门点与控制器 <ArrowRight :size="15"
        /></RouterLink>
        <RouterLink class="access-text-action" to="/access/groups"
          >管理门组与人员授权 <ArrowRight :size="15"
        /></RouterLink>
      </article>

      <article class="panel access-note-panel">
        <div class="section-title">
          <div>
            <span class="eyebrow">待跟进</span>
            <h2>运行提醒</h2>
          </div>
          <span class="notice-count">2</span>
        </div>
        <div class="access-notice access-notice--amber">
          <span class="access-notice__icon"><Radio :size="17" /></span>
          <div>
            <strong>设备连接中断</strong>
            <p>生活区 · 3 号宿舍楼北门</p>
            <small>最后心跳 12:21 · 已离线 21 分钟</small>
          </div>
          <RouterLink to="/access/doors" aria-label="查看 3 号宿舍楼北门"
            ><ArrowRight :size="16"
          /></RouterLink>
        </div>
        <div class="access-notice">
          <span class="access-notice__icon access-notice__icon--blue"
            ><ShieldCheck :size="17"
          /></span>
          <div>
            <strong>策略将在近期到期</strong>
            <p>实验楼 · 高安全区域策略</p>
            <small>有效期至 12 月 24 日</small>
          </div>
          <RouterLink to="/access/doors" aria-label="查看实验楼门禁策略"
            ><ArrowRight :size="16"
          /></RouterLink>
        </div>
        <div class="access-safe-note"><CircleCheck :size="15" /> 消防联动状态正常</div>
      </article>
    </section>

    <section class="panel access-events-panel">
      <div class="section-title">
        <div>
          <span class="eyebrow">实时事件</span>
          <h2>最近通行</h2>
        </div>
        <RouterLink class="text-link" to="/access/events"
          >全部记录 <ArrowRight :size="15"
        /></RouterLink>
      </div>
      <div class="table-scroll">
        <table class="data-table access-events-table">
          <thead>
            <tr>
              <th>时间</th>
              <th>人员 / 凭证</th>
              <th>门点</th>
              <th>方式</th>
              <th>结果</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="event in latestEvents" :key="event.time">
              <td class="access-event-time">{{ event.time }}</td>
              <td>
                <strong>{{ event.person }}</strong><small class="cell-subtext">{{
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
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </template>
  <template v-else>
    <PageHeading
      eyebrow="门禁管理 / 今日概况"
      title="校园通行"
      description="查看门区运行状态、通行趋势与异常事件。"
    />
    <ApiPendingState />
  </template>
</template>
