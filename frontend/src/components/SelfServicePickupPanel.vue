<script setup lang="ts">
import { reactive, ref } from 'vue'

const emit = defineEmits<{
  reservationCreated: [detail: string]
  pickupVerified: []
}>()

const application = reactive({
  cardType: '学生卡',
  pickupSite: '东区一卡通服务中心',
  pickupDate: '2026-12-24',
})
const reservationCode = ref('')
const scanCode = ref('')
const scanMessage = ref('')

function createReservation(): void {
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
      提交领卡预约，系统生成一次性预约码。到校内自助终端后扫码并核验统一身份信息。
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
      <button class="button button--primary" type="button" @click="createReservation">
        生成预约码
      </button>
    </div>
    <div v-if="reservationCode" class="reservation-code-panel">
      <div>
        <span class="eyebrow">本次预约码</span><strong>{{ reservationCode }}</strong
        ><small>有效至 {{ application.pickupDate }} 23:59</small>
      </div>
      <label class="field-label"
        >终端扫码核验<input
          v-model="scanCode"
          class="real-select"
          placeholder="输入演示预约码"
          @keyup.enter="verifyPickupCode"
      /></label>
      <button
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
