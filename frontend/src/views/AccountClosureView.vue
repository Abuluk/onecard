<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'

import { portalApi, type AccountClosurePreview } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const props = defineProps<{ accountId?: string }>()
const preview = ref<AccountClosurePreview>()
const loading = ref(false)
const error = ref('')
const page = ref(0)
const size = 5
const money = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })
const rows = computed(() => preview.value?.rechargeSources ?? [])
const pageRows = computed(() => rows.value.slice(page.value * size, (page.value + 1) * size))

let sequence = 0
watch(() => props.accountId, load, { immediate: true })

async function load(): Promise<void> {
  const version = ++sequence
  loading.value = true
  error.value = ''
  page.value = 0
  try {
    const result = await portalApi.getAccountClosurePreview(props.accountId)
    if (sequence === version) preview.value = result
  } catch (cause) {
    if (sequence === version) error.value = cause instanceof Error ? cause.message : '结算预览加载失败。'
  } finally {
    if (sequence === version) loading.value = false
  }
}
</script>

<template>
  <PageHeading :eyebrow="accountId ? '账户管理' : '自助服务'" title="销户结算预览"
    description="根据当前账簿核对余额来源。原支付渠道与订单的退款资格需另外核验。">
    <RouterLink class="button button--secondary"
      :to="accountId ? '/admin/accounts/' + accountId : '/me/services?section=card'">返回</RouterLink>
  </PageHeading>
  <section class="panel service-content">
    <div class="section-title"><h2>余额构成</h2></div>
    <p v-if="loading" class="muted" role="status">正在核对余额来源…</p>
    <div v-else-if="error">
      <p class="error-inline" role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="load">重新加载</button>
    </div>
    <template v-else-if="preview">
      <dl class="service-metrics">
        <div><dt>账面余额</dt><dd>{{ money.format(Number(preview.bookBalance)) }}</dd></div>
        <div><dt>终端资金预留</dt><dd>{{ money.format(Number(preview.reservedBalance)) }}</dd></div>
        <div><dt>可追溯的剩余充值</dt><dd>{{ money.format(Number(preview.traceableRecharge)) }}</dd></div>
        <div><dt>需人工处理</dt><dd>{{ money.format(Number(preview.manualReview)) }}</dd></div>
      </dl>
      <p v-if="!preview.traceComplete" class="muted">部分余额来源或流水顺序无法确认，须人工核对。</p>
      <p v-if="Number(preview.reservedBalance) > 0" class="muted">先结清终端资金预留，再办理销户。</p>
      <template v-if="accountId && pageRows.length">
        <h3>对应充值订单</h3>
        <ul class="closure-sources">
          <li v-for="row in pageRows" :key="row.paymentId">
            <span>{{ row.paymentId }} · {{ money.format(Number(row.remainingAmount)) }}</span>
            <RouterLink class="button button--secondary" :to="{ path: '/admin/refunds', query: { section: 'recharge', payment: row.paymentId } }">核对原单</RouterLink>
          </li>
        </ul>
        <div v-if="rows.length > size" class="portal-pages">
          <button class="button button--secondary" type="button" :disabled="page === 0" @click="page--">上一页</button>
          <span>第 {{ page + 1 }} 页 · 共 {{ rows.length }} 笔</span>
          <button class="button button--secondary" type="button" :disabled="(page + 1) * size >= rows.length" @click="page++">下一页</button>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
.closure-sources { display: grid; gap: 8px; list-style: none; padding: 0; }
.closure-sources li { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; overflow-wrap: anywhere; }
</style>
