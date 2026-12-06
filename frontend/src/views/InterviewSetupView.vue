<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { previewScenarios } from '../features/interview/capture'
import {
  QUESTION_LIMIT, deviceLabels, deviceMessages, sampleQuestions, useInterviewPractice,
} from '../features/interview/practice'

const router = useRouter()
const props = defineProps<{ followup?: boolean; retry?: boolean }>()
const practice = useInterviewPractice()
const questionSource = ref<'sample' | 'custom'>('sample')
const sample = ref<string>(sampleQuestions[0])
const customQuestion = ref('')
const recorderAvailable = typeof MediaRecorder !== 'undefined'
const question = computed(() => props.retry ? practice.result?.question ?? '' : props.followup
  ? practice.nextFollowup?.question ?? ''
  : (questionSource.value === 'sample' ? sample.value : customQuestion.value).trim())

function startPractice() {
  if (!practice.recordingConsent || !recorderAvailable || !practice.devicesReady) return
  const started = props.retry ? practice.startRetry() : props.followup ? practice.startFollowup() : practice.begin(question.value)
  if (started) void router.push({ name: 'practice-room' })
}
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>{{ retry ? '같은 질문에 다시 답할까요?' : followup ? '꼬리질문을 연습할까요?' : '어떤 면접을 연습할까요?' }}</h1>
      <p>{{ followup ? '다음 질문을 읽고 카메라 화면을 확인해 주세요.' : '질문을 정하고 카메라 화면을 확인해 주세요.' }}</p>
    </div>

    <div class="practice-setup-grid">
      <section class="panel question-panel">
        <h2>질문 준비</h2>
        <p v-if="!followup && !retry && practice.practiceRole" class="muted">지원 직무 · {{ practice.practiceRole }}</p>
        <div v-if="followup || retry" class="followup-question">
          <p><strong>{{ question }}</strong></p>
        </div>
        <template v-else>
          <div class="actions" role="group" aria-label="질문 입력 방식">
            <AppButton :variant="questionSource === 'sample' ? 'primary' : 'secondary'"
              :aria-pressed="questionSource === 'sample'" @click="questionSource = 'sample'">예시 질문</AppButton>
            <AppButton :variant="questionSource === 'custom' ? 'primary' : 'secondary'"
              :aria-pressed="questionSource === 'custom'" @click="questionSource = 'custom'">직접 입력</AppButton>
          </div>
          <label v-if="questionSource === 'sample'" class="field">
            <span>질문 선택</span>
            <select v-model="sample">
              <option v-for="item in sampleQuestions" :key="item" :value="item">{{ item }}</option>
            </select>
          </label>
          <label v-else class="field">
            <span>연습할 질문</span>
            <textarea v-model="customQuestion" rows="4" :maxlength="QUESTION_LIMIT"
              placeholder="연습하고 싶은 질문을 입력해 주세요."></textarea>
            <span class="field-count">{{ customQuestion.length }} / {{ QUESTION_LIMIT }}</span>
          </label>
        </template>
        <label class="field">
          <span>분석 미리보기 시나리오</span>
          <select v-model="practice.scenario">
            <option v-for="(label, value) in previewScenarios" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <div class="setup-consent">
          <h3>촬영·처리 동의</h3>
          <p class="muted">미리보기 영상과 음성은 현재 탭에서만 재생됩니다.</p>
          <label class="consent-choice"><input v-model="practice.recordingConsent" type="checkbox"
            @change="!practice.recordingConsent && practice.stopDevices()"> 카메라와 마이크로 답변을 녹화하는 데 동의합니다.</label>
        </div>
      </section>

      <section class="panel setup-camera" aria-labelledby="device-check-heading">
        <h2 id="device-check-heading">카메라·마이크 점검</h2>
        <CameraPreview :stream="practice.stream">
          <template #title>연습 전 미리보기</template>
        </CameraPreview>
        <p v-if="!recorderAvailable" class="form-error" role="alert">이 브라우저에서는 녹화를 지원하지 않아요.</p>
        <div v-for="(label, device) in deviceLabels" :key="device" class="setup-device">
          <div>
            <p class="camera-state" role="status">
              {{ label }} {{ practice.devices[device] ? '연결됨' : practice.requesting[device] ? '권한 확인 중' : practice.deviceErrors[device] ? '확인 필요' : '꺼짐' }}
            </p>
            <p v-if="practice.deviceErrors[device]" class="form-error" role="alert">{{ deviceMessages[practice.deviceErrors[device]!] }}</p>
          </div>
          <AppButton v-if="practice.devices[device]" variant="secondary" @click="practice.stopDevice(device)">{{ label }} 끄기</AppButton>
          <AppButton v-else variant="secondary" :disabled="practice.requesting[device] || !practice.recordingConsent || !recorderAvailable"
            @click="practice.startDevice(device)">{{ label }} {{ practice.deviceErrors[device] ? '다시 확인' : '켜기' }}</AppButton>
        </div>
        <p v-if="Object.values(practice.deviceErrors).includes('permission')" class="muted">
          앱 안의 브라우저에서 계속 차단되면 이 페이지 주소를 Chrome 또는 Edge의 주소창에 직접 열어 확인해 보세요.
        </p>
      </section>
    </div>
    <div class="actions completion-actions">
      <AppButton :disabled="!question || !practice.devicesReady || !practice.recordingConsent || !recorderAvailable" @click="startPractice">{{ retry ? '다시 답변 시작' : followup ? '꼬리질문 시작' : '면접 시작' }}</AppButton>
      <AppButton v-if="followup || retry" :to="{ name: 'practice-result' }" variant="secondary">피드백으로 돌아가기</AppButton>
      <AppButton v-else :to="{ name: 'practice-preparation' }" variant="secondary">사전정보로 돌아가기</AppButton>
    </div>
  </div>
</template>
