<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ statusChange: [message: string] }>()
const merchants = ref([
  {
    id: 'M-00218',
    name: '东区第一食堂',
    category: '餐饮 · 食堂',
    area: '东校区',
    windows: 12,
    turnover: '¥ 86,420.00',
    status: '营业中',
  },
  {
    id: 'M-00045',
    name: '校内便利店',
    category: '零售 · 商店',
    area: '图书馆北侧',
    windows: 2,
    turnover: '¥ 8,136.50',
    status: '营业中',
  },
  {
    id: 'M-00377',
    name: '校园摆渡车',
    category: '交通 · 乘车',
    area: '全校线路',
    windows: 3,
    turnover: '¥ 4,288.00',
    status: '营业中',
  },
  {
    id: 'M-00126',
    name: '西区浴室',
    category: '生活服务',
    area: '西校区',
    windows: 4,
    turnover: '¥ 2,908.00',
    status: '待复核',
  },
])

function toggleMerchant(merchantId: string): void {
  const merchant = merchants.value.find((item) => item.id === merchantId)
  if (!merchant) return
  const wasOpen = merchant.status === '营业中'
  merchants.value = merchants.value.map((item) =>
    item.id === merchantId ? { ...item, status: wasOpen ? '暂停营业' : '营业中' } : item,
  )
  emit('statusChange', `${merchant.name}的演示营业状态已更新。`)
}
</script>

<template>
  <section class="operations-summary">
    <article class="panel">
      <span>签约商户</span><strong>128</strong><small>含食堂、商店与交通</small>
    </article>
    <article class="panel">
      <span>营业窗口</span><strong>486</strong><small>分布 8 个校区区域</small>
    </article>
    <article class="panel">
      <span>今日消费</span><strong>¥ 286,914.50</strong><small>8,241 笔已记账</small>
    </article>
  </section>
  <section class="panel operations-table-panel">
    <div class="section-title">
      <div>
        <span class="eyebrow">商户与窗口</span>
        <h2>签约商户</h2>
      </div>
      <button
        class="button button--secondary"
        type="button"
        @click="emit('statusChange', '商户开户需登记合同、结算账户与营业窗口信息。')"
      >
        登记商户
      </button>
    </div>
    <div class="table-scroll">
      <table class="data-table">
        <thead>
          <tr>
            <th>商户 / 编号</th>
            <th>经营类型</th>
            <th>所属区域</th>
            <th>营业窗口</th>
            <th>今日交易额</th>
            <th>运营状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in merchants" :key="row.id">
            <td>
              <strong>{{ row.name }}</strong
              ><small class="cell-subtext">{{ row.id }}</small>
            </td>
            <td>{{ row.category }}</td>
            <td>{{ row.area }}</td>
            <td>{{ row.windows }}</td>
            <td>{{ row.turnover }}</td>
            <td>
              <span
                class="voucher-status"
                :class="
                  row.status === '营业中' ? 'voucher-status--active' : 'voucher-status--pending'
                "
                >{{ row.status }}</span
              >
            </td>
            <td>
              <button class="table-action" type="button" @click="toggleMerchant(row.id)">
                {{ row.status === '营业中' ? '暂停营业' : '恢复营业' }}
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
