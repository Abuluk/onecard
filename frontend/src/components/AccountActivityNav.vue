<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'

const route = useRoute()
const links = [
  { to: '/me/transactions', label: '消费记录' },
  { to: '/me/recharge', label: '充值与订单' },
  { to: '/me/recharge/refunds', label: '退款记录' },
]
</script>

<template>
  <nav class="portal-sections" aria-label="账户收支">
    <RouterLink v-for="link in links" :key="link.to" :to="link.to"
      :aria-current="link.to === route.path ? 'page' : undefined">{{ link.label }}</RouterLink>
  </nav>
</template>
