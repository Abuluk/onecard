<script setup lang="ts">
import { ArrowLeft, ArrowRight, BadgeCheck, CircleHelp, Smartphone } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import PageHeading from '@/components/PageHeading.vue'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'
import { portalApi, type RechargeOption, type RechargeOrder } from '@/api/portal'

const session = useSessionStore()
const feedback = useFeedbackStore()
const amount = ref('100')
const channel = ref('WECHAT')
const amounts = ['50', '100', '200', '500']
const amountValue = computed(() => Number(amount.value) || 0)
const fee = computed(() => 0)
const options = ref<RechargeOption[]>([])
const order = ref<RechargeOrder>()
const loading = ref(true)
const refreshingOrder = ref(false)
const error = ref('')

onMounted(async () => {
  if (session.isDemo) return
  try {
    options.value = await portalApi.getRechargeOptions()
    if (options.value[0]) channel.value = options.value[0].channelId
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值渠道读取失败，请稍后重试。'
  } finally {
    loading.value = false
  }
})

function submitRequest(): void {
  feedback.showMessage('演示模式下不会提交充值申请。')
}

async function submitRealRequest(): Promise<void> {
  error.value = ''
  try {
    order.value = await portalApi.requestRecharge({
      operationId: crypto.randomUUID(),
      amount: `${amountValue.value.toFixed(2)}`,
      channelId: channel.value,
    })
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单创建失败，请稍后重试。'
  }
}

async function refreshRealOrder(): Promise<void> {
  if (!order.value) return

  error.value = ''
  refreshingOrder.value = true
  try {
    order.value = await portalApi.getRechargeOrder(order.value.orderId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单状态读取失败，请稍后重试。'
  } finally {
    refreshingOrder.value = false
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户服务" title="申请充值" description="选择充值金额和支付渠道，提交后查询订单处理状态。">
      <RouterLink class="text-link" to="/me/overview"><ArrowLeft :size="15" /> 返回总览</RouterLink>
    </PageHeading>

    <div class="recharge-layout">
      <section class="panel recharge-form">
        <div class="form-section-heading"><span class="step-number">01</span><div><h2>选择充值金额</h2><p>单笔充值金额为 ¥10–¥2,000</p></div></div>
        <div class="amount-options" role="group" aria-label="快捷充值金额">
          <button v-for="value in amounts" :key="value" class="amount-option" :class="{ 'amount-option--selected': amount === value }" type="button" @click="amount = value"><span>¥</span>{{ value }}</button>
        </div>
        <label class="field-label" for="custom-amount">其他金额</label>
        <div class="money-input"><span>¥</span><input id="custom-amount" v-model="amount" type="number" min="10" max="2000" step="10" inputmode="decimal" /></div>

        <div class="form-section-heading form-section-heading--spaced"><span class="step-number">02</span><div><h2>选择支付方式</h2><p>支付渠道由学校统一开通</p></div></div>
        <div class="payment-options">
          <label class="payment-option" :class="{ 'payment-option--selected': channel === 'WECHAT' }"><input v-model="channel" type="radio" value="WECHAT" /><span class="payment-logo payment-logo--wechat">微</span><span><strong>微信支付</strong><small>使用微信完成付款</small></span><span class="radio-dot" /></label>
          <label class="payment-option" :class="{ 'payment-option--selected': channel === 'ALIPAY' }"><input v-model="channel" type="radio" value="ALIPAY" /><span class="payment-logo payment-logo--alipay">支</span><span><strong>支付宝</strong><small>使用支付宝完成付款</small></span><span class="radio-dot" /></label>
        </div>
      </section>

      <aside class="recharge-aside">
        <article class="balance-mini panel"><span>当前余额</span><strong>¥ 286.50</strong><div><span class="balance-mini__dot" /> 校园卡 ···· 2086</div></article>
        <article class="panel payment-summary">
          <div class="section-title"><h2>充值确认</h2><CircleHelp :size="17" /></div>
          <div class="summary-line"><span>充值金额</span><strong>¥ {{ amountValue.toFixed(2) }}</strong></div>
          <div class="summary-line"><span>服务费</span><strong>¥ {{ fee.toFixed(2) }}</strong></div>
          <div class="summary-total"><span>实付金额</span><strong>¥ {{ (amountValue + fee).toFixed(2) }}</strong></div>
          <button class="button button--primary button--wide" type="button" :disabled="amountValue < 10 || amountValue > 2000" @click="submitRequest">确认充值 <ArrowRight :size="16" /></button>
          <p class="secure-note"><BadgeCheck :size="15" /> 交易由学校授权支付渠道处理</p>
        </article>
        <div class="recharge-help"><Smartphone :size="17" /><span>充值遇到问题？<a href="#help">查看充值说明</a></span></div>
      </aside>
    </div>
  </template>
  <template v-else>
    <PageHeading eyebrow="账户服务" title="申请充值" description="从已启用的支付渠道创建充值订单。" />
    <section v-if="loading" class="panel loading-state">正在读取充值渠道…</section>
    <section v-else-if="error && !order" class="panel error-state">{{ error }}</section>
    <section v-else class="panel real-recharge-card">
      <div v-if="!options.length" class="empty-state"><h2>当前没有已启用的充值渠道</h2><p>支付渠道配置完成后，这里会显示可用的充值方式。</p></div>
      <template v-else><PageHeading eyebrow="账户服务" title="创建充值订单" description="充值金额由服务端校验，到账状态以支付渠道和账户账务结果为准。" /><label class="field-label" for="real-amount">充值金额</label><div class="money-input"><span>¥</span><input id="real-amount" v-model="amount" type="number" min="10" max="2000" step="10" /></div><label class="field-label" for="real-channel">支付渠道</label><select id="real-channel" v-model="channel" class="real-select"><option v-for="item in options" :key="item.channelId" :value="item.channelId">{{ item.provider }} · {{ item.environment }}</option></select><button class="button button--primary" type="button" :disabled="amountValue < 0.01" @click="submitRealRequest">创建充值订单</button><p v-if="error" class="error-inline">{{ error }}</p><div v-if="order" class="order-result"><span class="eyebrow">订单状态 · {{ order.status }}</span><strong>{{ order.orderId }}</strong><p>渠道状态：{{ order.channelStatus }} · 账户状态：{{ order.accountStatus }}</p><p v-if="order.paymentPayload">支付信息：{{ order.paymentPayload }}</p><button class="button button--quiet" type="button" :disabled="refreshingOrder" @click="refreshRealOrder">{{ refreshingOrder ? '正在刷新…' : '刷新订单状态' }}</button></div></template>
    </section>
  </template>
</template>
