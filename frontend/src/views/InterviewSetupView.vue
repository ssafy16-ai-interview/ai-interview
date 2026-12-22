<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { EmailAuthError } from '../features/auth/emailApi'
import { usePreviewAuth } from '../features/auth/preview'
import { createMicCheck, levelPercent, watchAudioLevel, type MicCheck } from '../features/interview/audioLevel'
import { previewScenarios } from '../features/interview/capture'
import { analyzeOriginal } from '../features/interview/liveVision'
import { activeDeviceId, useDeviceList } from '../features/interview/mediaDevices'
import { preparedQuestionInfo } from '../features/interview/postingAnalysis'
import { checkRecordedVideo, MAX_MP4_MIB } from '../features/interview/recordedVideo'
import { sessionApi, type CreatedSession, type ServerSession, type SessionInput } from '../features/interview/sessionApi'
import { uploadAnswerVideo } from '../features/interview/videoUpload'
import {
  ANSWER_TIME_OPTIONS, DEFAULT_ANSWER_TIME, PERMISSION_HINT_MS, QUESTION_LIMIT, answerTimeLabel, choosesAnswerTime, deviceLabels, deviceMessages, deviceRecovery,
  isAnswerTimeOption, permissionWaitMessage, sampleQuestions, useInterviewPractice, type AnswerTimeOption,
} from '../features/interview/practice'

const router = useRouter()
const route = useRoute()
const props = defineProps<{ followup?: boolean; retry?: boolean }>()
const practice = useInterviewPractice()
const auth = usePreviewAuth()
const questionSource = ref<'sample' | 'custom'>(practice.preparedQuestion ? 'custom' : 'sample')
const sample = ref<string>(sampleQuestions[0])
const customQuestion = ref(practice.preparedQuestion)
const answerLimit = ref<AnswerTimeOption>(DEFAULT_ANSWER_TIME)
const validLimit = computed(() => isAnswerTimeOption(answerLimit.value))
const busy = ref(false)
const startError = ref('')
const pendingSession = ref<ServerSession | null>(null)
const confirmCancel = ref(false)
const cancelError = ref('')
const pendingRoot = computed(() => pendingSession.value?.rounds.find(round =>
  (typeof route.query.round === 'string' ? round.id === route.query.round : round.kind === 'ROOT')
  && ['CREATED', 'RECORDING', 'FINALIZING'].includes(round.status)))
let requestKey = ''
let lastInput = ''
let disposed = false
const recorderAvailable = typeof MediaRecorder !== 'undefined'
const storesVideo = computed(() => !auth.isPreview && !props.retry && !props.followup)
const mockVideo = import.meta.env.VITE_MOCK_INTERVIEW === 'true'
const canUpload = computed(() => storesVideo.value && !mockVideo)
const inputMode = ref<'camera' | 'file'>('camera')
const uploadingFile = computed(() => canUpload.value && inputMode.value === 'file')
const selectedFile = ref<File>()
const selectedDuration = ref(0)
const checkingFile = ref(false)
const fileProgress = ref(0)
const filePhase = ref('')
const fileController = new AbortController()
const fileSession = ref<CreatedSession>()
let fileRequest = 0
let fileStarted = false
let fileEnded = false
let mediaId: string | undefined
const storageConsent = ref(false)
const consentAccepted = computed(() => storesVideo.value ? storageConsent.value : practice.recordingConsent)
function changeConsent(event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  if (storesVideo.value) storageConsent.value = checked
  practice.recordingConsent = checked
  if (!checked) practice.stopDevices()
}
// 저장된 답변 차례(다시 답변·꼬리질문 포함)에 MP4로 답할 때는 그 차례의 질문을 보여 준다.
const savedFileRound = computed(() => pendingSession.value && pendingRoot.value?.status === 'CREATED' ? pendingRoot.value : undefined)
const savedQuestion = computed(() => fileSession.value?.root_round.question_text ?? savedFileRound.value?.question_text)
const showAnswerTime = computed(() => choosesAnswerTime({
  retry: !!props.retry, followup: !!props.followup, savedSession: !!pendingSession.value || !!fileSession.value, uploadingFile: uploadingFile.value,
}))
// 영상 파일은 새 질문이나 아직 촬영 전인 저장된 차례에서만 받는다. 다시 답변·꼬리질문·미리보기는 카메라로만 답한다.
const fileAllowed = computed(() => canUpload.value && (!pendingSession.value || !!savedFileRound.value))
const recovery = computed(() => deviceRecovery(Object.values(practice.deviceErrors), { recorderAvailable, fileAllowed: fileAllowed.value }))
const requestingDevice = computed(() => practice.requesting.camera || practice.requesting.microphone)
const offDevices = computed(() => (Object.keys(deviceLabels) as (keyof typeof deviceLabels)[]).filter(device => !practice.devices[device]))
const startDevicesLabel = computed(() => offDevices.value.length === 1 ? `${deviceLabels[offDevices.value[0]!]} 켜기` : '카메라·마이크 켜기')
const fileInput = ref<HTMLInputElement>()

