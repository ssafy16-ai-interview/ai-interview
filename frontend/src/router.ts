import { createRouter, type RouterHistory } from 'vue-router'

export function createAppRouter(history: RouterHistory, isSignedIn = () => false) {
  const router = createRouter({
    history,
    routes: [
      { path: '/', name: 'login', component: () => import('./views/LoginView.vue'), meta: { guest: true } },
      { path: '/signup', name: 'signup', component: () => import('./views/SignupView.vue'), meta: { guest: true } },
      { path: '/home', name: 'home', component: () => import('./views/HomeView.vue'), meta: { account: true } },
      { path: '/account', name: 'account', component: () => import('./views/AccountView.vue'), meta: { account: true } },
      { path: '/:pathMatch(.*)*', redirect: { name: 'login' } },
    ],
  })
  router.beforeEach((to) => {
    if (to.meta.account && !isSignedIn()) return { name: 'login' }
    if (to.meta.guest && isSignedIn()) return { name: 'home' }
  })
  return router
}
