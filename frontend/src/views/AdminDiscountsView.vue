<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'

import { portalApi, type ConsumptionDiscount } from '@/api/portal'
import { ApiError } from '@/api/http'
import PageHeading from '@/components/PageHeading.vue'
import PortalDialog from '@/components/PortalDialog.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const rules = ref<ConsumptionDiscount[]>([])
const page = ref(0)
const size = 5
const total = ref(0)
const loading = ref(false)
const error = ref('')
const actionError = ref('')
const notice = ref('')
const busy = ref(false)
const dialog = ref<'draft' | 'enable' | 'disable'>()
const selected = ref<ConsumptionDiscount>()
const defaults = {
  name: '', benefit: 'percent' as 'percent' | 'fixed', payPercent: '', reductionAmount: '',
  trigger: 'always' as 'always' | 'single' | 'rolling', minimumSpend: '', windowDays: '' as number | '',
  exclusive: false, dated: false, starts: '', ends: '',
}
const draft = reactive({ ...defaults })
const operation = ref<{ id: string; body: string; startsAt: string }>()
const dialogTitles = { draft: '新建折扣规则', enable: '启用折扣规则', disable: '停用折扣规则' }
const states = { ACTIVE: '已启用', SCHEDULED: '已启用 · 待到生效日期', ENDED: '已到期', RETIRED: '未启用' }
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeZone: 'Asia/Shanghai' })

onMounted(load)
watch(() => draft.benefit, (benefit) => {
  if (benefit === 'fixed' && draft.trigger === 'always') draft.trigger = 'single'
})

async function load(): Promise<void> {
  if (session.isDemo) return
  loading.value = true
  error.value = ''
  try {
    const result = await portalApi.getConsumptionDiscounts(page.value, size)
    rules.value = result.items
    total.value = result.totalElements
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '折扣规则查询失败。'
  } finally {
    loading.value = false
  }
}

function open(rule?: ConsumptionDiscount): void {
  actionError.value = ''
  operation.value = undefined
  Object.assign(draft, defaults)
  selected.value = rule
  dialog.value = rule ? (rule.canEnable ? 'enable' : 'disable') : 'draft'
  if (rule) operation.value = { id: crypto.randomUUID(), body: '', startsAt: '' }
}

function lastDay(value: string): string {
  return date.format(new Date(new Date(value).getTime() - 1))
}

function thresholdLabel(rule: ConsumptionDiscount): string {
  if (rule.minimumSpend == null) return '无消费门槛'
  return rule.windowDays == null
    ? `本笔满 ¥${rule.minimumSpend}`
    : `近 ${rule.windowDays} 天累计满 ¥${rule.minimumSpend}`
}

