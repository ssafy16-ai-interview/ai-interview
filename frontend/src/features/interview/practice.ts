import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'

export const ANSWER_LIMIT_SECONDS = 300
export const QUESTION_LIMIT = 2000

export const sampleQuestions = [
  '팀원과 의견이 달랐던 경험을 이야기해 주세요.',
  '예상하지 못한 문제를 해결했던 경험을 이야기해 주세요.',
  '최근에 배운 것을 실제 과제에 적용했던 경험을 이야기해 주세요.',
] as const

type CameraError = 'permission' | 'missing' | 'unavailable' | 'unsupported' | 'ended'
interface PracticeResult {
  question: string
  durationSeconds: number
}

export const cameraMessages: Record<CameraError, string> = {
  permission: '브라우저의 사이트 설정에서 카메라를 허용한 뒤 다시 시도해 주세요.',
  missing: '카메라를 찾을 수 없어요. 웹캠이 연결되어 있는지 확인해 주세요.',
  unavailable: '카메라를 켤 수 없어요. 카메라를 사용하는 다른 앱이 있다면 닫은 뒤 다시 시도해 주세요.',
  unsupported: '이 환경에서는 카메라를 열 수 없어요. 지원되는 브라우저에서 페이지를 열어 주세요.',
  ended: '카메라 연결이 끊겼어요.',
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
  const result = ref<PracticeResult | null>(null)
  const sessionFinished = ref(false)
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
        audio: false,
        video: { width: { ideal: 1280 }, height: { ideal: 720 } },
      })
      if (version !== requestVersion) {
        next.getTracks().forEach(track => track.stop())
        return
      }
      const videoTrack = next.getVideoTracks().find(track => track.readyState === 'live')
      if (!videoTrack) {
        next.getTracks().forEach(track => track.stop())
        cameraError.value = 'missing'
        return
      }
      stream.value = next
      videoTrack.addEventListener('ended', () => {
        if (stream.value !== next) return
        stopCamera()
        cameraError.value = 'ended'
      }, { once: true })
    } catch (error) {
      if (version === requestVersion) cameraError.value = getCameraError(error)
    } finally {
      if (version === requestVersion) requesting.value = false
    }
  }

  function begin(text: string) {
    const value = text.trim()
    if (!stream.value || !value || value.length > QUESTION_LIMIT) return false
    question.value = value
    result.value = null
    sessionFinished.value = false
    return true
  }

  function completeAnswer(durationSeconds: number) {
    if (!question.value || result.value) return false
    result.value = {
      question: question.value,
      durationSeconds: Math.min(ANSWER_LIMIT_SECONDS, Math.max(0, Math.floor(durationSeconds))),
    }
    question.value = ''
    stopCamera()
    return true
  }

  function finishSession() {
    if (!result.value) return false
    sessionFinished.value = true
    return true
  }

  function reset() {
    stopCamera()
    cameraError.value = null
    question.value = ''
    result.value = null
    sessionFinished.value = false
  }

  return { stream, requesting, cameraError, question, result, sessionFinished,
    startCamera, stopCamera, begin, completeAnswer, finishSession, reset }
})
