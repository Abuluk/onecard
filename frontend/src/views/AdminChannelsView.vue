<script setup lang="ts">
import { Check, CircleAlert, Plus, RefreshCw, Save, ShieldCheck } from '@lucide/vue'
import { computed, onMounted, reactive, ref } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type PaymentChannelConfiguration, type SavePaymentChannelConfiguration } from '@/api/portal'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const channels = ref<PaymentChannelConfiguration[]>([])
const selectedChannelId = ref<string>()
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const saveMessage = ref('')
const isNewChannel = ref(false)

const draft = reactive({
  channelId: '',
  provider: 'ALIPAY' as const,
  product: 'ALIPAY_PRECREATE' as 'ALIPAY_PRECREATE' | 'ALIPAY_BARCODE',
  environment: 'SANDBOX' as const,
  endpointRef: 'https://openapi-sandbox.dl.alipaydev.com/gateway.do',
  merchantRef: '',
  notifyUrl: '',
  refundPolicy: 'REFUND_BY_REQUEST_NO',
  settlementRuleVersion: 'alipay-sandbox-v1',
  approvedTestAmount: '0.01',
  enabled: false,
  revision: undefined as number | undefined,
})

const selectedChannel = computed(
  () => channels.value.find((channel) => channel.channelId === selectedChannelId.value),
)
const alipayCredentialsConfigured = computed(
  () => channels.value.some((channel) => channel.provider === 'ALIPAY' && channel.credentialsConfigured),
)

onMounted(() => {
  if (!session.isDemo) void loadChannels()
})

async function loadChannels(preferredChannelId?: string): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    channels.value = await portalApi.getPaymentChannels()
    const preferred = preferredChannelId && channels.value.some((channel) => channel.channelId === preferredChannelId)
      ? preferredChannelId
      : selectedChannelId.value && channels.value.some((channel) => channel.channelId === selectedChannelId.value)
        ? selectedChannelId.value
        : channels.value.find((channel) => channel.adapterAvailable)?.channelId
    if (preferred) selectChannel(preferred)
    else startNewChannel()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '支付渠道配置读取失败。'
  } finally {
    loading.value = false
  }
}

function selectChannel(channelId: string): void {
  const channel = channels.value.find((item) => item.channelId === channelId)
  if (!channel) return

  selectedChannelId.value = channelId
  isNewChannel.value = false
  saveMessage.value = ''
  Object.assign(draft, {
    channelId: channel.channelId,
    provider: channel.provider === 'ALIPAY' ? 'ALIPAY' : 'ALIPAY',
    product: channel.product === 'ALIPAY_BARCODE' ? 'ALIPAY_BARCODE' : 'ALIPAY_PRECREATE',
    environment: channel.environment === 'SANDBOX' ? 'SANDBOX' : 'SANDBOX',
    endpointRef: channel.endpointRef,
    merchantRef: channel.merchantRef,
    notifyUrl: channel.notifyUrl,
    refundPolicy: channel.refundPolicy,
    settlementRuleVersion: channel.settlementRuleVersion,
    approvedTestAmount: channel.approvedTestAmount,
    enabled: channel.enabled,
    revision: channel.revision || undefined,
  })
}

function startNewChannel(): void {
  selectedChannelId.value = undefined
  isNewChannel.value = true
  saveMessage.value = ''
  Object.assign(draft, {
    channelId: '',
    provider: 'ALIPAY',
    product: 'ALIPAY_PRECREATE',
    environment: 'SANDBOX',
    endpointRef: 'https://openapi-sandbox.dl.alipaydev.com/gateway.do',
    merchantRef: '',
    notifyUrl: '',
    refundPolicy: 'REFUND_BY_REQUEST_NO',
    settlementRuleVersion: 'alipay-sandbox-v1',
    approvedTestAmount: '0.01',
    enabled: false,
    revision: undefined,
  })
}

