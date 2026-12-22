<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, useTemplateRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { EmailAuthError } from '../features/auth/emailApi'
import { createSilenceWatch, watchAudioLevel } from '../features/interview/audioLevel'
import { recordAnswer } from '../features/interview/capture'
import {
  COUNTDOWN_SECONDS, formatTime, inTimeWarning, remainingSeconds, useInterviewPractice,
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
const phase = ref<'countdown' | 'starting' | 'recording' | 'ending' | 'uploading' | 'upload-error' | 'start-error' | 'end-error' | 'device-error'>('countdown')
const captureError = ref('')
const visionWarning = ref(false)
const visionEnabled = Boolean(roundId) && import.meta.env.VITE_MOCK_INTERVIEW !== 'true'
const uploadProgress = ref(0)
const recordingStopped = computed(() => ['ending', 'end-error', 'uploading', 'upload-error'].includes(phase.value))
const elapsed = computed(() => formatTime(answerLimit - secondsLeft.value))
const countdown = ref(COUNTDOWN_SECONDS)
const countdownMessage = ref('')
const timeWarning = computed(() => phase.value === 'recording' && inTimeWarning(secondsLeft.value, answerLimit))
const warned = ref(false)
const skipButton = useTemplateRef<InstanceType<typeof AppButton>>('skipButton')
const cameraSection = useTemplateRef<HTMLElement>('cameraSection')
let countdownTimer: number | undefined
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

// 녹화 중 마이크에 말소리가 한동안 없으면 녹화를 멈추지 않고 경고만 한다. 소리가 돌아오면 바로 사라진다.
const silent = ref(false)
const silenceWarning = computed(() => silent.value && phase.value === 'recording')
let stopSilenceWatch: (() => void) | undefined
function watchSilence(startedAt: number) {
  const microphone = practice.devices.microphone
  if (!microphone || stopSilenceWatch) return
  try {
    const silence = createSilenceWatch(startedAt)
    stopSilenceWatch = watchAudioLevel(microphone, (db, now) => {
      if (db !== null) silent.value = silence.feed(db, now)
    })
  } catch {
    // WebAudio를 쓸 수 없으면 경고 없이 녹화만 한다.
  }
}
function endSilenceWatch() {
  stopSilenceWatch?.()
  stopSilenceWatch = undefined
  silent.value = false
}

// 시작 전 3초 동안 질문을 다시 보며 생각할 수 있게 한다. 이 동안에는 서버 촬영 시작·녹화·실시간 분석을 하지 않고,
// 카운트다운이 끝난 뒤 beginCapture가 녹화를 시작한 시점부터 답변 시간을 잰다.
async function startCountdown() {
  phase.value = 'countdown'
  const countdownDeadline = performance.now() + COUNTDOWN_SECONDS * 1000
  countdown.value = COUNTDOWN_SECONDS
  window.addEventListener('keydown', skipOnEscape)
  countdownTimer = window.setInterval(() => {
    countdown.value = remainingSeconds(countdownDeadline, performance.now())
    if (countdown.value === 0) finishCountdown()
  }, 100)
  // 화면 읽기 도구에는 숫자마다가 아니라 시작할 때 한 번만 알린다.
  countdownMessage.value = `${COUNTDOWN_SECONDS}초 뒤 녹화를 시작해요. 바로 시작하려면 건너뛰기를 누르거나 Esc 키를 누르세요.`
  await nextTick()
  skipButton.value?.$el.focus({ preventScroll: true })
}

function clearCountdown() {
  window.clearInterval(countdownTimer)
  countdownTimer = undefined
  window.removeEventListener('keydown', skipOnEscape)
}

function finishCountdown() {
  if (phase.value !== 'countdown' || disposed) return
  const focusedSkip = document.activeElement === skipButton.value?.$el
  clearCountdown()
  countdownMessage.value = ''
  void beginCapture()
  // 건너뛰기 버튼이 사라져도 키보드 초점이 페이지 맨 앞으로 튀지 않게 답변 화면에 둔다.
  if (focusedSkip) void nextTick(() => cameraSection.value?.focus({ preventScroll: true }))
}

function skipOnEscape(event: KeyboardEvent) {
  if (event.key !== 'Escape') return
  event.preventDefault()
  finishCountdown()
}

watch(timeWarning, on => { if (on) warned.value = true })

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
  endSilenceWatch()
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
  // 답변이 끝나 서버 라운드가 녹화 중에서 넘어간 시점. 영상 전송이 실패해도 답변은 한 것이라 센다.
  practice.markPracticed(practice.question)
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
  watchSilence(performance.now())
  interval = window.setInterval(() => {
    secondsLeft.value = remainingSeconds(deadline, performance.now())
    if (secondsLeft.value === 0) void complete()
  }, 250)
}

function failDevice() {
  phase.value = 'device-error'
  endSilenceWatch()
  captureError.value = '녹화를 시작하지 못했어요. 장치와 브라우저의 녹화 지원을 확인해 주세요.'
  practice.stopDevices()
}

onMounted(() => { void startCountdown() })

onUnmounted(() => {
  disposed = true
  clearCountdown()
  uploadController.abort()
  vision?.abort()
  stopClock()
  endSilenceWatch()
  void stopRecording?.()
})
</script>

