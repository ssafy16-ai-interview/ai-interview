import { defineStore } from 'pinia'
import { computed, reactive, ref, shallowReactive, toRaw, watch } from 'vue'
import { getLanguageExample, nonverbalExample, NONVERBAL_PREVIEW_DELAY_MS } from './exampleFeedback.ts'
import type { InterviewPreparation } from './preparation.ts'
import { DEFAULT_QUESTION_COUNT, DEFAULT_QUESTION_TYPES, withPracticed, type PostingAnalysis, type QuestionType } from './postingAnalysis.ts'
import { previewPhase, type PreviewScenario } from './capture.ts'
import { appendQuestions, remainingRequest } from './questionFill.ts'

export const ANSWER_LIMIT_SECONDS = 300
// 카메라 촬영 답변 시간은 이 네 가지 중에서만 고른다. MP4 업로드는 영상 길이로 정하므로 ANSWER_LIMIT_SECONDS까지 허용한다.
export const ANSWER_TIME_OPTIONS = [30, 60, 90, 120] as const
export type AnswerTimeOption = typeof ANSWER_TIME_OPTIONS[number]
export const DEFAULT_ANSWER_TIME: AnswerTimeOption = 120
export const QUESTION_LIMIT = 2000
export const FOLLOWUP_LIMIT = 2
const RETRY_LIMIT = 3
type RoundKind = 'root' | 'followup' | 'retry'

export const sampleQuestions = [
  '팀원과 의견이 달랐던 경험을 이야기해 주세요.',
  '예상하지 못한 문제를 해결했던 경험을 이야기해 주세요.',
  '최근에 배운 것을 실제 과제에 적용했던 경험을 이야기해 주세요.',
] as const

/** 나머지 질문 요청에 쓰는 값. 첫 응답으로 채운 공고 글·직무를 쓰고 이미지는 보내지 않는다. */
export interface QuestionFillInput {
  role: string
  company: string
  posting_text: string
  resume_text: string
  /** 사용자가 고른 유형(전체 계획의 몫을 다시 계산한다). */
  question_types: QuestionType[]
}
export type QuestionFillRequest = (input: QuestionFillInput & { question_count: number; images: string[] }, signal: AbortSignal) => Promise<PostingAnalysis>

async function requestFill(...args: Parameters<QuestionFillRequest>) {
  const { requestPostingAnalysis } = await import('./postingAnalysisApi')
  return requestPostingAnalysis(...args)
}

export type DeviceError = 'permission' | 'missing' | 'unavailable' | 'unsupported' | 'ended'
export const deviceLabels = { camera: '카메라', microphone: '마이크' } as const
type Device = keyof typeof deviceLabels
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

// 운영체제·브라우저 이름 없이, 사용자가 바로 할 수 있는 일 하나만 적는다.
export const deviceMessages: Record<DeviceError, string> = {
  permission: '사용 권한이 차단돼 있어요. 브라우저 주소창 왼쪽의 사이트 설정에서 카메라·마이크를 허용한 뒤 다시 시도해 주세요.',
  missing: '연결된 장치를 찾지 못했어요. 장치를 연결한 뒤 다시 시도해 주세요.',
  unavailable: '장치를 열지 못했어요. 화상회의처럼 장치를 쓰고 있는 다른 프로그램을 닫고 다시 시도해 주세요.',
  unsupported: '이 브라우저에서는 카메라·마이크를 쓸 수 없어요. 다른 브라우저에서 이 페이지를 열어 주세요.',
  ended: '장치 연결이 끊겼어요. 연결 상태를 확인하고 다시 시도해 주세요.',
}

// 권한 확인이 이보다 오래 걸리면 요청 창이 조용히 접혔다고 보고(주소창 아이콘으로만 뜨는 경우) 허용하는 곳을 알려 준다.
// 이미 허용한 장치는 보통 바로 열리므로 사람이 요청 창을 읽을 시간만큼 기다린다. 측정값이 아닌 안내 시점이다.
export const PERMISSION_HINT_MS = 3000
export const permissionWaitMessage = '권한 요청 창이 보이지 않으면 주소창의 카메라 아이콘을 눌러 허용해 주세요.'

