<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { authErrorMessage } from '../features/auth/emailApi'
import { usePreviewAuth } from '../features/auth/preview'
import { readSttConsent, recordSttConsent, type SttConsent } from '../features/interview/sttConsent'

// 선택 동의: 답변 음성을 외부 AI로 보내 전사 글자를 고친다(AI-01 12차). 촬영·처리 동의 바로 아래에 둔다.
// 실험용 계정은 서버로 보내지 않으니 보이지 않고, 동의 상태를 못 읽으면(서버 오류) 조용히 숨긴다.
defineProps<{ disabled: boolean }>()
const auth = usePreviewAuth()
const consent = ref<SttConsent | null>(null)
const pending = ref(false)
const error = ref('')

onMounted(async () => {
  if (auth.isPreview) return
  try {
    consent.value = await readSttConsent()
  } catch {
    consent.value = null
  }
})

async function change(event: Event) {
  const current = consent.value
  const input = event.target as HTMLInputElement
  if (!current || pending.value) return
  pending.value = true
  error.value = ''
  try {
    consent.value = await recordSttConsent(current, input.checked)
  } catch (failure) {
    error.value = authErrorMessage(failure)
  } finally {
    input.checked = !!consent.value?.accepted
    pending.value = false
  }
}
</script>

<template>
  <div v-if="consent" class="setup-consent stt-consent">
    <h3>전사 정확도 높이기 <span class="muted">(선택)</span></h3>
    <ul class="consent-facts muted">
      <li>답변이 끝나면 답변 음성을 외부 AI(Google Gemini API)에 보내 받아쓴 글자를 고쳐요</li>
      <li>Google Gemini API 무료 이용 조건이라 Google이 보낸 음성과 결과를 서비스 개선에 쓸 수 있고, 사람이 검토할 수 있어요</li>
      <li>말한 시각·구간은 그대로 두고 글자만 고쳐요. 이 서비스는 보낸 음성을 외부에 따로 저장하지 않아요</li>
      <li>동의하지 않아도 연습할 수 있고, 마이페이지에서 언제든 철회할 수 있어요</li>
    </ul>
    <label class="consent-choice">
      <input :checked="consent.accepted" type="checkbox" :disabled="disabled || pending" @change="change">
      답변 음성을 외부 AI로 보내 전사를 고치는 데 동의해요
    </label>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.consent-facts { display: grid; gap: 2px; margin: 0; padding-inline-start: 1.2em; }
.stt-consent h3 .muted { font-weight: 400; }
</style>
