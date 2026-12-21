<script setup lang="ts">
import {
  ArrowRight,
  BadgeCheck,
  CalendarDays,
  ClipboardCheck,
  CreditCard,
  RefreshCw,
  ShieldAlert,
  WalletCards,
} from '@lucide/vue'
import { ref } from 'vue'
import { RouterLink } from 'vue-router'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import SelfServiceActionDialog, {
  type ServiceAction,
} from '@/components/SelfServiceActionDialog.vue'
import SelfServicePickupPanel from '@/components/SelfServicePickupPanel.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const dialogAction = ref<ServiceAction>()
const message = ref('')
const recentRequests = ref([
  {
    time: '12 月 18 日 14:32',
    name: '消费限额调整',
    detail: '每日上限调整至 ¥500',
    status: '已受理',
  },
  {
    time: '12 月 12 日 09:16',
    name: '校园卡预约补办',
    detail: '东区一卡通服务中心',
    status: '待领取',
  },
])

const actionTitle: Record<ServiceAction, string> = {
  activation: '旧卡激活',
  correction: '卡片校正',
  limit: '消费限额',
  password: '修改交易密码',
}

function addRequest(name: string, detail: string, status: string): void {
  recentRequests.value = [{ time: '刚刚', name, detail, status }, ...recentRequests.value]
}

function addReservation(detail: string): void {
  addRequest('校园卡预约领卡', detail, '待核验')
  message.value = '预约码已生成。请在有效期内到所选自助终端出示二维码并完成身份核验。'
}

function verifyPickup(): void {
  recentRequests.value = recentRequests.value.map((item) =>
    item.name === '校园卡预约领卡' && item.status === '待核验'
      ? { ...item, status: '已核验' }
      : item,
  )
}

function completeAction(result: { action: ServiceAction; detail: string }): void {
  const title = actionTitle[result.action]
  addRequest(title, result.detail, '模拟受理')
  message.value = `${title}已提交，样例状态更新为“模拟受理”。`
  dialogAction.value = undefined
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading
      eyebrow="个人中心 / 自助服务"
      title="办事服务"
      description="在线办理校园卡业务，或使用预约码在自助终端完成领卡。"
    />
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>

    <section class="self-service-grid">
      <SelfServicePickupPanel
        @reservation-created="addReservation"
        @pickup-verified="verifyPickup"
      />
      <article class="panel self-service-card-status">
        <div class="section-title">
          <div>
            <span class="eyebrow">当前校园卡</span>
            <h2>服务状态</h2>
          </div>
          <CreditCard :size="18" />
        </div>
        <div class="self-service-card-row">
          <span class="self-service-card-icon"><WalletCards :size="19" /></span>
          <div>
            <strong>林知远 · 学生卡</strong><small>卡号尾号 2086 · 有效期至 2028 年 6 月</small>
          </div>
          <span class="credential-active"><i />正常</span>
        </div>
        <div class="self-service-card-options">
          <RouterLink to="/me/cards">卡片挂失、解挂与补办 <ArrowRight :size="14" /></RouterLink
          ><RouterLink to="/me/transactions"
            >查询余额与账户流水 <ArrowRight :size="14"
          /></RouterLink>
        </div>
      </article>
    </section>

    <section class="panel self-service-actions-panel">
      <div class="section-title">
        <div>
          <span class="eyebrow">常用业务</span>
          <h2>卡务与账户服务</h2>
        </div>
        <span class="muted">演示操作仅保存在本页面</span>
      </div>
      <div class="self-service-action-grid">
        <button class="self-service-action" type="button" @click="dialogAction = 'activation'">
          <span class="self-service-action-icon"><RefreshCw :size="18" /></span
          ><span><strong>旧卡激活</strong><small>恢复可用状态并同步账户</small></span
          ><ArrowRight :size="15" />
        </button>
        <button class="self-service-action" type="button" @click="dialogAction = 'correction'">
          <span class="self-service-action-icon"><ClipboardCheck :size="18" /></span
          ><span><strong>卡片校正</strong><small>提交卡片信息或余额核对</small></span
          ><ArrowRight :size="15" />
        </button>
        <button class="self-service-action" type="button" @click="dialogAction = 'limit'">
          <span class="self-service-action-icon"><WalletCards :size="18" /></span
          ><span><strong>消费限额</strong><small>申请调整单笔或每日限额</small></span
          ><ArrowRight :size="15" />
        </button>
        <button class="self-service-action" type="button" @click="dialogAction = 'password'">
          <span class="self-service-action-icon"><KeyRound :size="18" /></span
          ><span><strong>修改交易密码</strong><small>更新校园卡交易凭证</small></span
          ><ArrowRight :size="15" />
        </button>
        <RouterLink class="self-service-action" to="/me/recharge"
          ><span class="self-service-action-icon"><CreditCard :size="18" /></span
          ><span><strong>账户充值</strong><small>通过已启用渠道补充余额</small></span
          ><ArrowRight :size="15"
        /></RouterLink>
        <RouterLink class="self-service-action" to="/me/cards"
          ><span class="self-service-action-icon"><ShieldAlert :size="18" /></span
          ><span><strong>挂失与补办</strong><small>保护卡内余额和通行权限</small></span
          ><ArrowRight :size="15"
        /></RouterLink>
      </div>
    </section>

    <section class="panel self-service-history">
      <div class="section-title">
        <div>
          <span class="eyebrow">办理进度</span>
          <h2>最近申请</h2>
        </div>
        <CalendarDays :size="17" />
      </div>
      <div class="self-service-request-list">
        <div
          v-for="item in recentRequests"
          :key="item.name + item.time"
          class="self-service-request"
        >
          <span class="self-service-request__icon"><BadgeCheck :size="16" /></span>
          <div>
            <strong>{{ item.name }}</strong
            ><small>{{ item.detail }} · {{ item.time }}</small>
          </div>
          <span
            class="voucher-status"
            :class="
              item.status === '待核验' || item.status === '待领取'
                ? 'voucher-status--pending'
                : 'voucher-status--active'
            "
            >{{ item.status }}</span
          >
        </div>
      </div>
    </section>

    <SelfServiceActionDialog
      v-if="dialogAction"
      :action="dialogAction"
      @close="dialogAction = undefined"
      @submit="completeAction"
    />
  </template>
  <template v-else>
    <PageHeading
      eyebrow="个人中心 / 自助服务"
      title="办事服务"
      description="在线办理校园卡业务和自助终端服务。"
    />
    <ApiPendingState />
  </template>
</template>
