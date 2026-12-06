<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { previewScenarios } from '../features/interview/capture'
import {
  QUESTION_LIMIT, cameraMessages, sampleQuestions, useInterviewPractice,
} from '../features/interview/practice'

const router = useRouter()
const props = defineProps<{ followup?: boolean; retry?: boolean }>()
const practice = useInterviewPractice()
const questionSource = ref<'sample' | 'custom'>('sample')
const sample = ref<string>(sampleQuestions[0])
const customQuestion = ref('')
const permissionDialog = ref(false)
const recorderAvailable = typeof MediaRecorder !== 'undefined'
const question = computed(() => props.retry ? practice.result?.question ?? '' : props.followup
  ? practice.nextFollowup?.question ?? ''
  : (questionSource.value === 'sample' ? sample.value : customQuestion.value).trim())

async function openCamera() {
  if (!practice.recordingConsent || !recorderAvailable) return
  permissionDialog.value = false
  await practice.startCamera(undefined, true)
  if (practice.cameraError === 'permission') permissionDialog.value = true
}

function startPractice() {
  if (!practice.recordingConsent || !recorderAvailable) return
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
        <div class="practice-explanation">
          <h3>진행 방식</h3>
          <p class="muted">질문 하나에 최대 5분 동안 답변을 연습할 수 있어요.</p>
          <p class="muted">녹화한 영상과 음성은 결과 화면에서 현재 답변을 다시 볼 때 사용해요.</p>
        </div>
        <label class="field">
          <span>분석 미리보기 시나리오</span>
          <select v-model="practice.scenario">
            <option v-for="(label, value) in previewScenarios" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
      </section>

      <section class="setup-camera" aria-label="카메라 및 마이크 점검">
        <div class="panel">
          <h2>촬영·처리 동의</h2>
          <p>이 미리보기는 답변을 현재 탭에 녹화합니다. 영상과 음성을 서버나 외부 AI로 전송하지 않습니다.</p>
          <label class="consent-choice"><input v-model="practice.recordingConsent" type="checkbox"
            @change="!practice.recordingConsent && practice.stopCamera()"> 카메라와 마이크로 답변을 녹화하는 데 동의합니다.</label>
        </div>
        <CameraPreview :stream="practice.stream">
          <template #title>연습 전 미리보기</template>
        </CameraPreview>
        <p class="camera-state" role="status">
          {{ practice.stream ? '카메라·마이크 연결됨' : practice.requesting ? '장치 권한 확인 중' : '카메라·마이크 꺼짐' }}
        </p>
        <p v-if="!recorderAvailable" class="form-error" role="alert">이 브라우저에서는 녹화를 지원하지 않아요.</p>
        <p v-if="practice.cameraError" class="form-error" role="alert">{{ cameraMessages[practice.cameraError] }}</p>
        <div class="actions">
          <AppButton v-if="practice.stream" variant="secondary" @click="practice.stopCamera()">장치 끄기</AppButton>
          <AppButton v-else variant="secondary" :disabled="practice.requesting || !practice.recordingConsent || !recorderAvailable" @click="openCamera">
            {{ practice.requesting ? '권한 확인 중' : '카메라·마이크 켜기' }}
          </AppButton>
        </div>
        <div class="actions">
          <AppButton :disabled="!question || !practice.stream || !practice.recordingConsent" @click="startPractice">{{ retry ? '다시 답변 시작' : followup ? '꼬리질문 시작' : '면접 시작' }}</AppButton>
          <AppButton v-if="followup || retry" :to="{ name: 'practice-result' }" variant="secondary">피드백으로 돌아가기</AppButton>
          <AppButton v-else :to="{ name: 'practice-preparation' }" variant="secondary">사전정보로 돌아가기</AppButton>
        </div>
      </section>
    </div>

    <AppDialog v-model="permissionDialog" title="카메라와 마이크를 허용해 주세요">
      <p>{{ cameraMessages.permission }}</p>
      <template #actions>
        <AppButton variant="secondary" @click="permissionDialog = false">취소</AppButton>
        <AppButton @click="openCamera">다시 확인</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