async function saveChannel(): Promise<void> {
  error.value = ''
  saveMessage.value = ''
  saving.value = true

  const channelId = draft.channelId.trim()
  const request: SavePaymentChannelConfiguration = {
    provider: draft.provider,
    product: draft.product,
    environment: draft.environment,
    endpointRef: draft.endpointRef.trim(),
    merchantRef: draft.merchantRef.trim(),
    notifyUrl: draft.notifyUrl.trim(),
    refundPolicy: draft.refundPolicy.trim(),
    settlementRuleVersion: draft.settlementRuleVersion.trim(),
    approvedTestAmount: draft.approvedTestAmount.trim(),
    enabled: draft.enabled,
    ...(draft.revision === undefined ? {} : { revision: draft.revision }),
  }

  try {
    const saved = await portalApi.savePaymentChannel(channelId, request)
    await loadChannels(saved.channelId)
    saveMessage.value = '渠道配置已保存。'
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '支付渠道配置保存失败。'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="支付设置 / 运营管理" title="支付渠道" description="查看当前接入渠道与日常运行情况。">
      <span class="demo-state-pill"><i /> 演示配置</span>
    </PageHeading>
    <section class="channel-demo-summary">
      <article class="panel"><span>渠道总数</span><strong>3</strong><small>扫码、校园卡与线下窗口</small></article>
      <article class="panel"><span>正常运行</span><strong>2</strong><small>最近检查 12:40</small></article>
      <article class="panel"><span>今日充值</span><strong>¥ 24,680.00</strong><small>146 笔已确认到账</small></article>
    </section>
    <section class="panel table-panel">
      <div class="section-title"><div><span class="eyebrow">接入目录</span><h2>渠道状态</h2></div><span class="muted">样例数据</span></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>渠道</th><th>支付产品</th><th>运行环境</th><th>今日订单</th><th>运行状态</th><th>更新时间</th></tr></thead><tbody>
        <tr><td><strong>校园码 · 主渠道</strong><small class="cell-subtext">CAMPUS_QR</small></td><td>扫码预下单</td><td>生产环境</td><td>146 笔</td><td><span class="access-result access-result--ok"><i />运行正常</span></td><td>12:40</td></tr>
        <tr><td><strong>支付宝 · 测试</strong><small class="cell-subtext">ALIPAY_SANDBOX</small></td><td>扫码预下单</td><td>沙箱环境</td><td>8 笔</td><td><span class="access-result access-result--ok"><i />运行正常</span></td><td>12:38</td></tr>
        <tr><td><strong>微信支付</strong><small class="cell-subtext">WECHAT_PAY</small></td><td>扫码预下单</td><td>未配置</td><td>—</td><td><span class="access-result access-result--muted"><i />未启用</span></td><td>—</td></tr>
      </tbody></table></div>
    </section>
    <p class="demo-data-note">演示环境中的渠道参数不具备支付能力。正式环境的密钥与商户凭据仅由服务端配置管理。</p>
  </template>
  <template v-else>
  <PageHeading
    eyebrow="支付设置"
    title="支付渠道"
    description="维护支付适配器使用的商户渠道参数。密钥由服务端环境配置管理。"
  >
    <button class="button button--secondary" type="button" :disabled="loading" @click="loadChannels()">
      <RefreshCw :size="16" /> 刷新
    </button>
    <button class="button button--primary" type="button" @click="startNewChannel">
      <Plus :size="16" /> 添加渠道
    </button>
  </PageHeading>

  <section v-if="loading" class="panel loading-state" aria-live="polite">正在读取支付渠道配置…</section>
  <section v-else-if="error && !channels.length" class="panel error-state" role="alert">
    {{ error }}
    <button class="button button--secondary" type="button" @click="loadChannels()">重试</button>
  </section>

  <div v-else class="channel-management-layout">
    <section class="panel channel-list-panel" aria-label="支付渠道列表">
      <div class="section-title">
        <div><span class="eyebrow">渠道目录</span><h2>支付渠道</h2></div>
        <span class="channel-count">{{ channels.length }}</span>
      </div>

      <button
        v-for="channel in channels"
        :key="channel.channelId"
        class="channel-list-item"
        :class="{ 'channel-list-item--selected': !isNewChannel && selectedChannelId === channel.channelId }"
        type="button"
        @click="selectChannel(channel.channelId)"
      >
        <span class="channel-provider-mark">支</span>
        <span class="channel-list-copy">
          <strong>{{ channel.channelId }}</strong>
          <small>{{ channel.provider }} · {{ channel.environment }} · {{ channel.product }}</small>
        </span>
        <span class="status-pill" :class="channel.enabled && channel.credentialsConfigured ? 'status-pill--active' : ''">
          <i />{{ channel.enabled && channel.credentialsConfigured ? '已启用' : '未启用' }}
        </span>
      </button>

      <p v-if="!channels.length" class="channel-empty">还没有渠道配置，添加一个 Alipay Sandbox 渠道开始设置。</p>
      <div class="channel-security-note">
        <ShieldCheck :size="17" />
        <span>私钥和平台公钥不会通过管理界面保存或返回。</span>
      </div>
    </section>

    <section class="panel channel-editor-panel" aria-label="渠道配置表单">
      <template v-if="isNewChannel || selectedChannel">
        <div class="section-title">
          <div>
            <span class="eyebrow">{{ isNewChannel ? '新渠道' : '渠道设置' }}</span>
            <h2>{{ isNewChannel ? '添加 Alipay Sandbox 渠道' : draft.channelId }}</h2>
          </div>
          <span v-if="selectedChannel && !selectedChannel.adapterAvailable" class="type-pill type-pill--pending">
            适配器未实现
          </span>
        </div>

        <div v-if="selectedChannel && !selectedChannel.adapterAvailable" class="channel-inline-warning" role="status">
          <CircleAlert :size="17" />
          当前支付服务尚未实现此渠道的交易适配器，不能启用。
        </div>

        <form v-if="isNewChannel || selectedChannel?.adapterAvailable" class="channel-form" @submit.prevent="saveChannel">
          <label class="field-label" for="channel-id">渠道 ID</label>
          <input
            id="channel-id"
            v-model.trim="draft.channelId"
            class="channel-text-input"
            autocomplete="off"
            placeholder="例如 ALIPAY_PRECREATE_CAMPUS"
            pattern="[A-Za-z0-9][A-Za-z0-9._-]{2,63}"
            required
            :readonly="!isNewChannel"
          />
          <small class="channel-field-help">保存后用作订单和渠道回调的稳定标识。</small>

          <div class="channel-form-grid">
            <div>
              <label class="field-label" for="channel-product">支付产品</label>
              <select id="channel-product" v-model="draft.product" class="channel-select">
                <option value="ALIPAY_PRECREATE">扫码支付</option>
                <option value="ALIPAY_BARCODE">条码支付</option>
              </select>
            </div>
            <div>
              <label class="field-label" for="channel-environment">运行环境</label>
              <select id="channel-environment" v-model="draft.environment" class="channel-select" disabled>
                <option value="SANDBOX">Alipay Sandbox</option>
              </select>
            </div>
          </div>

          <label class="field-label" for="channel-endpoint">支付网关</label>
          <input id="channel-endpoint" v-model.trim="draft.endpointRef" class="channel-text-input" type="url" required />

          <label class="field-label" for="channel-merchant">商户 ID</label>
          <input id="channel-merchant" v-model.trim="draft.merchantRef" class="channel-text-input" autocomplete="off" required />

          <label class="field-label" for="channel-notify-url">异步通知 URL</label>
          <input id="channel-notify-url" v-model.trim="draft.notifyUrl" class="channel-text-input" type="url" placeholder="https://..." required />
          <small class="channel-field-help">需为支付渠道可访问的 HTTPS 地址，路径必须与渠道回调路径一致。</small>

          <div class="channel-form-grid">
            <div>
              <label class="field-label" for="channel-refund-policy">退款规则版本</label>
              <input id="channel-refund-policy" v-model.trim="draft.refundPolicy" class="channel-text-input" required />
            </div>
            <div>
              <label class="field-label" for="channel-settlement">清分规则版本</label>
              <input id="channel-settlement" v-model.trim="draft.settlementRuleVersion" class="channel-text-input" required />
            </div>
          </div>

          <label class="field-label" for="channel-test-amount">测试参考金额</label>
          <div class="channel-test-amount">
            <span>¥</span><input id="channel-test-amount" v-model.trim="draft.approvedTestAmount" type="number" min="0.01" step="0.01" required />
          </div>
          <small class="channel-field-help">仅供联调参考，不限制用户充值金额。</small>

          <div class="channel-credential-state" :class="selectedChannel?.credentialsConfigured ? 'channel-credential-state--ready' : ''">
            <ShieldCheck :size="17" />
            <span>{{ selectedChannel?.credentialsConfigured ? '支付服务环境中已检测到 Alipay Sandbox 凭据。' : '启用前需在支付服务环境配置 App ID、应用私钥、Alipay 公钥和商户 ID。' }}</span>
          </div>

          <label class="channel-enable-row">
            <span><strong>启用渠道</strong><small>启用后，符合条件的用户可在充值页面选择此渠道。</small></span>
            <span class="switch"><input v-model="draft.enabled" type="checkbox" :disabled="!alipayCredentialsConfigured && !draft.enabled" /><i /></span>
          </label>

          <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
          <p v-if="saveMessage" class="channel-save-message" role="status"><Check :size="15" /> {{ saveMessage }}</p>

          <div class="channel-form-actions">
            <span v-if="selectedChannel" class="channel-revision">配置版本 {{ selectedChannel.revision || '尚未保存' }}</span>
            <button class="button button--primary" type="submit" :disabled="saving || !selectedChannel?.adapterAvailable && !isNewChannel">
              <Save :size="16" /> {{ saving ? '正在保存…' : '保存配置' }}
            </button>
          </div>
        </form>
        <div v-else class="channel-empty-state">
          <p>此渠道由当前支付服务的其他配置管理。这里仅显示渠道状态，不能更改或启用它。</p>
        </div>
      </template>
      <div v-else class="channel-empty-state"><p>选择一个支付渠道查看或编辑配置。</p></div>
    </section>
  </div>
  </template>
</template>
