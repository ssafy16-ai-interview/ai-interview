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
      <h1>면접 연습 완료</h1>
      <p>완료한 질문과 총 연습 시간을 확인해 보세요.</p>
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
      <h2>면접 제목과 메모</h2>
      <InterviewNotesForm :key="session.id" :session="session" />
    </section>
    <section class="panel">
      <h2>이번 연습 돌아보기</h2>
      <p class="muted">기본 질문과 꼬리질문의 예시 결과를 한 기록에서 다시 볼 수 있어요.</p>
      <div class="actions completion-actions">
        <AppButton :to="{ name: 'practice-preparation' }">새 면접 시작</AppButton>
        <AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록 보기</AppButton>
        <AppButton :to="{ name: 'home' }" variant="secondary">홈으로</AppButton>
      </div>
    </section>
  </div>
</template>
