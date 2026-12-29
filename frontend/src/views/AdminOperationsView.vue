<script setup lang="ts">
import AccessAuthorizationSection from '@/components/AccessAuthorizationSection.vue'
import MerchantManagementSection from '@/components/MerchantManagementSection.vue'
import SettlementManagementSection from '@/components/SettlementManagementSection.vue'
import SubsidyManagementSection from '@/components/SubsidyManagementSection.vue'
import SystemPlatformSection from '@/components/SystemPlatformSection.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'
import { ref, watch } from 'vue'

const props = defineProps<{ section?: 'settlement' | 'merchants' | 'subsidies' | 'permissions' | 'platform' }>()
const session = useSessionStore()
const message = ref('')
const headings = {
  settlement: { title: '资金清算', description: '查询结算批次、对账明细和差异处理进度。' },
  merchants: { title: '商户与窗口', description: '查询商户档案、窗口终端和变更记录。' },
  subsidies: { title: '补助发放', description: '管理补助批次、发放对象和审批进度。' },
  permissions: { title: '权限与子系统', description: '查看角色管理演示。' },
  platform: { title: '终端与系统', description: '查看终端接入演示。' },
}

watch(() => props.section, () => { message.value = '' })
</script>

<template>
  <PageHeading eyebrow="综合管理" v-bind="headings[section ?? 'settlement']" />
  <p v-if="message" class="success-inline" role="status">{{ message }}</p>
  <MerchantManagementSection v-if="section === 'merchants'" :demo="session.isDemo" @status-change="message = $event" />
  <SubsidyManagementSection v-else-if="section === 'subsidies'" :demo="session.isDemo" @status-change="message = $event" />
  <template v-else-if="section === 'permissions' || section === 'platform'">
    <AccessAuthorizationSection v-if="session.isDemo && section === 'permissions'" @status-change="message = $event" />
    <SystemPlatformSection v-else-if="session.isDemo" @status-change="message = $event" />
    <section v-else class="panel empty-state" role="status">
      <h2>{{ headings[section].title }}管理接口尚未接入</h2>
    </section>
  </template>
  <SettlementManagementSection v-else :demo="session.isDemo" @status-change="message = $event" />
</template>
