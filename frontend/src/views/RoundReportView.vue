<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import InterviewPlayback from '../components/InterviewPlayback.vue'
import ServerRoundReport from '../components/ServerRoundReport.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { useInterviewHistory } from '../features/interview/history'
import { formatTime, useInterviewPractice } from '../features/interview/practice'
import { QUESTION_TYPES } from '../features/interview/postingAnalysis'

const props = defineProps<{ nonverbal?: boolean }>()
const practice = useInterviewPractice()
const history = useInterviewHistory()
const route = useRoute()
const router = useRouter()
const nonverbalReady = ref(false)
const followupDialog = ref(false)
const saveError = ref(false)
const { isPreview } = usePreviewAuth()

const inHistory = computed(() => route.name === 'history-round')
const result = computed(() => {
  if (!inHistory.value) return practice.result
  const session = history.records.find(record => record.id === route.params.sessionId)
  return session?.rounds.find(round => String(round.number) === route.params.roundNumber)
})
// AI가 만든 질문으로 연습했으면 유형과 근거 요건(공고 문장)을 함께 보여 복습하게 한다(이 탭에 남은 질문 목록 기준).
const preparedQuestion = computed(() => practice.preparedAnalysis?.questions.find(item => item.question === result.value?.question))
const preparedTypeLabel = computed(() => QUESTION_TYPES.find(item => item.code === preparedQuestion.value?.type)?.label ?? '')

const heading = computed(() => props.nonverbal ? '비언어 피드백' : '언어 피드백')

watch(() => result.value?.nonverbalReadyAt, (readyAt, _, onCleanup) => {
  const remaining = readyAt === undefined ? 0 : readyAt - Date.now()
  nonverbalReady.value = readyAt !== undefined && remaining <= 0
  if (remaining <= 0) return
  const timer = window.setTimeout(() => { nonverbalReady.value = true }, remaining)
  onCleanup(() => window.clearTimeout(timer))
}, { immediate: true })

function feedbackLink(nonverbal: boolean) {
  if (inHistory.value) {
    return { name: 'history-round', params: route.params, query: { ...route.query, feedback: nonverbal ? 'nonverbal' : undefined } }
  }
  return { name: nonverbal ? 'practice-nonverbal' : 'practice-result' }
}

function continuePractice() {
  if (!practice.prepareFollowup()) return
  followupDialog.value = false
  void router.push({ name: 'practice-followup' })
}

function retryAnswer() {
  if (practice.prepareRetry()) void router.push({ name: 'practice-retry' })
}

function finish() {
  if (!practice.sessionFinished) {
    const savedId = history.save(practice.rounds, practice.totalSeconds, practice.practiceRole)
    saveError.value = !savedId
    if (!savedId || !practice.finishSession(savedId)) return
  }
  void router.push({ name: 'practice-complete' })
}
</script>

