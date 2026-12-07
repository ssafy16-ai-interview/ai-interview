<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { EmailAuthError } from '../features/auth/emailApi'
import { recordAnswer } from '../features/interview/capture'
import {
  formatTime, remainingSeconds, useInterviewPractice,
} from '../features/interview/practice'
import { sessionApi, type CaptureMime } from '../features/interview/sessionApi'
import { uploadAnswerVideo } from '../features/interview/videoUpload'

const practice = useInterviewPractice()
const router = useRouter()
const answerLimit = practice.answerLimit
const roundId = practice.kind === 'root' ? practice.serverRound?.roundId : undefined
const captureTypes: CaptureMime[] = ['video/webm', 'video/mp4']
const secondsLeft = ref(answerLimit)
const hidePreview = ref(false)
const phase = ref<'starting' | 'recording' | 'ending' | 'uploading' | 'start-error' | 'end-error' | 'device-error'>('starting')
const captureError = ref('')
const uploadProgress = ref(0)
const recordingStopped = computed(() => ['ending', 'uploading', 'end-error'].includes(phase.value))
const elapsed = computed(() => formatTime(answerLimit - secondsLeft.value))
let interval: number | undefined
let deadline = 0
let stopRecording: ReturnType<typeof recordAnswer> | undefined
let captureMime: CaptureMime | undefined
let elapsedSeconds = 0
let durationMs = 0
let disposed = false
const uploadAbort = new AbortController()

function stopClock() {
  window.clearInterval(interval)
  interval = undefined
}

async function complete() {
  if (phase.value !== 'recording' && phase.value !== 'end-error') return
  if (phase.value === 'recording') {
    const now = performance.now()
    secondsLeft.value = remainingSeconds(deadline, now)
    elapsedSeconds = answerLimit - secondsLeft.value
    durationMs = Math.min(answerLimit * 1000, Math.max(1, Math.round(now - (deadline - answerLimit * 1000))))
  }
  phase.value = 'ending'
  captureError.value = ''
  stopClock()
  const recording = await stopRecording?.()
  if (disposed) return
  practice.stopDevices()
  let savedMediaId = ''
  try {
    if (roundId) {
      await sessionApi.endCapture(roundId)
      if (disposed) return
      if (!recording?.size || !captureMime) {
        captureError.value = '저장할 영상이 없어요. 장치를 확인한 뒤 새 면접을 시작해 주세요.'
        phase.value = 'device-error'
        return
      }
      phase.value = 'uploading'
      uploadProgress.value = 0
      const saved = await uploadAnswerVideo(roundId, recording, captureMime, durationMs, uploadAbort.signal,
        percent => { uploadProgress.value = percent })
      savedMediaId = saved.media_id
    }
  } catch (error) {
    if (disposed) return
    captureError.value = error instanceof EmailAuthError ? error.message : phase.value === 'uploading'
      ? '영상을 저장하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.'
      : '답변 종료를 저장하지 못했어요. 다시 시도해 주세요.'
    phase.value = 'end-error'
    return
  }
  if (disposed || !practice.completeAnswer(elapsedSeconds)) return
  practice.startAnalysis(recording ?? null, savedMediaId)
  void router.replace({ name: 'practice-processing' })
}

async function beginCapture() {
  phase.value = 'starting'
  captureError.value = ''
  let recorder: MediaRecorder
  const mimeType = roundId ? captureTypes.find(type => MediaRecorder.isTypeSupported(type)) : undefined
  try {
    const stream = practice.recordingStream()
    if (!stream || (roundId && !mimeType)) throw new Error('Capture unavailable')
    recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined)
  } catch {
    failDevice()
    return
  }
  if (roundId && mimeType) {
    try {
      await sessionApi.startCapture(roundId, mimeType)
    } catch (error) {
      if (disposed) return
      captureError.value = error instanceof EmailAuthError ? error.message : '촬영 시작을 저장하지 못했어요. 다시 시도해 주세요.'
      phase.value = 'start-error'
      return
    }
  }
  if (disposed) return
  try {
    if (!practice.devicesReady) throw new Error('Capture interrupted')
    stopRecording = recordAnswer(recorder)
    captureMime = mimeType
  } catch {
    failDevice()
    return
  }
  phase.value = 'recording'
  deadline = performance.now() + answerLimit * 1000
  interval = window.setInterval(() => {
    secondsLeft.value = remainingSeconds(deadline, performance.now())
    if (secondsLeft.value === 0) void complete()
  }, 250)
}

