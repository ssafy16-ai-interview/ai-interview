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
    showNotice('가입을 마쳤어요', '이메일과 비밀번호로 로그인해 주세요.')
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
      <h1>회원가입</h1>
    </div>
    <div class="signup-grid">
      <section class="panel">
        <h2>이메일로 가입</h2>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="name" label="이름" autocomplete="name" :maxlength="100" />
          <AppField v-model="email" type="email" label="이메일" autocomplete="email" placeholder="you@example.com" :maxlength="254" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="new-password" placeholder="영문·숫자 포함 8자 이상" :maxlength="128" />
          <AppField v-model="confirmation" type="password" label="비밀번호 확인" autocomplete="new-password" placeholder="한 번 더 입력" :maxlength="128" />
          <fieldset class="consents">
            <legend class="sr-only">필수 동의 항목</legend>
            <label><input v-model="terms" type="checkbox"> (필수) 이용약관 동의</label>
            <div class="privacy-consent">
              <label><input v-model="privacy" type="checkbox"> (필수) 개인정보 수집·이용 동의</label>
              <RouterLink class="privacy-consent-link" :to="{ name: 'privacy' }"><span class="sr-only">개인정보 </span>처리 안내</RouterLink>
            </div>
          </fieldset>
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="registered || pending">{{ pending ? '가입 중' : '가입하기' }}</AppButton>
            <AppButton :to="{ name: 'login' }" variant="secondary">로그인으로</AppButton>
          </div>
        </form>
      </section>

      <aside class="signup-aside">
        <section class="panel">
          <h2>소셜 계정으로 가입</h2>
          <SocialButtons />
          <p class="muted social-hint">처음이면 인증 뒤 약관 동의가 필요해요.</p>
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
