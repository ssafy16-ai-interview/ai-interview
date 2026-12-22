<script setup lang="ts">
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
  <div class="setup-consent">
    <h3>촬영·처리 동의</h3>
    <p v-if="storesVideo && mockVideo" class="muted">답변 영상과 음성은 개발 서버에 저장됩니다. 분석에는 합성 답변과 모의 피드백을 사용합니다.</p>
    <p v-else-if="uploadingFile" class="muted">선택한 영상과 음성을 피드백을 위해 분석해요. 언어 평가를 위해 질문, 답변 전사, 말하기 지표를 외부 AI 제공자에 전송해요. 원본은 비공개 Google Cloud Storage에 저장되며 30일 동안 재생할 수 있어요.</p>
    <p v-else-if="storesVideo" class="muted">답변 영상과 음성은 비공개 Google Cloud Storage에 전송됩니다.
      촬영 중에는 서비스 분석 서버에서 영상과 음성을 처리해요. 언어 평가를 위해 질문, 답변 전사, 말하기 지표를 외부 AI 제공자에 전송해요.
      저장한 영상은 30일 동안 재생할 수 있어요.</p>
    <p v-else class="muted">미리보기 영상과 음성은 현재 탭에서만 재생됩니다.</p>
    <label class="consent-choice"><input :checked="checked" type="checkbox" :disabled="disabled" @change="emit('change', $event)">
      {{ uploadingFile ? '선택한 영상의 저장과 분석에 동의합니다.' : storesVideo
        ? '답변을 녹화하고 위와 같이 처리하는 데 동의합니다.'
        : '카메라와 마이크로 답변을 녹화하는 데 동의합니다.' }}</label>
  </div>
</template>