<template>
  <div class="page room-page">
    <div class="practice-room-heading">
      <div class="page-heading">
        <p class="practice-label">{{ practice.kind === 'retry' ? '다시 답변' : practice.kind === 'followup' ? `꼬리질문 ${practice.followupsUsed}` : '면접 질문' }}</p>
        <h1>{{ practice.question }}</h1>

      </div>
      <section class="panel timer-panel" :class="{ 'is-warning': timeWarning }" aria-label="답변 시간">
        <h2>남은 시간</h2>
        <p class="timer-text" role="timer">{{ formatTime(secondsLeft) }}</p>
        <p v-if="timeWarning" class="timer-warning">마무리할 시간이에요</p>
      </section>
      <p class="sr-only" role="status">{{ warned && phase === 'recording' ? '10초 남았어요. 답변을 마무리해 주세요.' : '' }}</p>
      <p class="sr-only" aria-live="assertive">{{ countdownMessage }}</p>
    </div>
    <div class="practice-room-grid">
      <section ref="cameraSection" class="room-camera" aria-label="답변 화면" tabindex="-1">
        <div class="room-preview">
          <CameraPreview :stream="practice.stream" :hidden="hidePreview">
            <template #title>{{ recordingStopped ? '촬영을 마쳤어요' : hidePreview ? '미리보기를 숨겼어요' : '카메라가 꺼졌어요' }}</template>
            {{ recordingStopped ? '카메라가 꺼졌어요.' : hidePreview && practice.stream ? '카메라 연결은 유지되고 있어요.' : '카메라를 다시 켜려면 설정 화면으로 돌아가 주세요.' }}
          </CameraPreview>
          <div v-if="phase === 'countdown'" class="countdown-overlay">
            <span :key="countdown" class="countdown-number" aria-hidden="true">{{ countdown || 1 }}</span>
            <p>질문을 떠올려 보세요. 곧 녹화를 시작해요.</p>
            <AppButton ref="skipButton" variant="secondary" @click="finishCountdown">건너뛰기</AppButton>
            <p class="countdown-key">Esc 키를 눌러도 바로 시작해요.</p>
          </div>
        </div>
        <div class="actions">
          <p class="camera-state room-recording" :class="{ 'is-recording': phase === 'recording' }" role="status">{{ phase === 'countdown' ? '곧 녹화 시작' : phase === 'starting' ? '촬영 준비 중' : phase === 'recording' ? '녹화 중'
            : phase === 'ending' ? '답변 종료 저장 중' : phase === 'end-error' ? '종료 저장 필요'
            : phase === 'uploading' ? '영상 저장 중' : phase === 'upload-error' ? '영상 저장 필요' : '촬영 시작 대기' }} · {{ elapsed }} / {{ formatTime(answerLimit) }}</p>
          <AppButton v-if="practice.stream" variant="secondary" @click="hidePreview = !hidePreview">
            {{ hidePreview ? '미리보기 보이기' : '미리보기 숨기기' }}
          </AppButton>
        </div>
        <p class="silence-warning" :class="{ 'is-on': silenceWarning }" role="status">{{ silenceWarning ? '소리가 들리지 않습니다. 마이크를 확인해 주세요.' : '' }}</p>
        <p v-if="captureError" class="form-error" role="alert">{{ captureError }}</p>
        <p v-if="visionWarning" class="muted" role="status">실시간 분석에서 일부 데이터가 누락됐어요. 답변 영상은 저장할 수 있어요.</p>
        <progress v-if="phase === 'uploading'" :value="uploadProgress" max="100" aria-label="영상 조각 전송 진행률"></progress>
        <p v-else-if="!practice.devicesReady && phase === 'recording'" class="form-error" role="alert">카메라나 마이크 연결이 끊겼어요.</p>
        <p class="muted">남은 시간이 다 되면 답변을 자동으로 종료해요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>답변 안내</h2>
        <p><strong>본인의 경험과 행동, 결과를 차례로 이야기해 주세요.</strong></p>
        <p class="muted">{{ roundId ? '답변을 마치면 영상을 저장해요.' : '녹화는 이 탭에서만 재생할 수 있어요.' }}</p>
        <div class="actions room-actions">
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

<style scoped>
.room-camera:focus { outline: none; }
.room-preview { position: relative; }
.countdown-overlay {
  position: absolute;
  inset: 0;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  padding: 16px;
  border-radius: var(--radius);
  background: rgb(18 32 25 / .72);
  color: white;
  text-align: center;
}
.countdown-number { font-size: clamp(3.6rem, 12vw, 6.5rem); font-weight: 800; line-height: 1; font-variant-numeric: tabular-nums; animation: countdown-tick 1s ease-out both; }
.countdown-overlay p { color: #edf1e8; }
.countdown-key { font-size: .85rem; }
@keyframes countdown-tick {
  from { opacity: .35; transform: scale(1.25); }
  30% { opacity: 1; transform: scale(1); }
}
@media (pointer: coarse) {
  .countdown-key { display: none; }
}
@media (prefers-reduced-motion: reduce) {
  .countdown-number { animation: none; }
}
.timer-panel.is-warning .timer-text { color: #a62424; }
.timer-warning { margin-top: 4px; color: #a62424; font-size: .88rem; font-weight: 700; }
.room-actions:empty { display: none; }
/* 휴대폰에서는 답변 종료 버튼이 스크롤 없이 보이도록 화면 아래에 붙이고, 그만큼 본문 아래 여백을 둔다. */
@media (max-width: 600px) {
  .room-page { padding-bottom: calc(96px + env(safe-area-inset-bottom, 0px)); }
  .room-actions {
    position: fixed;
    inset-inline: 0;
    bottom: 0;
    z-index: 10;
    padding: 12px 16px calc(12px + env(safe-area-inset-bottom, 0px));
    border-top: 1px solid var(--border);
    background: var(--paper);
  }
}
</style>
