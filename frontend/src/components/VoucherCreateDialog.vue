<script setup lang="ts">
import { Check } from '@lucide/vue'
import { reactive } from 'vue'

import type { SubsidyScope } from '@/api/portal'
import type { VoucherDraftInput } from '@/data/vouchers'

const open = defineModel<boolean>('open', { required: true })
const props = defineProps<{ saving?: boolean; demo?: boolean; scopeSources?: SubsidyScope[] }>()
const emit = defineEmits<{
  submit: [draft: VoucherDraftInput]
}>()

const draft = reactive<VoucherDraftInput>({
  name: '',
  type: '满减券',
  value: '',
  threshold: '',
  quantity: '',
  audience: '统一身份认证领取',
  scene: '全校食堂',
  validUntil: '2027-01-31',
  approvalDepartment: '',
  scopeType: 'ALL',
  subjectSource: '',
  accountIds: '',
})

function submitDraft(): void {
  emit('submit', { ...draft })
  Object.assign(draft, {
    name: '',
    type: '满减券',
    value: '',
    threshold: '',
    quantity: '',
    audience: '统一身份认证领取',
    scene: '全校食堂',
    validUntil: '2027-01-31',
    approvalDepartment: '',
    scopeType: 'ALL',
    subjectSource: '',
    accountIds: '',
  })
}
</script>

<template>
  <section v-if="open" class="voucher-dialog-backdrop" @click.self="open = false">
    <form
      class="panel voucher-create-dialog"
      aria-labelledby="voucher-create-title"
      @submit.prevent="submitDraft"
    >
      <div class="section-title">
        <div>
          <span class="eyebrow">餐券发放 / 新建</span>
          <h2 id="voucher-create-title">发放方案</h2>
        </div>
        <button class="icon-button" type="button" aria-label="关闭" @click="open = false">×</button>
      </div>
      <label class="field-label"
        >方案名称<input
          v-model.trim="draft.name"
          class="real-select"
          required
          maxlength="80"
          placeholder="例如：迎新餐饮补贴"
      /></label>
      <div class="voucher-form-grid">
        <label class="field-label"
          >券种<select v-model="draft.type" class="real-select">
            <option>满减券</option>
            <option>次卡券</option>
            <option>储值券</option>
          </select></label
        >
        <label class="field-label"
          >{{
            draft.type === '满减券'
              ? '抵扣金额（元）'
              : draft.type === '次卡券'
                ? '可用次数'
                : '券面金额（元）'
          }}<input
            v-model="draft.value"
            class="real-select"
            type="number"
            min="1"
            step="0.01"
            required
        /></label>
      </div>
      <label v-if="draft.type === '满减券'" class="field-label"
        >使用门槛（元）<input
          v-model="draft.threshold"
          class="real-select"
          type="number"
          min="0"
          step="0.01"
          required
      /></label>
      <div class="voucher-form-grid">
        <label class="field-label"
          >发放数量<input
            v-model="draft.quantity"
            class="real-select"
            type="number"
            min="1"
            max="100000"
            required
        /></label>
        <label class="field-label"
          >有效期至<input v-model="draft.validUntil" class="real-select" type="date" required
        /></label>
      </div>
      <label class="field-label"
        >领取方式<select v-model="draft.audience" class="real-select">
          <option>统一身份认证领取</option>
          <option>定向发放到个人</option>
          <option>按名单批量发放</option>
          <option>手机号 + 验证码领取</option>
        </select></label
      >
      <label class="field-label"
        >适用场景<input
          v-model.trim="draft.scene"
          class="real-select"
          required
          maxlength="120"
          placeholder="食堂、商户、窗口或乘车场景"
      /></label>
      <div class="voucher-form-grid">
        <label class="field-label">发放范围<select v-model="draft.scopeType" class="real-select">
          <option value="ALL">全部持卡人</option>
          <option value="SUBJECT_SOURCE">按身份来源</option>
          <option value="ACCOUNT_IDS">指定账户名单</option>
        </select></label>
        <label v-if="draft.scopeType === 'SUBJECT_SOURCE'" class="field-label">身份来源<select v-model="draft.subjectSource" class="real-select" required>
          <option v-for="scope in props.scopeSources || []" :key="scope.subjectSource" :value="scope.subjectSource">{{ scope.subjectSource }} · {{ scope.activeAccounts }} 个在用账户</option>
        </select></label>
      </div>
      <label v-if="draft.scopeType === 'ACCOUNT_IDS'" class="field-label">账户 UUID 清单<textarea v-model="draft.accountIds" class="real-select" rows="3" required placeholder="每行填写一个账户 UUID" /></label>
      <label class="field-label"
        >提交部门审批<select v-model="draft.approvalDepartment" class="real-select">
          <option value="">暂存为草稿</option>
          <option>财务处</option>
          <option>学生工作处</option>
          <option>校级餐券审批组</option>
        </select></label
      >
      <p class="voucher-dialog-hint">
        {{
          props.demo
            ? '券种可按适用场景配置 POS 或车载终端核销。模拟发放不会向真实用户推送或扣减资金。'
            : '方案与发放范围会固定保存，领券、POS 核销和商户应结报表会按业务流水生成。'
        }}
      </p>
      <div class="voucher-dialog-actions">
        <button class="button button--secondary" type="button" @click="open = false">取消</button
        ><button class="button button--primary" type="submit" :disabled="props.saving">
          <Check :size="15" /> {{ draft.approvalDepartment ? '提交审批' : '保存草稿' }}
        </button>
      </div>
    </form>
  </section>
</template>
