<script setup lang="ts">
import { ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import AppField from '../components/AppField.vue'
import SocialButtons from '../components/SocialButtons.vue'
import { usePreviewAuth } from '../features/auth/preview'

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

function showNotice(title: string, message: string) {
  dialogTitle.value = title
  dialogText.value = message
  dialogOpen.value = true
}

function submit() {
  if (!auth.enabled) {
    showNotice('이용 안내', '회원가입은 계정 서비스 연결 후 이용할 수 있어요.')
    return
  }
  if (!name.value.trim()) {
    error.value = '이름을 입력해 주세요.'
    return
  }
  if (passphrase.value.length < 8 || !/[a-z]/i.test(passphrase.value) || !/\d/.test(passphrase.value)) {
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
  if (!auth.register(name.value, email.value, passphrase.value)) {
    error.value = '이 미리보기에서 이미 등록한 이메일이에요.'
    return
  }
  passphrase.value = ''
  confirmation.value = ''
  registered.value = true
  showNotice('테스트 계정이 만들어졌어요', '방금 입력한 테스트 이메일과 비밀번호로 로그인해 주세요.')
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
        <p v-if="auth.enabled" class="preview-note">테스트용 정보를 사용해 주세요. 새로고침하면 사라집니다.</p>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="name" label="이름" autocomplete="name" placeholder="이름을 입력해 주세요" :maxlength="100" />
          <AppField v-model="email" type="email" label="이메일" autocomplete="email" placeholder="you@example.com" :maxlength="254" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="new-password" placeholder="영문·숫자 포함 8자 이상" :maxlength="128" />
          <AppField v-model="confirmation" type="password" label="비밀번호 확인" autocomplete="new-password" placeholder="비밀번호를 다시 입력해 주세요" :maxlength="128" />
          <fieldset class="consents">
            <legend class="sr-only">필수 동의 항목</legend>
            <label><input v-model="terms" type="checkbox"> 필수 · 서비스 이용약관에 동의합니다.</label>
            <label><input v-model="privacy" type="checkbox"> 필수 · 개인정보 수집·이용에 동의합니다.</label>
            <AppButton variant="text" @click="showNotice('약관 안내', '이 화면의 동의 선택은 미리보기용입니다. 정식 약관은 계정 서비스 연결 시 제공됩니다.')">약관 내용 보기</AppButton>
          </fieldset>
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="registered">회원가입 완료</AppButton>
            <AppButton :to="{ name: 'login' }" variant="secondary">로그인으로 돌아가기</AppButton>
          </div>
        </form>
      </section>

      <aside class="signup-aside">
        <section class="panel">
          <h2>소셜 계정으로 간편하게</h2>
          <SocialButtons @select="showNotice('이용 안내', `${$event} 계정 연결을 준비 중이에요.`)" />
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
