<script setup lang="ts">
import { computed } from 'vue'
import AppButton from '../components/AppButton.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { interviewDate, interviewTitle, useInterviewHistory } from '../features/interview/history'

const auth = usePreviewAuth()
const history = useInterviewHistory()
const latest = computed(() => history.records[0])
const totalQuestions = computed(() => history.records.reduce((total, record) => total + record.rounds.length, 0))
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>{{ auth.user?.name }} 님, 오늘도 한 걸음 더.</h1>
      <p>질문을 골라 나만의 속도로 답변을 연습해 보세요.</p>
    </div>
    <div class="dashboard-grid">
      <section class="panel panel--tint practice-panel">
        <h2>오늘의 연습을 시작해 볼까요?</h2>
        <p>질문 선택부터 피드백까지,<br>나에게 집중하는 면접 연습.</p>
        <AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton>
      </section>
      <section class="panel comparison-panel">
        <h2>지난 연습에서 달라진 점</h2>
        <p class="muted">비교할 연습 기록이 아직 없어요. 이전 기록이 생기면 달라진 점을 여기서 확인할 수 있어요.</p>
      </section>
    </div>
    <dl class="stats">
      <div class="panel"><dt>저장한 면접</dt><dd>{{ history.records.length }}회</dd></div>
      <div class="panel"><dt>완료한 질문</dt><dd>{{ totalQuestions }}개</dd></div>
    </dl>
    <section class="panel empty-panel">
      <h2>최근 면접</h2>
      <template v-if="latest">
        <p class="report-question">{{ interviewTitle(latest) }}</p>
        <p class="muted">{{ interviewDate.format(latest.finishedAt) }}</p>
        <div class="actions completion-actions"><AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록 보기</AppButton></div>
      </template>
      <p v-else class="muted">첫 면접 연습을 마치면 이곳에 기록이 표시돼요.</p>
    </section>
  </div>
</template>
