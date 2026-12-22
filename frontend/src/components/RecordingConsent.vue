<script setup lang="ts">
import ExternalSttConsent from './ExternalSttConsent.vue'

// 촬영·처리 동의. 장치 켜기·영상 올리기 버튼 바로 위에 두어, 버튼이 왜 눌리지 않는지 같은 칸에서 보이게 한다.
defineProps<{
  checked: boolean
  disabled: boolean
  storesVideo: boolean
  mockVideo: boolean
  uploadingFile: boolean
}>()
const emit = defineEmits<{ change: [event: Event] }>()
</script>

<template>
  <!-- 서버로 분석을 보내는 답변에만 묻는 선택 동의(외부 전사 보정). 필수 동의가 장치 켜기 버튼 바로 위에 오게 먼저 둔다 -->
  <ExternalSttConsent v-if="!mockVideo && (storesVideo || uploadingFile)" :disabled="disabled" />
  <div class="setup-consent">
    <h3>촬영·처리 동의</h3>
    <p v-if="storesVideo && mockVideo" class="muted">영상·음성은 개발 서버에 저장돼요. 분석은 합성 답변과 모의 피드백으로 해요.</p>
    <ul v-else-if="uploadingFile" class="consent-facts muted">
      <li>선택한 영상·음성은 피드백용으로 분석</li>
      <li>원본은 비공개 Google Cloud Storage에 저장, 30일간 재생</li>
      <li>언어 평가용 질문·답변 전사·말하기 지표는 외부 AI 제공자에 전송</li>
    </ul>
    <ul v-else-if="storesVideo" class="consent-facts muted">
      <li>영상·음성은 비공개 Google Cloud Storage에 저장, 30일간 재생</li>
      <li>촬영 중 영상·음성은 서비스 분석 서버에서 처리</li>
      <li>언어 평가용 질문·답변 전사·말하기 지표는 외부 AI 제공자에 전송</li>
    </ul>
    <p v-else class="muted">미리보기 영상·음성은 이 탭에서만 재생돼요.</p>
    <label class="consent-choice"><input :checked="checked" type="checkbox" :disabled="disabled" @change="emit('change', $event)">
      {{ uploadingFile ? '영상 저장·분석에 동의해요' : storesVideo
        ? '위 내용대로 녹화·처리에 동의해요'
        : '카메라·마이크 녹화에 동의해요' }}</label>
  </div>
</template>

<style scoped>
.consent-facts { display: grid; gap: 2px; margin: 0; padding-inline-start: 1.2em; }
</style>
