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
import { prepareVision } from '../features/interview/visionCapture'

const practice = useInterviewPractice()
const router = useRouter()
const answerLimit = practice.answerLimit
const roundId = practice.serverRound?.roundId
const captureTypes: CaptureMime[] = ['video/webm', 'video/mp4']
const secondsLeft = ref(answerLimit)
const hidePreview = ref(false)
const phase = ref<'starting' | 'recording' | 'ending' | 'uploading' | 'upload-error' | 'start-error' | 'end-error' | 'device-error'>('starting')
const captureError = ref('')
const visionWarning = ref(false)
const visionEnabled = Boolean(roundId) && import.meta.env.VITE_MOCK_INTERVIEW !== 'true'
const uploadProgress = ref(0)
const recordingStopped = computed(() => ['ending', 'end-error', 'uploading', 'upload-error'].includes(phase.value))
const elapsed = computed(() => formatTime(answerLimit - secondsLeft.value))
let interval: number | undefined
let deadline = 0
let stopRecording: ReturnType<typeof recordAnswer> | undefined
let elapsedSeconds = 0
let capturedDuration = 0
let selectedMime: CaptureMime | undefined
let pendingRecording: Blob | null = null
let captureEnded = false
const uploadController = new AbortController()
let vision: Awaited<ReturnType<typeof prepareVision>> | undefined
let disposed = false

function stopClock() {
  window.clearInterval(interval)
  interval = undefined
}

async function complete() {
  if (phase.value !== 'recording' && phase.value !== 'end-error' && phase.value !== 'upload-error') return
  if (phase.value === 'recording') {
    const now = performance.now()
    secondsLeft.value = remainingSeconds(deadline, now)
    elapsedSeconds = answerLimit - secondsLeft.value
    capturedDuration = Math.min(answerLimit * 1000, Math.max(1, Math.round(now - (deadline - answerLimit * 1000))))
  }
  phase.value = 'ending'
  captureError.value = ''
  stopClock()
  const stoppedVision = vision?.stopSampling()
  if (stopRecording) {
    pendingRecording = await stopRecording()
    stopRecording = undefined
  }
  await stoppedVision
  if (disposed) return
  practice.stopDevices()
  try {
    if (roundId && !captureEnded) {
      await sessionApi.endCapture(roundId)
      captureEnded = true
    }
    vision?.finish()
  } catch (error) {
    if (disposed) return
    captureError.value = error instanceof EmailAuthError ? error.message : '답변 종료를 저장하지 못했어요. 다시 시도해 주세요.'
    phase.value = 'end-error'
    return
  }
  if (disposed) return
  const sessionId = practice.serverRound?.sessionId
  if (roundId && sessionId) {
    if (!pendingRecording || !selectedMime) {
      phase.value = 'upload-error'
      captureError.value = '녹화 파일을 만들지 못했어요. 다시 준비해 주세요.'
      return
    }
    phase.value = 'uploading'
    try {
      const media = await uploadAnswerVideo(roundId, pendingRecording, selectedMime, capturedDuration,
        uploadController.signal, value => { uploadProgress.value = value })
      if (disposed) return
      pendingRecording = null
      void router.replace({
        name: 'history-round', params: { sessionId, roundNumber: practice.serverRound?.sequenceNumber ?? 1 },
        query: { media: media.media_id },
      })
    } catch (error) {
      if (disposed) return
      phase.value = 'upload-error'
      captureError.value = error instanceof Error ? error.message : '영상을 저장하지 못했어요. 다시 시도해 주세요.'
    }
    return
  }
  if (!practice.completeAnswer(elapsedSeconds)) return
  practice.startAnalysis(pendingRecording)
  void router.replace({ name: 'practice-processing' })
}

async function beginCapture() {
  phase.value = 'starting'
  captureError.value = ''
  visionWarning.value = false
  let recorder: MediaRecorder
  let stream: MediaStream
  const mimeType = roundId ? captureTypes.find(type => MediaRecorder.isTypeSupported(type)) : undefined
  selectedMime = mimeType
  try {
    const availableStream = practice.recordingStream()
    if (!availableStream || (roundId && !mimeType)) throw new Error('Capture unavailable')
    stream = availableStream
    recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined)
  } catch {
    failDevice()
    return
  }
  if (roundId && mimeType) {
    try {
      await sessionApi.startCapture(roundId, mimeType)
      if (visionEnabled) {
        const ticket = await sessionApi.visionTicket(roundId, uploadController.signal)
        vision = await prepareVision(stream, ticket, uploadController.signal, () => {
          if (!disposed) visionWarning.value = true
        })
      }
    } catch (error) {
      if (disposed) return
      captureError.value = error instanceof EmailAuthError ? error.message : '실시간 분석에 연결하지 못했어요. 다시 시도해 주세요.'
      phase.value = 'start-error'
      return
    }
  }
  if (disposed) return
  try {
    if (!practice.devicesReady) throw new Error('Capture interrupted')
    stopRecording = recordAnswer(recorder)
    const startedAt = performance.now()
    vision?.start(startedAt)
    deadline = startedAt + answerLimit * 1000
  } catch {
    vision?.abort()
    failDevice()
    return
  }
  phase.value = 'recording'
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
  uploadController.abort()
  vision?.abort()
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
            : phase === 'ending' ? '답변 종료 저장 중' : phase === 'end-error' ? '종료 저장 필요'
            : phase === 'uploading' ? '영상 저장 중' : phase === 'upload-error' ? '영상 저장 필요' : '촬영 시작 대기' }} · {{ elapsed }} / {{ formatTime(answerLimit) }}</p>
          <AppButton v-if="practice.stream" variant="secondary" @click="hidePreview = !hidePreview">
            {{ hidePreview ? '미리보기 보이기' : '미리보기 숨기기' }}
          </AppButton>
        </div>
        <p v-if="captureError" class="form-error" role="alert">{{ captureError }}</p>
        <p v-if="visionWarning" class="muted" role="status">실시간 분석에서 일부 데이터가 누락됐어요. 답변 영상은 저장할 수 있어요.</p>
        <progress v-if="phase === 'uploading'" :value="uploadProgress" max="100" aria-label="영상 조각 전송 진행률"></progress>
        <p v-else-if="!practice.devicesReady && phase === 'recording'" class="form-error" role="alert">카메라나 마이크 연결이 끊겼어요.</p>
        <p class="muted">남은 시간이 다 되면 답변을 자동으로 종료해요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>지금은 답변에 집중하세요</h2>
        <p><strong>본인의 경험과 행동, 결과를 차례로 이야기해 주세요.</strong></p>
        <p class="muted">{{ roundId ? '답변을 마치면 영상을 저장해요.' : '녹화는 이 탭에서만 재생할 수 있어요.' }}</p>
        <div class="actions">
          <AppButton v-if="phase === 'device-error'" :to="{ name: practice.result ? 'practice-result' : 'practice-setup' }">다시 준비하기</AppButton>
          <AppButton v-else-if="phase === 'start-error'" @click="beginCapture">촬영 시작 다시 시도</AppButton>
          <AppButton v-else-if="phase === 'end-error'" @click="complete">종료 저장 다시 시도</AppButton>
          <AppButton v-else-if="phase === 'upload-error' && pendingRecording" @click="complete">영상 저장 다시 시도</AppButton>
          <AppButton v-else-if="phase === 'upload-error'" :to="{ name: 'practice-setup' }">다시 준비하기</AppButton>
          <AppButton v-else-if="phase === 'recording'" @click="complete">답변 종료</AppButton>
        </div>
      </aside>
    </div>
  </div>
</template>
