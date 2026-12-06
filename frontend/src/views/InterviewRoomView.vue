<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import CameraPreview from '../components/CameraPreview.vue'
import {
  ANSWER_LIMIT_SECONDS, formatTime, remainingSeconds, useInterviewPractice,
} from '../features/interview/practice'

const practice = useInterviewPractice()
const router = useRouter()
const secondsLeft = ref(ANSWER_LIMIT_SECONDS)
const hidePreview = ref(false)
const confirmEnd = ref(false)
const completed = ref(false)
const elapsed = computed(() => formatTime(ANSWER_LIMIT_SECONDS - secondsLeft.value))
let interval: number | undefined
let deadline = 0

function stopClock() {
  window.clearInterval(interval)
  interval = undefined
}

function complete() {
  if (completed.value) return
  const elapsedSeconds = ANSWER_LIMIT_SECONDS - remainingSeconds(deadline, performance.now())
  if (!practice.completeAnswer(elapsedSeconds)) return
  completed.value = true
  stopClock()
  confirmEnd.value = false
  void router.replace({ name: 'practice-result' })
}

onMounted(() => {
  deadline = performance.now() + ANSWER_LIMIT_SECONDS * 1000
  interval = window.setInterval(() => {
    secondsLeft.value = remainingSeconds(deadline, performance.now())
    if (secondsLeft.value === 0) complete()
  }, 250)
})

onUnmounted(stopClock)
</script>

<template>
  <div class="page">
    <div class="practice-room-heading">
      <div class="page-heading">
        <p class="practice-label">{{ practice.followupsUsed ? `꼬리질문 ${practice.followupsUsed}` : '면접 질문' }}</p>
        <h1>{{ practice.question }}</h1>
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
          <p class="camera-state">{{ completed ? '연습 종료' : '연습 중' }} · {{ elapsed }} / {{ formatTime(ANSWER_LIMIT_SECONDS) }}</p>
          <AppButton v-if="practice.stream" variant="secondary" @click="hidePreview = !hidePreview">
            {{ hidePreview ? '미리보기 보이기' : '미리보기 숨기기' }}
          </AppButton>
        </div>
        <p v-if="!practice.stream && !completed" class="form-error" role="alert">카메라 연결이 끊겼어요.</p>
        <p class="muted">5분이 지나면 연습이 자동으로 끝나요.</p>
      </section>
      <aside class="panel practice-tip">
        <h2>지금은 답변에 집중하세요</h2>
        <p><strong>본인의 경험과 행동, 결과를 차례로 이야기해 주세요.</strong></p>
        <p class="muted">이번 연습에서는 카메라 미리보기와 답변 시간을 확인할 수 있어요.</p>
        <div v-if="!completed" class="actions">
          <AppButton @click="complete">답변 완료</AppButton>
          <AppButton variant="secondary" @click="confirmEnd = true">면접 종료</AppButton>
        </div>
      </aside>
    </div>
    <AppDialog v-model="confirmEnd" title="면접 연습을 마칠까요?">
      <p>연습을 마치면 카메라가 꺼져요.</p>
      <template #actions>
        <AppButton variant="secondary" @click="confirmEnd = false">계속 답변</AppButton>
        <AppButton @click="complete">연습 마치기</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
