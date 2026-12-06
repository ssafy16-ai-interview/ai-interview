<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppButton from './AppButton.vue'
import { interviewDate, interviewTitle, useInterviewHistory, type SavedInterview } from '../features/interview/history'
import { formatTime } from '../features/interview/practice'

const history = useInterviewHistory()
const route = useRoute()
const props = defineProps<{ session: SavedInterview }>()
const previous = computed(() => {
  const index = history.records.findIndex(record => record.id === props.session.id)
  return history.records.slice(index + 1).find(record => record.rounds[0]?.question === props.session.rounds[0]?.question)
})
const pair = computed(() => previous.value ? [previous.value, props.session] : [])
</script>

<template>
  <section class="panel interview-analysis">
    <h2>면접 분석</h2>
    <template v-if="previous">
      <p><strong>같은 질문에 답한 시간</strong> · {{ formatTime(previous.rounds[0]?.durationSeconds ?? 0) }} → {{ formatTime(session.rounds[0]?.durationSeconds ?? 0) }}</p>
      <div class="analysis-comparison">
        <div v-for="(record, index) in pair" :key="record.id" class="analysis-answer">
          <h3>{{ index ? '이번 면접' : '이전 면접' }}</h3>
          <p>{{ interviewTitle(record) }} · {{ interviewDate.format(record.finishedAt) }}</p>
          <p>{{ record.rounds[0]?.language.coaching }}</p>
          <div class="actions completion-actions"><AppButton :to="{ name: 'history-round', params: { sessionId: record.id, roundNumber: 1 }, query: route.query }" variant="secondary">예시 피드백 확인</AppButton></div>
        </div>
      </div>
    </template>
    <p v-else class="muted">같은 기본 질문으로 진행한 이전 면접 기록이 없어요.</p>
  </section>
</template>
