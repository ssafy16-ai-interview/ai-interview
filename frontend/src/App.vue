<script setup lang="ts">
import { usePreviewAuth } from './features/auth/preview'

const auth = usePreviewAuth()
</script>

<template>
  <a class="skip-link" href="#content">본문으로 건너뛰기</a>
  <header class="site-header">
    <div class="shell header-inner">
      <RouterLink :to="{ name: auth.user ? 'home' : 'login' }" class="wordmark">다음 <span>/</span> 면접 연습</RouterLink>
      <nav v-if="auth.user" class="main-nav" aria-label="주 메뉴">
        <RouterLink :to="{ name: 'home' }">홈</RouterLink>
        <RouterLink :to="{ name: 'practice-preparation' }">면접 연습</RouterLink>
        <RouterLink :to="{ name: 'history' }">내 면접 기록</RouterLink>
        <RouterLink :to="{ name: 'progress' }">성장 기록</RouterLink>
        <RouterLink :to="{ name: 'account' }">마이페이지</RouterLink>
      </nav>
      <span v-if="auth.user" class="header-caption">{{ auth.user.name }} 님</span>
      <span v-else class="header-caption">나의 다음 면접을 준비하는 시간</span>
    </div>
  </header>
  <main id="content" class="shell" tabindex="-1">
    <RouterView />
  </main>
</template>
