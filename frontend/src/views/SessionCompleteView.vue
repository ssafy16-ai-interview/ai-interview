<script setup lang="ts">
import AppButton from '../components/AppButton.vue'
import { formatTime, useInterviewPractice } from '../features/interview/practice'

const practice = useInterviewPractice()
</script>

<template>
  <div v-if="practice.result" class="page">
    <div class="page-heading">
      <h1>오늘의 연습을 잘 마쳤어요.</h1>
      <p>완료한 질문과 총 연습 시간을 확인해 보세요.</p>
    </div>
    <section class="panel panel--tint completion-highlight">
      <h2>한 번 더 연습한 만큼, 다음은 더 편안하게.</h2>
      <p class="completion-count">기본 질문 1개 · 꼬리질문 {{ practice.rounds.length - 1 }}개 완료</p>
      <div>
        <h3>예시 피드백</h3>
        <p>{{ practice.result.language.coaching }}</p>
      </div>
    </section>
    <dl class="stats completion-stats">
      <div class="panel"><dt>완료한 질문</dt><dd>{{ practice.rounds.length }}개</dd></div>
      <div class="panel"><dt>총 연습 시간</dt><dd>{{ formatTime(practice.totalSeconds) }}</dd></div>
      <div class="panel"><dt>기록 상태</dt><dd>미저장</dd></div>
    </dl>
    <section class="panel">
      <h2>이번 연습 돌아보기</h2>
      <p class="muted">홈으로 나가기 전에 마지막 질문의 예시 결과를 다시 볼 수 있어요.</p>
      <div class="actions completion-actions">
        <AppButton :to="{ name: 'practice-result' }" variant="secondary">질문별 결과 다시 보기</AppButton>
        <AppButton :to="{ name: 'home' }">홈으로</AppButton>
      </div>
    </section>
  </div>
</template>