async function submit(): Promise<void> {
  if (busy.value) return
  actionError.value = ''
  busy.value = true
  try {
    if (selected.value && operation.value) {
      const enable = dialog.value === 'enable'
      await portalApi.changeConsumptionDiscountStatus(selected.value.id, operation.value.id, enable)
      notice.value = enable ? '折扣规则已启用。' : '折扣规则已停用。'
    } else {
      const name = draft.name.trim()
      const rate = Number(draft.payPercent)
      if (!name || (draft.dated && draft.ends < draft.starts)) {
        actionError.value = '请检查规则名称和有效期。'
        return
      }
      if (draft.benefit === 'percent' ? !Number.isFinite(rate) || rate < 0.01 || rate >= 100 : !(Number(draft.reductionAmount) > 0)) {
        actionError.value = '请填写有效的优惠金额或实付比例。'
        return
      }
      const days = Number(draft.windowDays)
      if ((draft.trigger !== 'always' && !(Number(draft.minimumSpend) > 0))
        || (draft.trigger === 'rolling' && (!Number.isInteger(days) || days < 1 || days > 365))) {
        actionError.value = '请检查消费门槛金额和累计天数。'
        return
      }
      const key = JSON.stringify(draft)
      if (operation.value?.body !== key) {
        operation.value = {
          id: crypto.randomUUID(),
          body: key,
          startsAt: draft.dated ? new Date(draft.starts + 'T00:00:00+08:00').toISOString() : new Date().toISOString(),
        }
      }
      const end = draft.dated
        ? new Date(new Date(draft.ends + 'T00:00:00+08:00').getTime() + 86_400_000).toISOString()
        : null
      await portalApi.saveConsumptionDiscount({
        operationId: operation.value.id, name,
        payPercent: draft.benefit === 'percent' ? draft.payPercent : null,
        reductionAmount: draft.benefit === 'fixed' ? draft.reductionAmount : null,
        minimumSpend: draft.trigger === 'always' ? null : draft.minimumSpend,
        windowDays: draft.trigger === 'rolling' ? days : null,
        exclusive: draft.exclusive,
        startsAt: operation.value.startsAt, endsAt: end,
      })
      notice.value = '规则已保存，可在列表中启用。'
      page.value = 0
    }
    dialog.value = undefined
    await load()
  } catch (cause) {
    if (cause instanceof ApiError && cause.code === 'DISCOUNT_EXCLUSIVE_CONFLICT') {
      actionError.value = '所选时段已有覆盖规则。请先停用冲突规则。'
    } else if (cause instanceof ApiError && cause.code === 'DISCOUNT_INTERVAL_INVALID') {
      actionError.value = '有效期已结束或日期范围无效。'
    } else if (cause instanceof ApiError && cause.code === 'DISCOUNT_CONDITION_INVALID') {
      actionError.value = '请选择一种优惠方式，并填写对应的消费门槛。'
    } else {
      actionError.value = cause instanceof Error ? cause.message : '折扣操作失败。'
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <PageHeading eyebrow="综合管理" title="消费折扣" description="联机消费自动使用一条生效规则。折后金额仍可用于餐券抵扣。" />
  <p v-if="notice" class="success-inline" role="status">{{ notice }}</p>
  <section class="panel service-content">
    <div class="section-title">
      <h2>折扣规则列表</h2>
      <button v-if="!session.isDemo" class="button button--primary" type="button" :disabled="loading" @click="open()">新建规则</button>
    </div>
    <p v-if="session.isDemo" class="empty-state">登录管理端后可查看并配置消费折扣。</p>
    <p v-else-if="loading" class="muted" role="status">正在加载折扣…</p>
    <div v-else-if="error">
      <p class="error-inline" role="alert">{{ error }}</p>
      <button class="button button--secondary" type="button" @click="load">重新加载</button>
    </div>
    <p v-else-if="!rules.length" class="empty-state">暂无折扣策略。</p>
    <ul v-else class="discount-list">
      <li v-for="rule in rules" :key="rule.id">
        <div>
          <strong>{{ rule.name }} · {{ rule.reductionAmount == null ? '实付 ' + rule.payPercent + '%' : '减 ¥' + rule.reductionAmount }}</strong>
          <small>{{ thresholdLabel(rule) }}</small>
          <small>{{ rule.exclusive ? '覆盖生效' : '参与择优' }} · {{ date.format(new Date(rule.startsAt)) }}{{ rule.endsAt ? ' 至 ' + lastDay(rule.endsAt) : ' 起长期' }}</small>
        </div>
        <span class="portal-status" :class="{ 'portal-status--positive': rule.status === 'ACTIVE', 'portal-status--pending': rule.status === 'SCHEDULED' }">{{ rule.status === 'RETIRED' && !rule.canEnable ? '已到期' : states[rule.status] }}</span>
        <button v-if="rule.canEnable" class="button button--secondary" type="button" :aria-label="`启用 ${rule.name}`" @click="open(rule)">启用</button>
        <button v-if="rule.status === 'ACTIVE' || rule.status === 'SCHEDULED'" class="button button--quiet" type="button" :aria-label="`停用 ${rule.name}`" @click="open(rule)">停用</button>
      </li>
    </ul>
    <div v-if="total > size && !error" class="portal-pages">
      <button class="button button--secondary" type="button" :disabled="loading || page === 0" @click="page--; load()">上一页</button>
      <span>第 {{ page + 1 }} 页 · 共 {{ total }} 条</span>
      <button class="button button--secondary" type="button" :disabled="loading || (page + 1) * size >= total" @click="page++; load()">下一页</button>
    </div>
  </section>
  <PortalDialog v-if="dialog" :title="dialogTitles[dialog]" :busy="busy" @close="dialog = undefined">
    <form class="discount-form" @submit.prevent="submit">
      <template v-if="dialog === 'draft'">
        <label>规则名称<input v-model="draft.name" maxlength="100" required /></label>
        <label>优惠方式<select v-model="draft.benefit">
          <option value="percent">按比例折扣</option>
          <option value="fixed">减固定金额</option>
        </select></label>
        <label v-if="draft.benefit === 'percent'">实付比例（%）<input v-model="draft.payPercent" inputmode="decimal" pattern="[0-9]{1,2}(\.[0-9]{1,2})?" placeholder="例如 85 表示 8.5 折" required /></label>
        <label v-else>优惠金额（元）<input v-model="draft.reductionAmount" inputmode="decimal" pattern="[0-9]{1,17}(\.[0-9]{1,2})?" required /></label>
        <label>消费门槛<select v-model="draft.trigger">
          <option v-if="draft.benefit === 'percent'" value="always">无门槛</option>
          <option value="single">本笔满额</option>
          <option value="rolling">最近 N 天累计满额</option>
        </select></label>
        <label v-if="draft.trigger !== 'always'">门槛金额（元）<input v-model="draft.minimumSpend" inputmode="decimal" pattern="[0-9]{1,17}(\.[0-9]{1,2})?" required /></label>
        <template v-if="draft.trigger === 'rolling'">
          <label>累计天数<input v-model="draft.windowDays" type="number" min="1" max="365" step="1" required /></label>
          <p class="muted">只统计本笔之前已入账的消费实扣金额，扣除已入账冲正。累计金额达标后，从下一笔起享受优惠。</p>
        </template>
        <label>生效方式<select v-model="draft.exclusive">
          <option :value="false">参与择优</option>
          <option :value="true">覆盖生效</option>
        </select></label>
        <label>有效期<select v-model="draft.dated">
          <option :value="false">启用后长期有效</option>
          <option :value="true">指定日期范围</option>
        </select></label>
        <template v-if="draft.dated">
          <label>开始日期<input v-model="draft.starts" type="date" required /></label>
          <label>结束日期（含当日，北京时间）<input v-model="draft.ends" type="date" :min="draft.starts" required /></label>
        </template>
        <p v-if="draft.exclusive" class="muted">覆盖规则生效期间只使用这条规则。同一时段只能启用一条覆盖规则。</p>
      </template>
      <p v-else-if="dialog === 'enable'">启用「{{ selected?.name }}」，有效期内将参与折扣计算。</p>
      <p v-else>停用「{{ selected?.name }}」后，新发生的消费将不再使用此折扣。</p>
      <p v-if="actionError" class="error-inline" role="alert">{{ actionError }}</p>
      <button class="button button--primary" type="submit" :disabled="busy">{{ busy ? '提交中…' : dialog === 'draft' ? '保存规则' : '确认' }}</button>
    </form>
  </PortalDialog>
</template>

<style scoped>
.discount-list { list-style: none; padding: 0; margin: 0; }
.discount-list > li { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 12px 0; border-top: 1px solid var(--line); }
.discount-list > li > div { flex: 1 1 190px; overflow-wrap: anywhere; }
.discount-list small { display: block; }
.discount-form { display: grid; gap: 10px; }
.discount-form label { display: grid; gap: 4px; }
.discount-form input, .discount-form select { min-width: 0; padding: 8px; border: 1px solid var(--line); border-radius: 8px; }
</style>
