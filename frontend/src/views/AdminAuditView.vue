<script setup lang="ts">
import { ClipboardList } from '@lucide/vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="合规与追溯" title="操作记录" description="按操作人、业务对象和时间范围追溯管理行为。" />
    <ApiPendingState><template #icon><ClipboardList :size="23" /></template></ApiPendingState>
  </template>
  <template v-else><ApiPendingState /></template>
</template>
