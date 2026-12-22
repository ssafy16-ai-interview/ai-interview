<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import { useInterviewPractice } from '../features/interview/practice'

const practice = useInterviewPractice()
const router = useRouter()
const now = ref(Date.now())
const phase = computed(() => practice.analysisPhase(now.value))
const failed = computed(() => phase.value === 'upload-error' || phase.value === 'analysis-error')
const labels = {
  uploading: '답변 업로드 중',
  analyzing: '언어 피드백 준비 중',
  'upload-error': '답변을 업로드하지 못했어요',
  'analysis-error': '언어 분석을 완료하지 못했어요',
  ready: '언어 피드백이 준비됐어요',
}
let timer: number | undefined

function update() {
  now.value = Date.now()
  if (phase.value === 'ready' && practice.openAnalysis()) {
    window.clearInterval(timer)
    void router.replace({ name: 'practice-result' })
  }
}

onMounted(() => {
  if (practice.serverRound) {
    void router.replace({ name: 'history-round', params: { sessionId: practice.serverRound.sessionId, roundNumber: 1 } })
    return
  }
  timer = window.setInterval(update, 100)
  update()
})
onUnmounted(() => window.clearInterval(timer))

function retry() {
  practice.retryAnalysis()
  update()
}
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>답변 처리</h1><p>{{ practice.result?.question }}</p></div>
    <section class="panel report-stack" aria-live="polite">
      <h2>{{ labels[phase] }}</h2>
      <p class="muted">미리보기 녹화는 이 탭에서만 써요.</p>
      <progress v-if="!failed" class="processing-progress" aria-label="답변 처리 진행 중"></progress>
      <div v-if="failed" class="actions"><AppButton @click="retry">같은 답변으로 다시 시도</AppButton></div>
    </section>
  </div>
</template>
