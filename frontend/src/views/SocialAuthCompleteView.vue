<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import { usePreviewAuth } from '../features/auth/preview'

const route = useRoute()
const router = useRouter()
const auth = usePreviewAuth()
const failed = ref(false)
const message = computed(() => {
  switch (route.query.error) {
    case 'cancelled': return '소셜 로그인을 취소했어요.'
    case 'unavailable':
    case 'unsupported': return '이 로그인 수단은 아직 이용할 수 없어요.'
    default: return '소셜 로그인을 완료하지 못했어요. 다시 시도해 주세요.'
  }
})

onMounted(async () => {
  if (route.query.error || auth.isPreview || !(await auth.signedIn())) {
    failed.value = true
    return
  }
  const destinations = new Set(['/history', '/account', '/practice/preparation'])
  const next = route.query.next
  await router.replace(typeof next === 'string' && destinations.has(next) ? next : '/home')
})
</script>

<template>
  <div class="page">
    <section class="panel">
      <h1>{{ failed ? '소셜 로그인 안내' : '로그인 확인 중' }}</h1>
      <p v-if="failed" role="alert">{{ message }}</p>
      <AppButton v-if="failed" :to="{ name: 'login' }">로그인 화면으로</AppButton>
    </section>
  </div>
</template>
