<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ statusChange: [message: string] }>()
const subsidies = ref([
  {
    id: 'SUB-202612-028',
    name: '冬季生活补助',
    department: '学生工作处',
    scope: '家庭经济困难学生',
    recipients: 860,
    amount: '¥ 172,000.00',
    status: '待审批',
  },
  {
    id: 'SUB-202612-026',
    name: '优秀学生奖学金',
    department: '教务处',
    scope: '2025-2026 学年获奖名单',
    recipients: 124,
    amount: '¥ 620,000.00',
    status: '已发放',
  },
  {
    id: 'SUB-202612-021',
    name: '教职工节日慰问',
    department: '工会办公室',
    scope: '在职教职工',
    recipients: 1_248,
    amount: '¥ 249,600.00',
    status: '审批中',
  },
])

function issue(subsidyId: string): void {
  const subsidy = subsidies.value.find((item) => item.id === subsidyId)
  if (!subsidy) return
  subsidies.value = subsidies.value.map((item) =>
    item.id === subsidyId ? { ...item, status: '已发放' } : item,
  )
  emit('statusChange', `${subsidy.name}模拟发放完成，未发生真实入账。`)
}
</script>

<template>
  <section class="operations-summary">
    <article class="panel">
      <span>本学期已发放</span><strong>¥ 3,426,800</strong><small>24 个部门批次</small>
    </article>
    <article class="panel">
      <span>覆盖师生</span><strong>8,416</strong><small>按名单或身份类别下发</small>
    </article>
    <article class="panel">
      <span>待处理申请</span><strong>2</strong><small>部门审批与名单校验中</small>
    </article>
  </section>
  <section class="panel operations-table-panel">
    <div class="section-title">
      <div>
        <span class="eyebrow">分级申请与发放</span>
        <h2>补助批次</h2>
      </div>
      <button
        class="button button--primary"
        type="button"
        @click="emit('statusChange', '新建补助批次需填写发放范围、名单、预算和审批级别。')"
      >
        新建补助批次
      </button>
    </div>
    <div class="table-scroll">
      <table class="data-table">
        <thead>
          <tr>
            <th>批次 / 项目</th>
            <th>申请部门</th>
            <th>发放范围</th>
            <th>人数</th>
            <th>预算金额</th>
            <th>批次状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in subsidies" :key="row.id">
            <td>
              <strong>{{ row.name }}</strong
              ><small class="cell-subtext">{{ row.id }}</small>
            </td>
            <td>{{ row.department }}</td>
            <td>{{ row.scope }}</td>
            <td>{{ row.recipients.toLocaleString() }}</td>
            <td>{{ row.amount }}</td>
            <td>
              <span
                class="voucher-status"
                :class="
                  row.status === '已发放' ? 'voucher-status--active' : 'voucher-status--pending'
                "
                >{{ row.status }}</span
              >
            </td>
            <td>
              <button
                v-if="row.status !== '已发放'"
                class="table-action"
                type="button"
                @click="issue(row.id)"
              >
                {{ row.status === '待审批' ? '模拟审批并发放' : '查看申请' }}</button
              ><span v-else class="muted">已完成</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
