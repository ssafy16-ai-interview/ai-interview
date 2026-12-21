import { createRouter, type RouterHistory } from 'vue-router'

export function createAppRouter(
  history: RouterHistory,
  isSignedIn: () => boolean | Promise<boolean> = () => false,
  practiceAccess = () => ({ prepared: false, room: false, result: false, complete: false, followup: false, retry: false, processing: false }),
) {
  const router = createRouter({
    history,
    routes: [
      { path: '/', name: 'login', component: () => import('./views/LoginView.vue'), meta: { guest: true } },
      { path: '/signup', name: 'signup', component: () => import('./views/SignupView.vue'), meta: { guest: true } },
      { path: '/auth/complete', name: 'auth-complete', component: () => import('./views/SocialAuthCompleteView.vue') },
      { path: '/password/reset', name: 'password-reset', component: () => import('./views/PasswordResetView.vue') },
      { path: '/privacy', name: 'privacy', component: () => import('./views/PrivacyView.vue') },
      { path: '/sample', name: 'sample-report', component: () => import('./views/SampleReportView.vue'), meta: { title: '샘플 보고서' } },
      { path: '/home', name: 'home', component: () => import('./views/HomeView.vue'), meta: { account: true } },
      { path: '/practice/preparation', name: 'practice-preparation', component: () => import('./views/InterviewPreparationView.vue'), meta: { account: true } },
      { path: '/practice/setup', name: 'practice-setup', component: () => import('./views/InterviewSetupView.vue'), meta: { account: true } },
      { path: '/practice/followup', name: 'practice-followup', component: () => import('./views/InterviewSetupView.vue'), props: { followup: true }, meta: { account: true } },
      { path: '/practice/retry', name: 'practice-retry', component: () => import('./views/InterviewSetupView.vue'), props: { retry: true }, meta: { account: true } },
      { path: '/practice/room', name: 'practice-room', component: () => import('./views/InterviewRoomView.vue'), meta: { account: true } },
      { path: '/practice/processing', name: 'practice-processing', component: () => import('./views/InterviewProcessingView.vue'), meta: { account: true } },
      { path: '/practice/result', name: 'practice-result', component: () => import('./views/RoundReportView.vue'), meta: { account: true, report: true } },
      { path: '/practice/result/nonverbal', name: 'practice-nonverbal', component: () => import('./views/RoundReportView.vue'), props: { nonverbal: true }, meta: { account: true, report: true } },
      { path: '/practice/complete', name: 'practice-complete', component: () => import('./views/SessionCompleteView.vue'), meta: { account: true } },
      { path: '/history', name: 'history', component: () => import('./views/InterviewHistoryView.vue'), meta: { account: true } },
      { path: '/progress', redirect: { name: 'history' } },
      { path: '/history/:sessionId', name: 'history-session', component: () => import('./views/InterviewHistoryView.vue'), meta: { account: true } },
      { path: '/history/:sessionId/:roundNumber', name: 'history-round', component: () => import('./views/RoundReportView.vue'), props: route => ({ nonverbal: route.query.feedback === 'nonverbal' }), meta: { account: true } },
      { path: '/account', name: 'account', component: () => import('./views/AccountView.vue'), meta: { account: true } },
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