function failDevice() {
  phase.value = 'device-error'
  captureError.value = '녹화를 시작하지 못했어요. 장치와 브라우저의 녹화 지원을 확인해 주세요.'
  practice.stopDevices()
}

onMounted(() => { void beginCapture() })

onUnmounted(() => {
  disposed = true
  uploadAbort.abort()
  stopClock()
  void stopRecording?.()
})
</script>

<template>
  <div class="page">
    <div class="practice-room-heading">
      <div class="page-heading">
        <p class="practice-label">{{ practice.kind === 'retry' ? '다시 답변' : practice.kind === 'followup' ? `꼬리질문 ${practice.followupsUsed}` : '면접 질문' }}</p>
        <h1>{{ practice.question }}</h1>
        <p v-if="practice.serverRound && practice.kind === 'root'" class="muted">면접 세션과 첫 질문을 저장했어요.</p>
      </div>
      <section class="panel timer-panel" aria-label="답변 시간">
        <h2>남은 시간</h2>
        <p class="timer-text" role="timer">{{ formatTime(secondsLeft) }}</p>
      </section>
    </div>
    <div class="practice-room-grid">
      <section class="room-camera" aria-label="답변 화면">
        <CameraPreview :stream="practice.stream" :hidden="hidePreview">
          <template #title>{{ recordingStopped ? '촬영을 마쳤어요' : hidePreview ? '미리보기를 숨겼어요' : '카메라가 꺼졌어요' }}</template>
          {{ recordingStopped ? '카메라가 꺼졌어요.' : hidePreview && practice.stream ? '카메라 연결은 유지되고 있어요.' : '카메라를 다시 켜려면 설정 화면으로 돌아가 주세요.' }}
        </CameraPreview>
        <div class="actions">
          <p class="camera-state" role="status">{{ phase === 'starting' ? '촬영 준비 중' : phase === 'recording' ? '녹화 중'
            : phase === 'ending' ? '답변 종료 저장 중' : phase === 'uploading' ? '영상 저장 중' : phase === 'end-error' ? '저장 재시도 필요' : '촬영 시작 대기' }} · {{ elapsed }} / {{ formatTime(answerLimit) }}</p>
          <AppButton v-if="practice.stream" variant="secondary" @click="hidePreview = !hidePreview">
            {{ hidePreview ? '미리보기 보이기' : '미리보기 숨기기' }}
          </AppButton>
        </div>
        <p v-if="captureError" class="form-error" role="alert">{{ captureError }}</p>
        <p v-else-if="!practice.devicesReady && phase === 'recording'" class="form-error" role="alert">카메라나 마이크 연결이 끊겼어요.</p>
        <div v-if="phase === 'uploading'" role="status">
          <progress class="processing-progress" :value="uploadProgress" max="100" aria-label="영상 업로드 진행률"></progress>
          <p>{{ uploadProgress === 100 ? '업로드한 영상을 확인하는 중이에요.' : `영상 업로드 ${uploadProgress}%` }}</p>
        </div>
        <p class="muted">남은 시간이 다 되면 답변을 자동으로 종료해요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>지금은 답변에 집중하세요</h2>
        <p><strong>본인의 경험과 행동, 결과를 차례로 이야기해 주세요.</strong></p>
        <p class="muted">{{ roundId ? '답변이 끝나면 영상이 비공개 저장소에 업로드돼요.' : '녹화는 이 탭에서만 재생할 수 있어요.' }}</p>
        <div class="actions">
          <AppButton v-if="phase === 'device-error'" :to="{ name: practice.result ? 'practice-result' : 'practice-setup' }">다시 준비하기</AppButton>
          <AppButton v-else-if="phase === 'start-error'" @click="beginCapture">촬영 시작 다시 시도</AppButton>
          <AppButton v-else-if="phase === 'end-error'" @click="complete">저장 다시 시도</AppButton>
          <AppButton v-else-if="phase === 'recording'" @click="complete">답변 종료</AppButton>
        </div>
      </aside>
    </div>
  </div>
</template>
