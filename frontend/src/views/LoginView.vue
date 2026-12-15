<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import SocialButtons from '../components/SocialButtons.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { authErrorMessage } from '../features/auth/emailApi'

const auth = usePreviewAuth()
const router = useRouter()
const email = ref('')
const passphrase = ref('')
const error = ref('')
const pending = ref(false)

async function submit() {
  if (pending.value) return
  pending.value = true
  error.value = ''
  try {
    await auth.login(email.value, passphrase.value)
    passphrase.value = ''
    await router.push({ name: 'home' })
  } catch (cause) {
    error.value = authErrorMessage(cause)
  } finally {
    pending.value = false
  }
}

function enterDemo() {
  if (auth.loginDemo()) void router.push({ name: 'home' })
}
</script>

<template>
  <div class="page login-page">
    <div class="login-grid">
      <section class="intro">
        <h1>다음 면접을<br>위한 연습.</h1>
        <p class="intro-copy">질문에 답하고, 촬영한 영상과 피드백을 함께 확인하세요.</p>
      </section>

      <section class="panel auth-panel" aria-labelledby="login-title">
        <h2 id="login-title">로그인</h2>
        <p v-if="auth.expired" class="form-error" role="alert">로그인 시간이 만료됐어요. 다시 로그인해 주세요.</p>
        <p v-if="auth.enabled" class="preview-note">실험용 계정으로 면접 연습을 미리 볼 수 있어요.</p>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="email" type="email" label="이메일" autocomplete="username" placeholder="you@example.com" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="current-password" placeholder="비밀번호를 입력해 주세요" />
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="pending">{{ pending ? '로그인 중' : '로그인' }}</AppButton>
            <AppButton v-if="auth.enabled" variant="secondary" :disabled="pending" @click="enterDemo">실험용 계정으로 시작</AppButton>
          </div>
        </form>
        <div class="actions account-prompt">
          <span>아직 계정이 없나요?</span>
          <AppButton :to="{ name: 'signup' }" variant="secondary">회원가입</AppButton>
        </div>
        <AppButton variant="text" :to="{ name: 'password-reset' }">비밀번호를 잊으셨나요?</AppButton>
        <p class="social-label">또는 소셜 계정으로 로그인</p>
        <SocialButtons />
      </section>
    </div>
    <p class="page-note">영상과 음성은 면접 분석에 사용됩니다. 처리 안내는 가입 및 촬영 전에 확인할 수 있어요.</p>
  </div>
</template>
