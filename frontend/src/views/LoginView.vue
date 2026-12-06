<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import AppField from '../components/AppField.vue'
import SocialButtons from '../components/SocialButtons.vue'
import { usePreviewAuth } from '../features/auth/preview'

const auth = usePreviewAuth()
const router = useRouter()
const email = ref('')
const passphrase = ref('')
const error = ref('')
const notice = ref('')
const dialogOpen = ref(false)

function showNotice(message: string) {
  notice.value = message
  dialogOpen.value = true
}

function submit() {
  if (!auth.enabled) {
    showNotice('이메일 로그인은 계정 서비스 연결 후 이용할 수 있어요.')
    return
  }
  if (!auth.login(email.value, passphrase.value)) {
    error.value = '가입한 테스트 이메일과 비밀번호를 확인해 주세요.'
    return
  }
  passphrase.value = ''
  void router.push({ name: 'home' })
}

function enterDemo() {
  if (auth.loginDemo()) void router.push({ name: 'home' })
}
</script>

<template>
  <div class="page login-page">
    <div class="login-grid">
      <section class="intro">
        <h1>연습은 편안하게.<br>다음 면접은 자신 있게.</h1>
        <p class="intro-copy">질문에 답하고, 내 말과 행동을 돌아보세요.<br>나에게 필요한 피드백으로 다음 연습을 준비해요.</p>
        <section class="panel panel--tint intro-steps">
          <h2>한 번의 연습, 세 번의 성장</h2>
          <ol>
            <li>질문 하나로 시작하기</li>
            <li>영상 근거와 함께 피드백 확인하기</li>
            <li>꼬리질문으로 최대 두 번 더 연습하기</li>
          </ol>
        </section>
      </section>

      <section class="panel auth-panel" aria-labelledby="login-title">
        <h2 id="login-title">다시 만나서 반가워요</h2>
        <p class="muted">로그인하고 나의 연습을 이어가세요.</p>
        <p v-if="auth.expired" class="form-error" role="alert">로그인 시간이 만료됐어요. 다시 로그인해 주세요.</p>
        <p v-if="auth.enabled" class="preview-note">실험용 계정으로 면접 연습을 미리 볼 수 있어요.</p>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="email" type="email" label="이메일" autocomplete="username" placeholder="you@example.com" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="current-password" placeholder="비밀번호를 입력해 주세요" />
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit">로그인</AppButton>
            <AppButton v-if="auth.enabled" variant="secondary" @click="enterDemo">실험용 계정으로 시작</AppButton>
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
    <AppDialog v-model="dialogOpen" title="이용 안내"><p>{{ notice }}</p></AppDialog>
  </div>
</template>
