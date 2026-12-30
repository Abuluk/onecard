<script setup lang="ts">
import { BellRing, Check, Mail, MessageSquareText, Smartphone } from '@lucide/vue'
import { onMounted, reactive, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'
import { portalApi, type NotificationPreferences } from '@/api/portal'

const session = useSessionStore()
const feedback = useFeedbackStore()
const preferences = reactive({ lowBalance: true, recharge: true, consumption: false })
const realPreferences = ref<NotificationPreferences[]>([])
const loading = ref(true)
const error = ref('')
const saving = reactive(new Set<string>())
const defaultPreferences: NotificationPreferences[] = ['CONSUMPTION_RECEIPT', 'RISK_REVIEW_RESULT', 'PAYMENT_STATUS']
  .flatMap(eventType => ['SMS', 'PUSH'].map(channel => ({
    eventType: eventType as NotificationPreferences['eventType'],
    channel: channel as NotificationPreferences['channel'],
    enabled: true,
  })))

const notificationGroups = [
  { type: 'CONSUMPTION_RECEIPT', title: '消费提醒', description: '查看校园卡交易结果', icon: BellRing },
  { type: 'PAYMENT_STATUS', title: '充值与退款状态', description: '跟进支付、入账和退款进度', icon: MessageSquareText },
  { type: 'RISK_REVIEW_RESULT', title: '风险审核结果', description: '接收风险审核决定', icon: Mail },
] as const

function channelLabel(channel: NotificationPreferences['channel']): string {
  return channel === 'SMS' ? '短信' : channel === 'PUSH' ? '站内推送' : '模板通知'
}

onMounted(() => {
  if (!session.isDemo) void loadPreferences()
})

async function loadPreferences(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const saved = await portalApi.getNotificationPreferences()
    realPreferences.value = [
      ...saved,
      ...defaultPreferences.filter((item) => !saved.some((preference) => preferenceKey(preference) === preferenceKey(item))),
    ]
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '通知偏好读取失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}

function savePreferences(): void {
  feedback.showMessage('演示模式下，通知偏好只在当前页面生效。')
}

async function saveRealPreference(preference: NotificationPreferences): Promise<void> {
  const key = preferenceKey(preference)
  if (saving.has(key)) return
  saving.add(key)
  error.value = ''
  try {
    const saved = await portalApi.saveNotificationPreference(preference)
    const index = realPreferences.value.findIndex((item) => item.eventType === saved.eventType && item.channel === saved.channel)
    if (index >= 0) realPreferences.value[index] = saved
    feedback.showMessage('通知设置已保存')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '通知偏好保存失败，请稍后重试。'
  } finally {
    saving.delete(key)
  }
}

function preferenceKey(preference: NotificationPreferences): string {
  return preference.eventType + ':' + preference.channel
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="消息管理" title="通知偏好" description="管理账户提醒的接收方式，及时了解卡片动态。">
      <button class="button button--primary" type="button" @click="savePreferences"><Check :size="16" /> 保存设置</button>
    </PageHeading>

    <div class="settings-layout">
      <section class="panel settings-panel">
        <div class="settings-section-head"><span class="settings-icon settings-icon--violet"><BellRing :size="19" /></span><div><h2>提醒类型</h2><p>选择需要接收的校园卡通知</p></div></div>
        <label class="setting-row"><span><strong>余额不足提醒</strong><small>余额低于 ¥50 时提醒我</small></span><span class="switch"><input v-model="preferences.lowBalance" type="checkbox" /><i /></span></label>
        <label class="setting-row"><span><strong>充值到账通知</strong><small>充值成功或退款到账时提醒我</small></span><span class="switch"><input v-model="preferences.recharge" type="checkbox" /><i /></span></label>
        <label class="setting-row"><span><strong>每笔消费提醒</strong><small>校园卡发生消费时发送通知</small></span><span class="switch"><input v-model="preferences.consumption" type="checkbox" /><i /></span></label>
      </section>

      <section class="panel settings-panel">
        <div class="settings-section-head"><span class="settings-icon settings-icon--blue"><MessageSquareText :size="19" /></span><div><h2>接收渠道</h2><p>通知偏好与学校实际开通渠道有关</p></div></div>
        <div class="channel-list">
          <label class="channel-row channel-row--selected"><span class="channel-row__icon"><Smartphone :size="18" /></span><span><strong>站内通知</strong><small>登录服务平台后查看</small></span><span class="channel-selected"><Check :size="14" /></span></label>
          <label class="channel-row"><span class="channel-row__icon"><MessageSquareText :size="18" /></span><span><strong>短信</strong><small>发送至 138****2086</small></span><input type="checkbox" checked /></label>
          <label class="channel-row"><span class="channel-row__icon"><Mail :size="18" /></span><span><strong>电子邮件</strong><small>发送至 l***@campus.edu.cn</small></span><input type="checkbox" /></label>
        </div>
      </section>
    </div>
    <p class="privacy-note">通知中不会包含完整卡号、密码或其他敏感凭据。</p>
  </template>
  <template v-else>
    <PageHeading eyebrow="消息管理" title="通知偏好" description="按提醒类型选择接收渠道，修改后自动保存。" />
    <section v-if="loading" class="panel loading-state" role="status">正在读取通知偏好…</section>
    <section v-else-if="error && !realPreferences.length" class="panel error-state">
      <p role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="loadPreferences">重新加载</button>
    </section>
    <template v-else>
      <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
      <div class="notification-groups">
        <section v-for="group in notificationGroups" :key="group.type" class="panel settings-panel">
          <div class="settings-section-head">
            <span class="settings-icon settings-icon--blue"><component :is="group.icon" :size="19" aria-hidden="true" /></span>
            <div><h2>{{ group.title }}</h2><p>{{ group.description }}</p></div>
          </div>
          <label v-for="item in realPreferences.filter(row => row.eventType === group.type)"
            :key="preferenceKey(item)" class="setting-row">
            <span><strong>{{ channelLabel(item.channel) }}</strong><small>{{ saving.has(preferenceKey(item)) ? '正在保存…' : item.enabled ? '已启用' : '已关闭' }}</small></span>
            <span class="switch">
              <input type="checkbox" role="switch" :checked="item.enabled" :aria-label="group.title + ' · ' + channelLabel(item.channel)"
                :disabled="saving.has(preferenceKey(item))" @click.prevent="saveRealPreference({ ...item, enabled: !item.enabled })" />
              <i aria-hidden="true" />
            </span>
          </label>
        </section>
      </div>
    </template>
  </template>
</template>

<style scoped>
.notification-groups { display: grid; gap: 16px; grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr)); }
.notification-groups .switch input { inset: 0; z-index: 1; width: 100%; height: 100%; margin: 0; cursor: pointer; }
.notification-groups .switch input:focus-visible + i { outline: 3px solid #427dcd; outline-offset: 3px; }
</style>
