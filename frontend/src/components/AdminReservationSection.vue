<script setup lang="ts">
import { computed, reactive, ref } from 'vue'

import { portalApi, type AdminCard, type AdminReservation } from '@/api/portal'

const props = defineProps<{ accountId: string; cards: AdminCard[] }>()
const emit = defineEmits<{ changed: [] }>()
const draft = reactive({ cardId: '', terminalId: '', amount: '', expiresAt: '', tokenVersion: 1 })
const release = reactive({ amount: '', reason: '' })
const activeCards = computed(() => props.cards.filter(({ status }) => status === 'ACTIVE'))
const reservation = ref<AdminReservation>()
const hasRemaining = computed(() => Number(reservation.value?.remainingAmount) > 0)
const creating = ref(false)
const releasing = ref(false)
const createKey = ref('')
const releaseKey = ref('')
const error = ref('')

async function createReservation(): Promise<void> {
  if (creating.value || hasRemaining.value || !activeCards.value.some(({ cardId }) => cardId === draft.cardId)) return
  creating.value = true
  error.value = ''
  createKey.value ||= crypto.randomUUID()
  try {
    reservation.value = await portalApi.createAdminReservation(props.accountId, {
      operationId: createKey.value,
      cardId: draft.cardId,
      terminalId: draft.terminalId.trim(),
      amount: draft.amount,
      expiresAt: draft.expiresAt ? new Date(draft.expiresAt).toISOString() : null,
      tokenVersion: draft.tokenVersion,
    })
    release.amount = reservation.value.remainingAmount
    release.reason = ''
    createKey.value = ''
    emit('changed')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '创建资金预留失败。'
  } finally {
    creating.value = false
  }
}

async function releaseReservation(): Promise<void> {
  if (!reservation.value || !hasRemaining.value || releasing.value || !release.reason.trim()) return
  releasing.value = true
  error.value = ''
  releaseKey.value ||= crypto.randomUUID()
  try {
    reservation.value = await portalApi.releaseAdminReservation(reservation.value.reservationId, {
      operationId: releaseKey.value,
      amount: release.amount,
      reason: release.reason.trim(),
    })
    release.amount = reservation.value.remainingAmount
    releaseKey.value = ''
    emit('changed')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '释放资金预留失败。'
  } finally {
    releasing.value = false
  }
}
</script>

<template>
  <details class="panel admin-create-panel">
    <summary>终端资金预留</summary>
    <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    <p v-if="!activeCards.length" class="muted">创建预留需要选择关联的正常卡片。</p>
    <form v-else-if="!hasRemaining" class="admin-form-grid" @submit.prevent="createReservation">
      <label class="field-label">关联卡片
        <select v-model="draft.cardId" name="cardId" class="real-select" required :disabled="!!createKey">
          <option value="" disabled>选择卡片</option>
          <option v-for="card in activeCards" :key="card.cardId" :value="card.cardId">{{ card.issuer }} · {{ card.cardId }}</option>
        </select>
      </label>
      <label class="field-label">终端编号<input v-model="draft.terminalId" name="terminalId" class="real-select" maxlength="128" required :disabled="!!createKey" /></label>
      <label class="field-label">预留金额<input v-model="draft.amount" name="reserveAmount" class="real-select" inputmode="decimal" placeholder="0.00" pattern="(?!0+\.00$)\d{1,17}\.\d{2}" maxlength="20" required :disabled="!!createKey" /></label>
      <label class="field-label">失效时间<input v-model="draft.expiresAt" class="real-select" type="datetime-local" :disabled="!!createKey" /></label>
      <label class="field-label">策略版本<input v-model.number="draft.tokenVersion" class="real-select" type="number" min="1" step="1" required :disabled="!!createKey" /></label>
      <div class="admin-form-actions">
        <button class="button button--primary" type="submit" :disabled="creating">{{ createKey ? '重试创建预留' : '创建预留' }}</button>
        <button v-if="createKey" class="button button--quiet" type="button" :disabled="creating" @click="createKey = ''">编辑预留信息</button>
      </div>
    </form>
    <p v-if="reservation" role="status">预留编号 {{ reservation.reservationId }} · 剩余 ¥{{ reservation.remainingAmount }}</p>
    <form v-if="hasRemaining" class="admin-form-grid" @submit.prevent="releaseReservation">
      <label class="field-label">释放金额<input v-model="release.amount" class="real-select" inputmode="decimal" pattern="(?!0+\.00$)\d{1,17}\.\d{2}" maxlength="20" required :disabled="!!releaseKey" /></label>
      <label class="field-label">释放原因<input v-model="release.reason" name="releaseReason" class="real-select" maxlength="256" required :disabled="!!releaseKey" /></label>
      <div class="admin-form-actions">
        <button class="button button--primary" type="submit" :disabled="releasing">{{ releaseKey ? '重试释放预留' : '释放预留' }}</button>
        <button v-if="releaseKey" class="button button--quiet" type="button" :disabled="releasing" @click="releaseKey = ''">编辑释放信息</button>
      </div>
    </form>
  </details>
</template>
