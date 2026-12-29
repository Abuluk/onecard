<script setup lang="ts">
import { X } from '@lucide/vue'
import { onBeforeUnmount, onMounted, useId, useTemplateRef } from 'vue'

const props = defineProps<{ title: string; alert?: boolean; busy?: boolean; closeLabel?: string }>()
const emit = defineEmits<{ close: [] }>()
const element = useTemplateRef<HTMLDialogElement>('dialog')
const titleId = useId()

onMounted(() => {
  const dialog = element.value
  if (!dialog) return
  if (dialog.showModal) dialog.showModal()
  else dialog.open = true
})
onBeforeUnmount(() => element.value?.close?.())

function close(): void {
  if (!props.busy) emit('close')
}
</script>

<template>
  <dialog
    ref="dialog"
    class="panel portal-dialog"
    :role="alert ? 'alertdialog' : 'dialog'"
    :aria-labelledby="titleId"
    :aria-busy="busy || undefined"
    @cancel.prevent="close"
  >
    <div class="portal-dialog__heading">
      <h2 :id="titleId">{{ title }}</h2>
      <button class="icon-button" type="button" :aria-label="closeLabel || '关闭'" :disabled="busy" @click="close">
        <X :size="19" aria-hidden="true" />
      </button>
    </div>
    <slot />
  </dialog>
</template>

<style scoped>
.portal-dialog {
  width: min(440px, calc(100% - 32px));
  max-height: calc(100% - 32px);
  border: 1px solid var(--line);
  border-radius: 16px;
  color: var(--ink);
  padding: 24px;
}

.portal-dialog::backdrop {
  background: rgb(18 38 30 / 45%);
}

.portal-dialog__heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.portal-dialog__heading h2 {
  margin: 0;
  font-size: 20px;
}

.portal-dialog__heading button {
  flex-shrink: 0;
}
</style>
