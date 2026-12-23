<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import myeonppoMascotUrl from '../assets/myeonppo-mascot.webp'
import { usePreviewAuth } from '../features/auth/preview'
import { interviewDate, interviewTitle, useInterviewHistory } from '../features/interview/history'
import { sessionApi, type SessionSummary } from '../features/interview/sessionApi'

const auth = usePreviewAuth()
const router = useRouter()
const isPreview = computed(() => auth.isPreview)
const history = useInterviewHistory()
const latest = computed(() => history.records[0])
const totalQuestions = computed(() => history.records.reduce((total, record) => total + record.rounds.length, 0))
const latestActive = ref<SessionSummary>()
const activeLoadFailed = ref(false)
const resuming = ref(false)
const resumeFailed = ref(false)
const latestSaved = ref<SessionSummary>()
const loading = ref(!isPreview.value)
const loadFailed = ref(false)

async function loadActiveInterview() {
  try {
    const { items } = await sessionApi.list(new URLSearchParams({ status: 'ACTIVE', limit: '1' }))
    latestActive.value = items[0]
  } catch {
    activeLoadFailed.value = true
  }
}

async function resumeInterview() {
  const active = latestActive.value
  if (!active || resuming.value) return

  const from = router.currentRoute.value
  resuming.value = true
  resumeFailed.value = false
  try {
    const session = await sessionApi.detail(active.id)
    if (router.currentRoute.value !== from) return

    // 세션의 라운드는 서버가 답변 순서대로 돌려준다. 취소한 꼬리질문·재답변은 건너뛴다.
    const round = session.rounds.filter(item => item.status !== 'CANCELLED').at(-1)
    const sessionId = session.id
    if (session.status !== 'ACTIVE' || !round) {
      await router.push({ name: 'history-session', params: { sessionId } })
    } else if (round.status === 'CREATED' || round.status === 'RECORDING') {
      await router.push({ name: 'practice-setup', query: { session: sessionId, round: round.id } })
    } else {
      await router.push({ name: 'history-round', params: { sessionId, roundNumber: round.sequence_no } })
    }
  } catch {
    resumeFailed.value = true
  } finally {
    resuming.value = false
  }
}

onMounted(async () => {
  if (isPreview.value) return
  void loadActiveInterview()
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
      <div class="home-mascot" aria-hidden="true">
        <img :src="myeonppoMascotUrl" alt="" width="1254" height="1254" decoding="async">
      </div>
    </section>

    <section v-if="latestActive || activeLoadFailed" class="home-history" aria-labelledby="active-title">
      <header class="section-header"><h2 id="active-title">진행 중인 면접</h2></header>
      <div v-if="latestActive" class="home-history-row">
        <div>
          <h3>{{ latestActive.title || '면접 연습' }}</h3>
          <p class="muted">{{ interviewDate.format(new Date(latestActive.created_at)) }}</p>
        </div>
        <AppButton variant="secondary" :disabled="resuming" @click="resumeInterview">
          {{ resuming ? '불러오는 중' : '이어가기' }}
        </AppButton>
      </div>
      <p v-else class="home-history-row muted" role="status">진행 중인 면접을 불러오지 못했습니다.</p>
      <p v-if="resumeFailed" class="form-error" role="alert">면접을 열지 못했습니다. 다시 시도해 주세요.</p>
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
