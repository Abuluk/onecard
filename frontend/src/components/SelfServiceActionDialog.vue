<script setup lang="ts">
import { reactive, ref } from 'vue'
import { Check } from '@lucide/vue'

export type ServiceAction = 'activation' | 'correction' | 'limit' | 'password'

const props = defineProps<{ action: ServiceAction; demo?: boolean; submitting?: boolean; submitError?: string }>()
const emit = defineEmits<{
  close: []
  submit: [result: { action: ServiceAction; detail: string }]
}>()

const error = ref('')
const form = reactive({
  cardLastFour: '',
  reason: '卡片读取失败',
  value: '',
  password: '',
  confirmPassword: '',
})
const actionTitle: Record<ServiceAction, string> = {
  activation: '旧卡激活',
  correction: '提交卡片校正申请',
  limit: '修改消费限额',
  password: '申请变更交易密码',
}

function submitAction(): void {
  if (props.submitting) return
  if (props.action === 'password' && props.demo && form.password !== form.confirmPassword) {
    error.value = '两次输入的新密码不一致。'
    return
  }
  const detail =
    props.action === 'limit'
      ? `申请将每日消费上限调整为 ¥${form.value}`
      : props.action === 'activation'
        ? `校园卡尾号 ${form.cardLastFour} 的激活申请`
        : props.action === 'correction'
          ? `${form.reason} · ${form.value}`
          : '申请变更交易密码'
  emit('submit', { action: props.action, detail })
}
</script>

<template>
  <section class="voucher-dialog-backdrop" @click.self="emit('close')">
    <form class="panel service-action-dialog" @submit.prevent="submitAction">
      <div class="section-title">
        <div>
          <span class="eyebrow">自助服务</span>
          <h2>{{ actionTitle[action] }}</h2>
        </div>
        <button class="icon-button" type="button" aria-label="关闭" :disabled="submitting" @click="emit('close')">
          ×
        </button>
      </div>
      <template v-if="action === 'activation'">
        <p class="service-dialog-copy">为以前领取、尚未启用的实体卡提交激活申请。</p>
        <label class="field-label"
          >校园卡后四位<input
            v-model.trim="form.cardLastFour"
            class="real-select"
            inputmode="numeric"
            pattern="[0-9]{4}"
            minlength="4"
            maxlength="4"
            required
        /></label>
      </template>
      <template v-else-if="action === 'correction'">
        <p class="service-dialog-copy">
          描述卡片或账户信息需要核对的内容，服务中心将按申请记录处理。
        </p>
        <label class="field-label"
          >校正类型<select v-model="form.reason" class="real-select">
            <option>卡片读取失败</option>
            <option>个人信息需要更新</option>
            <option>余额或流水需要核对</option>
            <option>其他卡务问题</option>
          </select></label
        >
        <label class="field-label"
          >情况说明<textarea
            v-model="form.value"
            class="real-select"
            rows="3"
            required
            :maxlength="256 - form.reason.length - ' · '.length"
          />
        </label>
      </template>
      <template v-else-if="action === 'limit'">
        <p class="service-dialog-copy">{{ demo ? '以下数值仅更新演示申请。' : '提交期望的每日限额，当前限额以实际办理结果为准。' }}</p>
        <label class="field-label"
          >每日消费上限（元）<input
            v-model="form.value"
            class="real-select"
            type="number"
            min="1"
            max="5000"
            step="1"
            required
        /></label>
      </template>
      <template v-else>
        <p class="service-dialog-copy">
          {{
            props.demo
              ? '密码明文不会展示或提交到后端。演示只校验输入一致。'
              : '系统仅登记交易密码变更申请，具体凭证更新由服务中心受理。'
          }}
        </p>
        <label v-if="demo" class="field-label"
          >新交易密码<input
            v-model="form.password"
            class="real-select"
            type="password"
            autocomplete="new-password"
            minlength="6"
            maxlength="32"
            required
        /></label>
        <label v-if="demo" class="field-label"
          >再次输入新密码<input
            v-model="form.confirmPassword"
            class="real-select"
            type="password"
            autocomplete="new-password"
            minlength="6"
            maxlength="32"
            required
        /></label>
      </template>
      <p v-if="error || submitError" class="error-inline" role="alert">{{ error || submitError }}</p>
      <div class="voucher-dialog-actions">
        <button class="button button--secondary" type="button" :disabled="submitting" @click="emit('close')">取消</button
        ><button class="button button--primary" type="submit" :disabled="submitting"><Check :size="15" /> {{ submitting ? '正在提交…' : '提交申请' }}</button>
      </div>
    </form>
  </section>
</template>