// 동의 체크박스는 데스크톱에서 왼쪽 칸 아래에 있어 장치 켜기 버튼에서 보이지 않는다. 자동으로 체크하지는 않고 그 자리로 데려간다.
const consentInput = useTemplateRef<HTMLInputElement>('consentInput')
const consentHighlight = ref(false)
let consentHighlightTimer: number | undefined
function goToConsent() {
  const input = consentInput.value
  if (!input) return
  const smooth = !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  input.scrollIntoView({ behavior: smooth ? 'smooth' : 'auto', block: 'center' })
  input.focus({ preventScroll: true })
  consentHighlight.value = true
  window.clearTimeout(consentHighlightTimer)
  consentHighlightTimer = window.setTimeout(() => { consentHighlight.value = false }, 2500)
}

// 권한 요청 창이 조용히 접히면 「권한 확인 중」에서 멈춘 것처럼 보이므로, 오래 걸리면 허용하는 곳을 알려 준다.
const slowPermission = ref(false)
watch(requestingDevice, (waiting, _, onCleanup) => {
  slowPermission.value = false
  if (!waiting) return
  const timer = window.setTimeout(() => { slowPermission.value = true }, PERMISSION_HINT_MS)
  onCleanup(() => window.clearTimeout(timer))
})

// 카메라·마이크 선택. 권한을 받은 뒤에야 장치 이름을 읽을 수 있으므로 장치가 켜질 때마다 목록을 다시 읽는다.
const deviceList = useDeviceList()
const deviceChoices = computed(() => ({ camera: deviceList.cameras.value, microphone: deviceList.microphones.value }))
watch(() => [practice.devices.camera, practice.devices.microphone], () => { void deviceList.refresh() }, { immediate: true })
function selectedDevice(device: keyof typeof deviceLabels) {
  return practice.chosenDevices[device] || activeDeviceId(practice.devices[device])
}
function chooseDevice(device: keyof typeof deviceLabels, event: Event) {
  void practice.chooseDevice(device, (event.target as HTMLSelectElement).value)
}

// 마이크 소리 크기와 점검 결과. 마이크를 바꾸면 처음부터 다시 듣는다.
const micLevel = ref(0)
const micCheck = ref<MicCheck>('listening')
const micMeter = ref(false)
const micCheckMessages: Record<MicCheck, string> = {
  listening: '아무 말이나 해 보세요. 소리가 잡히는지 확인해요.',
  heard: '소리가 들려요.',
  silent: '소리가 들리지 않아요. 마이크 음소거를 확인하거나 위에서 다른 마이크를 골라 주세요.',
}
watch(() => practice.devices.microphone, (stream, _, onCleanup) => {
  micLevel.value = 0
  micCheck.value = 'listening'
  micMeter.value = false
  if (!stream) return
  try {
    const check = createMicCheck(performance.now())
    const stop = watchAudioLevel(stream, (db, now) => {
      if (db === null) return
      micMeter.value = true
      micLevel.value = levelPercent(db)
      micCheck.value = check.feed(db, now)
    })
    onCleanup(stop)
  } catch {
    // WebAudio를 쓸 수 없는 브라우저에서는 소리 크기 표시 없이 장치 연결 상태만 보인다.
  }
}, { immediate: true })

// 한 번 눌러 두 장치를 차례로 요청한다. 하나가 실패해도 다른 하나는 켜 두고, 오류는 장치별로 남는다.
const wantsDevices = () => consentAccepted.value && recorderAvailable && inputMode.value === 'camera'
async function startDevices() {
  if (!wantsDevices()) return
  await practice.startDevice('camera')
  // 카메라 권한 창이 떠 있는 동안 파일 모드로 바꾸거나 동의를 풀었으면 마이크를 요청하지 않는다.
  if (!wantsDevices()) return
  await practice.startDevice('microphone')
}

