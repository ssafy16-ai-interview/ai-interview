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
  () => ({
    room: Boolean(practice.question && practice.stream),
    result: Boolean(practice.result),
    complete: practice.sessionFinished,
  }),
)

router.afterEach((to, from, failure) => {
  if (failure || to.name === from.name) return
  const continues = (from.name === 'practice-setup' && to.name === 'practice-room')
    || (from.name === 'practice-room' && to.name === 'practice-result')
    || (from.name === 'practice-result' && to.name === 'practice-complete')
    || (from.name === 'practice-complete' && to.name === 'practice-result')
  const wasPracticing = typeof from.name === 'string' && from.name.startsWith('practice-')
  if (wasPracticing && !continues) {
    practice.reset()
  }
})
window.addEventListener('pagehide', practice.stopCamera)

createApp(App).use(pinia).use(router).mount('#app')
