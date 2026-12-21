<script setup lang="ts">
import AdminDoorsView from '@/views/AdminDoorsView.vue'
import AccessOperationsView from '@/views/AccessOperationsView.vue'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
</script>

<template>
  <AccessOperationsView v-if="session.isDemo" />
  <AdminDoorsView v-else />
</template>
