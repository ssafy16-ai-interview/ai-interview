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
  <div class="page home-page">
    <section class="home-feature" aria-labelledby="home-title">
      <div class="home-intro">
        <h1 id="home-title">오늘도 한 번<br>연습해 볼까요?</h1>
        <p>답하고 나면 영상과 피드백으로 돌아봐요.</p>
        <AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작 <span aria-hidden="true">→</span></AppButton>
      </div>
    </section>

    <section class="home-history" aria-labelledby="recent-title">
      <header class="section-header">
        <h2 id="recent-title">최근 면접</h2>
        <AppButton :to="{ name: 'history' }" variant="text">전체 기록 <span aria-hidden="true">→</span></AppButton>
      </header>
      <div v-if="latestSaved" class="home-history-row">
        <div>
          <h3>{{ latestSaved.title || '면접 연습' }}</h3>
          <p class="muted">{{ interviewDate.format(new Date(latestSaved.ended_at ?? latestSaved.created_at)) }} · 답변 {{ latestSaved.round_count }}개</p>
        </div>
        <AppButton :to="{ name: 'history-session', params: { sessionId: latestSaved.id } }" variant="secondary"
          :aria-label="`${latestSaved.title || '면접 연습'} 보기`">보기</AppButton>
      </div>
      <div v-else-if="isPreview && latest" class="home-history-row">
        <div><h3>{{ interviewTitle(latest) }}</h3><p class="muted">{{ interviewDate.format(latest.finishedAt) }} · 답변 {{ latest.rounds.length }}개</p></div>
        <AppButton :to="{ name: 'history-session', params: { sessionId: latest.id } }" variant="secondary"
          :aria-label="`${interviewTitle(latest)} 보기`">보기</AppButton>
      </div>
      <div v-else class="home-history-row" role="status">
        <p class="muted">{{ loading ? '불러오는 중이에요.' : loadFailed ? '불러오지 못했어요. 새로고침해 주세요.' : '아직 기록이 없어요.' }}</p>
      </div>
      <dl v-if="isPreview" class="home-totals">
        <div><dt>저장한 면접</dt><dd>{{ history.records.length }}회</dd></div>
        <div><dt>완료한 질문</dt><dd>{{ totalQuestions }}개</dd></div>
      </dl>
    </section>
  </div>
</template>
