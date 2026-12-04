<script setup lang="ts">
import { ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import { usePreviewAuth } from '../features/auth/preview'

const auth = usePreviewAuth()
const dialogOpen = ref(false)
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
        <AppButton @click="dialogOpen = true">면접 연습 시작</AppButton>
      </section>
      <section class="panel comparison-panel">
        <h2>지난 연습에서 달라진 점</h2>
        <p class="muted">비교할 연습 기록이 아직 없어요. 이전 기록이 생기면 달라진 점을 여기서 확인할 수 있어요.</p>
      </section>
    </div>
    <dl class="stats">
      <div class="panel"><dt>저장한 면접</dt><dd>0회</dd></div>
      <div class="panel"><dt>완료한 질문</dt><dd>0개</dd></div>
      <div class="panel"><dt>최근 연습</dt><dd>기록 없음</dd></div>
    </dl>
    <section class="panel empty-panel">
      <h2>최근 면접</h2>
      <p class="muted">첫 면접 연습을 마치면 이곳에 기록이 표시돼요.</p>
    </section>
    <AppDialog v-model="dialogOpen" title="면접 연습">
      <p>질문 선택과 촬영 기능을 준비 중이에요.</p>
    </AppDialog>
  </div>
</template>
