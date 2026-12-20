<script setup lang="ts">
import { ArrowLeft, ArrowRight, BadgeCheck, CircleHelp, Smartphone } from '@lucide/vue'
import { computed, onMounted, ref } from 'vue'
import QRCode from 'qrcode'
import { ApiError } from '@/api/http'
import { RouterLink } from 'vue-router'

import PageHeading from '@/components/PageHeading.vue'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'
import { portalApi, type RechargeOption, type RechargeOrder } from '@/api/portal'

const session = useSessionStore()
const feedback = useFeedbackStore()
const amount = ref('100')
const existingOrderId = ref('')
const channel = ref('WECHAT')
const amounts = ['50', '100', '200', '500']
const amountValue = computed(() => Number(amount.value) || 0)
const normalizedAmount = computed(() => {
  const value = amount.value.trim()
  if (!/^\d+(?:\.\d{0,2})?$/.test(value)) return ''
  const [integerPart, fractionPart = ''] = value.split('.')
  return `${integerPart}.${fractionPart.padEnd(2, '0')}`
})
const fee = computed(() => 0)
const options = ref<RechargeOption[]>([])
const order = ref<RechargeOrder>()
const orderHistory = ref<RechargeOrder[]>([])
const orderHistoryPage = ref(0)
const orderHistoryTotal = ref(0)
const orderHistoryLoading = ref(false)
const orderHistoryError = ref('')
const orderHistoryPageSize = 20
const hasPreviousOrdersPage = computed(() => orderHistoryPage.value > 0)
const hasNextOrdersPage = computed(() => (orderHistoryPage.value + 1) * orderHistoryPageSize < orderHistoryTotal.value)
const loading = ref(true)
const refreshingOrder = ref(false)
const recoveringQr = ref(false)
const error = ref('')
const qrImage = ref('')
const showQrDialog = ref(false)
const submitting = ref(false)
const pendingOperationId = ref<string>()

