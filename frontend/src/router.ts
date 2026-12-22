import { createRouter, type RouterHistory, type RouterScrollBehavior } from 'vue-router'

export const SITE_NAME = '면뽀'

export function pageTitle(meta: Record<string | number | symbol, unknown>) {
  return typeof meta.title === 'string' && meta.title ? `${meta.title} · ${SITE_NAME}` : `${SITE_NAME} · AI 면접 연습`
}

// Back/forward restores where the reader was, an anchor such as #content scrolls to its target,
// a query-only change (history filters, feedback tab) keeps the position, and a new page starts at the top.
export const scrollBehavior: RouterScrollBehavior = (to, from, savedPosition) => {
  if (savedPosition) return savedPosition
  if (to.hash) return { el: to.hash }
  if (to.path === from.path) return false
  return { top: 0 }
}

export function createAppRouter(
  history: RouterHistory,
  isSignedIn: () => boolean | Promise<boolean> = () => false,
  practiceAccess = () => ({ prepared: false, room: false, result: false, complete: false, followup: false, retry: false, processing: false }),
) {
  const router = createRouter({
    history,
    scrollBehavior,
    routes: [
      { path: '/', name: 'login', component: () => import('./views/LoginView.vue'), meta: { title: '로그인', guest: true } },
      { path: '/signup', name: 'signup', component: () => import('./views/SignupView.vue'), meta: { title: '회원가입', guest: true } },
      { path: '/auth/complete', name: 'auth-complete', component: () => import('./views/SocialAuthCompleteView.vue'), meta: { title: '로그인 확인' } },
      { path: '/password/reset', name: 'password-reset', component: () => import('./views/PasswordResetView.vue'), meta: { title: '비밀번호 재설정' } },
      { path: '/privacy', name: 'privacy', component: () => import('./views/PrivacyView.vue'), meta: { title: '개인정보·처리 안내' } },
      { path: '/sample', name: 'sample-report', component: () => import('./views/SampleReportView.vue'), meta: { title: '샘플 보고서' } },
      { path: '/notices', name: 'notices', component: () => import('./views/NoticeBoardView.vue'), meta: { title: '공지사항' } },
      { path: '/home', name: 'home', component: () => import('./views/HomeView.vue'), meta: { title: '홈', account: true } },
      { path: '/practice/preparation', name: 'practice-preparation', component: () => import('./views/InterviewPreparationView.vue'), meta: { title: '면접 사전정보', account: true } },
      { path: '/practice/setup', name: 'practice-setup', component: () => import('./views/InterviewSetupView.vue'), meta: { title: '면접 준비', account: true } },
      { path: '/practice/followup', name: 'practice-followup', component: () => import('./views/InterviewSetupView.vue'), props: { followup: true }, meta: { title: '꼬리질문 준비', account: true } },
      { path: '/practice/retry', name: 'practice-retry', component: () => import('./views/InterviewSetupView.vue'), props: { retry: true }, meta: { title: '다시 답변 준비', account: true } },
      { path: '/practice/room', name: 'practice-room', component: () => import('./views/InterviewRoomView.vue'), meta: { title: '면접 진행', account: true } },
      { path: '/practice/processing', name: 'practice-processing', component: () => import('./views/InterviewProcessingView.vue'), meta: { title: '답변 처리 중', account: true } },
      { path: '/practice/result', name: 'practice-result', component: () => import('./views/RoundReportView.vue'), meta: { title: '언어 피드백', account: true, report: true } },
      { path: '/practice/result/nonverbal', name: 'practice-nonverbal', component: () => import('./views/RoundReportView.vue'), props: { nonverbal: true }, meta: { title: '비언어 피드백', account: true, report: true } },
      { path: '/practice/complete', name: 'practice-complete', component: () => import('./views/SessionCompleteView.vue'), meta: { title: '면접 연습 완료', account: true } },
      { path: '/history', name: 'history', component: () => import('./views/InterviewHistoryView.vue'), meta: { title: '내 면접 기록', account: true } },
      { path: '/progress', redirect: { name: 'history' } },
      { path: '/history/:sessionId', name: 'history-session', component: () => import('./views/InterviewHistoryView.vue'), meta: { title: '면접 기록 상세', account: true } },
      { path: '/history/:sessionId/:roundNumber', name: 'history-round', component: () => import('./views/RoundReportView.vue'), props: route => ({ nonverbal: route.query.feedback === 'nonverbal' }), meta: { title: '면접 피드백', account: true } },
      { path: '/account', name: 'account', component: () => import('./views/AccountView.vue'), meta: { title: '마이페이지', account: true } },
      { path: '/:pathMatch(.*)*', redirect: { name: 'login' } },
    ],
  })
  router.beforeEach(async (to) => {
    const signedIn = await isSignedIn()
    if (to.meta.account && !signedIn) return { name: 'login' }
    if (to.meta.guest && signedIn) return { name: 'home' }
    const access = practiceAccess()
    if (to.name === 'practice-setup' && !access.prepared
      && !(typeof to.query.session === 'string' && typeof to.query.round === 'string')) {
      return { name: 'practice-preparation', replace: true }
    }
    if (to.name === 'practice-room' && !access.room) return { name: 'practice-setup', replace: true }
    if (to.meta.report && !access.result) return { name: access.processing ? 'practice-processing' : 'practice-setup', replace: true }
    if (to.name === 'practice-processing' && !access.processing) {
      return { name: access.result ? 'practice-result' : 'practice-setup', replace: true }
    }
    if (to.name === 'practice-retry' && !access.retry) {
      return { name: access.result ? 'practice-result' : 'practice-setup', replace: true }
    }
    if (to.name === 'practice-followup' && !access.followup) {
      return { name: access.result ? 'practice-result' : 'practice-setup', replace: true }
    }
    if (to.name === 'practice-complete' && !access.complete) {
      return { name: access.result ? 'practice-result' : 'practice-setup', replace: true }
    }
  })
  return router
}