// 장치 점검이 막혔을 때 무엇을 권할지 정한다. 다시 시도는 권한·연결처럼 사용자가 고칠 수 있는 오류에만,
// 영상 파일 답변은 이 차례가 파일 제출을 받을 때(fileAllowed)만 권한다.
export function deviceRecovery(errors: readonly (DeviceError | null)[], state: { recorderAvailable: boolean; fileAllowed: boolean }) {
  const found = errors.filter((error): error is DeviceError => error !== null)
  const blocked = found.length > 0 || !state.recorderAvailable
  return {
    blocked,
    retry: state.recorderAvailable && found.some(error => error !== 'unsupported'),
    fileFallback: blocked && state.fileAllowed,
  }
}

function getDeviceError(error: unknown): DeviceError {
  const name = error instanceof Error ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') return 'permission'
  if (name === 'NotFoundError' || name === 'OverconstrainedError') return 'missing'
  return 'unavailable'
}

export function remainingSeconds(deadline: number, now: number) {
  return Math.max(0, Math.ceil((deadline - now) / 1000))
}

// 시작을 누른 뒤 녹화 전에 질문을 떠올릴 시간. 이 동안에는 서버 촬영 시작·녹화·실시간 분석을 하지 않는다.
export const COUNTDOWN_SECONDS = 3
export const TIME_WARNING_SECONDS = 10

// 남은 시간이 10초 이하가 되면 마무리 안내를 한다. 답변 시간 자체가 10초 이하면 처음부터 경고가 되므로 띄우지 않는다.
export function inTimeWarning(secondsLeft: number, answerLimit: number) {
  return answerLimit > TIME_WARNING_SECONDS && secondsLeft > 0 && secondsLeft <= TIME_WARNING_SECONDS
}

export function formatTime(seconds: number) {
  return [Math.floor(seconds / 60), seconds % 60].map(part => String(part).padStart(2, '0')).join(':')
}

export function isAnswerTimeOption(value: unknown): value is AnswerTimeOption {
  return ANSWER_TIME_OPTIONS.some(option => option === value)
}

// 다시 답변·꼬리질문·저장된 면접 이어 하기는 세션에 저장된 시간을, MP4 업로드는 영상 길이를 쓰므로 고르지 않는다.
export function choosesAnswerTime(state: { retry: boolean; followup: boolean; savedSession: boolean; uploadingFile: boolean }) {
  return !state.retry && !state.followup && !state.savedSession && !state.uploadingFile
}

export function answerTimeLabel(seconds: number) {
  const minutes = Math.floor(seconds / 60)
  const rest = seconds % 60
  return [minutes ? `${minutes}분` : '', rest ? `${rest}초` : ''].filter(Boolean).join(' ')
}

