<script setup lang="ts">
import { ArrowRight, CalendarDays, CreditCard, ShieldAlert } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type MyCard } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const cards = ref<MyCard[]>(session.isDemo
  ? [{ cardId: 'demo-2086', issuer: '校园一卡通服务中心', status: 'ACTIVE' }]
  : [])
const selectedId = ref(cards.value[0]?.cardId ?? '')
const card = computed(() => cards.value.find(item => item.cardId === selectedId.value))
const loading = ref(!session.isDemo)
const saving = ref(false)
const loadError = ref('')
const actionError = ref('')
const message = ref('')
const confirmation = ref<{ cardId: string; targetStatus: 'ACTIVE' | 'LOST'; operationId: string }>()
const labels: Record<MyCard['status'], string> = { ACTIVE: '正常', LOST: '已挂失', FROZEN: '已冻结', CANCELLED: '已注销' }

onMounted(() => {
  if (!session.isDemo) void loadCards()
})

async function loadCards(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    cards.value = await portalApi.getMyCards()
    if (!card.value) selectedId.value = cards.value[0]?.cardId ?? ''
  } catch (cause) {
    loadError.value = cause instanceof Error ? cause.message : '卡片信息读取失败。'
  } finally {
    loading.value = false
  }
}

function cardSuffix(cardId: string): string {
  return cardId.slice(session.isDemo ? -4 : -8).toUpperCase()
}

function requestCardAction(): void {
  if (card.value?.status !== 'ACTIVE' && card.value?.status !== 'LOST') return
  confirmation.value = {
    cardId: card.value.cardId,
    targetStatus: card.value.status === 'LOST' ? 'ACTIVE' : 'LOST',
    operationId: crypto.randomUUID(),
  }
  actionError.value = ''
  message.value = ''
}

