import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { createWebHistory } from 'vue-router'
import App from './App.vue'
import { usePreviewAuth } from './features/auth/preview'
import { createAppRouter } from './router.ts'
import './styles.css'

const pinia = createPinia()
const auth = usePreviewAuth(pinia)
const router = createAppRouter(createWebHistory(), () => Boolean(auth.user))

createApp(App).use(pinia).use(router).mount('#app')
