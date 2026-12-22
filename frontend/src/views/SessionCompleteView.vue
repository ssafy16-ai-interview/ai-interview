<script setup lang="ts">
import { computed } from 'vue'
import AppButton from '../components/AppButton.vue'
import InterviewNotesForm from '../components/InterviewNotesForm.vue'
import { useInterviewHistory } from '../features/interview/history'
import { formatTime, useInterviewPractice } from '../features/interview/practice'

const practice = useInterviewPractice()
const history = useInterviewHistory()
const session = computed(() => history.records.find(record => record.id === practice.savedSessionId))
const followupCount = computed(() => practice.rounds.filter(round => round.kind === 'followup').length)
const retryCount = computed(() => practice.rounds.filter(round => round.kind === 'retry').length)
</script>

<template>
  <div v-if="practice.result" class="page">
    <div class="page-heading">
      <h1>연습을 마쳤어요</h1>
    </div>
    <section class="panel panel--tint completion-highlight">
      <h2>이번 연습 요약</h2>
      <p class="completion-count">기본 질문 1개 · 꼬리질문 {{ followupCount }}개 완료<span v-if="retryCount"> · 다시 답변 {{ retryCount }}개</span></p>
      <div>
        <h3>예시 피드백</h3>
        <p>{{ practice.result.language.coaching }}</p>
      </div>
    </section>
    <dl class="stats completion-stats">
      <div class="panel"><dt>완료한 질문</dt><dd>{{ practice.rounds.length }}개</dd></div>
      <div class="panel"><dt>총 연습 시간</dt><dd>{{ formatTime(practice.totalSeconds) }}</dd></div>
    </dl>
    <section v-if="session" class="panel completion-notes">
      <h2>제목과 메모</h2>
      <InterviewNotesForm :key="session.id" :session="session" />
    </section>
    <section class="panel">
      <h2>다음으로</h2>
      <div class="actions completion-actions">
        <AppButton :to="{ name: 'practice-preparation' }">새 면접 시작</AppButton>
        <AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록 보기</AppButton>
        <AppButton :to="{ name: 'home' }" variant="secondary">홈으로</AppButton>
      </div>
    </section>
  </div>
</template>
