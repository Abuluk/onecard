<script setup lang="ts">
import { reactive, ref, watch } from 'vue'

import { portalApi } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const emit = defineEmits<{
  reservationCreated: [detail: string]
  pickupVerified: []
}>()
const session = useSessionStore()
const today = new Date(Date.now() - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 10)

const application = reactive({
  cardType: '学生卡',
  pickupSite: '东区一卡通服务中心',
  pickupDate: today,
})
const reservationCode = ref('')
const scanCode = ref('')
const scanMessage = ref('')
const saving = ref(false)
const pendingOperationId = ref<string>()

watch(
  () => [application.cardType, application.pickupSite, application.pickupDate],
  () => {
    pendingOperationId.value = undefined
  },
)

async function createReservation(): Promise<void> {
  scanMessage.value = ''
  if (!session.isDemo) {
    saving.value = true
    pendingOperationId.value ??= crypto.randomUUID()
    try {
      const request = await portalApi.createSelfServiceRequest({
        operationId: pendingOperationId.value,
        requestType: 'CARD_PICKUP',
        detail: `${application.cardType} · 校园卡预约领卡`,
        pickupLocation: application.pickupSite,
        pickupDate: application.pickupDate,
      })
      pendingOperationId.value = undefined
      reservationCode.value = request.requestId
      scanMessage.value = '预约申请已提交。请保留预约编号并按所选日期前往服务点。'
      emit('reservationCreated', `${application.pickupSite} · ${application.pickupDate}`)
    } catch (cause) {
      scanMessage.value = cause instanceof Error ? cause.message : '预约申请提交失败。'
    } finally {
      saving.value = false
    }
    return
  }
  reservationCode.value = 'YK-6A21-9048'
  scanMessage.value = ''
  emit('reservationCreated', `${application.pickupSite} · ${application.pickupDate}`)
}

function verifyPickupCode(): void {
  if (scanCode.value.trim() !== reservationCode.value) {
    scanMessage.value = '未找到该预约码，请核对后重试。'
    return
  }
  scanMessage.value = '预约码核验通过。演示终端已记录领卡请求。'
  emit('pickupVerified')
}
</script>

<template>
  <article class="panel self-service-booking">
    <div class="section-title">
      <div>
        <span class="eyebrow">预约领卡</span>
        <h2>线上申请 · 终端领取</h2>
      </div>
      <span class="self-service-step-tag">自助办理</span>
    </div>
    <p class="self-service-lead">
      {{
        session.isDemo
          ? '提交领卡预约，系统生成一次性预约码。到校内自助终端后扫码并核验统一身份信息。'
          : '提交领卡预约后，系统记录所选领取服务点和预约日期。'
      }}
    </p>
    <div class="self-service-form-grid">
      <label class="field-label"
        >卡片类型<select v-model="application.cardType" class="real-select">
          <option>学生卡</option>
          <option>教职工卡</option>
          <option>临时访客卡</option>
        </select></label
      >
      <label class="field-label"
        >领取服务点<select v-model="application.pickupSite" class="real-select">
          <option>东区一卡通服务中心</option>
          <option>图书馆一层自助终端</option>
          <option>生活区服务大厅</option>
        </select></label
      >
      <label class="field-label"
        >预约日期<input v-model="application.pickupDate" class="real-select" type="date"
      /></label>
      <button class="button button--primary" type="button" :disabled="saving" @click="createReservation">
        {{ saving ? '正在提交' : session.isDemo ? '生成预约码' : '提交领卡预约' }}
      </button>
    </div>
    <div v-if="reservationCode" class="reservation-code-panel">
      <div>
        <span class="eyebrow">{{ session.isDemo ? '本次预约码' : '预约编号' }}</span>
        <strong>{{ reservationCode }}</strong
        ><small>{{ session.isDemo ? `有效至 ${application.pickupDate} 23:59` : '请保留此预约编号' }}</small>
      </div>
      <label v-if="session.isDemo" class="field-label"
        >终端扫码核验<input
          v-model="scanCode"
          class="real-select"
          placeholder="输入演示预约码"
          @keyup.enter="verifyPickupCode"
      /></label>
      <button v-if="session.isDemo"
        class="button button--secondary"
        type="button"
        :disabled="!scanCode"
        @click="verifyPickupCode"
      >
        模拟核验
      </button>
    </div>
    <p v-if="scanMessage" class="self-service-feedback" role="status">{{ scanMessage }}</p>
  </article>
</template>