function chooseInputMode(mode: 'camera' | 'file') {
  if (busy.value || fileSession.value) return
  inputMode.value = mode
  // 파일로 답하는 동안 카메라·마이크를 켜 두지 않는다.
  if (mode === 'file') practice.stopDevices()
}

/** 실전 모드를 그만두고 예시 질문·직접 입력으로 바꾼다. 숨긴 질문은 보이지 않게 비운다. */
function chooseOwnQuestion() {
  practice.preparedHidden = false
  questionSource.value = 'sample'
  customQuestion.value = ''
}

async function answerWithFile() {
  chooseInputMode('file')
  await nextTick()
  fileInput.value?.focus()
}

const question = computed(() => props.retry ? practice.result?.question ?? '' : props.followup
  ? practice.nextFollowup?.question ?? ''
  : (questionSource.value === 'sample' ? sample.value : customQuestion.value).trim())

onBeforeUnmount(() => {
  disposed = true
  window.clearTimeout(consentHighlightTimer)
  fileController.abort()
})
onMounted(async () => {
  const id = route.query.session
  if (typeof id !== 'string' || typeof route.query.round !== 'string') return
  busy.value = true
  try {
    const session = await sessionApi.detail(id)
    if (!disposed) pendingSession.value = session
  } catch {
    startError.value = '이어갈 면접을 찾을 수 없어요.'
  } finally {
    busy.value = false
  }
})

async function openRoom(started: boolean) {
  if (started && !disposed) await router.push({ name: 'practice-room' })
}

async function startSavedRound(session: ServerSession, root: NonNullable<typeof pendingRoot.value>) {
  if (disposed) return
  if (!practice.begin(root.question_text, session.answer_limit_sec, {
    sessionId: session.id, roundId: root.id, sequenceNumber: root.sequence_no, kind: root.kind,
  })) {
    pendingSession.value = session
    startError.value = '면접은 저장됐어요. 장치를 확인한 뒤 이어서 시작해 주세요.'
    return
  }
  await openRoom(true)
}

/** AI가 공고로 만든 질문이면 유형과 근거를 함께 저장해 보고서·면접 기록에서 보이게 한다. */
function preparedInfo(): Pick<SessionInput, 'prepared_question'> {
  if (questionSource.value !== 'custom') return {}
  const prepared = preparedQuestionInfo(practice.preparedAnalysis?.questions ?? [], question.value)
  return prepared ? { prepared_question: prepared } : {}
}

async function startPractice() {
  if (busy.value || !consentAccepted.value || !recorderAvailable || !practice.devicesReady) return
  if (props.retry || props.followup) {
    await openRoom(props.retry ? practice.startRetry() : practice.startFollowup())
    return
  }
  if (!question.value || !validLimit.value) return
  if (auth.isPreview) {
    await openRoom(practice.begin(question.value, answerLimit.value))
    return
  }

  const input: SessionInput = {
    question: { source: 'CUSTOM', text: question.value, category: questionSource.value === 'sample' ? 'EXPERIENCE' : 'GENERAL' },
    ...preparedInfo(),
    job_role: practice.practiceRole || undefined,
    answer_limit_sec: answerLimit.value,
  }
  const fingerprint = JSON.stringify(input)
  if (fingerprint !== lastInput) {
    requestKey = crypto.randomUUID()
    lastInput = fingerprint
  }
  busy.value = true
  startError.value = ''
  try {
    const result = await sessionApi.create(input, requestKey)
    await startSavedRound(result.session, result.root_round)
  } catch (error) {
    const sessionId = error instanceof EmailAuthError && error.code === 'ROUND_IN_PROGRESS' ? error.details?.session_id : null
    if (typeof sessionId === 'string' && !disposed) {
      try {
        pendingSession.value = await sessionApi.detail(sessionId)
        return
      } catch {
        startError.value = '진행 중인 면접을 불러오지 못했어요. 다시 시도해 주세요.'
        return
      }
    }
    startError.value = error instanceof EmailAuthError ? error.message : '면접을 저장하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.'
  } finally {
    busy.value = false
  }
}

