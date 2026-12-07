<script setup lang="ts">
import { ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import AppField from '../components/AppField.vue'
import SocialButtons from '../components/SocialButtons.vue'
import { usePreviewAuth, validPreviewPassphrase } from '../features/auth/preview'
import { authErrorMessage } from '../features/auth/emailApi'

const auth = usePreviewAuth()
const name = ref('')
const email = ref('')
const passphrase = ref('')
const confirmation = ref('')
const terms = ref(false)
const privacy = ref(false)
const error = ref('')
const dialogOpen = ref(false)
const dialogTitle = ref('')
const dialogText = ref('')
const registered = ref(false)
const pending = ref(false)

function showNotice(title: string, message: string) {
  dialogTitle.value = title
  dialogText.value = message
  dialogOpen.value = true
}

async function submit() {
  if (registered.value || pending.value) return
  error.value = ''
  if (!name.value.trim()) {
    error.value = '이름을 입력해 주세요.'
    return
  }
  if (!validPreviewPassphrase(passphrase.value)) {
    error.value = '영문과 숫자를 포함해 비밀번호를 8자 이상 입력해 주세요.'
    return
  }
  if (passphrase.value !== confirmation.value) {
    error.value = '비밀번호 확인이 일치하지 않아요.'
    return
  }
  if (!terms.value || !privacy.value) {
    error.value = '필수 항목에 모두 동의해 주세요.'
    return
  }
  pending.value = true
  try {
    await auth.register(name.value, email.value, passphrase.value, terms.value, privacy.value)
    passphrase.value = ''
    confirmation.value = ''
    registered.value = true
    showNotice('회원가입을 완료했어요', '가입한 이메일과 비밀번호로 로그인해 주세요.')
  } catch (cause) {
    error.value = authErrorMessage(cause)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>나의 다음을 시작하세요</h1>
      <p>이메일로 가입하거나 사용 중인 소셜 계정으로 시작할 수 있어요.</p>
    </div>
    <div class="signup-grid">
      <section class="panel">
        <h2>계정 정보</h2>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="name" label="이름" autocomplete="name" placeholder="이름을 입력해 주세요" :maxlength="100" />
          <AppField v-model="email" type="email" label="이메일" autocomplete="email" placeholder="you@example.com" :maxlength="254" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="new-password" placeholder="영문·숫자 포함 8자 이상" :maxlength="128" />
          <AppField v-model="confirmation" type="password" label="비밀번호 확인" autocomplete="new-password" placeholder="비밀번호를 다시 입력해 주세요" :maxlength="128" />
          <fieldset class="consents">
            <legend class="sr-only">필수 동의 항목</legend>
            <label><input v-model="terms" type="checkbox"> 필수 · 서비스 이용약관에 동의합니다.</label>
            <label><input v-model="privacy" type="checkbox"> 필수 · 개인정보 수집·이용에 동의합니다.</label>
            <AppButton variant="text" :to="{ name: 'privacy' }">개인정보 처리 안내 보기</AppButton>
          </fieldset>
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="registered || pending">{{ pending ? '가입 중' : '회원가입 완료' }}</AppButton>
            <AppButton :to="{ name: 'login' }" variant="secondary">로그인으로 돌아가기</AppButton>
          </div>
        </form>
      </section>

      <aside class="signup-aside">
        <section class="panel">
          <h2>소셜 계정으로 간편하게</h2>
          <SocialButtons />
          <p class="muted social-hint">처음이라면 인증 후 필수 약관을 확인해 주세요.</p>
        </section>
        <section class="panel panel--tint">
          <h2>작은 연습이 쌓이면</h2>
          <p class="feature-lines">질문별 피드백<br>영상으로 확인하는 근거<br>이전 연습과의 변화</p>
        </section>
      </aside>
    </div>
    <AppDialog v-model="dialogOpen" :title="dialogTitle">
      <p>{{ dialogText }}</p>
      <template v-if="registered" #actions>
        <AppButton :to="{ name: 'login' }">로그인하기</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
