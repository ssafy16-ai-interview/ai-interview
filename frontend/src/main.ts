import { createPinia } from 'pinia'
import { createApp, watch } from 'vue'
import { createWebHistory } from 'vue-router'
import App from './App.vue'
import { usePreviewAuth } from './features/auth/preview'
import { useInterviewPractice } from './features/interview/practice'
import { clearPreparationDraft, emptyPreparationDraft, readPreparationDraft, writePreparationDraft } from './features/interview/preparationDraft'
import { clearPreparedQuestions, readPreparedQuestions, writePreparedQuestions } from './features/interview/preparedQuestions'
import { createAppRouter, pageTitle } from './router.ts'
import { isStaleBuildError, shouldReloadForStaleBuild, STALE_RELOAD_KEY } from './staleBuild.ts'
import './styles.css'

const pinia = createPinia()
const auth = usePreviewAuth(pinia)
const socialCallback = window.location.pathname === '/auth/complete'
const callbackQuery = new URLSearchParams(window.location.search)
const awaitingSocialConfirmation = socialCallback && callbackQuery.get('confirm') === '1' && !callbackQuery.has('error')
const authReady = awaitingSocialConfirmation ? Promise.resolve() : auth.restoreSession(socialCallback && !callbackQuery.has('error'))
const practice = useInterviewPractice(pinia)

// Signing in loads that user's preparation draft for this tab; signing out or deleting the account
// forgets it. An expired session keeps it, and only the same user gets it back after signing in again.
watch(() => auth.user?.id ?? '', (owner, previous) => {
  if (owner) {
    practice.preparation = readPreparationDraft(owner) ?? emptyPreparationDraft()
    // 초안을 바꾸면 store 가 질문을 지우므로 초안 다음에 질문을 되살린다
    const prepared = readPreparedQuestions(owner)
    practice.preparedAnalysis = prepared?.analysis ?? null
    practice.practicedQuestions = prepared?.practiced ?? []
    practice.questionPreview = prepared?.preview ?? false
  } else if (previous && !auth.expired) {
    practice.preparation = emptyPreparationDraft()
    clearPreparationDraft()
    clearPreparedQuestions()
  }
}, { immediate: true })
watch(() => practice.preparation, draft => {
  if (auth.user) writePreparationDraft(auth.user.id, draft)
}, { deep: true })
watch(() => [practice.preparedAnalysis, practice.practicedQuestions, practice.questionPreview] as const, ([analysis, practiced, preview]) => {
  if (auth.user) writePreparedQuestions(auth.user.id, { analysis, practiced: [...practiced], preview })
}, { deep: true })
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

// 배포 전에 연 탭이 사라진 화면 파일을 받으려다 실패하면 가려던 주소를 새 빌드로 다시 연다(30초에 한 번까지).
router.onError((error, to) => {
  if (!isStaleBuildError(error)) return
  let last: string | null = null
  try { last = sessionStorage.getItem(STALE_RELOAD_KEY) } catch { /* 저장소를 못 쓰면 기록 없이 한 번 연다 */ }
  if (!shouldReloadForStaleBuild(Date.now(), last)) {
    console.error('새 화면 파일을 받지 못했어요. 새로고침해 주세요.', error)
    return
  }
  try { sessionStorage.setItem(STALE_RELOAD_KEY, String(Date.now())) } catch { /* 위와 같음 */ }
  window.location.assign(to.fullPath)
})

router.afterEach((to, from, failure) => {
  if (!failure) document.title = pageTitle(to.meta)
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
