import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useFeedbackStore = defineStore('feedback', () => {
  const message = ref('')

  function showMessage(value: string): void {
    message.value = value
    window.setTimeout(() => {
      if (message.value === value) message.value = ''
    }, 3200)
  }

  return { message, showMessage }
})
