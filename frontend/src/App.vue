<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { usePreviewAuth } from './features/auth/preview'
import myeonppoLogoUrl from './assets/myeonppo-logo.webp'

const auth = usePreviewAuth()
const route = useRoute()
const accountNavigation = [
  { name: 'home', label: '홈', path: '/home' },
  { name: 'practice-preparation', label: '면접 연습', path: '/practice' },
  { name: 'history', label: '내 면접 기록', path: '/history' },
]
const noticeLink = { name: 'notices', label: '공지사항', path: '/notices' }
const navigation = computed(() => auth.user ? [...accountNavigation, noticeLink] : [noticeLink])
const initial = computed(() => auth.user?.name.trim().slice(0, 1) || '나')
</script>

<template>
  <a class="skip-link" href="#content">본문으로 건너뛰기</a>
  <header class="site-header">
    <div class="shell header-inner">
      <RouterLink :to="{ name: auth.user ? 'home' : 'login' }" class="wordmark" aria-label="면뽀 면접 연습">
        <img :src="myeonppoLogoUrl" class="brand-mark" alt="" width="44" height="34" aria-hidden="true"><span class="brand-name">면뽀</span>
      </RouterLink>
      <nav class="main-nav" aria-label="주 메뉴">
        <RouterLink v-for="item in navigation" :key="item.name" :to="{ name: item.name }"
          :class="{ 'nav-current': route.path === item.path || route.path.startsWith(item.path + '/') }">{{ item.label }}</RouterLink>
      </nav>
      <RouterLink v-if="auth.user" class="account-link" :to="{ name: 'account' }" aria-label="마이페이지">
        <span class="account-initial" aria-hidden="true">{{ initial }}</span><span class="account-label">마이페이지</span>
      </RouterLink>
    </div>
  </header>
  <main id="content" class="shell" tabindex="-1"><RouterView /></main>
</template>
