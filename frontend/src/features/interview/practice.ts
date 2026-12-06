import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { getLanguageExample, nonverbalExample, NONVERBAL_PREVIEW_DELAY_MS } from './exampleFeedback.ts'
import type { InterviewPreparation } from './preparation.ts'
import { previewPhase, type PreviewScenario } from './capture.ts'

export const ANSWER_LIMIT_SECONDS = 300
export const QUESTION_LIMIT = 2000
export const FOLLOWUP_LIMIT = 2
const RETRY_LIMIT = 3
type RoundKind = 'root' | 'followup' | 'retry'

export const sampleQuestions = [
  '팀원과 의견이 달랐던 경험을 이야기해 주세요.',
  '예상하지 못한 문제를 해결했던 경험을 이야기해 주세요.',
  '최근에 배운 것을 실제 과제에 적용했던 경험을 이야기해 주세요.',
] as const

type CameraError = 'permission' | 'missing' | 'unavailable' | 'unsupported' | 'ended'
export interface PracticeResult {
  question: string
  durationSeconds: number
  number: number
  nonverbalReadyAt: number
  language: ReturnType<typeof getLanguageExample>
  nonverbal: typeof nonverbalExample
  followupStarted: boolean
  kind?: RoundKind
  scenario?: PreviewScenario
}

export const cameraMessages: Record<CameraError, string> = {
  permission: '브라우저의 사이트 설정에서 카메라와 마이크를 허용한 뒤 다시 시도해 주세요.',
  missing: '카메라 또는 마이크를 찾을 수 없어요. 장치가 연결되어 있는지 확인해 주세요.',
  unavailable: '장치를 열 수 없어요. 카메라나 마이크를 사용하는 다른 앱을 닫고 다시 시도해 주세요.',
  unsupported: '이 환경에서는 카메라와 마이크를 열 수 없어요. 지원되는 브라우저에서 페이지를 열어 주세요.',
  ended: '카메라나 마이크 연결이 끊겼어요.',
}

function getCameraError(error: unknown): CameraError {
  const name = error instanceof Error ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') return 'permission'
  if (name === 'NotFoundError' || name === 'OverconstrainedError') return 'missing'
  return 'unavailable'
}

export function remainingSeconds(deadline: number, now: number) {
  return Math.max(0, Math.ceil((deadline - now) / 1000))
}

export function formatTime(seconds: number) {
  return [Math.floor(seconds / 60), seconds % 60].map(part => String(part).padStart(2, '0')).join(':')
}