export const useInterviewPractice = defineStore('interview-practice', () => {
  const devices = shallowReactive<Record<Device, MediaStream | null>>({ camera: null, microphone: null })
  const requesting = reactive({ camera: false, microphone: false })
  const deviceErrors = reactive<Record<Device, DeviceError | null>>({ camera: null, microphone: null })
  // 사용자가 고른 장치의 deviceId. 빈 문자열이면 브라우저 기본 장치를 쓴다. 다시 답변·꼬리질문에서도 같은 장치를 쓴다.
  const chosenDevices = reactive<Record<Device, string>>({ camera: '', microphone: '' })
  const stream = computed(() => devices.camera)
  const devicesReady = computed(() => Boolean(devices.camera && devices.microphone))
  const question = ref('')
  const answerLimit = ref(ANSWER_LIMIT_SECONDS)
  const serverRound = ref<{ sessionId: string; roundId: string; sequenceNumber?: number; kind?: string; restart?: boolean } | null>(null)
  const preparation = ref<InterviewPreparation & { requirements: string; company: string }>({ requirements: '', role: '', company: '', posting: '', introduction: '' })
  // AI가 만든 면접 질문과 그중 연습한 질문. 사전정보 초안처럼 한 번의 연습보다 오래 남아, 연습을 마치고 돌아오면
  // 다음 질문을 꺼낼 수 있다. 이 탭의 sessionStorage 에도 둔다(main.ts, preparedQuestions.ts). 초안이 바뀌면 화면이 지운다.
  const preparedAnalysis = ref<PostingAnalysis | null>(null)
  const practicedQuestions = ref<string[]>([])
  const questionTypes = ref<QuestionType[]>([...DEFAULT_QUESTION_TYPES])
  const questionCount = ref(DEFAULT_QUESTION_COUNT)
  /** 이 탭에서 공고 AI 읽기 동의를 「브라우저에서만 읽기」로 거절했다. 새로고침하면 다시 한 번 묻는다. */
  const postingAiDeclined = ref(false)
  /** 「질문 미리 보기」: 켜면 AI 질문을 보고 고른다. 끄면(기본, 실전 모드) 유형별 개수만 보이고 질문은 면접실에서 공개한다. */
  const questionPreview = ref(false)
  /** 지금 준비한 질문을 면접실 카운트다운에서 처음 보여 준다(실전 모드). 설정 화면은 질문 글을 숨긴다. */
  const preparedHidden = ref(false)
  /**
   * 답변 녹화를 마친(서버에 답변 종료가 저장된) 질문을 「연습함」으로 센다. 질문을 고르거나 면접실에 들어갔다가
   * 녹화하지 않고 돌아오면 세지 않는다.
   */
  function markPracticed(text: string) {
    practicedQuestions.value = withPracticed(preparedAnalysis.value?.questions ?? [], practicedQuestions.value, text)
  }
  // 로그인·로그아웃·「입력 내용 지우기」처럼 초안을 통째로 바꾸면 그 초안으로 만든 질문도 버린다.
  watch(preparation, () => {
    preparedAnalysis.value = null
    practicedQuestions.value = []
  }, { flush: 'sync' })

  /**
   * 나머지 질문 만들기(questionFill.ts). 화면을 옮겨 다녀도(설정·면접실·보고서) 이어지도록 store 에 둔다.
   * '' 없음·끝남, 'filling' 만드는 중, 'failed' 실패(「다시 만들기」로 이 부분만 다시 보낸다).
   */
  const questionFill = ref<'' | 'filling' | 'failed'>('')
  let fillJob: { analysis: PostingAnalysis; input: QuestionFillInput; request: QuestionFillRequest } | null = null
  // 서버는 사용자마다 분석을 한 번에 1건만 받고, 화면이 요청을 끊어도 모델 호출이 끝나야 풀린다. 그래서 버린 요청도
  // 끊지 않고 결과만 버리며, 다음 「AI로 면접 질문 만들기」는 이 요청이 끝난 뒤 보낸다(questionFillSettled).
  let fillSettled: Promise<void> = Promise.resolve()

  function cancelQuestionFill() {
    fillJob = null
    questionFill.value = ''
  }

  // 질문 목록이 다른 것으로 바뀌면(입력 수정·다시 만들기·로그아웃·다른 계정) 늦게 온 결과를 쓰지 않는다.
  watch(preparedAnalysis, value => {
    if (fillJob && toRaw(value) !== fillJob.analysis) cancelQuestionFill()
  }, { flush: 'sync' })

  function runQuestionFill(job: NonNullable<typeof fillJob>) {
    const next = remainingRequest(job.input.question_types, job.analysis.planned_count ?? job.analysis.questions.length, job.analysis.questions)
    if (!next) {
      cancelQuestionFill()
      return
    }
    questionFill.value = 'filling'
    fillSettled = (async () => {
      try {
        const more = await job.request({ ...job.input, ...next, images: [] }, new AbortController().signal)
        if (fillJob !== job || toRaw(preparedAnalysis.value) !== job.analysis) return
        fillJob = null
        questionFill.value = ''
        preparedAnalysis.value = appendQuestions(job.analysis, more)
      } catch {
        if (fillJob === job) questionFill.value = 'failed'
      }
    })()
  }

  /** 지금 질문 목록(첫 2개)에 모자란 질문을 뒤에서 만든다. 만들 것이 없으면 아무것도 하지 않는다. */
  function fillQuestions(input: QuestionFillInput, request: QuestionFillRequest = requestFill) {
    cancelQuestionFill()
    const analysis = preparedAnalysis.value
    if (!analysis) return
    fillJob = { analysis: toRaw(analysis), input: { ...input, question_types: [...input.question_types] }, request }
    runQuestionFill(fillJob)
  }

  function retryQuestionFill() {
    if (fillJob && questionFill.value === 'failed') runQuestionFill(fillJob)
  }

  /** 앞서 보낸 나머지 질문 요청이 끝날 때까지 기다린다(결과를 버린 요청 포함). 실패해도 던지지 않는다. */
  function questionFillSettled() {
    return fillSettled
  }
  const preparationConfirmed = ref(false)
  const practiceRole = ref('')
  const preparedQuestion = ref('')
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
  const requestVersion = { camera: 0, microphone: 0 }

  function stopDevice(device: Device) {
    requestVersion[device]++
    requesting[device] = false
    const current = devices[device]
    devices[device] = null
    deviceErrors[device] = null
    current?.getTracks().forEach(track => track.stop())
  }

  function stopDevices() {
    stopDevice('camera')
    stopDevice('microphone')
  }

  function recordingStream() {
    if (!devices.camera || !devices.microphone) return null
    return new MediaStream([...devices.camera.getVideoTracks(), ...devices.microphone.getAudioTracks()])
  }

  async function startDevice(
    device: Device,
    mediaDevices: Pick<MediaDevices, 'getUserMedia'> | undefined = globalThis.navigator?.mediaDevices,
  ) {
    if (requesting[device] || devices[device]) return
    deviceErrors[device] = null
    if (!mediaDevices?.getUserMedia) {
      deviceErrors[device] = 'unsupported'
      return
    }

    const version = ++requestVersion[device]
    requesting[device] = true
    try {
      const video = device === 'camera'
      const request = (deviceId: string) => {
        const chosen = deviceId ? { deviceId: { exact: deviceId } } : {}
        return mediaDevices.getUserMedia({
          audio: video ? false : deviceId ? chosen : true,
          video: video ? { ...chosen, width: { ideal: 1280 }, height: { ideal: 720 } } : false,
        })
      }
      let next: MediaStream
      try {
        next = await request(chosenDevices[device])
      } catch (error) {
        // 고른 장치를 뽑았으면 그 선택을 잊고 브라우저 기본 장치로 한 번 더 요청한다.
        const name = error instanceof Error ? error.name : ''
        if (!chosenDevices[device] || (name !== 'OverconstrainedError' && name !== 'NotFoundError')) throw error
        chosenDevices[device] = ''
        if (version !== requestVersion[device]) return
        next = await request('')
      }
      if (version !== requestVersion[device]) {
        next.getTracks().forEach(track => track.stop())
        return
      }
      const track = (video ? next.getVideoTracks() : next.getAudioTracks()).find(track => track.readyState === 'live')
      if (!track) {
        next.getTracks().forEach(track => track.stop())
        deviceErrors[device] = 'missing'
        return
      }
      devices[device] = next
      track.addEventListener('ended', () => {
        if (devices[device] !== next) return
        stopDevice(device)
        deviceErrors[device] = 'ended'
      }, { once: true })
    } catch (error) {
      if (version === requestVersion[device]) deviceErrors[device] = getDeviceError(error)
    } finally {
      if (version === requestVersion[device]) requesting[device] = false
    }
  }

  // 설정 화면에서 고른 카메라·마이크로 바꾼다. 켜져 있던 장치만 새로 열고, 꺼져 있으면 다음에 켤 때 쓴다.
  async function chooseDevice(
    device: Device, deviceId: string,
    mediaDevices: Pick<MediaDevices, 'getUserMedia'> | undefined = globalThis.navigator?.mediaDevices,
  ) {
    if (chosenDevices[device] === deviceId && (devices[device] || requesting[device])) return
    chosenDevices[device] = deviceId
    if (!devices[device] && !requesting[device]) return
    stopDevice(device)
    await startDevice(device, mediaDevices)
  }

  function begin(text: string, limit = ANSWER_LIMIT_SECONDS, origin: typeof serverRound.value = null) {
    const value = text.trim()
    if (!devicesReady.value || question.value || rounds.value.length || !value || value.length > QUESTION_LIMIT) return false
    question.value = value
    answerLimit.value = limit
    serverRound.value = origin
    kind.value = origin?.kind === 'FOLLOWUP' ? 'followup' : origin?.kind === 'RETRY' ? 'retry' : 'root'
    return true
  }

  function completeAnswer(durationSeconds: number, now = Date.now()) {
    if (!question.value) return false
    rounds.value.push({
      question: question.value,
      durationSeconds: Math.min(answerLimit.value, Math.max(0, Math.floor(durationSeconds))),
      number: rounds.value.length + 1,
      nonverbalReadyAt: now + NONVERBAL_PREVIEW_DELAY_MS,
      language: getLanguageExample(followupsUsed.value, question.value === sampleQuestions[1]),
      nonverbal: nonverbalExample,
      followupStarted: false,
      kind: kind.value,
      scenario: scenario.value,
    })
    question.value = ''
    stopDevices()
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
    stopDevices()
  }

  function startFollowup() {
    const candidate = nextFollowup.value
    const parent = result.value
    if (!pendingFollowup.value || !devicesReady.value || !candidate || !parent) return false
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
    if (!pendingRetry.value || !canRetry.value || !devicesReady.value || !result.value) return false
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
    stopDevices()
  }

  function finishSession(savedId = '') {
    if (!result.value || question.value) return false
    if (pendingFollowup.value || pendingRetry.value) cancelFollowupPreview()
    sessionFinished.value = true
    savedSessionId.value = savedId
    return true
  }

  function reset() {
    stopDevices()
    question.value = ''
    answerLimit.value = ANSWER_LIMIT_SECONDS
    serverRound.value = null
    rounds.value = []
    // The typed posting and résumé text is a draft that outlives one practice; main.ts clears it on sign-out.
    preparationConfirmed.value = false
    practiceRole.value = ''
    preparedQuestion.value = ''
    preparedHidden.value = false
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

  return { stream, devices, devicesReady, requesting, deviceErrors, chosenDevices, chooseDevice, recordingStream, question, answerLimit, serverRound, result, rounds, sessionFinished, savedSessionId,
    preparation, preparationConfirmed, practiceRole, preparedQuestion, preparedAnalysis, practicedQuestions, questionTypes, questionCount, postingAiDeclined, questionPreview, preparedHidden, markPracticed, recordingConsent, scenario, kind, recordingUrl, analysisReady,
    questionFill, fillQuestions, retryQuestionFill, questionFillSettled,
    followupsUsed, totalSeconds, pendingFollowup, nextFollowup, startDevice, stopDevice, stopDevices, begin,
    completeAnswer, prepareFollowup, cancelFollowupPreview, startFollowup, cancelAnswer, finishSession, reset,
    pendingRetry, canRetry, prepareRetry, startRetry, startAnalysis, analysisPhase, retryAnalysis, openAnalysis, resetRecording }
})
