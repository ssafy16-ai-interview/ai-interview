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
const socialCallback = window.location.pathname === '/auth/complete'
  && !new URLSearchParams(window.location.search).has('error')
const authReady = auth.restoreSession(socialCallback)
const practice = useInterviewPractice(pinia)
const router = createAppRouter(
  createWebHistory(),
  async () => {
    await authReady
    return auth.signedIn()
  },
  () => ({
    prepared: practice.preparationConfirmed,
    room: Boolean(practice.question && practice.devicesReady),
    result: Boolean(practice.result && practice.analysisReady),
    processing: Boolean(practice.result && !practice.analysisReady),
    retry: practice.pendingRetry && practice.canRetry,
    complete: practice.sessionFinished,
    followup: practice.pendingFollowup && Boolean(practice.nextFollowup),
  }),
)

router.afterEach((to, from, failure) => {
  if (failure || to.name === from.name) return
  if ((from.name === 'practice-followup' || from.name === 'practice-retry') && to.meta.report) {
    practice.cancelFollowupPreview()
    return
  }
  if (from.name === 'practice-room' && to.meta.report) {
    practice.cancelAnswer()
    return
  }
  if (from.name === 'practice-setup' && to.name === 'practice-preparation') {
    practice.stopDevices()
    return
  }
  if (from.name === 'practice-room' && to.name === 'practice-setup') {
    practice.cancelAnswer()
    return
  }
  const continues = ((from.name === 'practice-setup' || from.name === 'practice-followup' || from.name === 'practice-retry') && to.name === 'practice-room')
    || (from.name === 'practice-room' && to.name === 'practice-processing')
    || (from.name === 'practice-processing' && to.meta.report)
    || (from.name === 'practice-preparation' && to.name === 'practice-setup')
    || (from.meta.report && (to.meta.report || to.name === 'practice-complete' || to.name === 'practice-followup' || to.name === 'practice-retry'))
    || (from.name === 'practice-complete' && to.meta.report)
  const wasPracticing = typeof from.name === 'string' && from.name.startsWith('practice-')
  if (wasPracticing && !continues) {
    practice.reset()
  }
})
window.addEventListener('pagehide', () => {
  practice.stopDevices()
  practice.resetRecording()
})

createApp(App).use(pinia).use(router).mount('#app')
