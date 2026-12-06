<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import CameraPreview from '../components/CameraPreview.vue'
import { recordAnswer } from '../features/interview/capture'
import {
  formatTime, remainingSeconds, useInterviewPractice,
} from '../features/interview/practice'

const practice = useInterviewPractice()
const router = useRouter()
const answerLimit = practice.answerLimit
const secondsLeft = ref(answerLimit)
const hidePreview = ref(false)
const completed = ref(false)
const captureError = ref(false)
const elapsed = computed(() => formatTime(answerLimit - secondsLeft.value))
let interval: number | undefined
let deadline = 0
let stopRecording: ReturnType<typeof recordAnswer> | undefined
let disposed = false

function stopClock() {
  window.clearInterval(interval)
  interval = undefined
}

async function complete() {
  if (completed.value) return
  const elapsedSeconds = answerLimit - remainingSeconds(deadline, performance.now())
  completed.value = true
  stopClock()
  const recording = await stopRecording?.()
  if (disposed || !practice.completeAnswer(elapsedSeconds)) return
  practice.startAnalysis(recording ?? null)
  void router.replace({ name: 'practice-processing' })
}

onMounted(() => {
  try {
    const stream = practice.recordingStream()
    if (!stream) throw new Error('Stream unavailable')
    stopRecording = recordAnswer(stream)
  } catch {
    captureError.value = true
    practice.stopDevices()
    return
  }
  deadline = performance.now() + answerLimit * 1000
  interval = window.setInterval(() => {
    secondsLeft.value = remainingSeconds(deadline, performance.now())
    if (secondsLeft.value === 0) complete()
  }, 250)
})

onUnmounted(() => {
  disposed = true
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
          <template #title>{{ completed ? '연습을 마쳤어요' : hidePreview ? '미리보기를 숨겼어요' : '카메라가 꺼졌어요' }}</template>
          {{ completed ? '카메라가 꺼졌어요.' : hidePreview && practice.stream ? '카메라 연결은 유지되고 있어요.' : '카메라를 다시 켜려면 설정 화면으로 돌아가 주세요.' }}
        </CameraPreview>
        <div class="actions">
          <p class="camera-state">{{ completed ? '녹화 정리 중' : captureError ? '녹화 불가' : '녹화 중' }} · {{ elapsed }} / {{ formatTime(answerLimit) }}</p>
          <AppButton v-if="practice.stream" variant="secondary" @click="hidePreview = !hidePreview">
            {{ hidePreview ? '미리보기 보이기' : '미리보기 숨기기' }}
          </AppButton>
        </div>
        <p v-if="captureError" class="form-error" role="alert">녹화를 시작하지 못했어요. 장치를 다시 점검해 주세요.</p>
        <p v-else-if="!practice.devicesReady && !completed" class="form-error" role="alert">카메라나 마이크 연결이 끊겼어요.</p>
        <p class="muted">남은 시간이 다 되면 답변을 자동으로 종료해요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>지금은 답변에 집중하세요</h2>
        <p><strong>본인의 경험과 행동, 결과를 차례로 이야기해 주세요.</strong></p>
        <p class="muted">녹화는 이 탭에서만 재생할 수 있어요.</p>
        <div v-if="!completed" class="actions">
          <AppButton v-if="captureError" :to="{ name: practice.result ? 'practice-result' : 'practice-setup' }">다시 준비하기</AppButton>
          <AppButton v-else @click="complete">답변 종료</AppButton>
        </div>
      </aside>
    </div>
  </div>
</template>
