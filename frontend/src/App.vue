<script setup lang="ts">
import { ref } from 'vue'
import AppDialog from './components/AppDialog.vue'
import { usePreviewAuth } from './features/auth/preview'

const auth = usePreviewAuth()
const upcoming = ref('')
const dialogOpen = ref(false)

function showUpcoming(feature: string) {
  upcoming.value = feature
  dialogOpen.value = true
}
</script>

<template>
  <a class="skip-link" href="#content">본문으로 건너뛰기</a>
  <header class="site-header">
    <div class="shell header-inner">
      <RouterLink :to="{ name: auth.user ? 'home' : 'login' }" class="wordmark">다음 <span>/</span> 면접 연습</RouterLink>
      <nav v-if="auth.user" class="main-nav" aria-label="주 메뉴">
        <RouterLink :to="{ name: 'home' }">홈</RouterLink>
        <button type="button" @click="showUpcoming('면접 연습')">면접 연습</button>
        <button type="button" @click="showUpcoming('내 면접 기록')">내 면접 기록</button>
        <RouterLink :to="{ name: 'account' }">마이페이지</RouterLink>
      </nav>
      <span v-if="auth.user" class="header-caption">{{ auth.user.name }} 님</span>
      <span v-else class="header-caption">나의 다음 면접을 준비하는 시간</span>
    </div>
  </header>
  <main id="content" class="shell" tabindex="-1">
    <RouterView />
  </main>
  <AppDialog v-model="dialogOpen" title="이용 안내">
    <p>{{ upcoming }} 기능을 준비 중이에요.</p>
  </AppDialog>
</template>
