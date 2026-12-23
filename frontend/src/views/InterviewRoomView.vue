<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { EmailAuthError } from '../features/auth/emailApi'
import { createSilenceWatch, levelPercent, meterBars, watchAudioLevel } from '../features/interview/audioLevel'
import { recordAnswer } from '../features/interview/capture'
import { blocksUnload, leaveGuard, type RoomPhase } from '../features/interview/leaveGuard'
import {
  COUNTDOWN_SECONDS, formatTime, inTimeWarning, remainingSeconds, useInterviewPractice,
} from '../features/interview/practice'
import { isNetworkError, withRetry } from '../features/interview/retry'
import { sessionApi, type CaptureMime } from '../features/interview/sessionApi'
import { uploadAnswerVideo } from '../features/interview/videoUpload'
import { prepareVision } from '../features/interview/visionCapture'
import { visionStartMessage } from '../features/interview/visionRefusal'

const practice = useInterviewPractice()
const router = useRouter()
const answerLimit = practice.answerLimit
const roundId = practice.serverRound?.roundId
const captureTypes: CaptureMime[] = ['video/webm', 'video/mp4']
const secondsLeft = ref(answerLimit)
const hidePreview = ref(false)
const phase = ref<RoomPhase>('countdown')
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
// 서버에 아직 저장하지 못한 녹화. 저장이 실패해도 이 화면에 남아 다시 저장할 수 있다(나가기 확인에 쓰므로 반응형).
const pendingRecording = shallowRef<Blob | null>(null)
let captureEnded = false
const uploadController = new AbortController()
let vision: Awaited<ReturnType<typeof prepareVision>> | undefined
let disposed = false

