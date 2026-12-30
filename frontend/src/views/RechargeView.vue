<script setup lang="ts">
import { ArrowLeft, ArrowRight, QrCode, WalletCards } from '@lucide/vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import QRCode from 'qrcode'
import { ApiError } from '@/api/http'
import { RouterLink } from 'vue-router'

import AccountActivityNav from '@/components/AccountActivityNav.vue'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import RechargeOrders from '@/components/RechargeOrders.vue'
import { useFeedbackStore } from '@/stores/feedback'
import { useSessionStore } from '@/stores/session'
import { portalApi, type RechargeOption, type RechargeOrder } from '@/api/portal'

const session = useSessionStore()
const feedback = useFeedbackStore()
const demoOptions: RechargeOption[] = [
  { channelId: 'WECHAT', provider: 'WECHAT_PAY', environment: 'DEMO' },
  { channelId: 'ALIPAY', provider: 'ALIPAY', environment: 'DEMO' },
]
const demoOrder: RechargeOrder = {
  orderId: 'DEMO-20261221-01', operationId: 'demo-1', amount: '100.00', currency: 'CNY',
  channelId: 'ALIPAY', status: 'SUCCEEDED', channelStatus: 'SUCCEEDED', accountStatus: 'POSTED',
  paymentPayload: null, expiresAt: '', updatedAt: '2026-12-21T10:20:00+08:00',
}
const demoHistory = [
  demoOrder,
  { ...demoOrder, orderId: 'DEMO-20261218-01', operationId: 'demo-2', channelId: 'WECHAT', amount: '50.00', updatedAt: '2026-12-18T13:40:00+08:00' },
]
const amount = ref('100')
const channel = ref(session.isDemo ? 'WECHAT' : '')
const amounts = ['50', '100', '200', '500']
const amountValue = computed(() => Number(amount.value) || 0)
const normalizedAmount = computed(() => {
  const value = amount.value.trim()
  if (!/^\d+(?:\.\d{0,2})?$/.test(value)) return ''
  const [integerPart, fractionPart = ''] = value.split('.')
  return `${integerPart}.${fractionPart.padEnd(2, '0')}`
})
const canSubmit = computed(() => Boolean(channel.value && normalizedAmount.value) &&
  (session.isDemo ? amountValue.value >= 10 && amountValue.value <= 2000 : amountValue.value >= 0.01))
const options = ref<RechargeOption[]>(session.isDemo ? demoOptions : [])
const labels: Record<string, string> = { ALIPAY: '支付宝', WECHAT_PAY: '微信支付', UNIONPAY: '银联' }
const channelLabels = computed(() => Object.fromEntries(options.value.map(option =>
  [option.channelId, labels[option.provider] ?? option.provider],
)))
const order = ref<RechargeOrder>()
const availableBalance = ref(session.isDemo ? '286.50' : '')
const balanceLoading = ref(!session.isDemo)
const orderHistory = ref<RechargeOrder[]>(session.isDemo ? demoHistory : [])
const orderHistoryPage = ref(0)
const orderHistoryTotal = ref(0)
const orderHistoryLoading = ref(false)
const orderHistoryError = ref('')
const orderHistoryPageSize = 5
const orderHistoryPages = computed(() => Math.max(1, Math.ceil(orderHistoryTotal.value / orderHistoryPageSize)))
const loading = ref(!session.isDemo)
const channelError = ref('')
const opening = ref(false)
const refreshingOrder = ref(false)
const recoveringQr = ref(false)
const submitError = ref('')
const orderError = ref('')
const qrImage = ref('')
const showQrDialog = ref(false)
const submitting = ref(false)
const pendingOperationId = ref<string>()
const paymentPollInterval = 5_000
let paymentPoll: number | undefined

function awaitingPayment(value: RechargeOrder): boolean {
  return ['PENDING', 'UNKNOWN'].includes(value.status) &&
    !['SUCCEEDED', 'FAILED', 'CLOSED'].includes(value.channelStatus) && value.accountStatus !== 'POSTED'
}

function schedulePaymentPoll(): void {
  window.clearTimeout(paymentPoll)
  if (!showQrDialog.value) return
  paymentPoll = window.setTimeout(async () => {
    await refreshRealOrder(false)
    schedulePaymentPoll()
  }, paymentPollInterval)
}

watch(showQrDialog, schedulePaymentPoll)
onBeforeUnmount(() => {
  showQrDialog.value = false
  window.clearTimeout(paymentPoll)
})