onMounted(async () => {
  if (session.isDemo) return
  void loadOrderHistory(0)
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
  if (!normalizedAmount.value || amountValue.value < 0.01) {
    error.value = '请输入大于零且最多两位小数的金额。'
    return
  }
  submitting.value = true
  pendingOperationId.value ??= crypto.randomUUID()
  try {
    const created = await portalApi.requestRecharge({
      operationId: pendingOperationId.value,
      amount: normalizedAmount.value,
      channelId: channel.value,
    })
    pendingOperationId.value = undefined
    await showOrder(created)
    await loadOrderHistory(0)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单创建失败，请稍后重试。'
    if (cause instanceof ApiError && cause.status < 500) pendingOperationId.value = undefined
  } finally {
    submitting.value = false
  }
}

async function refreshRealOrder(): Promise<void> {
  if (!order.value) return

  error.value = ''
  refreshingOrder.value = true
  try {
    const updated = await portalApi.refreshRechargeOrder(order.value.orderId)
    await showOrder(updated)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单状态读取失败，请稍后重试。'
  } finally {
    refreshingOrder.value = false
  }
}

async function recoverRealQrCode(): Promise<void> {
  if (!order.value) return
  error.value = ''
  recoveringQr.value = true
  try {
    await showOrder(await portalApi.refreshRechargeQrCode(order.value.orderId))
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '二维码恢复失败，请先刷新订单状态。'
  } finally {
    recoveringQr.value = false
  }
}

async function loadExistingOrder(): Promise<void> {
  error.value = ''
  try {
    await showOrder(await portalApi.getRechargeOrder(existingOrderId.value.trim()), false)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单读取失败。请确认订单号属于当前登录账户。'
  }
}

async function openHistoryOrder(orderId: string): Promise<void> {
  error.value = ''
  try {
    await showOrder(await portalApi.getRechargeOrder(orderId), false)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '充值订单读取失败。'
  }
}

async function loadOrderHistory(page = orderHistoryPage.value): Promise<void> {
  orderHistoryLoading.value = true
  orderHistoryError.value = ''
  try {
    const result = await portalApi.getRechargeOrders(page, orderHistoryPageSize)
    orderHistory.value = result.items
    orderHistoryPage.value = result.page
    orderHistoryTotal.value = result.totalElements
  } catch (cause) {
    orderHistoryError.value = cause instanceof Error ? cause.message : '充值记录读取失败，请稍后重试。'
  } finally {
    orderHistoryLoading.value = false
  }
}

async function showOrder(value: RechargeOrder, openPaymentPayload = true): Promise<void> {
  order.value = value
  const existingIndex = orderHistory.value.findIndex(item => item.orderId === value.orderId)
  if (existingIndex >= 0) orderHistory.value[existingIndex] = value
  qrImage.value = value.paymentPayload
    ? await QRCode.toDataURL(value.paymentPayload, { errorCorrectionLevel: 'M', margin: 2, width: 280 })
    : ''
  showQrDialog.value = openPaymentPayload && Boolean(qrImage.value)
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
    <section class="panel recharge-order-history" aria-labelledby="recharge-history-title">
      <div class="recharge-order-history__heading">
        <div>
          <h2 id="recharge-history-title">充值记录</h2>
          <p>{{ orderHistoryTotal }} 笔订单</p>
        </div>
        <button class="button button--quiet" type="button" :disabled="orderHistoryLoading" @click="loadOrderHistory(orderHistoryPage)">
          {{ orderHistoryLoading ? '正在读取…' : '刷新记录' }}
        </button>
      </div>
      <p v-if="orderHistoryError" class="error-inline">{{ orderHistoryError }}</p>
      <p v-else-if="orderHistoryLoading && !orderHistory.length" class="muted">正在读取充值记录…</p>
      <p v-else-if="!orderHistory.length" class="muted">还没有充值订单。</p>
      <ul v-else class="recharge-order-history__list">
        <li v-for="item in orderHistory" :key="item.orderId" class="recharge-order-history__item">
          <div class="recharge-order-history__details">
            <strong>¥ {{ item.amount }}</strong>
            <span>{{ item.channelId }} · {{ item.status }} · 账户 {{ item.accountStatus }}</span>
            <small>{{ item.orderId }}</small>
          </div>
          <button class="button button--quiet" type="button" @click="openHistoryOrder(item.orderId)">查看订单</button>
        </li>
      </ul>
      <div v-if="orderHistoryTotal > orderHistoryPageSize" class="recharge-order-history__pagination">
        <button class="button button--quiet" type="button" :disabled="!hasPreviousOrdersPage || orderHistoryLoading" @click="loadOrderHistory(orderHistoryPage - 1)">上一页</button>
        <span>第 {{ orderHistoryPage + 1 }} 页</span>
        <button class="button button--quiet" type="button" :disabled="!hasNextOrdersPage || orderHistoryLoading" @click="loadOrderHistory(orderHistoryPage + 1)">下一页</button>
      </div>
    </section>
    <section v-if="loading" class="panel loading-state">正在读取充值渠道…</section>
    <section v-else class="panel real-recharge-card">
      <div v-if="!options.length" class="empty-state"><h2>当前没有已启用的充值渠道</h2><p>支付渠道配置完成后，这里会显示可用的充值方式。</p></div>
      <template v-else>
        <PageHeading eyebrow="账户服务" title="创建充值订单" description="充值金额按输入金额提交。支付结果以渠道和账户账务确认状态为准。" />
        <div v-if="!order" class="existing-order-lookup">
          <label class="field-label" for="existing-order-id">恢复已有充值订单</label>
          <div class="existing-order-lookup__controls">
            <input id="existing-order-id" v-model.trim="existingOrderId" class="channel-text-input" placeholder="粘贴之前返回的订单 UUID" />
            <button class="button button--quiet" type="button" :disabled="!existingOrderId" @click="loadExistingOrder">读取订单</button>
          </div>
        </div>
        <label class="field-label" for="real-amount">充值金额</label>
        <div class="money-input"><span>¥</span><input id="real-amount" v-model="amount" type="text" inputmode="decimal" autocomplete="off" :disabled="submitting" /></div>
        <label class="field-label" for="real-channel">支付渠道</label>
        <select id="real-channel" v-model="channel" class="real-select" :disabled="submitting"><option v-for="item in options" :key="item.channelId" :value="item.channelId">{{ item.provider }} · {{ item.environment }}</option></select>
        <button class="button button--primary" type="button" :disabled="submitting || !normalizedAmount || amountValue < 0.01" @click="submitRealRequest">{{ submitting ? '正在创建…' : '创建充值订单' }}</button>
        <p v-if="error" class="error-inline">{{ error }}</p>
        <div v-if="order" class="order-result">
          <span class="eyebrow">订单状态 · {{ order.status }}</span>
          <strong>{{ order.orderId }}</strong>
          <p>渠道状态：{{ order.channelStatus }} · 账户状态：{{ order.accountStatus }}</p>
          <p v-if="order.status === 'UNKNOWN'" class="muted">支付渠道仍在确认此订单。刷新状态前请勿重复支付。</p>
          <button v-if="order.paymentPayload" class="button button--secondary" type="button" @click="showQrDialog = true">查看付款二维码</button>
          <button v-else-if="order.status === 'PENDING' || order.status === 'UNKNOWN'" class="button button--secondary" type="button" :disabled="recoveringQr" @click="recoverRealQrCode">{{ recoveringQr ? '正在恢复二维码…' : '恢复付款二维码' }}</button>
          <button class="button button--quiet" type="button" :disabled="refreshingOrder" @click="refreshRealOrder">{{ refreshingOrder ? '正在查询支付渠道…' : '刷新订单状态' }}</button>
        </div>
      </template>
    </section>
    <div v-if="showQrDialog && qrImage" class="qr-dialog-backdrop" @click.self="showQrDialog = false">
      <section class="panel qr-dialog" role="dialog" aria-modal="true" aria-labelledby="recharge-qr-title">
        <button class="button button--quiet qr-dialog__close" type="button" aria-label="关闭二维码" @click="showQrDialog = false">关闭</button>
        <h2 id="recharge-qr-title">支付宝扫码支付</h2>
        <img :src="qrImage" alt="支付宝充值付款二维码" width="280" height="280" />
        <p>完成支付后刷新订单状态。到账以服务端确认结果为准。</p>
      </section>
    </div>
  </template>
</template>
