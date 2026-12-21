<script setup lang="ts">
import { BadgeCheck, CalendarDays, KeyRound, ShieldAlert, Smartphone } from '@lucide/vue'
import { ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const suspended = ref(false)
const confirmAction = ref<'suspend' | 'resume'>()
const message = ref('')

function applyCardAction(): void {
  if (!confirmAction.value) return
  suspended.value = confirmAction.value === 'suspend'
  message.value = suspended.value
    ? '演示卡已挂失，样例中的消费和通行状态已暂停。'
    : '演示卡已解挂，可以继续模拟使用。'
  confirmAction.value = undefined
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading
      eyebrow="个人中心 / 校园卡"
      title="卡片服务"
      description="查看卡片状态、有效期与常用安全设置。"
    />
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>

    <section class="user-card-workspace">
      <article class="user-card-face" :class="{ 'user-card-face--suspended': suspended }">
        <div class="user-card-face__top">
          <span>校园一卡通</span><span class="user-card-seal">校</span>
        </div>
        <div class="user-card-face__name">林知远</div>
        <div class="user-card-face__number">•••• &nbsp; •••• &nbsp; •••• &nbsp; 2086</div>
        <div class="user-card-face__bottom">
          <span>学生卡 · 本科生</span><span>有效期至 2028.06</span>
        </div>
        <div v-if="suspended" class="user-card-lock"><ShieldAlert :size="14" /> 已挂失</div>
      </article>

      <article class="panel user-card-summary">
        <div class="section-title">
          <div>
            <span class="eyebrow">卡片状态</span>
            <h2>{{ suspended ? '当前已挂失' : '卡片正常' }}</h2>
          </div>
          <span :class="['card-status-tag', { 'card-status-tag--suspended': suspended }]">{{
            suspended ? '已暂停使用' : '正常使用'
          }}</span>
        </div>
        <p>
          {{
            suspended
              ? '实体卡和手机 NFC 凭证暂不可用于消费与通行。'
              : '实体校园卡和已开通的手机 NFC 凭证均可正常使用。'
          }}
        </p>
        <dl class="user-card-facts">
          <div>
            <dt>卡片类型</dt>
            <dd>学生卡</dd>
          </div>
          <div>
            <dt>发卡日期</dt>
            <dd>2024 年 9 月 2 日</dd>
          </div>
          <div>
            <dt>卡号</dt>
            <dd>•••• 2086</dd>
          </div>
        </dl>
        <button
          v-if="!suspended"
          class="button button--secondary user-card-danger-action"
          type="button"
          @click="confirmAction = 'suspend'"
        >
          挂失卡片
        </button>
        <button
          v-else
          class="button button--primary"
          type="button"
          @click="confirmAction = 'resume'"
        >
          解除挂失
        </button>
      </article>
    </section>

    <section class="user-card-details-grid">
      <article class="panel user-card-detail-panel">
        <div class="section-title">
          <div>
            <span class="eyebrow">使用方式</span>
            <h2>手机 NFC 凭证</h2>
          </div>
          <Smartphone :size="18" />
        </div>
        <div class="credential-row">
          <span class="credential-icon"><Smartphone :size="18" /></span>
          <div><strong>校园卡 NFC</strong><small>已开通 · 最近使用今天 08:14</small></div>
          <span class="credential-active"><i />可使用</span>
        </div>
        <div class="card-detail-hint">
          <KeyRound :size="15" /><span>手机凭证与校园卡共用一个账户余额，无需单独充值。</span>
        </div>
      </article>

      <article class="panel user-card-detail-panel">
        <div class="section-title">
          <div>
            <span class="eyebrow">账户保护</span>
            <h2>消费限额</h2>
          </div>
          <ShieldAlert :size="18" />
        </div>
        <div class="card-limit-row"><span>单笔消费提醒</span><strong>¥ 200.00</strong></div>
        <div class="card-limit-row"><span>每日消费上限</span><strong>¥ 500.00</strong></div>
        <p class="card-limit-note">当前样例中的限额来自学校账户策略。</p>
      </article>
    </section>

    <section class="panel user-card-help">
      <span class="user-card-help__icon"><CalendarDays :size="18" /></span>
      <div>
        <strong>需要补办校园卡？</strong>
        <p>挂失后携带有效证件前往一卡通服务中心，或在开放服务的自助终端办理补卡。</p>
      </div>
      <BadgeCheck :size="17" />
    </section>

    <section
      v-if="confirmAction"
      class="panel user-card-confirm"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="card-action-title"
    >
      <span class="user-card-confirm__icon"><ShieldAlert :size="19" /></span>
      <div>
        <h2 id="card-action-title">
          {{ confirmAction === 'suspend' ? '确认挂失这张卡？' : '确认解除挂失？' }}
        </h2>
        <p>
          {{
            confirmAction === 'suspend'
              ? '挂失后样例卡片将暂停消费和门禁通行。'
              : '解挂后样例卡片将恢复消费和门禁通行。'
          }}
          此操作只更新演示页面状态。
        </p>
      </div>
      <div class="user-card-confirm__actions">
        <button class="button button--secondary" type="button" @click="confirmAction = undefined">
          返回</button
        ><button class="button button--primary" type="button" @click="applyCardAction">
          {{ confirmAction === 'suspend' ? '确认挂失' : '确认解挂' }}
        </button>
      </div>
    </section>
  </template>
  <template v-else>
    <PageHeading
      eyebrow="个人中心 / 校园卡"
      title="卡片服务"
      description="查看卡片状态与使用信息。"
    />
    <ApiPendingState />
  </template>
</template>
