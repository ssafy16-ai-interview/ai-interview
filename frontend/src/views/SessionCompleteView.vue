<script setup lang="ts">
import AppButton from '../components/AppButton.vue'
import { exampleTakeaway } from '../features/interview/exampleFeedback'
import { formatTime, useInterviewPractice } from '../features/interview/practice'

const practice = useInterviewPractice()
</script>

<template>
  <div v-if="practice.result" class="page">
    <div class="page-heading">
      <h1>오늘의 연습을 잘 마쳤어요.</h1>
      <p>이번 연습을 마무리했어요.</p>
    </div>
    <section class="panel panel--tint completion-highlight">
      <h2>한 번 더 연습한 만큼, 다음은 더 편안하게.</h2>
      <p class="completion-count">기본 질문 1개 완료</p>
      <div>
        <h3>예시 피드백</h3>
        <p>{{ exampleTakeaway }}</p>
      </div>
    </section>
    <dl class="stats completion-stats">
      <div class="panel"><dt>완료한 질문</dt><dd>1개</dd></div>
      <div class="panel"><dt>연습 시간</dt><dd>{{ formatTime(practice.result.durationSeconds) }}</dd></div>
      <div class="panel"><dt>기록 상태</dt><dd>미저장</dd></div>
    </dl>
    <section class="panel">
      <h2>이번 연습 돌아보기</h2>
      <p class="muted">홈으로 나가기 전에 질문별 예시 결과를 다시 볼 수 있어요.</p>
      <div class="actions completion-actions">
        <AppButton :to="{ name: 'practice-result' }" variant="secondary">질문별 결과 다시 보기</AppButton>
        <AppButton :to="{ name: 'home' }">홈으로</AppButton>
      </div>
    </section>
  </div>
</template>
