<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import { nonverbalExample } from '../features/interview/exampleFeedback'
import { FOLLOWUP_LIMIT, formatTime, useInterviewPractice } from '../features/interview/practice'

const props = defineProps<{ nonverbal?: boolean }>()
const practice = useInterviewPractice()
const router = useRouter()
const nonverbalReady = ref(false)
const followupDialog = ref(false)

const heading = computed(() => props.nonverbal ? '비언어 피드백' : '언어 피드백')

watch(() => practice.result?.nonverbalReadyAt, (readyAt, _, onCleanup) => {
  const remaining = readyAt === undefined ? 0 : readyAt - Date.now()
  nonverbalReady.value = readyAt !== undefined && remaining <= 0
  if (remaining <= 0) return
  const timer = window.setTimeout(() => { nonverbalReady.value = true }, remaining)
  onCleanup(() => window.clearTimeout(timer))
}, { immediate: true })

function continuePractice() {
  if (!practice.prepareFollowup()) return
  followupDialog.value = false
  void router.push({ name: 'practice-followup' })
}

function finish() {
  if (practice.finishSession()) void router.push({ name: 'practice-complete' })
}
</script>

<template>
  <div v-if="practice.result" class="page">
    <div class="page-heading">
      <h1>{{ heading }}</h1>
      <p>{{ practice.result.number === 1 ? '기본 질문' : `꼬리질문 ${practice.result.number - 1}` }}
        · 연습 시간 {{ formatTime(practice.result.durationSeconds) }}</p>
    </div>
    <p class="preview-note report-notice"><strong>예시 데이터</strong> · 미리 준비한 피드백을 보여 드려요.</p>
    <div class="report-stack">
      <nav class="actions" aria-label="피드백 화면">
        <AppButton :to="{ name: 'practice-result' }" :variant="nonverbal ? 'secondary' : 'primary'">언어 피드백</AppButton>
        <AppButton :to="{ name: 'practice-nonverbal' }" :variant="nonverbal ? 'primary' : 'secondary'">비언어 피드백</AppButton>
      </nav>
      <section class="report-evidence">
        <h2>이번 연습의 질문</h2>
        <p class="report-question">{{ practice.result.question }}</p>
      </section>

      <template v-if="!nonverbal">
        <section class="panel report-feedback">
          <h2>잘한 점</h2>
          <p>{{ practice.result.language.strength }}</p>
        </section>
        <section class="panel report-feedback">
          <h2>다음 답변에서 보완할 점</h2>
          <p>{{ practice.result.language.coaching }}</p>
        </section>
        <section v-if="practice.nextFollowup" class="panel panel--tint report-feedback">
          <h2>예시 꼬리질문</h2>
          <p><strong>{{ practice.nextFollowup.question }}</strong></p>
          <p class="muted">{{ practice.nextFollowup.reason }}</p>
        </section>
      </template>
      <section v-else class="panel report-feedback" aria-live="polite">
        <template v-if="nonverbalReady">
          <h2>고개 방향 살펴보기</h2>
          <p>{{ nonverbalExample.observation }} {{ nonverbalExample.coaching }}</p>
          <p class="muted">{{ nonverbalExample.note }} 이번 연습 영상은 저장되지 않았어요.</p>
        </template>
        <template v-else>
          <h2>비언어 피드백 준비 중</h2>
          <p class="muted">예시 결과가 준비되면 이 화면에 표시돼요. 기다리는 동안 언어 피드백을 볼 수 있어요.</p>
        </template>
      </section>

      <div class="actions">
        <AppButton v-if="practice.nextFollowup" @click="followupDialog = true">꼬리질문으로 연습하기</AppButton>
        <AppButton :variant="practice.nextFollowup ? 'secondary' : 'primary'" @click="finish">
          {{ practice.sessionFinished ? '세션 종료 화면으로' : '면접 마무리' }}
        </AppButton>
        <span class="muted">꼬리질문 {{ practice.followupsUsed }} / {{ FOLLOWUP_LIMIT }}회 사용</span>
      </div>
    </div>

    <AppDialog v-model="followupDialog" title="한 번 더 깊이 답해 볼까요?">
      <p><strong>{{ practice.nextFollowup?.question }}</strong></p>
      <p>{{ practice.nextFollowup?.reason }}</p>
      <template #actions>
        <AppButton variant="secondary" @click="followupDialog = false">나중에</AppButton>
        <AppButton :disabled="practice.pendingFollowup" @click="continuePractice">이어서 답하기</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
