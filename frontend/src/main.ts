import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { createWebHistory } from 'vue-router'
import App from './App.vue'
import { createAppRouter } from './router.ts'

createApp(App).use(createPinia()).use(createAppRouter(createWebHistory())).mount('#app')
