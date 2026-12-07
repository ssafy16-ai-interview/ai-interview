<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { interviewDate, interviewTitle, useInterviewHistory } from '../features/interview/history'
import { sessionApi, type SessionSummary } from '../features/interview/sessionApi'

const auth = usePreviewAuth()
const isPreview = computed(() => auth.isPreview)
const history = useInterviewHistory()
const latest = computed(() => history.records[0])
const totalQuestions = computed(() => history.records.reduce((total, record) => total + record.rounds.length, 0))
const latestSaved = ref<SessionSummary>()
const loading = ref(!isPreview.value)
const loadFailed = ref(false)

onMounted(async () => {
  if (isPreview.value) return
  try {
    const { items } = await sessionApi.list(new URLSearchParams({ status: 'COMPLETED', limit: '1' }))
    latestSaved.value = items[0]
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>{{ auth.user?.name }} 님, 오늘도 한 걸음 더.</h1>
      <p>질문을 골라 나만의 속도로 답변을 연습해 보세요.</p>
    </div>
    <section class="panel panel--tint practice-panel">
      <h2>오늘의 연습을 시작해 볼까요?</h2>
      <p>질문 선택부터 피드백까지,<br>나에게 집중하는 면접 연습.</p>
      <AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton>
    </section>
    <dl v-if="isPreview" class="stats">
      <div class="panel"><dt>저장한 면접</dt><dd>{{ history.records.length }}회</dd></div>
      <div class="panel"><dt>완료한 질문</dt><dd>{{ totalQuestions }}개</dd></div>
    </dl>
    <section class="panel empty-panel">
      <h2>최근 면접</h2>
      <template v-if="latestSaved">
        <p v-if="latestSaved.title" class="report-question">{{ latestSaved.title }}</p>
        <p class="muted">{{ interviewDate.format(new Date(latestSaved.ended_at ?? latestSaved.created_at)) }} · 답변 {{ latestSaved.round_count }}개</p>
        <div class="actions completion-actions">
          <AppButton :to="{ name: 'history-session', params: { sessionId: latestSaved.id } }" variant="secondary">최근 면접 확인</AppButton>
        </div>
      </template>
      <template v-else-if="isPreview && latest">
        <p class="report-question">{{ interviewTitle(latest) }}</p>
        <p class="muted">{{ interviewDate.format(latest.finishedAt) }}</p>
        <div class="actions completion-actions"><AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록 보기</AppButton></div>
      </template>
      <p v-else-if="loading" class="muted" role="status">최근 면접을 불러오는 중이에요.</p>
      <p v-else-if="loadFailed" class="muted" role="status">최근 면접을 불러오지 못했어요.</p>
      <p v-else class="muted">첫 면접 연습을 마치면 이곳에 기록이 표시돼요.</p>
    </section>
  </div>
</template>
