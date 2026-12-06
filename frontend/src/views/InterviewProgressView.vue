<script setup lang="ts">
import { computed } from 'vue'
import AppButton from '../components/AppButton.vue'
import { interviewDate, interviewTitle, useInterviewHistory } from '../features/interview/history'
import { formatTime } from '../features/interview/practice'

const history = useInterviewHistory()
const latest = computed(() => history.records[0])
const previous = computed(() => history.records.slice(1).find(record => record.rounds[0]?.question === latest.value?.rounds[0]?.question))
const pair = computed(() => latest.value && previous.value ? [previous.value, latest.value] : [])
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>성장 기록</h1><p>같은 기본 질문의 두 답변을 돌아보세요.</p></div>
    <p v-if="history.unavailable" class="form-error" role="alert">면접 기록을 읽지 못했어요.</p>
    <template v-else-if="pair.length && latest && previous">
      <section class="panel panel--tint">
        <h2>같은 질문에 답한 시간</h2>
        <p>{{ latest.rounds[0]?.question }}</p>
        <p class="muted">{{ formatTime(previous.rounds[0]?.durationSeconds ?? 0) }} → {{ formatTime(latest.rounds[0]?.durationSeconds ?? 0) }}</p>
      </section>
      <div class="dashboard-grid completion-actions">
        <section v-for="(session, index) in pair" :key="session.id" class="panel report-feedback">
          <h2>{{ index ? '최근 면접' : '이전 면접' }}</h2>
          <p>{{ interviewTitle(session) }} · {{ interviewDate.format(session.finishedAt) }}</p>
          <p>{{ session.rounds[0]?.language.coaching }}</p>
          <div class="actions completion-actions"><AppButton :to="{ name: 'history-round', params: { sessionId: session.id, roundNumber: 1 } }" variant="secondary">예시 피드백 확인</AppButton></div>
        </section>
      </div>
    </template>
    <section v-else class="panel">
      <h2>비교할 기록이 아직 없어요</h2>
      <p>같은 기본 질문으로 면접 세션 두 건을 마치면 답변 시간을 비교할 수 있어요.</p>
      <div class="actions completion-actions"><AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton></div>
    </section>
  </div>
</template>
