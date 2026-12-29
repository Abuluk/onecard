<script setup lang="ts">
import { ref } from 'vue'

import AccessAuthorizationSection from '@/components/AccessAuthorizationSection.vue'
import MerchantManagementSection from '@/components/MerchantManagementSection.vue'
import SettlementManagementSection from '@/components/SettlementManagementSection.vue'
import SubsidyManagementSection from '@/components/SubsidyManagementSection.vue'
import SystemPlatformSection from '@/components/SystemPlatformSection.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

type OperationsSection = 'merchants' | 'subsidies' | 'settlement' | 'permissions' | 'platform'

const session = useSessionStore()
const activeSection = ref<OperationsSection>(session.isDemo && session.canAccess('onecard-admin') ? 'merchants' : 'settlement')
const message = ref('')
const allSections: { id: OperationsSection; label: string }[] = [
  { id: 'merchants', label: '商户与窗口' },
  { id: 'subsidies', label: '补助发放' },
  { id: 'settlement', label: '资金清算' },
  { id: 'permissions', label: '权限与子系统' },
  { id: 'platform', label: '终端与系统' },
]
const sections = session.canAccess('onecard-admin')
  ? allSections
  : allSections.filter((item) => item.id === 'settlement')
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading
      eyebrow="综合管理 / 业务与平台"
      title="业务与平台"
      description="管理商户经营、资金清分、补助计划、角色授权和终端接入。"
    >
      <span class="demo-state-pill"><i /> 样例账期 · 2026-12-21</span>
    </PageHeading>
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>
    <nav class="voucher-tabs operations-tabs" aria-label="业务与平台模块">
      <button
        v-for="item in sections"
        :key="item.id"
        :class="['voucher-tab', { 'voucher-tab--active': activeSection === item.id }]"
        type="button"
        @click="activeSection = item.id"
      >
        {{ item.label }}
      </button>
    </nav>

    <MerchantManagementSection
      v-if="activeSection === 'merchants'"
      @status-change="message = $event"
    />
    <SubsidyManagementSection
      v-else-if="activeSection === 'subsidies'"
      @status-change="message = $event"
    />
    <SettlementManagementSection
      v-else-if="activeSection === 'settlement'"
      @status-change="message = $event"
    />
    <AccessAuthorizationSection
      v-else-if="activeSection === 'permissions'"
      @status-change="message = $event"
    />
    <SystemPlatformSection v-else @status-change="message = $event" />
  </template>

  <template v-else>
    <PageHeading
      eyebrow="综合管理 / 业务与平台"
      title="业务与平台"
      description="管理商户、补助、资金清算、角色授权和终端设备。"
    />
    <nav class="voucher-tabs operations-tabs" aria-label="业务与平台模块">
      <button
        v-for="item in sections"
        :key="item.id"
        :class="['voucher-tab', { 'voucher-tab--active': activeSection === item.id }]"
        type="button"
        @click="activeSection = item.id"
      >
        {{ item.label }}
      </button>
    </nav>
    <MerchantManagementSection
      v-if="activeSection === 'merchants'"
      :demo="false"
      @status-change="message = $event"
    />
    <SubsidyManagementSection
      v-else-if="activeSection === 'subsidies'"
      :demo="false"
      @status-change="message = $event"
    />
    <SettlementManagementSection
      v-else-if="activeSection === 'settlement'"
      :demo="false"
      @status-change="message = $event"
    />
    <section class="panel empty-state" role="status">
      <h2>{{ activeSection === 'permissions' ? '权限与子系统管理接口尚未接入' : '终端与系统管理接口尚未接入' }}</h2>
      <p>当前环境没有对应的后端读写接口，无法保存或发布管理变更。</p>
    </section>
  </template>
</template>
