<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import { interviewDate, useInterviewHistory } from '../features/interview/history'
import { formatTime } from '../features/interview/practice'

const history = useInterviewHistory()
const route = useRoute()
const showDetail = computed(() => route.name === 'history-session')
const selected = computed(() => history.records.find(record => record.id === route.params.sessionId))
</script>

<template>
  <div class="page">
    <template v-if="showDetail">
      <div class="page-heading"><h1>면접 기록 상세</h1></div>
      <p v-if="history.unavailable" class="form-error" role="alert">이 브라우저에서 면접 기록을 불러올 수 없어요.</p>
      <section v-else-if="selected" class="panel history-session">
        <h2>{{ selected.rounds[0]?.question }}</h2>
        <p v-if="selected.role" class="muted">지원 직무 · {{ selected.role }}</p>
        <p class="muted">
          <time :datetime="new Date(selected.finishedAt).toISOString()">{{ interviewDate.format(selected.finishedAt) }}</time>
          · 질문 {{ selected.rounds.length }}개 · {{ formatTime(selected.totalSeconds) }}
        </p>
        <ol class="history-rounds">
          <li v-for="round in selected.rounds" :key="round.number">
            <strong>{{ round.number === 1 ? '기본 질문' : `꼬리질문 ${round.number - 1}` }}</strong>
            <RouterLink :to="{ name: 'history-round', params: { sessionId: selected.id, roundNumber: round.number } }">
              {{ round.question }}
            </RouterLink>
          </li>
        </ol>
      </section>
      <p v-else class="muted">이 세션의 기록을 찾을 수 없어요.</p>
      <div class="actions completion-actions"><AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록으로</AppButton></div>
    </template>
    <template v-else>
      <div class="page-heading">
        <h1>내 면접 기록</h1>
        <p>이 브라우저에 저장한 연습의 질문과 피드백을 다시 볼 수 있어요.</p>
      </div>
      <p v-if="history.unavailable" class="form-error" role="alert">이 브라우저에서 면접 기록을 불러올 수 없어요.</p>
      <div v-else-if="history.records.length" class="report-stack">
        <section v-for="session in history.records" :key="session.id" class="panel history-session history-list-item">
          <div>
            <h2>{{ session.rounds[0]?.question }}</h2>
            <p class="muted">
              <time :datetime="new Date(session.finishedAt).toISOString()">{{ interviewDate.format(session.finishedAt) }}</time>
              · 질문 {{ session.rounds.length }}개 · {{ formatTime(session.totalSeconds) }}
            </p>
          </div>
          <AppButton :to="{ name: 'history-session', params: { sessionId: session.id } }" variant="secondary">상세 보기</AppButton>
        </section>
      </div>
      <section v-else class="panel">
        <h2>저장한 면접이 없어요</h2>
        <p class="muted">첫 면접 연습을 마무리하면 이곳에서 확인할 수 있어요.</p>
        <div class="actions completion-actions"><AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton></div>
      </section>
    </template>
  </div>
</template>