export const useInterviewPractice = defineStore('interview-practice', () => {
  const stream = shallowRef<MediaStream | null>(null)
  const requesting = ref(false)
  const cameraError = ref<CameraError | null>(null)
  const question = ref('')
  const preparation = ref<InterviewPreparation>({ role: '', posting: '', introduction: '' })
  const preparationConfirmed = ref(false)
  const practiceRole = ref('')
  const rounds = ref<PracticeResult[]>([])
  const result = computed(() => rounds.value.at(-1) ?? null)
  const followupsUsed = ref(0)
  const pendingFollowup = ref(false)
  const pendingRetry = ref(false)
  const retriesUsed = ref(0)
  const kind = ref<RoundKind>('root')
  const recordingConsent = ref(false)
  const scenario = ref<PreviewScenario>('normal')
  const analysisStartedAt = ref(0)
  const analysisAttempt = ref(0)
  const analysisReady = ref(true)
  const recordingUrl = ref('')
  const sessionFinished = ref(false)
  const savedSessionId = ref('')
  const nextFollowup = computed(() => {
    if (sessionFinished.value || !analysisReady.value || result.value?.scenario === 'partial'
      || question.value || followupsUsed.value >= FOLLOWUP_LIMIT || result.value?.followupStarted) return null
    return result.value?.language.followup ?? null
  })
  const canRetry = computed(() => Boolean(result.value) && analysisReady.value && !sessionFinished.value
    && !question.value && retriesUsed.value < RETRY_LIMIT)
  const totalSeconds = computed(() => rounds.value.reduce((total, round) => total + round.durationSeconds, 0))
  let requestVersion = 0

  function stopCamera() {
    requestVersion++
    requesting.value = false
    const current = stream.value
    stream.value = null
    current?.getTracks().forEach(track => track.stop())
  }

  async function startCamera(
    mediaDevices: Pick<MediaDevices, 'getUserMedia'> | undefined = globalThis.navigator?.mediaDevices,
    includeAudio = false,
  ) {
    if (requesting.value || stream.value) return
    cameraError.value = null
    if (!mediaDevices?.getUserMedia) {
      cameraError.value = 'unsupported'
      return
    }

    const version = ++requestVersion
    requesting.value = true
    try {
      const next = await mediaDevices.getUserMedia({
        audio: includeAudio,
        video: { width: { ideal: 1280 }, height: { ideal: 720 } },
      })
      if (version !== requestVersion) {
        next.getTracks().forEach(track => track.stop())
        return
      }
      const videoTrack = next.getVideoTracks().find(track => track.readyState === 'live')
      const audioTrack = includeAudio ? next.getAudioTracks().find(track => track.readyState === 'live') : null
      if (!videoTrack || (includeAudio && !audioTrack)) {
        next.getTracks().forEach(track => track.stop())
        cameraError.value = 'missing'
        return
      }
      stream.value = next
      function handleEnd() {
        if (stream.value !== next) return
        stopCamera()
        cameraError.value = 'ended'
      }
      videoTrack.addEventListener('ended', handleEnd, { once: true })
      audioTrack?.addEventListener('ended', handleEnd, { once: true })
    } catch (error) {
      if (version === requestVersion) cameraError.value = getCameraError(error)
    } finally {
      if (version === requestVersion) requesting.value = false
    }
  }

  function begin(text: string) {
    const value = text.trim()
    if (!stream.value || question.value || rounds.value.length || !value || value.length > QUESTION_LIMIT) return false
    question.value = value
    kind.value = 'root'
    return true
  }

  function completeAnswer(durationSeconds: number, now = Date.now()) {
    if (!question.value) return false
    rounds.value.push({
      question: question.value,
      durationSeconds: Math.min(ANSWER_LIMIT_SECONDS, Math.max(0, Math.floor(durationSeconds))),
      number: rounds.value.length + 1,
      nonverbalReadyAt: now + NONVERBAL_PREVIEW_DELAY_MS,
      language: getLanguageExample(followupsUsed.value, question.value === sampleQuestions[1]),
      nonverbal: nonverbalExample,
      followupStarted: false,
      kind: kind.value,
      scenario: scenario.value,
    })
    question.value = ''
    stopCamera()
    return true
  }

  function prepareFollowup() {
    if (!nextFollowup.value || pendingFollowup.value) return false
    pendingFollowup.value = true
    return true
  }

  function cancelFollowupPreview() {
    pendingFollowup.value = false
    pendingRetry.value = false
    stopCamera()
    cameraError.value = null
  }

  function startFollowup() {
    const candidate = nextFollowup.value
    const parent = result.value
    if (!pendingFollowup.value || !stream.value || !candidate || !parent) return false
    parent.followupStarted = true
    followupsUsed.value++
    pendingFollowup.value = false
    question.value = candidate.question
    kind.value = 'followup'
    return true
  }

  function prepareRetry() {
    if (!canRetry.value || pendingRetry.value) return false
    pendingRetry.value = true
    return true
  }

  function startRetry() {
    if (!pendingRetry.value || !canRetry.value || !stream.value || !result.value) return false
    question.value = result.value.question
    pendingRetry.value = false
    retriesUsed.value++
    kind.value = 'retry'
    return true
  }

  function resetRecording() {
    if (recordingUrl.value) URL.revokeObjectURL(recordingUrl.value)
    recordingUrl.value = ''
  }

  function startAnalysis(recording: Blob | null) {
    resetRecording()
    if (recording) recordingUrl.value = URL.createObjectURL(recording)
    analysisAttempt.value = 1
    analysisStartedAt.value = Date.now()
    analysisReady.value = false
  }

  function analysisPhase(now: number) {
    return previewPhase(result.value?.scenario ?? 'normal', analysisAttempt.value, now - analysisStartedAt.value)
  }

  function retryAnalysis() {
    const phase = analysisPhase(Date.now())
    if (phase !== 'upload-error' && phase !== 'analysis-error') return
    analysisAttempt.value++
    analysisStartedAt.value = Date.now()
  }

  function openAnalysis() {
    if (!result.value || analysisPhase(Date.now()) !== 'ready') return false
    analysisReady.value = true
    return true
  }

  function cancelAnswer() {
    question.value = ''
    stopCamera()
    cameraError.value = null
  }

  function finishSession(savedId = '') {
    if (!result.value || question.value) return false
    if (pendingFollowup.value || pendingRetry.value) cancelFollowupPreview()
    sessionFinished.value = true
    savedSessionId.value = savedId
    return true
  }

  function reset() {
    stopCamera()
    cameraError.value = null
    question.value = ''
    rounds.value = []
    preparation.value = { role: '', posting: '', introduction: '' }
    preparationConfirmed.value = false
    practiceRole.value = ''
    followupsUsed.value = 0
    pendingFollowup.value = false
    pendingRetry.value = false
    retriesUsed.value = 0
    recordingConsent.value = false
    scenario.value = 'normal'
    analysisReady.value = true
    analysisAttempt.value = 0
    analysisStartedAt.value = 0
    resetRecording()
    sessionFinished.value = false
    savedSessionId.value = ''
  }

  return { stream, requesting, cameraError, question, result, rounds, sessionFinished, savedSessionId,
    preparation, preparationConfirmed, practiceRole, recordingConsent, scenario, kind, recordingUrl, analysisReady,
    followupsUsed, totalSeconds, pendingFollowup, nextFollowup, startCamera, stopCamera, begin,
    completeAnswer, prepareFollowup, cancelFollowupPreview, startFollowup, cancelAnswer, finishSession, reset,
    pendingRetry, canRetry, prepareRetry, startRetry, startAnalysis, analysisPhase, retryAnalysis, openAnalysis, resetRecording }
})