async function applyCardAction(): Promise<void> {
  const action = confirmation.value
  const current = card.value
  if (!action || current?.cardId !== action.cardId || saving.value) return
  const lost = action.targetStatus === 'LOST'
  saving.value = true
  actionError.value = ''
  try {
    const updated = session.isDemo
      ? { ...current, status: action.targetStatus }
      : await portalApi.changeMyCardStatus(action.cardId, {
          operationId: action.operationId,
          targetStatus: action.targetStatus,
          reason: lost ? '持卡人自助挂失' : '持卡人自助解挂',
        })
    cards.value = cards.value.map(item => item.cardId === updated.cardId ? updated : item)
    message.value = lost ? '卡片已挂失。' : '卡片已解除挂失。'
    confirmation.value = undefined
  } catch (cause) {
    actionError.value = cause instanceof Error ? cause.message : '卡片状态更新失败，请重试。'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <PageHeading title="卡片服务" description="查看校园卡状态，办理挂失或解挂。" />
  <p v-if="message" class="success-inline" role="status">{{ message }}</p>

  <section v-if="loading" class="panel loading-state" aria-busy="true">正在读取校园卡…</section>
  <section v-else-if="loadError" class="panel empty-state">
    <p class="error-inline" role="alert">{{ loadError }}</p>
    <button class="button button--secondary" type="button" @click="loadCards">重新加载</button>
  </section>
  <section v-else-if="card" class="user-card-workspace" aria-label="关联校园卡">
    <article class="user-card-face" :class="{ 'user-card-face--suspended': card.status !== 'ACTIVE' }">
      <div class="user-card-face__top">
        <span>校园一卡通</span>
        <span class="card-face-icon"><CreditCard :size="20" aria-hidden="true" /></span>
      </div>
      <div class="user-card-face__name">{{ card.issuer }}</div>
      <p class="user-card-face__number">编号末尾 {{ cardSuffix(card.cardId) }}</p>
      <div class="user-card-face__bottom">
        <span>卡片状态</span>
        <span class="card-face-status"><i aria-hidden="true" />{{ labels[card.status] }}</span>
      </div>
    </article>

    <article class="panel user-card-summary">
      <h2>卡片管理</h2>
      <label v-if="cards.length > 1" class="field-label card-picker">
        选择卡片
        <select v-model="selectedId" class="real-select" @change="message = ''">
          <option v-for="item in cards" :key="item.cardId" :value="item.cardId">
            {{ item.issuer }} · {{ cardSuffix(item.cardId) }} · {{ labels[item.status] }}
          </option>
        </select>
      </label>
      <p v-if="card.status === 'ACTIVE'">卡片遗失时可先挂失，暂停校园卡消费。</p>
      <p v-else-if="card.status === 'LOST'">卡片已停止消费。找回卡片后，可在此解除挂失。</p>
      <p v-else>如需继续使用校园卡，请联系一卡通服务中心。</p>
      <div v-if="card.status === 'ACTIVE' || card.status === 'LOST'" class="card-management-actions">
        <button
          :class="['button', card.status === 'ACTIVE' ? 'button--secondary user-card-danger-action' : 'button--primary']"
          type="button"
          @click="requestCardAction"
        >
          <ShieldAlert v-if="card.status === 'ACTIVE'" :size="15" aria-hidden="true" />
          {{ card.status === 'ACTIVE' ? '挂失卡片' : '解除挂失' }}
        </button>
      </div>
    </article>
  </section>
  <section v-else class="panel empty-state">
    <CreditCard :size="26" aria-hidden="true" />
    <h2>尚未绑定校园卡</h2>
    <p>可以提交领卡预约，办理后在此查看卡片。</p>
    <RouterLink class="button button--primary" to="/me/services?section=pickup">预约领卡 <ArrowRight :size="15" aria-hidden="true" /></RouterLink>
  </section>

  <section v-if="card" class="panel user-card-help">
    <span class="user-card-help__icon"><CalendarDays :size="19" aria-hidden="true" /></span>
    <div>
      <h2>领卡与补办</h2>
      <p>在线预约领卡。补办实体卡可前往一卡通服务中心。</p>
    </div>
    <RouterLink class="button button--secondary" to="/me/services?section=pickup">预约领卡 <ArrowRight :size="15" aria-hidden="true" /></RouterLink>
  </section>

  <PortalDialog
    v-if="confirmation"
    :title="confirmation.targetStatus === 'LOST' ? '确认挂失卡片？' : '确认解除挂失？'"
    alert
    :busy="saving"
    @close="confirmation = undefined"
  >
    <p class="card-dialog-copy">
      {{ confirmation.targetStatus === 'LOST' ? '挂失后，这张校园卡将暂停消费。' : '解挂后，这张校园卡将恢复消费。' }}
    </p>
    <p v-if="actionError" class="error-inline" role="alert">{{ actionError }}</p>
    <div class="card-dialog-actions">
      <button class="button button--secondary" type="button" :disabled="saving" @click="confirmation = undefined">取消</button>
      <button class="button" :class="confirmation.targetStatus === 'LOST' ? 'button--danger' : 'button--primary'" type="button" :disabled="saving" @click="applyCardAction">
        {{ saving ? '正在处理…' : confirmation.targetStatus === 'LOST' ? '确认挂失' : '确认解挂' }}
      </button>
    </div>
  </PortalDialog>
</template>

<style scoped>
.user-card-workspace {
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.06fr);
  gap: 20px;
}
.user-card-face { min-height: 220px; padding: 22px; }
.card-face-icon { display: grid; width: 36px; height: 36px; place-items: center; border-radius: 8px; background: rgb(255 255 255 / 12%); }
.user-card-face__name { margin-top: 16px; font-size: 21px; letter-spacing: 0; overflow-wrap: anywhere; }
.user-card-face__number { margin: 6px 0 18px; color: rgb(255 255 255 / 83%); font-size: 13px; }
.user-card-face__bottom { min-height: 32px; }
.card-face-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 6px;
  background: rgb(255 255 255 / 13%);
  color: white;
  font-weight: 600;
}
.card-face-status i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }
.user-card-summary { display: flex; flex-direction: column; padding: 22px; }
.user-card-summary h2 { margin: 0; font-size: 18px; }
.user-card-summary > p { margin: 12px 0 20px; color: var(--ink-soft); font-size: 14px; }
.card-picker { margin: 12px 0 0; color: var(--ink-soft); }
.card-picker select { display: block; width: 100%; min-width: 0; margin: 5px 0 0; }
.card-management-actions { margin-top: auto; }
.user-card-help { gap: 12px; margin-top: 16px; padding: 14px 18px; }
.user-card-help h2 { margin: 0; font-size: 15px; }
.user-card-help p { margin: 3px 0 0; color: var(--ink-soft); font-size: 13px; }
.user-card-help .text-link { flex-shrink: 0; }
.card-dialog-copy { margin: 0 0 16px; color: var(--ink-soft); }
.card-dialog-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 8px; }

@media (max-width: 820px) {
  .user-card-workspace { grid-template-columns: minmax(0, 1fr); gap: 12px; }
}
@media (max-width: 480px) {
  .user-card-face, .user-card-summary, .user-card-help { padding: 16px; }
  .user-card-face { min-height: 196px; }
  .user-card-help { flex-wrap: wrap; }
  .user-card-help > div { flex-basis: calc(100% - 52px); }
}
</style>