async function chooseFile(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  const request = ++fileRequest
  selectedFile.value = undefined
  selectedDuration.value = 0
  startError.value = ''
  checkingFile.value = Boolean(file)
  if (!file) return
  try {
    const duration = await checkRecordedVideo(file)
    if (request !== fileRequest || disposed) return
    selectedDuration.value = duration
    selectedFile.value = file
  } catch (error) {
    if (request === fileRequest && !disposed && error instanceof Error) startError.value = error.message
  } finally {
    if (request === fileRequest) checkingFile.value = false
  }
}

async function startFilePractice() {
  const file = selectedFile.value
  if (busy.value || !file || !question.value || !consentAccepted.value) return
  const startedAt = performance.now()
  busy.value = true
  startError.value = ''
  filePhase.value = '면접 저장 중'
  const input: SessionInput = {
    question: { source: 'CUSTOM', text: question.value, category: questionSource.value === 'sample' ? 'EXPERIENCE' : 'GENERAL' },
    ...preparedInfo(),
    job_role: practice.practiceRole || undefined,
    answer_limit_sec: Math.max(30, Math.ceil(selectedDuration.value / 1000)),
  }
  const fingerprint = JSON.stringify(input)
  if (!fileSession.value && lastInput !== fingerprint) {
    requestKey = crypto.randomUUID()
    lastInput = fingerprint
  }
  const preloading = new AbortController()
  let earlyAnalysis: Promise<boolean> | undefined
  try {
    fileSession.value ??= await sessionApi.create(input, requestKey)
    const { session, root_round: round } = fileSession.value
    const signal = fileController.signal
    signal.throwIfAborted()
    const mark = `interview:${round.id}:upload-started`
    if (!performance.getEntriesByName(mark, 'mark').length) performance.mark(mark, { startTime: startedAt })
    if (!fileStarted) {
      await sessionApi.startCapture(round.id, 'video/mp4')
      fileStarted = true
    }
    if (!fileEnded) {
      await sessionApi.endCapture(round.id)
      fileEnded = true
      practice.markPracticed(round.question_text)
    }
    if (!mediaId) {
      filePhase.value = 'MP4 업로드 중'
      const saved = await uploadAnswerVideo(round.id, file, 'video/mp4', selectedDuration.value,
        signal, value => { fileProgress.value = value }, 2, (id, bytes, chunkBytes) => {
          const analysisSignal = AbortSignal.any([signal, preloading.signal, AbortSignal.timeout(240_000)])
          earlyAnalysis = sessionApi.visionTicket(round.id,
            AbortSignal.any([analysisSignal, AbortSignal.timeout(8000)]), id, { bytes, chunkBytes })
            .then(ticket => analyzeOriginal(ticket, analysisSignal))
            .then(() => true, () => false)
        })
      mediaId = saved.media_id
    }
    filePhase.value = '영상과 음성 분석 중'
    const snapshot = await sessionApi.roundStatus(round.id)
    if (snapshot.status !== 'READY' && !await earlyAnalysis) {
      const ticket = await sessionApi.visionTicket(round.id, AbortSignal.any([signal, AbortSignal.timeout(8000)]), mediaId)
      await analyzeOriginal(ticket, AbortSignal.any([signal, AbortSignal.timeout(240_000)]))
    }
    if (!disposed) await router.replace({
      name: 'history-round', params: { sessionId: session.id, roundNumber: round.sequence_no },
      query: { media: mediaId },
    })
  } catch (error) {
    preloading.abort()
    if (!disposed && error instanceof EmailAuthError && error.code === 'ROUND_IN_PROGRESS'
      && typeof error.details?.session_id === 'string') {
      try {
        pendingSession.value = await sessionApi.detail(error.details.session_id)
      } catch {
        // Keep the original error if the saved session cannot be opened.
      }
    }
    if (!disposed) startError.value = error instanceof Error ? error.message : '영상을 분석하지 못했어요.'
  } finally {
    busy.value = false
    filePhase.value = ''
  }
}

async function startSavedFile() {
  const session = pendingSession.value
  const round = savedFileRound.value
  if (busy.value || !session || !round || !selectedFile.value) return
  if (selectedDuration.value > session.answer_limit_sec * 1000) {
    startError.value = `이 면접의 답변 시간(${session.answer_limit_sec}초) 이하의 MP4를 선택해 주세요.`
    return
  }
  fileSession.value = { session, root_round: round }
  pendingSession.value = null
  await startFilePractice()
}

function openCancel() {
  cancelError.value = ''
  confirmCancel.value = true
}

