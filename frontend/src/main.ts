import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { createWebHistory } from 'vue-router'
import App from './App.vue'
import { usePreviewAuth } from './features/auth/preview'
import { useInterviewPractice } from './features/interview/practice'
import { createAppRouter } from './router.ts'
import './styles.css'

const pinia = createPinia()
const auth = usePreviewAuth(pinia)
const practice = useInterviewPractice(pinia)
const router = createAppRouter(
  createWebHistory(),
  () => Boolean(auth.user),
  () => Boolean(practice.question && practice.stream),
)

router.afterEach((to, from, failure) => {
  if (failure || to.name === from.name) return
  if (from.name === 'practice-room' || (from.name === 'practice-setup' && to.name !== 'practice-room')) {
    practice.reset()
  }
})
window.addEventListener('pagehide', practice.stopCamera)

createApp(App).use(pinia).use(router).mount('#app')
