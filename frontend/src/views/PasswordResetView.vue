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
  if (!auth.enabled) {
    error.value = '비밀번호 재설정은 계정 서비스 연결 후 이용할 수 있어요.'
    return
  }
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
    error.value = '이 미리보기에서 비밀번호를 사용하는 계정의 이메일을 확인해 주세요.'
    return
  }
  candidate.value = ''
  confirmation.value = ''
  step.value = 'done'
}
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>비밀번호 재설정</h1><p>이 미리보기에서는 실제 이메일을 보내지 않아요.</p></div>
    <section class="panel narrow-panel">
      <div v-if="step === 'email'" class="report-stack">
        <h2>재설정 메일 예시</h2>
        <p>메일에서 재설정 링크를 열었을 때의 화면을 확인할 수 있어요.</p>
        <div class="actions"><AppButton @click="step = 'change'">예시 재설정 링크 열기</AppButton><AppButton variant="secondary" @click="step = 'request'">이메일 다시 입력</AppButton></div>
      </div>
      <div v-else-if="step === 'done'" class="report-stack">
        <h2>비밀번호를 변경했어요</h2><p>이 미리보기에서는 변경이 현재 앱 실행 중에만 유지돼요.</p>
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
