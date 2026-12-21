<script setup lang="ts">
import { ref } from 'vue'
import { Building2, ShieldCheck } from '@lucide/vue'

const emit = defineEmits<{ statusChange: [message: string] }>()
type PermissionKey = 'accounts' | 'vouchers' | 'settlement' | 'access' | 'audit'
const permissions = ref([
  {
    role: '校级一卡通管理员',
    scope: '全校',
    accounts: true,
    vouchers: true,
    settlement: true,
    access: true,
    audit: true,
  },
  {
    role: '财务审核员',
    scope: '财务处',
    accounts: false,
    vouchers: true,
    settlement: true,
    access: false,
    audit: true,
  },
  {
    role: '院系卡务员',
    scope: '本院系',
    accounts: true,
    vouchers: false,
    settlement: false,
    access: false,
    audit: false,
  },
  {
    role: '餐饮运营员',
    scope: '授权商户',
    accounts: false,
    vouchers: true,
    settlement: false,
    access: false,
    audit: false,
  },
])
const subsystems = [
  { name: '校园卡账户中心', scope: '账户与卡务', identity: '人员身份同步', status: '已启用' },
  { name: '餐饮消费平台', scope: '消费与商户结算', identity: '师生 / 商户授权', status: '已启用' },
  { name: '图书馆服务', scope: '门禁与借阅身份', identity: '师生通行权限', status: '已启用' },
  { name: '自助服务终端', scope: '领卡、充值、挂失', identity: '终端证书授权', status: '联调中' },
]
const actionPermissions = ref([
  { role: '校级一卡通管理员', module: '餐券管理', action: '审批并发布券包', enabled: true },
  { role: '财务审核员', module: '资金清算', action: '复核日结批次', enabled: true },
  { role: '院系卡务员', module: '账户与卡务', action: '冻结或恢复账户', enabled: false },
  { role: '餐饮运营员', module: '商户管理', action: '调整窗口营业状态', enabled: true },
])

function togglePermission(role: string, key: PermissionKey): void {
  const currentRole = permissions.value.find((item) => item.role === role)
  if (!currentRole) return
  permissions.value = permissions.value.map((item) =>
    item.role === role ? { ...item, [key]: !item[key] } : item,
  )
  emit('statusChange', `${role}的页面权限已在本地演示状态中更新。`)
}

function toggleActionPermission(role: string, action: string): void {
  const permission = actionPermissions.value.find((item) => item.role === role && item.action === action)
  if (!permission) return
  actionPermissions.value = actionPermissions.value.map((item) =>
    item.role === role && item.action === action ? { ...item, enabled: !item.enabled } : item,
  )
  emit('statusChange', `${role}的${action}按钮权限已在本地演示状态中更新。`)
}
</script>

<template>
  <section class="panel operations-table-panel">
    <div class="section-title">
      <div>
        <span class="eyebrow">矩阵式授权</span>
        <h2>角色页面权限</h2>
      </div>
      <span class="voucher-approval-policy"
        ><ShieldCheck :size="15" /> 校级集中 · 按部门和业务范围下发</span
      >
    </div>
    <div class="table-scroll">
      <table class="data-table operations-permission-table">
        <thead>
          <tr>
            <th>角色</th>
            <th>数据范围</th>
            <th>账户与卡务</th>
            <th>餐券管理</th>
            <th>资金清算</th>
            <th>门禁管理</th>
            <th>操作审计</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in permissions" :key="row.role">
            <td>
              <strong>{{ row.role }}</strong>
            </td>
            <td>{{ row.scope }}</td>
            <td>
              <button
                :class="['permission-switch', { 'permission-switch--enabled': row.accounts }]"
                type="button"
                :aria-label="`${row.role}账户与卡务权限`"
                :aria-pressed="row.accounts"
                @click="togglePermission(row.role, 'accounts')"
              >
                <i />
              </button>
            </td>
            <td>
              <button
                :class="['permission-switch', { 'permission-switch--enabled': row.vouchers }]"
                type="button"
                :aria-label="`${row.role}餐券管理权限`"
                :aria-pressed="row.vouchers"
                @click="togglePermission(row.role, 'vouchers')"
              >
                <i />
              </button>
            </td>
            <td>
              <button
                :class="['permission-switch', { 'permission-switch--enabled': row.settlement }]"
                type="button"
                :aria-label="`${row.role}资金清算权限`"
                :aria-pressed="row.settlement"
                @click="togglePermission(row.role, 'settlement')"
              >
                <i />
              </button>
            </td>
            <td>
              <button
                :class="['permission-switch', { 'permission-switch--enabled': row.access }]"
                type="button"
                :aria-label="`${row.role}门禁管理权限`"
                :aria-pressed="row.access"
                @click="togglePermission(row.role, 'access')"
              >
                <i />
              </button>
            </td>
            <td>
              <button
                :class="['permission-switch', { 'permission-switch--enabled': row.audit }]"
                type="button"
                :aria-label="`${row.role}操作审计权限`"
                :aria-pressed="row.audit"
                @click="togglePermission(row.role, 'audit')"
              >
                <i />
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  <section class="panel operations-table-panel">
    <div class="section-title"><div><span class="eyebrow">关键操作</span><h2>页面按钮权限</h2></div><span class="muted">角色授权与操作留痕</span></div>
    <div class="table-scroll"><table class="data-table"><thead><tr><th>角色</th><th>功能页面</th><th>操作权限</th><th>当前授权</th></tr></thead>
      <tbody><tr v-for="item in actionPermissions" :key="item.role + item.action"><td><strong>{{ item.role }}</strong></td><td>{{ item.module }}</td><td>{{ item.action }}</td><td><button :class="['permission-switch', { 'permission-switch--enabled': item.enabled }]" type="button" :aria-label="`${item.role}的${item.action}按钮权限`" :aria-pressed="item.enabled" @click="toggleActionPermission(item.role, item.action)"><i /></button></td></tr></tbody>
    </table></div>
  </section>
  <section class="panel operations-subsystems">
    <div class="section-title">
      <div>
        <span class="eyebrow">身份授权</span>
        <h2>已注册子系统</h2>
      </div>
      <button
        class="button button--secondary"
        type="button"
        @click="emit('statusChange', '第三方子系统登记需要配置身份来源和授权范围。')"
      >
        注册子系统
      </button>
    </div>
    <div class="operations-subsystem-grid">
      <article v-for="system in subsystems" :key="system.name">
        <span class="operations-subsystem-icon"><Building2 :size="16" /></span>
        <div>
          <strong>{{ system.name }}</strong
          ><small>{{ system.scope }}</small
          ><small>{{ system.identity }}</small>
        </div>
        <span
          class="voucher-status"
          :class="system.status === '已启用' ? 'voucher-status--active' : 'voucher-status--pending'"
          >{{ system.status }}</span
        >
      </article>
    </div>
  </section>
</template>
