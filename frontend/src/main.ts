import './assets/main.css'

import { VueQueryPlugin } from '@tanstack/vue-query'
import { createPinia } from 'pinia'
import { createApp } from 'vue'

import App from './App.vue'
import { initializeAuth } from './auth/keycloak'
import router from './router'

await initializeAuth()

const app = createApp(App)

app.use(createPinia())
app.use(VueQueryPlugin)
app.use(router)
await router.isReady()
app.mount('#app')
