<script setup lang="ts">
import { ShieldCheck } from '@lucide/vue'

import type { ApprovalRequest } from '@/data/vouchers'

defineProps<{ requests: ApprovalRequest[]; demo?: boolean }>()
const emit = defineEmits<{
  decide: [request: ApprovalRequest, approved: boolean]
}>()
</script>

<template>
  <section class="panel voucher-table-panel">
    <div class="section-title voucher-section-heading">
      <div>
        <span class="eyebrow">部门申请与预算核验</span>
        <h2>餐券发放审批</h2>
      </div>
      <span class="voucher-approval-policy"
        ><ShieldCheck :size="15" /> 按部门、额度和名单范围分级审核</span
      >
    </div>
    <div class="table-scroll">
      <table class="data-table voucher-table">
        <thead>
          <tr>
            <th>申请单</th>
            <th>申请部门 / 经办人</th>
            <th>券种与方案</th>
            <th>计划规模</th>
            <th>预算</th>
            <th>提交时间</th>
            <th>状态</th>
            <th>审批</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="request in requests" :key="request.id">
            <td>
              <strong>{{ request.id }}</strong>
            </td>
            <td>
              <strong>{{ request.department }}</strong
              ><small class="cell-subtext">{{ request.applicant }}</small>
            </td>
            <td>
              <strong>{{ request.packageName }}</strong
              ><small class="cell-subtext">{{ request.type }}</small>
            </td>
            <td>{{ request.quantity.toLocaleString() }} 份</td>
            <td>{{ request.amount }}</td>
            <td>{{ request.submittedAt }}</td>
            <td>
              <span
                class="voucher-status"
                :class="
                  request.status === '待审核'
                    ? 'voucher-status--pending'
                    : request.status === '已通过'
                      ? 'voucher-status--active'
                      : 'voucher-status--paused'
                "
                >{{ request.status }}</span
              >
            </td>
            <td>
              <div v-if="request.status === '待审核'" class="voucher-row-actions">
                <button class="table-action" type="button" @click="emit('decide', request, true)">
                  通过</button
                ><button
                  class="table-action table-action--quiet"
                  type="button"
                  @click="emit('decide', request, false)"
                >
                  退回
                </button>
              </div>
              <span v-else class="muted">已处理</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-if="demo" class="voucher-inline-hint">审批结果、经办人和预算调整在正式服务中需写入操作审计。</p>
  </section>
</template>