// 마이크 소리 크기를 카운트다운부터 작은 막대로 보이고, 녹화 중 말소리가 한동안 없으면 녹화를 멈추지 않고
// 영상 위에 경고를 띄운다. 소리가 돌아오면 바로 사라진다. 12-22 시연에서는 경고가 영상 아래(노트북 화면에서는
// 스크롤해야 보이는 곳)에 떠서 무음 녹화를 알아채지 못했다.
const silent = ref(false)
const silenceWarning = computed(() => silent.value && phase.value === 'recording')
const micLevel = ref(0)
const micBars = computed(() => meterBars(micLevel.value))
const micWatching = ref(false)
// 1초 넘게 소리 크기를 못 읽으면(브라우저가 오디오를 멈춰 둠) 무음 경고도 못 하므로 막대에 그 사실을 보인다.
const micUnreadable = ref(false)
const showMicLevel = computed(() => micWatching.value && ['countdown', 'starting', 'recording'].includes(phase.value))
let silence: ReturnType<typeof createSilenceWatch> | undefined
let stopLevelWatch: (() => void) | undefined
function watchLevel() {
  const microphone = practice.devices.microphone
  if (!microphone || stopLevelWatch) return
  let unread = 0
  try {
    stopLevelWatch = watchAudioLevel(microphone, (db, now) => {
      if (db === null) {
        if (++unread >= 10) micUnreadable.value = true
        return
      }
      unread = 0
      micUnreadable.value = false
      micLevel.value = levelPercent(db)
      if (silence) silent.value = silence.feed(db, now)
    })
    micWatching.value = true
  } catch {
    // WebAudio를 쓸 수 없으면 막대와 경고 없이 녹화만 한다.
  }
}
function watchSilence(startedAt: number) {
  silence = createSilenceWatch(startedAt)
  silent.value = false
  watchLevel()
}
function endSilenceWatch() {
  stopLevelWatch?.()
  stopLevelWatch = undefined
  silence = undefined
  silent.value = false
  micWatching.value = false
  micUnreadable.value = false
  micLevel.value = 0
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
  countdownMessage.value = `${COUNTDOWN_SECONDS}초 뒤 녹화를 시작해요. 건너뛰기나 Esc 키로 바로 시작해요.`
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

// 인터넷이 끊겨 저장하지 못했으면 원문 오류(「Failed to fetch」) 대신 녹화가 남아 있다고 알리고,
// 연결이 돌아오면 「다시 시도」와 같은 경로(complete)를 한 번 자동으로 부른다.
const NETWORK_SAVE_ERROR = '인터넷 연결을 확인해 주세요. 녹화한 답변은 아직 이 화면에 있어요.'
let networkFailed = false
function networkErrorMessage(error: unknown) {
  networkFailed = isNetworkError(error, uploadController.signal)
  return networkFailed ? NETWORK_SAVE_ERROR : null
}
const online = ref(navigator.onLine !== false)
const uploadRetrying = ref(false)
const offlineWarning = computed(() => !online.value && (phase.value === 'ending' || phase.value === 'uploading'))
function onOnline() {
  online.value = true
  if (!networkFailed || disposed) return
  if (phase.value === 'end-error' || (phase.value === 'upload-error' && pendingRecording.value)) void complete()
}
function onOffline() {
  online.value = false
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
    pendingRecording.value = await stopRecording()
    stopRecording = undefined
  }
  await stoppedVision
  if (disposed) return
  practice.stopDevices()
  networkFailed = false
  try {
    if (roundId && !captureEnded) {
      // 서버는 이미 FINALIZING 인 라운드의 종료를 다시 받아 주므로 응답만 놓친 경우에도 다시 보내도 된다.
      await withRetry(() => sessionApi.endCapture(roundId), { signal: uploadController.signal })
      captureEnded = true
    }
    vision?.finish()
  } catch (error) {
    if (disposed) return
    captureError.value = networkErrorMessage(error)
      ?? (error instanceof EmailAuthError ? error.message : '답변 종료를 저장하지 못했어요. 다시 시도해 주세요.')
    phase.value = 'end-error'
    return
  }
  // 답변이 끝나 서버 라운드가 녹화 중에서 넘어간 시점. 영상 전송이 실패해도 답변은 한 것이라 센다.
  practice.markPracticed(practice.question)
  if (disposed) return
  const sessionId = practice.serverRound?.sessionId
  if (roundId && sessionId) {
    if (!pendingRecording.value || !selectedMime) {
      phase.value = 'upload-error'
      captureError.value = '녹화 파일을 만들지 못했어요. 다시 준비해 주세요.'
      return
    }
    phase.value = 'uploading'
    uploadRetrying.value = false
    try {
      const media = await uploadAnswerVideo(roundId, pendingRecording.value, selectedMime, capturedDuration,
        uploadController.signal, value => {
          uploadProgress.value = value
          uploadRetrying.value = false
        }, 1, undefined, () => { uploadRetrying.value = true })
      if (disposed) return
      pendingRecording.value = null
      leaving = true
      void router.replace({
        name: 'history-round', params: { sessionId, roundNumber: practice.serverRound?.sequenceNumber ?? 1 },
        query: { media: media.media_id },
      })
    } catch (error) {
      if (disposed) return
      phase.value = 'upload-error'
      captureError.value = networkErrorMessage(error)
        ?? (error instanceof Error ? error.message : '영상을 저장하지 못했어요. 다시 시도해 주세요.')
    }
    return
  }
  if (!practice.completeAnswer(elapsedSeconds)) return
  practice.startAnalysis(pendingRecording.value)
  leaving = true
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
      await sessionApi.startCapture(roundId, mimeType, practice.serverRound?.restart)
      if (visionEnabled) {
        const ticket = await sessionApi.visionTicket(roundId, uploadController.signal)
        vision = await prepareVision(stream, ticket, uploadController.signal, () => {
          if (!disposed) visionWarning.value = true
        })
      }
    } catch (error) {
      if (disposed) return
      captureError.value = error instanceof EmailAuthError ? error.message : visionStartMessage(error)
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

// 녹화 전·중·저장 중에 다른 화면으로 가려 하면(뒤로 가기, 머리글 링크) 먼저 묻는다. 가드는 이동을 바로 막고,
// 「나가기」를 고르면 막았던 곳으로 다시 보낸다. 뒤로 가기였으면 history를 늘리지 않게 back()으로 간다.
// 답변을 마쳐 보고서·처리 화면으로 가는 이동(complete)은 leaving을 먼저 세워 묻지 않는다.
const leaveMode = computed(() => leaveGuard(phase.value, Boolean(pendingRecording.value)))
const leaveOpen = ref(false)
let leaving = false
let leaveTarget = ''
let pausedCountdown = false
onBeforeRouteLeave((to) => {
  if (leaving || disposed || leaveMode.value === 'none') return true
  leaveTarget = to.fullPath
  // 묻는 동안 카운트다운이 끝나 녹화가 시작되지 않게 멈추고, 계속하면 처음부터 다시 센다.
  if (phase.value === 'countdown' && countdownTimer !== undefined) {
    clearCountdown()
    countdownMessage.value = ''
    pausedCountdown = true
  }
  leaveOpen.value = true
  return false
})
watch(leaveOpen, (open) => {
  if (open || !pausedCountdown || leaving || disposed) return
  pausedCountdown = false
  if (phase.value === 'countdown') void startCountdown()
})
// 묻는 사이 답변이 오류로 멈추면(나가도 잃을 것이 없는 단계) 창을 닫는다.
watch(leaveMode, (mode) => { if (mode === 'none') leaveOpen.value = false })

function leaveWithoutSaving() {
  leaving = true
  leaveOpen.value = false
  if (router.options.history.state.back === leaveTarget) {
    router.back()
    return
  }
  void router.push(leaveTarget).then((failure) => { if (failure) leaving = false })
}

function saveAndLeave() {
  leaveOpen.value = false
  void complete()
}

// 탭 닫기·새로고침은 브라우저가 자체 확인 창을 띄운다(문구는 바꿀 수 없다).
function warnBeforeUnload(event: BeforeUnloadEvent) {
  event.preventDefault()
  event.returnValue = ''
}
watch(() => blocksUnload(phase.value, Boolean(pendingRecording.value)), (on) => {
  if (on) window.addEventListener('beforeunload', warnBeforeUnload)
  else window.removeEventListener('beforeunload', warnBeforeUnload)
}, { immediate: true })

onMounted(() => {
  window.addEventListener('online', onOnline)
  window.addEventListener('offline', onOffline)
  watchLevel()
  void startCountdown()
})

onUnmounted(() => {
  disposed = true
  window.removeEventListener('beforeunload', warnBeforeUnload)
  window.removeEventListener('online', onOnline)
  window.removeEventListener('offline', onOffline)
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
            {{ recordingStopped ? '카메라가 꺼졌어요.' : hidePreview && practice.stream ? '카메라는 켜져 있어요.' : '설정 화면에서 다시 켜 주세요.' }}
          </CameraPreview>
          <div class="sound-alert-slot" role="alert">
            <div v-if="silenceWarning" class="sound-alert">
              <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 5.1 2.1M15 10V6a3 3 0 0 0-5.7-1.3" />
                <path d="M5.5 11a6.5 6.5 0 0 0 10.4 5.2M18.5 11a6.4 6.4 0 0 1-.6 2.7M12 17.5V21M3 3l18 18" />
              </svg>
              <p><strong>현재 소리가 입력되지 않고 있어요</strong><span>마이크를 확인해 주세요</span></p>
            </div>
            <div v-else-if="offlineWarning" class="sound-alert">
              <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M2 8.8a15 15 0 0 1 4.2-2.6M10.4 5.1A15 15 0 0 1 22 8.8M5 12.6a10 10 0 0 1 4.4-2.4M15.3 10.6A10 10 0 0 1 19 12.6M8.5 16.1a5 5 0 0 1 7 0M12 20h.01M3 3l18 18" />
              </svg>
              <p><strong>인터넷 연결이 끊겼어요</strong><span>연결되면 이어서 저장해요</span></p>
            </div>
          </div>
          <span v-if="showMicLevel" class="room-mic" :class="{ 'is-unknown': micUnreadable, 'is-quiet': silenceWarning }">
            <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21" /></svg>
            <span v-if="micUnreadable" class="room-mic__note">소리 확인 안 됨 · 화면을 눌러 주세요</span>
            <span v-else class="room-mic__bars" role="meter" aria-label="마이크 소리 크기" aria-valuemin="0" aria-valuemax="100" :aria-valuenow="micLevel">
              <span v-for="bar in 5" :key="bar" class="room-mic__bar" :class="{ 'is-on': bar <= micBars }"></span>
            </span>
          </span>
          <div v-if="phase === 'countdown'" class="countdown-overlay">
            <span :key="countdown" class="countdown-number" aria-hidden="true">{{ countdown || 1 }}</span>
            <p>곧 녹화를 시작해요</p>
            <AppButton ref="skipButton" variant="secondary" @click="finishCountdown">건너뛰기</AppButton>
            <p class="countdown-key">Esc 키로도 바로 시작해요</p>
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
        <p v-if="captureError" class="form-error" role="alert">{{ captureError }}</p>
        <p v-if="visionWarning" class="muted" role="status">실시간 분석 일부가 빠졌어요. 영상은 그대로 저장할 수 있어요.</p>
        <progress v-if="phase === 'uploading'" :value="uploadProgress" max="100" aria-label="영상 조각 전송 진행률"></progress>
        <p v-if="phase === 'uploading' && online && uploadRetrying" class="muted" role="status">연결이 불안정해 다시 보내고 있어요.</p>
        <p v-else-if="!practice.devicesReady && phase === 'recording'" class="form-error" role="alert">카메라나 마이크 연결이 끊겼어요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>답변 마치기</h2>
        <p class="muted">시간이 다 되면 자동으로 끝나요.</p>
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
    <AppDialog v-model="leaveOpen"
      :title="leaveMode === 'recording' ? '녹화를 멈추고 나갈까요?' : leaveMode === 'saving' ? '답변을 저장하고 있어요'
        : leaveMode === 'unsaved' ? '저장하지 않은 답변이 있어요' : '면접을 나갈까요?'">
      <template v-if="leaveMode === 'recording'">
        <p>지금까지 녹화한 답변을 저장하면 피드백을 받을 수 있어요.</p>
        <p v-if="roundId" class="muted">저장하지 않으면 나중에 이 질문을 다시 녹화할 수 있어요.</p>
      </template>
      <p v-else-if="leaveMode === 'saving'">지금 나가면 저장이 멈추고 이 답변은 사라져요.</p>
      <p v-else-if="leaveMode === 'unsaved'">녹화한 답변을 아직 저장하지 못했어요. 지금 나가면 이 답변은 사라져요.</p>
      <p v-else>아직 녹화 전이에요.</p>
      <template #actions>
        <template v-if="leaveMode === 'recording'">
          <AppButton variant="secondary" autofocus @click="leaveOpen = false">계속 녹화</AppButton>
          <AppButton variant="danger" @click="leaveWithoutSaving">저장하지 않고 나가기</AppButton>
          <AppButton @click="saveAndLeave">지금까지 저장하고 나가기</AppButton>
        </template>
        <template v-else-if="leaveMode === 'unsaved'">
          <AppButton variant="danger" @click="leaveWithoutSaving">저장하지 않고 나가기</AppButton>
          <AppButton autofocus @click="saveAndLeave">다시 저장하기</AppButton>
        </template>
        <template v-else-if="leaveMode === 'saving'">
          <AppButton variant="danger" @click="leaveWithoutSaving">나가기</AppButton>
          <AppButton autofocus @click="leaveOpen = false">저장 기다리기</AppButton>
        </template>
        <template v-else>
          <AppButton variant="secondary" @click="leaveWithoutSaving">나가기</AppButton>
          <AppButton autofocus @click="leaveOpen = false">계속하기</AppButton>
        </template>
      </template>
    </AppDialog>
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
  .countdown-number, .sound-alert { animation: none; }
  .room-mic__bar { transition: none; }
}
/* 무음 경고는 사용자가 보고 있는 영상 위에 띄운다. 글자·아이콘으로도 같은 뜻을 준다. */
.sound-alert-slot { position: absolute; inset: 12px 12px auto; z-index: 2; display: grid; justify-items: center; pointer-events: none; }
.sound-alert {
  display: flex;
  align-items: center;
  gap: 12px;
  max-inline-size: 100%;
  padding: 12px 18px 12px 14px;
  border-radius: 12px;
  background: #a7322c;
  box-shadow: 0 6px 18px rgb(0 0 0 / .28);
  color: white;
  animation: sound-alert-in .25s ease-out both;
}
.sound-alert svg { flex: none; inline-size: 30px; block-size: 30px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
.sound-alert p { display: grid; gap: 1px; line-height: 1.3; }
.sound-alert strong { font-size: clamp(1rem, 1.9vw, 1.2rem); }
.sound-alert span { color: #fde3df; font-size: .9rem; font-weight: 600; }
@keyframes sound-alert-in { from { opacity: 0; transform: translateY(-6px); } }
/* 영상 왼쪽 아래의 작은 마이크 막대. 소리가 들어오면 칸이 켜진다. */
.room-mic {
  position: absolute;
  inset-inline-start: 12px;
  inset-block-end: 12px;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 6px 11px 6px 8px;
  border-radius: 999px;
  background: rgb(18 32 25 / .78);
  color: white;
}
.room-mic svg { inline-size: 18px; block-size: 18px; margin-inline-end: 3px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; }
.room-mic__bar { inline-size: 5px; block-size: 14px; border-radius: 2px; background: rgb(255 255 255 / .28); transition: background-color 90ms linear; }
.room-mic__bar.is-on { background: #6ee796; }
.room-mic.is-quiet { background: #a7322c; }
.room-mic__bars { display: inline-flex; gap: 3px; }
.room-mic__note { font-size: .85rem; font-weight: 700; }
.room-mic.is-unknown { background: #8a4b00; }
@media (max-width: 600px) {
  .sound-alert-slot { inset: 8px 8px auto; }
  .sound-alert { gap: 9px; padding: 9px 12px 9px 10px; }
  .sound-alert svg { inline-size: 24px; block-size: 24px; }
  .room-mic { inset-inline-start: 8px; inset-block-end: 8px; }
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