<template>
  <ServerRoundReport v-if="inHistory && !isPreview && route.query.source !== 'preview'" :nonverbal="nonverbal" />
  <div v-else-if="result" class="page">
    <div class="page-heading">
      <h1>{{ heading }}</h1>
      <p>{{ result.kind === 'retry' ? '다시 답변' : result.number === 1 ? '기본 질문' : '꼬리질문' }}
        · 연습 시간 {{ formatTime(result.durationSeconds) }}</p>
    </div>
    <p class="preview-note report-notice"><strong>예시 데이터</strong> · 미리 준비한 답변과 피드백을 보여 드려요.</p>
    <div class="report-stack">
      <nav class="feedback-nav" aria-label="피드백 화면">
        <AppButton :to="feedbackLink(false)" :variant="nonverbal ? 'secondary' : 'primary'">언어 피드백</AppButton>
        <AppButton :to="feedbackLink(true)" :variant="nonverbal ? 'primary' : 'secondary'">비언어 피드백</AppButton>
      </nav>
      <div class="review-layout">
        <div class="review-content">
          <template v-if="!nonverbal">
            <section class="panel report-feedback">
              <h2>잘한 점</h2>
              <p>{{ result.language.strength }}</p>
            </section>
            <section class="panel report-feedback">
              <h2>다음 답변에서 보완할 점</h2>
              <p>{{ result.language.coaching }}</p>
            </section>
            <section class="panel report-feedback">
              <h2>답변 전문 <span class="muted">· 예시</span></h2>
              <p class="answer-transcript">{{ result.language.transcript }}</p>
            </section>
            <section v-if="!inHistory && practice.nextFollowup" class="panel panel--tint report-feedback">
              <h2>예시 꼬리질문</h2>
              <p><strong>{{ practice.nextFollowup.question }}</strong></p>
              <p class="muted">{{ practice.nextFollowup.reason }}</p>
            </section>
          </template>
          <section v-else class="panel report-feedback" aria-live="polite">
            <template v-if="result.scenario === 'partial'">
              <h2>비언어 피드백을 확인할 수 없어요</h2>
              <p class="muted">관측 정보가 부족한 상황의 예시입니다. 언어 피드백은 확인할 수 있어요.</p>
            </template>
            <template v-else-if="nonverbalReady">
              <h2>고개 방향 살펴보기</h2>
              <p>{{ result.nonverbal.observation }} {{ result.nonverbal.coaching }}</p>
              <p class="muted">{{ result.nonverbal.note }} 이번 연습 영상은 저장되지 않았어요.</p>
            </template>
            <template v-else>
              <h2>비언어 피드백 준비 중</h2>
              <p class="muted">예시 결과가 준비되면 이 화면에 표시돼요. 기다리는 동안 언어 피드백을 볼 수 있어요.</p>
            </template>
          </section>
        </div>
        <aside class="review-media" aria-label="질문과 답변 영상">
          <section class="report-evidence">
            <h2>이번 연습의 질문</h2>
            <p class="report-question">{{ result.question }}</p>
            <template v-if="preparedQuestion">
              <p class="muted">준비한 질문 · {{ preparedTypeLabel }}</p>
              <p v-if="preparedQuestion.requirement" class="muted">확인하는 요건: {{ preparedQuestion.requirement }}</p>
              <p v-if="preparedQuestion.evidence" class="muted">공고 근거: “{{ preparedQuestion.evidence }}”</p>
            </template>
          </section>

          <InterviewPlayback :key="result.number" :src="inHistory ? undefined : practice.recordingUrl"
            :seconds="result.durationSeconds" :expired="result.scenario === 'expired'" />

        </aside>
      </div>

      <div v-if="inHistory" class="actions report-actions">
        <AppButton :to="{ name: 'history-session', params: { sessionId: route.params.sessionId }, query: { ...route.query, feedback: undefined } }" variant="secondary">면접 기록 상세로</AppButton>
      </div>
      <div v-else class="actions report-actions">
        <AppButton v-if="practice.nextFollowup" @click="followupDialog = true">꼬리질문으로 연습하기</AppButton>
        <AppButton v-if="practice.canRetry" variant="secondary" @click="retryAnswer">같은 질문 다시 답하기</AppButton>
        <AppButton :variant="practice.nextFollowup ? 'secondary' : 'primary'" @click="finish">
          {{ practice.sessionFinished ? '완료 화면으로' : '면접 마무리' }}
        </AppButton>
      </div>
      <p v-if="!inHistory && saveError" class="form-error" role="alert">면접 기록을 저장하지 못했어요. 브라우저 저장소를 확인한 뒤 다시 시도해 주세요.</p>
    </div>

    <AppDialog v-if="!inHistory" v-model="followupDialog" title="한 번 더 깊이 답해 볼까요?">
      <p><strong>{{ practice.nextFollowup?.question }}</strong></p>
      <p>{{ practice.nextFollowup?.reason }}</p>
      <template #actions>
        <AppButton variant="secondary" @click="followupDialog = false">나중에</AppButton>
        <AppButton :disabled="practice.pendingFollowup" @click="continuePractice">이어서 답하기</AppButton>
      </template>
    </AppDialog>
  </div>
  <div v-else-if="inHistory" class="page">
    <div class="page-heading"><h1>이 질문의 기록을 찾을 수 없어요</h1></div>
    <AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록으로</AppButton>
  </div>
</template>