onMounted(() => {
  if (session.isDemo) return
  void loadOptions()
  void loadBalance()
  void loadOrderHistory(0)
})

async function loadOptions(): Promise<void> {
  loading.value = true
  channelError.value = ''
  try {
    options.value = await portalApi.getRechargeOptions()
    channel.value = options.value[0]?.channelId ?? ''
  } catch (cause) {
    channelError.value = cause instanceof Error ? cause.message : '支付渠道读取失败。'
  } finally {
    loading.value = false
  }
}

async function loadBalance(): Promise<void> {
  try {
    availableBalance.value = (await portalApi.getBalance()).availableBalance
  } catch {
    availableBalance.value = ''
  } finally {
    balanceLoading.value = false
  }
}

async function submitRecharge(): Promise<void> {
  if (!canSubmit.value || submitting.value) return
  if (session.isDemo) {
    feedback.showMessage('演示模式下不会提交充值申请。')
    return
  }
  submitError.value = ''
  orderError.value = ''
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
    if (created.accountStatus === 'POSTED') void loadBalance()
    await loadOrderHistory(0)
  } catch (cause) {
    submitError.value = cause instanceof Error ? cause.message : '充值订单创建失败，请稍后重试。'
    if (cause instanceof ApiError && cause.status < 500) pendingOperationId.value = undefined
  } finally {
    submitting.value = false
  }
}

async function refreshRealOrder(reportError = true): Promise<void> {
  if (!order.value || refreshingOrder.value) return

  const previous = order.value
  if (reportError) orderError.value = ''
  refreshingOrder.value = true
  try {
    const updated = await portalApi.refreshRechargeOrder(previous.orderId)
    if (updated.accountStatus === 'POSTED' && previous.accountStatus !== 'POSTED') void loadBalance()
    if (order.value?.orderId === previous.orderId) await showOrder(updated, false)
  } catch (cause) {
    if (reportError) orderError.value = cause instanceof Error ? cause.message : '充值订单状态读取失败，请稍后重试。'
  } finally {
    refreshingOrder.value = false
  }
}

async function recoverRealQrCode(): Promise<void> {
  if (!order.value || recoveringQr.value) return
  const orderId = order.value.orderId
  orderError.value = ''
  recoveringQr.value = true
  try {
    const updated = await portalApi.refreshRechargeQrCode(orderId)
    if (order.value?.orderId === orderId) await showOrder(updated)
  } catch (cause) {
    orderError.value = cause instanceof Error ? cause.message : '二维码恢复失败，请先刷新订单状态。'
  } finally {
    recoveringQr.value = false
  }
}