async function cancelPending() {
  const round = pendingRoot.value ?? fileSession.value?.root_round
  if (busy.value || !round) return
  busy.value = true
  cancelError.value = ''
  try {
    await sessionApi.cancelRoot(round.id)
    pendingSession.value = null
    fileSession.value = undefined
    fileStarted = false
    fileEnded = false
    mediaId = undefined
    lastInput = ''
    startError.value = ''
    confirmCancel.value = false
  } catch (error) {
    cancelError.value = error instanceof EmailAuthError ? error.message : '이전 면접을 취소하지 못했어요. 다시 시도해 주세요.'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>{{ retry ? '같은 질문에 다시 답할까요?' : followup ? '꼬리질문을 연습할까요?' : '어떤 면접을 연습할까요?' }}</h1>
      <p>{{ followup ? '다음 질문을 읽고 카메라 화면을 확인해 주세요.' : uploadingFile ? '질문을 정하고 답변 영상을 골라 주세요.' : '질문을 정하고 카메라 화면을 확인해 주세요.' }}</p>
    </div>

    <div class="practice-setup-grid">
      <section class="panel question-panel">
        <h2>질문 준비</h2>
        <p v-if="!followup && !retry && practice.practiceRole" class="muted">지원 직무 · {{ practice.practiceRole }}</p>
        <div v-if="followup || retry || savedQuestion" class="followup-question">
          <p><strong>{{ savedQuestion ?? question }}</strong></p>
        </div>
        <div v-else-if="practice.preparedHidden" class="followup-question">
          <p><strong>실전 면접 질문 1개를 준비했어요.</strong></p>
          <p v-if="inputMode === 'file'">{{ question }}</p>
          <p v-if="inputMode === 'file'" class="muted">미리 찍은 영상으로 답할 때는 질문을 먼저 보여 드려요.</p>
          <p v-else class="muted">실제 면접처럼 질문은 면접실에서 녹화 직전 카운트다운과 함께 처음 보여요. 면접 기록과 보고서에는 질문이 그대로 남아요.</p>
          <AppButton variant="text" :disabled="busy" @click="chooseOwnQuestion">질문을 직접 정하기</AppButton>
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
        <div v-if="canUpload" class="field">
          <span id="input-mode-label">답변 방식</span>
          <div class="actions" role="group" aria-labelledby="input-mode-label">
            <AppButton :variant="inputMode === 'camera' ? 'primary' : 'secondary'" :aria-pressed="inputMode === 'camera'"
              :disabled="busy || !!fileSession" @click="chooseInputMode('camera')">카메라로 녹화</AppButton>
            <AppButton :variant="inputMode === 'file' ? 'primary' : 'secondary'" :aria-pressed="inputMode === 'file'"
              :disabled="busy || !!fileSession" @click="chooseInputMode('file')">영상 파일 올리기</AppButton>
          </div>
        </div>
        <label v-if="showAnswerTime" class="field">
          <span>답변 시간</span>
          <select v-model="answerLimit" :disabled="busy">
            <option v-for="seconds in ANSWER_TIME_OPTIONS" :key="seconds" :value="seconds">{{ answerTimeLabel(seconds) }}</option>
          </select>
        </label>
        <label v-if="!storesVideo" class="field">
          <span>분석 미리보기 시나리오</span>
          <select v-model="practice.scenario">
            <option v-for="(label, value) in previewScenarios" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <div class="setup-consent" :class="{ 'is-highlighted': consentHighlight }">
          <h3>촬영·처리 동의</h3>
          <p v-if="storesVideo && mockVideo" class="muted">답변 영상과 음성은 개발 서버에 저장됩니다. 분석에는 합성 답변과 모의 피드백을 사용합니다.</p>
          <p v-else-if="uploadingFile" class="muted">선택한 영상과 음성을 피드백을 위해 분석해요. 언어 평가를 위해 질문, 답변 전사, 말하기 지표를 외부 AI 제공자에 전송해요. 원본은 비공개 Google Cloud Storage에 저장되며 30일 동안 재생할 수 있어요.</p>
          <p v-else-if="storesVideo" class="muted">답변 영상과 음성은 비공개 Google Cloud Storage에 전송됩니다.
            촬영 중에는 서비스 분석 서버에서 영상과 음성을 처리해요. 언어 평가를 위해 질문, 답변 전사, 말하기 지표를 외부 AI 제공자에 전송해요.
            저장한 영상은 30일 동안 재생할 수 있어요.</p>
          <p v-else class="muted">미리보기 영상과 음성은 현재 탭에서만 재생됩니다.</p>
          <label class="consent-choice"><input ref="consentInput" :checked="consentAccepted" type="checkbox"
            :disabled="busy" @change="changeConsent"> {{ uploadingFile ? '선택한 영상의 저장과 분석에 동의합니다.' : storesVideo
              ? '답변을 녹화하고 위와 같이 처리하는 데 동의합니다.'
              : '카메라와 마이크로 답변을 녹화하는 데 동의합니다.' }}</label>
        </div>
      </section>

      <section v-if="uploadingFile" class="panel">
        <h2>답변 영상</h2>
        <label class="field">
          <span>MP4 파일</span>
          <input ref="fileInput" type="file" accept=".mp4,video/mp4" :disabled="busy || !!fileSession" @change="chooseFile">
        </label>
        <p class="muted">영상과 소리가 함께 녹음된 5분 이하, {{ MAX_MP4_MIB }} MiB 이하의 MP4를 선택해 주세요.</p>
        <p v-if="checkingFile || filePhase" role="status">{{ checkingFile ? '영상 길이 확인 중' : filePhase }}</p>
        <progress v-if="filePhase === 'MP4 업로드 중'" :value="fileProgress" max="100" aria-label="MP4 업로드 진행률"></progress>
      </section>
      <section v-else class="panel setup-camera" aria-labelledby="device-check-heading">
        <h2 id="device-check-heading">카메라·마이크 점검</h2>
        <CameraPreview :stream="practice.stream" guide>
          <template #title>연습 전 미리보기</template>
        </CameraPreview>
        <p v-if="practice.stream" class="muted setup-framing">점선 안에 얼굴이, 화면 아래쪽에 양손이 보이게 앉아 주세요.</p>
        <p v-if="!recorderAvailable" class="form-error" role="alert">이 브라우저에서는 녹화를 지원하지 않아요.</p>
        <div v-for="(label, device) in deviceLabels" :key="device" class="setup-device">
          <div>
            <p class="camera-state" role="status">
              {{ label }} {{ practice.devices[device] ? '연결됨' : practice.requesting[device] ? '권한 확인 중' : practice.deviceErrors[device] ? '확인 필요' : '꺼짐' }}
            </p>
            <p v-if="practice.deviceErrors[device]" class="form-error" role="alert">{{ deviceMessages[practice.deviceErrors[device]!] }}</p>
          </div>
          <AppButton v-if="practice.devices[device]" variant="secondary" @click="practice.stopDevice(device)">{{ label }} 끄기</AppButton>
          <label v-if="deviceChoices[device].length" class="field setup-device-choice">
            <span>사용할 {{ label }}</span>
            <select :value="selectedDevice(device)" :disabled="practice.requesting[device]" @change="chooseDevice(device, $event)">
              <option v-if="!deviceChoices[device].some(option => option.id === selectedDevice(device))" value="">브라우저 기본 {{ label }}</option>
              <option v-for="option in deviceChoices[device]" :key="option.id" :value="option.id">{{ option.label }}</option>
            </select>
          </label>
          <div v-if="device === 'microphone' && practice.devices.microphone && micMeter" class="mic-check">
            <div class="mic-meter" role="meter" aria-label="마이크 소리 크기" aria-valuemin="0" aria-valuemax="100" :aria-valuenow="micLevel">
              <span :style="{ inlineSize: `${micLevel}%` }"></span>
            </div>
            <p class="mic-check-state" :class="`is-${micCheck}`" role="status">{{ micCheckMessages[micCheck] }}</p>
          </div>
        </div>
        <p class="setup-permission-hint" :class="{ 'is-on': slowPermission && requestingDevice }" role="status">{{ slowPermission && requestingDevice ? permissionWaitMessage : '' }}</p>
        <div v-if="!recovery.blocked && offDevices.length" class="actions">
          <AppButton :disabled="requestingDevice || !consentAccepted" @click="startDevices">{{ startDevicesLabel }}</AppButton>
          <div v-if="!consentAccepted" class="setup-consent-hint">
            <span class="muted">촬영·처리 동의에 체크해야 켤 수 있어요.</span>
            <AppButton variant="text" @click="goToConsent">동의 항목으로 이동</AppButton>
          </div>
        </div>
        <div v-if="recovery.blocked" class="device-recovery" role="group" aria-labelledby="device-recovery-heading">
          <h3 id="device-recovery-heading">{{ recovery.fileFallback ? '카메라 없이도 답변할 수 있어요' : '장치를 연결해야 이어갈 수 있어요' }}</h3>
          <p v-if="recovery.fileFallback" class="muted">미리 찍어 둔 답변 영상(MP4)을 올리면 같은 질문으로 피드백을 받을 수 있어요.</p>
          <p v-else-if="retry || followup" class="muted">다시 답변과 꼬리질문은 카메라와 마이크로 녹화해야 해요. 장치를 확인한 뒤 다시 시도하거나 피드백으로 돌아가 주세요.</p>
          <p v-else class="muted">이 화면에서는 카메라와 마이크로만 답변할 수 있어요.</p>
          <div class="actions">
            <AppButton v-if="recovery.fileFallback" @click="answerWithFile">카메라 없이 영상 파일로 답변하기</AppButton>
            <AppButton v-if="recovery.retry" variant="secondary" :disabled="requestingDevice || !consentAccepted" @click="startDevices">다시 시도</AppButton>
          </div>
        </div>
      </section>
    </div>
    <section v-if="pendingSession" class="panel completion-actions" aria-labelledby="pending-session-heading">
      <h2 id="pending-session-heading">진행 중인 면접이 있어요</h2>
      <p v-if="pendingRoot">{{ pendingRoot.question_text }}</p>
      <p v-else class="muted">현재 이 화면에서 다시 열 수 없는 단계예요.</p>
      <p v-if="pendingRoot?.status === 'RECORDING'" class="muted">이전 촬영을 정리하면 새 면접을 시작할 수 있어요.</p>
      <p v-if="pendingRoot?.status === 'FINALIZING'" class="muted">답변 종료 시각이 저장됐어요. 새 면접을 시작하려면 이전 면접을 정리해 주세요.</p>
      <div v-if="pendingRoot" class="actions completion-actions">
        <AppButton v-if="savedFileRound && uploadingFile" :disabled="busy || checkingFile || !selectedFile || !consentAccepted"
          @click="startSavedFile">업로드하고 분석</AppButton>
        <AppButton v-else-if="pendingRoot.status === 'CREATED'" :disabled="busy || !practice.devicesReady || !consentAccepted || !recorderAvailable"
          @click="startSavedRound(pendingSession, pendingRoot)">이어서 시작</AppButton>
        <AppButton :disabled="busy" variant="secondary" @click="openCancel">이전 면접 취소</AppButton>
      </div>
    </section>
    <p v-if="startError && !confirmCancel" class="form-error" role="alert">{{ startError }}</p>
    <div class="actions completion-actions">
      <AppButton v-if="!pendingSession && uploadingFile" :disabled="busy || checkingFile || !selectedFile || !question || !consentAccepted"
        @click="startFilePractice">{{ fileSession && startError ? '다시 시도' : '업로드하고 분석' }}</AppButton>
      <AppButton v-else-if="!pendingSession" :disabled="busy || !question || !practice.devicesReady || !consentAccepted || !recorderAvailable || (!retry && !followup && !validLimit)" @click="startPractice">{{ busy ? '면접 저장 중' : retry ? '다시 답변 시작' : followup ? '꼬리질문 시작' : '면접 시작' }}</AppButton>
      <AppButton v-if="followup || retry" :to="{ name: 'practice-result' }" variant="secondary">피드백으로 돌아가기</AppButton>
      <AppButton v-else-if="fileSession && startError && !busy" variant="secondary" @click="openCancel">MP4 제출 취소</AppButton>
      <AppButton v-else :to="{ name: 'practice-preparation' }" :disabled="busy" variant="secondary">사전정보로 돌아가기</AppButton>
    </div>
    <AppDialog v-model="confirmCancel" :title="pendingSession ? '이전 면접을 취소할까요?' : 'MP4 제출을 취소할까요?'">
      <p v-if="pendingSession">저장된 질문과 촬영 시각은 남고, 이전 면접은 취소 상태가 됩니다.</p>
      <p v-else>이 답변은 취소 상태가 되고, 올린 영상은 곧 삭제됩니다.</p>
      <p v-if="cancelError" class="form-error" role="alert">{{ cancelError }}</p>
      <template #actions>
        <AppButton variant="secondary" :disabled="busy" @click="confirmCancel = false">돌아가기</AppButton>
        <AppButton variant="danger" :disabled="busy" @click="cancelPending">면접 취소 확인</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
