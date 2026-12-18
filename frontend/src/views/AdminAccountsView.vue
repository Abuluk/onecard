<script setup lang="ts">
import { Plus, Search, UserRound } from '@lucide/vue'
import { ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const searchText = ref('')
const accounts = [
  { name: '陈思远', id: '2024100862', department: '计算机学院', balance: '286.50', status: '正常' },
  { name: '周雨桐', id: '2023100241', department: '经济管理学院', balance: '48.00', status: '正常' },
  { name: '李明哲', id: '2025101137', department: '建筑学院', balance: '0.00', status: '待激活' },
  { name: '林同学', id: '2024102086', department: '人文学院', balance: '286.50', status: '正常' },
]
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="账户管理" title="账户列表" description="查询账户、余额与关联卡片状态。">
      <button class="button button--primary" type="button" disabled><Plus :size="16" /> 新增账户</button>
    </PageHeading>
    <section class="panel table-panel">
      <div class="filter-row"><div class="search-field"><Search :size="17" /><input v-model="searchText" aria-label="搜索账户" placeholder="姓名、学号或卡号" /></div><button class="button button--quiet" type="button">全部状态 <span class="chevron-down">⌄</span></button></div>
      <div class="table-scroll"><table class="data-table"><thead><tr><th>持卡人</th><th>学号</th><th>所属院系</th><th class="align-right">可用余额</th><th>账户状态</th></tr></thead><tbody>
        <tr v-for="row in accounts.filter((item) => `${item.name} ${item.id} ${item.department}`.includes(searchText))" :key="row.id"><td><div class="merchant-cell"><span class="avatar avatar--soft"><UserRound :size="15" /></span><strong>{{ row.name }}</strong></div></td><td class="muted">{{ row.id }}</td><td class="muted">{{ row.department }}</td><td class="align-right amount-cell">¥ {{ row.balance }}</td><td><span class="status-pill" :class="row.status === '正常' ? 'status-pill--active' : ''"><i /> {{ row.status }}</span></td></tr>
      </tbody></table></div>
      <div class="table-footer"><span>共 7,842 个账户 · 当前展示 4 条样例</span><div class="pagination"><button disabled>上一页</button><button class="pagination__active">1</button><button>2</button><button>3</button><button>下一页</button></div></div>
    </section>
    <p class="privacy-note">演示数据仅展示管理列表结构，新增、冻结和余额调整操作尚未接入。</p>
  </template>
  <template v-else><ApiPendingState /></template>
</template>
