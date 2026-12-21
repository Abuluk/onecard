<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ statusChange: [message: string] }>()
const terminals = ref([
  {
    id: 'POS-E-2408-0112',
    type: '食堂消费 POS',
    location: '东区一食堂 2 号窗口',
    lastHeartbeat: '12:42',
    status: '在线',
  },
  {
    id: 'KIOSK-LIB-003',
    type: '自助服务终端',
    location: '图书馆一层大厅',
    lastHeartbeat: '12:41',
    status: '在线',
  },
  {
    id: 'POS-W-2311-0091',
    type: '食堂消费 POS',
    location: '西区教工餐厅',
    lastHeartbeat: '11:58',
    status: '离线',
  },
])

function toggleTerminal(terminalId: string): void {
  terminals.value = terminals.value.map((item) =>
    item.id === terminalId ? { ...item, status: item.status === '在线' ? '暂停' : '在线' } : item,
  )
  emit('statusChange', `${terminalId}的演示终端状态已更新。`)
}
</script>

<template>
  <section class="panel operations-table-panel">
    <div class="section-title">
      <div>
        <span class="eyebrow">终端注册与连接</span>
        <h2>终端设备</h2>
      </div>
      <button
        class="button button--secondary"
        type="button"
        @click="
          emit('statusChange', '终端登记需绑定设备身份和归属区域，可从设备模拟器开始本机联调。')
        "
      >
        登记终端
      </button>
    </div>
    <div class="table-scroll">
      <table class="data-table">
        <thead>
          <tr>
            <th>终端编号</th>
            <th>设备类型</th>
            <th>安装位置</th>
            <th>最近心跳</th>
            <th>连接状态</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in terminals" :key="row.id">
            <td>
              <strong>{{ row.id }}</strong>
            </td>
            <td>{{ row.type }}</td>
            <td>{{ row.location }}</td>
            <td>{{ row.lastHeartbeat }}</td>
            <td>
              <span
                class="voucher-status"
                :class="
                  row.status === '在线' ? 'voucher-status--active' : 'voucher-status--pending'
                "
                >{{ row.status }}</span
              >
            </td>
            <td>
              <button class="table-action" type="button" @click="toggleTerminal(row.id)">
                {{ row.status === '在线' ? '暂停终端' : '恢复终端' }}
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  <section class="operations-config-grid">
    <article class="panel">
      <span class="eyebrow">系统参数</span>
      <h2>基础运行配置</h2>
      <dl>
        <div>
          <dt>业务单元</dt>
          <dd>中心单元 + 8 个业务单元</dd>
        </div>
        <div>
          <dt>支持介质</dt>
          <dd>实体卡 · 手机 NFC · 二维码</dd>
        </div>
        <div>
          <dt>多语言</dt>
          <dd>简体中文 · English</dd>
        </div>
      </dl>
      <button
        class="table-action"
        type="button"
        @click="emit('statusChange', '系统参数只读演示。正式修改需按角色授权并记录审计。')"
      >
        查看参数
      </button>
    </article>
    <article class="panel">
      <span class="eyebrow">字典与第三方接入</span>
      <h2>平台接入登记</h2>
      <div class="operations-config-tags">
        <span>人员身份来源 <b>2 个</b></span
        ><span>数据字典项 <b>84 项</b></span
        ><span>第三方支付 <b>2 个适配器</b></span
        ><span>黑白名单策略 <b>已启用</b></span>
      </div>
      <button
        class="table-action"
        type="button"
        @click="emit('statusChange', '字典、名单和第三方配置操作已记录为模拟状态。')"
      >
        查看配置目录
      </button>
    </article>
  </section>
</template>
