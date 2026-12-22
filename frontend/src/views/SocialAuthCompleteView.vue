<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { authErrorMessage, EmailAuthError, socialConfirmationApi, withAuthLock } from '../features/auth/emailApi'

const route = useRoute()
const router = useRouter()
const auth = usePreviewAuth()
const failed = ref(false)
const choice = ref<Awaited<ReturnType<typeof socialConfirmationApi.get>>>()
const dialogOpen = ref(false)
const saving = ref(false)
const choiceError = ref('')
const providerName = computed(() => choice.value?.provider === 'naver' ? '네이버' : '카카오')
const message = computed(() => {
  if (choiceError.value) return choiceError.value
  switch (route.query.error) {
    case 'cancelled': return '소셜 로그인을 취소했어요.'
    case 'unavailable':
    case 'unsupported': return '이 로그인 수단은 아직 이용할 수 없어요.'
    default: return '소셜 로그인을 완료하지 못했어요. 다시 시도해 주세요.'
  }
})

async function decide(confirmed: boolean) {
  const account = choice.value
  if (!account || saving.value) return
  choiceError.value = ''
  saving.value = true
  try {
    const result = await withAuthLock(() => socialConfirmationApi.decide(account.confirmation_id, confirmed))
    window.location.replace(result.location)
  } catch (cause) {
    choiceError.value = authErrorMessage(cause)
    if (cause instanceof EmailAuthError && cause.code === 'SOCIAL_CONFIRMATION_EXPIRED') {
      dialogOpen.value = false
      failed.value = true
    }
    saving.value = false
  }
}

onMounted(async () => {
  if (route.query.error) {
    failed.value = true
    return
  }
  if (route.query.confirm === '1') {
    try {
      choice.value = await socialConfirmationApi.get()
      dialogOpen.value = true
    } catch (cause) {
      choiceError.value = authErrorMessage(cause)
      failed.value = true
    }
    return
  }
  if (auth.isPreview || !(await auth.signedIn())) {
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
    <section v-if="!dialogOpen" class="panel">
      <h1>{{ failed ? '로그인하지 못했어요' : '로그인 확인 중' }}</h1>
      <p v-if="failed" role="alert">{{ message }}</p>
      <a v-if="failed" class="button button--primary" href="/">로그인 화면으로</a>
    </section>
    <AppDialog v-model="dialogOpen" title="이 계정으로 로그인할까요?" @cancel.prevent>
      <p>{{ providerName }} 계정<span v-if="choice?.display_name"> · <strong>{{ choice.display_name }}</strong></span></p>
      <p v-if="choiceError" class="form-error" role="alert">{{ choiceError }}</p>
      <template #actions>
        <AppButton :disabled="saving" @click="decide(true)">예, 로그인</AppButton>
        <AppButton variant="secondary" autofocus :disabled="saving" @click="decide(false)">아니요, 다른 계정으로 로그인</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
