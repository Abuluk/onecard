<script setup lang="ts">
defineProps<{
  title: string
  description: string
  eyebrow?: string
}>()
</script>

<template>
  <div class="page-heading">
    <p v-if="eyebrow" class="eyebrow">{{ eyebrow }}</p>
    <div class="page-heading__row">
      <div>
        <h1>{{ title }}</h1>
        <p class="muted">{{ description }}</p>
      </div>
      <slot />
    </div>
  </div>
</template>
