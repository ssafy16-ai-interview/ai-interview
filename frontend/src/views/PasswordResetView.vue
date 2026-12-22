<script setup lang="ts">
import { ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import { usePreviewAuth, validPreviewPassphrase } from '../features/auth/preview'

const auth = usePreviewAuth()
const email = ref(auth.user?.email ?? '')
const candidate = ref('')
const confirmation = ref('')
const error = ref('')
const step = ref<'request' | 'email' | 'change' | 'done'>(auth.user ? 'change' : 'request')

function submit() {
  error.value = ''
  if (step.value === 'request') {
    step.value = 'email'
    return
  }
  if (!validPreviewPassphrase(candidate.value)) {
    error.value = '영문과 숫자를 포함해 8자 이상 입력해 주세요.'
    return
  }
  if (candidate.value !== confirmation.value) {
    error.value = '비밀번호 확인이 일치하지 않아요.'
    return
  }
  if (!auth.resetPassphrase(email.value, candidate.value)) {
    error.value = '미리보기 계정의 이메일을 확인해 주세요.'
    return
  }
  candidate.value = ''
  confirmation.value = ''
  step.value = 'done'
}
</script>

<template>
  <!-- The API has no reset-mail endpoint yet, so outside the dev preview this page explains what works today. -->
  <div v-if="!auth.enabled" class="page">
    <div class="page-heading">
      <h1>비밀번호 재설정</h1>
      <p>재설정 메일은 아직 준비 중이에요.</p>
    </div>
    <section class="panel narrow-panel report-stack reset-help">
      <div>
        <h2>소셜 계정으로 가입했다면</h2>
        <p class="muted">비밀번호가 없어요. 가입할 때 쓴 소셜 버튼으로 로그인해 주세요.</p>
      </div>
      <div>
        <h2>이메일로 가입했다면</h2>
        <p v-if="auth.user" class="muted">마이페이지에서 바꿀 수 있어요.</p>
        <p v-else class="muted">브라우저·비밀번호 관리자에 저장된 비밀번호를 확인해 주세요. 로그인하면 마이페이지에서 바꿀 수 있어요.</p>
      </div>
      <div class="actions">
        <AppButton v-if="auth.user" :to="{ name: 'account' }">마이페이지에서 변경</AppButton>
        <template v-else>
          <AppButton :to="{ name: 'login' }">로그인</AppButton>
          <AppButton :to="{ name: 'signup' }" variant="secondary">회원가입</AppButton>
        </template>
      </div>
    </section>
  </div>
  <div v-else class="page">
    <div class="page-heading"><h1>비밀번호 재설정</h1><p>미리보기라 메일은 보내지 않아요.</p></div>
    <section class="panel narrow-panel">
      <div v-if="step === 'email'" class="report-stack">
        <h2>재설정 메일 예시</h2>
        <div class="actions"><AppButton @click="step = 'change'">예시 재설정 링크 열기</AppButton><AppButton variant="secondary" @click="step = 'request'">이메일 다시 입력</AppButton></div>
      </div>
      <div v-else-if="step === 'done'" class="report-stack">
        <h2>비밀번호를 바꿨어요</h2><p>미리보기라 지금 실행 중에만 유지돼요.</p>
        <div class="actions"><AppButton :to="{ name: auth.user ? 'account' : 'login' }">{{ auth.user ? '마이페이지로' : '로그인 화면으로' }}</AppButton></div>
      </div>
      <form v-else class="form" @submit.prevent="submit">
        <AppField v-if="step === 'request'" v-model="email" label="가입 이메일" type="email" />
        <template v-else>
          <AppField v-model="candidate" label="새 비밀번호" type="password" autocomplete="new-password" :maxlength="128" />
          <AppField v-model="confirmation" label="새 비밀번호 확인" type="password" autocomplete="new-password" :maxlength="128" />
        </template>
        <p v-if="error" class="form-error" role="alert">{{ error }}</p>
        <div class="actions">
          <AppButton type="submit">{{ step === 'request' ? '재설정 요청' : '비밀번호 저장' }}</AppButton>
          <AppButton :to="{ name: auth.user ? 'account' : 'login' }" variant="secondary">돌아가기</AppButton>
        </div>
      </form>
    </section>
  </div>
</template>

<style scoped>
.reset-help h2 + p { margin-top: 6px; }
</style>