async function openOrder(orderId: string): Promise<void> {
  if (opening.value) return
  opening.value = true
  orderError.value = ''
  try {
    const selected = session.isDemo
      ? demoHistory.find(item => item.orderId === orderId)
      : await portalApi.getRechargeOrder(orderId)
    if (!selected) return
    await showOrder(selected, false)
    await nextTick()
    document.getElementById('recharge-order-detail')?.focus()
  } catch (cause) {
    orderError.value = cause instanceof Error ? cause.message : '充值订单读取失败。'
  } finally {
    opening.value = false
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
  const previous = order.value
  order.value = value
  const existingIndex = orderHistory.value.findIndex(item => item.orderId === value.orderId)
  if (existingIndex >= 0) orderHistory.value[existingIndex] = value
  if (!awaitingPayment(value) || !value.paymentPayload) {
    qrImage.value = ''
    showQrDialog.value = false
    return
  }
  if (previous?.orderId !== value.orderId) showQrDialog.value = false
  if (!qrImage.value || previous?.paymentPayload !== value.paymentPayload) {
    qrImage.value = ''
    const image = await QRCode.toDataURL(value.paymentPayload, { errorCorrectionLevel: 'M', margin: 2, width: 280 })
    if (order.value?.orderId !== value.orderId || order.value.paymentPayload !== value.paymentPayload || !awaitingPayment(order.value)) return
    qrImage.value = image
  }
  if (openPaymentPayload) showQrDialog.value = true
}
</script>

<template>
  <PageHeading title="申请充值" description="选择金额和支付方式，完成校园卡充值。">
    <RouterLink v-if="session.isDemo" class="button button--secondary" to="/me/recharge/refunds">退款记录</RouterLink>
    <RouterLink class="text-link" to="/me/overview"><ArrowLeft :size="15" aria-hidden="true" /> 返回总览</RouterLink>
  </PageHeading>

  <AccountActivityNav v-if="!session.isDemo" />
  <div class="recharge-layout">
    <form class="panel recharge-form" @submit.prevent="submitRecharge">
      <section aria-labelledby="recharge-amount-title">
        <h2 id="recharge-amount-title">选择金额</h2>
        <div class="amount-options" role="group" aria-label="快捷充值金额">
          <button
            v-for="value in amounts"
            :key="value"
            class="amount-option"
            :class="{ 'amount-option--selected': amountValue === Number(value) }"
            :aria-pressed="amountValue === Number(value)"
            type="button"
            :disabled="submitting"
            @click="amount = value"
          ><span>¥</span>{{ value }}</button>
        </div>
        <label class="field-label" for="recharge-amount">充值金额</label>
        <div class="money-input">
          <span aria-hidden="true">¥</span>
          <input
            id="recharge-amount"
            v-model="amount"
            type="text"
            inputmode="decimal"
            autocomplete="off"
            aria-describedby="recharge-amount-hint"
            :disabled="submitting"
          />
        </div>
        <p id="recharge-amount-hint" class="recharge-hint">{{ session.isDemo ? '单笔 ¥10–¥2,000' : '最低 ¥0.01，最多两位小数。' }}</p>
      </section>

      <fieldset class="recharge-methods" :disabled="loading || submitting">
        <legend>支付方式</legend>
        <p v-if="loading" class="recharge-hint" role="status">正在读取支付渠道…</p>
        <div v-else-if="channelError" class="recharge-channel-error">
          <p class="error-inline" role="alert">{{ channelError }}</p>
          <button class="button button--secondary" type="button" @click="loadOptions">重新加载</button>
        </div>
        <p v-else-if="!options.length" class="recharge-hint" role="status">暂无可用支付渠道。</p>
        <div v-else class="payment-options">
          <label
            v-for="option in options"
            :key="option.channelId"
            class="payment-option"
            :class="{ 'payment-option--selected': channel === option.channelId }"
          >
            <input v-model="channel" name="recharge-channel" type="radio" :value="option.channelId" />
            <span
              class="payment-logo"
              :class="{ 'payment-logo--wechat': option.provider === 'WECHAT_PAY', 'payment-logo--alipay': option.provider === 'ALIPAY' }"
              aria-hidden="true"
            >{{ channelLabels[option.channelId]?.slice(0, 1) }}</span>
            <span class="payment-option__label">
              <strong>{{ channelLabels[option.channelId] }}</strong>
              <span v-if="option.environment === 'SANDBOX'" class="payment-option__sandbox">沙箱</span>
            </span>
            <span class="radio-dot" aria-hidden="true" />
          </label>
        </div>
      </fieldset>

      <p v-if="submitError" class="error-inline" role="alert">{{ submitError }}</p>
      <div class="recharge-submit">
        <div><span>本次充值</span><strong>¥{{ normalizedAmount || '0.00' }}</strong></div>
        <button class="button button--primary" type="submit" :disabled="!canSubmit || loading || submitting">
          {{ submitting ? '正在创建…' : '确认充值' }} <ArrowRight :size="16" aria-hidden="true" />
        </button>
      </div>
    </form>

    <aside class="recharge-aside" aria-label="余额与订单">
      <section class="panel recharge-balance">
        <div>
          <h2>当前可用余额</h2>
          <p v-if="availableBalance" class="recharge-balance__amount">¥{{ availableBalance }}</p>
          <p v-else class="recharge-hint" role="status">{{ balanceLoading ? '正在读取余额…' : '余额暂不可用' }}</p>
        </div>
        <span class="recharge-balance__icon"><WalletCards :size="21" aria-hidden="true" /></span>
      </section>

      <RechargeOrders
        :items="orderHistory"
        :page="orderHistoryPage"
        :pages="orderHistoryPages"
        :channel-labels="channelLabels"
        :order="order"
        :loading="orderHistoryLoading"
        :opening="opening"
        :demo="session.isDemo"
        :error="orderHistoryError"
        :order-error="orderError"
        @open="openOrder"
        @page="loadOrderHistory"
      >
        <div v-if="order && !session.isDemo" class="recharge-order-actions">
          <button v-if="qrImage" class="button button--primary" type="button" @click="showQrDialog = true">
            <QrCode :size="15" aria-hidden="true" /> 查看付款二维码
          </button>
          <button
            v-else-if="awaitingPayment(order) && !order.paymentPayload"
            class="button button--secondary"
            type="button"
            :disabled="recoveringQr"
            @click="recoverRealQrCode"
          >{{ recoveringQr ? '正在恢复…' : '恢复付款二维码' }}</button>
          <button class="button button--quiet" type="button" :disabled="refreshingOrder" @click="refreshRealOrder()">
            {{ refreshingOrder ? '正在查询…' : '刷新订单状态' }}
          </button>
        </div>
      </RechargeOrders>
    </aside>
  </div>

  <PortalDialog v-if="showQrDialog && qrImage" title="支付宝扫码支付" close-label="关闭二维码" @close="showQrDialog = false">
    <div class="recharge-qr">
      <strong v-if="order">¥{{ order.amount }}</strong>
      <img :src="qrImage" alt="支付宝充值付款二维码" width="280" height="280" />
      <p>支付结果会自动更新，到账以服务端确认结果为准。</p>
    </div>
  </PortalDialog>
</template>

<style scoped>
.recharge-layout {
  grid-template-columns: minmax(0, 1.27fr) minmax(0, 1fr);
  gap: 20px;
}

.recharge-form {
  display: grid;
  gap: 24px;
  min-width: 0;
  padding: 24px;
}

.recharge-form h2, .recharge-methods legend {
  margin: 0;
  color: var(--ink);
  font-size: 17px;
  font-weight: 650;
}

.recharge-form .amount-options { margin: 12px 0 16px; }
.recharge-form .amount-option { min-width: 0; }
.recharge-form .field-label { margin-bottom: 6px; color: var(--ink-soft); font-size: 13px; }
.recharge-form .money-input { height: 46px; }
.recharge-form .money-input input { min-width: 0; font-size: 16px; }
.recharge-hint { margin: 6px 0 0; color: var(--ink-soft); font-size: 13px; }

.recharge-methods { min-width: 0; padding: 0; margin: 0; border: 0; }
.recharge-methods legend { padding: 0; }
.recharge-methods .payment-options { margin-top: 12px; }
.recharge-methods .payment-option { min-height: 52px; }
.recharge-methods .payment-option:focus-within { outline: 3px solid rgb(36 119 93 / 25%); outline-offset: 2px; }
.recharge-methods .payment-option__label { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.recharge-methods .payment-option strong { color: var(--ink); font-size: 14px; }
.recharge-methods .payment-logo { flex: 0 0 33px; }
.recharge-methods .radio-dot { flex-shrink: 0; }
.payment-option__sandbox { color: var(--ink-soft); background: var(--canvas); border-radius: 4px; padding: 2px 6px; font-size: 12px; }
.recharge-channel-error { margin-top: 8px; }

.recharge-submit {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
.recharge-submit div { display: grid; gap: 2px; min-width: 0; }
.recharge-submit span { color: var(--ink-soft); font-size: 13px; }
.recharge-submit strong { color: var(--green-dark); font-size: 23px; overflow-wrap: anywhere; }
.recharge-submit .button { min-width: 136px; }

.recharge-aside { min-width: 0; gap: 16px; }
.recharge-balance {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 20px;
  border-color: #cfdfd5;
  background: var(--green-soft);
}
.recharge-balance h2 { margin: 0; color: var(--ink-soft); font-size: 13px; font-weight: 600; }
.recharge-balance__amount { margin: 2px 0 0; color: var(--green-dark); font-size: 25px; font-weight: 700; overflow-wrap: anywhere; }
.recharge-balance__icon { display: grid; flex: 0 0 42px; height: 42px; place-items: center; border-radius: 10px; background: var(--paper); color: var(--green); }
.recharge-order-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.recharge-qr { display: grid; justify-items: center; gap: 12px; text-align: center; }
.recharge-qr strong { color: var(--green-dark); font-size: 24px; }
.recharge-qr img { width: min(100%, 280px); height: auto; }
.recharge-qr p { margin: 0; color: var(--ink-soft); font-size: 13px; }

@media (max-width: 960px) {
  .recharge-layout { grid-template-columns: minmax(0, 1fr); }
}
@media (max-width: 480px) {
  .recharge-form { gap: 20px; padding: 16px; }
  .recharge-form .amount-options { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .recharge-submit .button { width: 100%; }
}
</style>
