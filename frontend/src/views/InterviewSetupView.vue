<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import CameraPreview from '../components/CameraPreview.vue'
import {
  QUESTION_LIMIT, cameraMessages, sampleQuestions, useInterviewPractice,
} from '../features/interview/practice'

const router = useRouter()
const props = defineProps<{ followup?: boolean }>()
const practice = useInterviewPractice()
const questionSource = ref<'sample' | 'custom'>('sample')
const sample = ref<string>(sampleQuestions[0])
const customQuestion = ref('')
const permissionDialog = ref(false)
const question = computed(() => props.followup
  ? practice.nextFollowup?.question ?? ''
  : (questionSource.value === 'sample' ? sample.value : customQuestion.value).trim())

async function openCamera() {
  permissionDialog.value = false
  await practice.startCamera()
  if (practice.cameraError === 'permission') permissionDialog.value = true
}

function startPractice() {
  const started = props.followup ? practice.startFollowup() : practice.begin(question.value)
  if (started) void router.push({ name: 'practice-room' })
}
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>{{ followup ? '꼬리질문을 연습할까요?' : '어떤 면접을 연습할까요?' }}</h1>
      <p>{{ followup ? '다음 질문을 읽고 카메라 화면을 확인해 주세요.' : '질문을 정하고 카메라 화면을 확인해 주세요.' }}</p>
    </div>

    <div class="practice-setup-grid">
      <section class="panel question-panel">
        <h2>질문 준비</h2>
        <p v-if="!followup && practice.practiceRole" class="muted">지원 직무 · {{ practice.practiceRole }}</p>
        <div v-if="followup" class="followup-question">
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
          <p class="muted">카메라 영상은 이 화면에만 표시돼요.</p>
        </div>
      </section>

      <section class="setup-camera" aria-label="카메라 확인">
        <CameraPreview :stream="practice.stream">
          <template #title>연습 전 미리보기</template>
        </CameraPreview>
        <p class="camera-state" role="status">
          {{ practice.stream ? '카메라 연결됨' : practice.requesting ? '카메라 권한 확인 중' : '카메라 꺼짐' }}
        </p>
        <p v-if="practice.cameraError" class="form-error" role="alert">{{ cameraMessages[practice.cameraError] }}</p>
        <div class="actions">
          <AppButton v-if="practice.stream" variant="secondary" @click="practice.stopCamera()">카메라 끄기</AppButton>
          <AppButton v-else variant="secondary" :disabled="practice.requesting" @click="openCamera">
            {{ practice.requesting ? '권한 확인 중' : '카메라 켜기' }}
          </AppButton>
        </div>
        <div class="actions">
          <AppButton :disabled="!question || !practice.stream" @click="startPractice">{{ followup ? '꼬리질문 시작' : '면접 시작' }}</AppButton>
          <AppButton v-if="followup" :to="{ name: 'practice-result' }" variant="secondary">피드백으로 돌아가기</AppButton>
          <AppButton v-else :to="{ name: 'practice-preparation' }" variant="secondary">사전정보로 돌아가기</AppButton>
        </div>
      </section>
    </div>

    <AppDialog v-model="permissionDialog" title="카메라를 허용해 주세요">
      <p>{{ cameraMessages.permission }}</p>
      <template #actions>
        <AppButton variant="secondary" @click="permissionDialog = false">취소</AppButton>
        <AppButton @click="openCamera">다시 확인</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
