<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from './AppButton.vue'
import AnswerTranscript from './AnswerTranscript.vue'
import AppDialog from './AppDialog.vue'
import BehaviorScenePreview from './BehaviorScenePreview.vue'
import LanguageImprovementCard from './LanguageImprovementCard.vue'
import ReportChat from './ReportChat.vue'
import { openPlayback, sessionApi, type FollowupStatus, type NewRoundInput, type PreviousAnswerComparison, type RoundStatus, type ReportItem, type ServerReport, type SpeechMetrics, type TranscriptSpan } from '../features/interview/sessionApi'
import { behaviorSceneOf, citedSpanIds, prioritized, replayStartSeconds, transcriptEvidenceOf } from '../features/report/languageEvidence'

const props = defineProps<{ nonverbal?: boolean }>()
const route = useRoute()
const router = useRouter()
const question = ref('')
const report = ref<ServerReport>()
const status = ref<RoundStatus>()
const transcriptSpans = ref<TranscriptSpan[]>([])
const speechMetrics = ref<SpeechMetrics | null>(null)
const previousAnswer = ref<PreviousAnswerComparison | null>(null)
const speechNumber = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
const differenceNumber = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1, signDisplay: 'exceptZero' })
const answerDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium' })
const comparisonRows = computed(() => {
  const current = speechMetrics.value
  const previous = previousAnswer.value?.speech_metrics
  if (!current || !previous) return []
  return [
    { label: '발화 시간', previous: previous.speaking_ms / 1000, current: current.speaking_ms / 1000, unit: '초' },
    { label: '말 속도', previous: previous.syllables_per_min, current: current.syllables_per_min, unit: '음절/분' },
    { label: '군말', previous: previous.filler_count, current: current.filler_count, unit: '회' },
    { label: '3초 이상 침묵', previous: previous.long_silence_count, current: current.long_silence_count, unit: '회' },
  ]
})
const waiting = ref(true)
const error = ref('')
const refresh = ref(0)
const replay = ref<{ url: string; expires_at: string }>()
const replayError = ref('')
const openingReplay = ref(false)
const showFullReplay = ref(false)
const activeScene = ref('')
const mediaId = computed(() => status.value?.original_media_id ?? (typeof route.query.media === 'string' ? route.query.media : ''))
const followupStatus = ref<FollowupStatus>()
const followupOpen = ref(false)
const actionError = ref('')
const committing = ref(false)
const activeSession = ref(false)
let idempotentAction: { fingerprint: string; key: string } | undefined
const mockReport = computed(() => report.value?.versions?.model === 'mock-local')
const nonverbalItems = computed(() => report.value?.items.filter(item =>
  item.category === 'NONVERBAL' || item.category === 'QUALITY') ?? [])
// 언어 고칠 점은 서버 순서가 우선순위다. 첫 카드를 「가장 먼저 고칠 점」으로 앞에 둔다.
const verbalItems = computed(() => report.value?.items.filter(item => item.category === 'VERBAL') ?? [])
const improvements = computed(() => prioritized(verbalItems.value))
const citedSpans = computed(() => citedSpanIds(verbalItems.value))
const answerTranscript = ref<InstanceType<typeof AnswerTranscript>>()
const mediaPanel = ref<HTMLElement>()
const fullPlayer = ref<HTMLVideoElement>()
let pendingSeekMs: number | undefined

function improvementProps(card: ReportItem) {
  return {
    observation: card.observation,
    explanation: card.explanation,
    suggestion: card.suggestion,
    evidence: transcriptEvidenceOf(card),
    // 저장된 원본(만료·삭제 전)이 있을 때만 영상으로 다시 본다. 없으면 시각과 인용만 보인다.
    replay: mediaId.value ? 'enabled' as const : 'hidden' as const,
    canLocate: transcriptSpans.value.length > 0,
  }
}
const hasScenes = computed(() => nonverbalItems.value.some(card => card.evidence?.length))
// 말하기 지표 비교는 언어 탭(이전 답변 비교)에 있으므로 비언어 탭에는 비언어 지표만 보인다.
const speechMetricKeys = ['SPEECH_RATE', 'FILLER_RATE', 'LONG_SILENCE']
const nonverbalComparisons = computed(() => (report.value?.metric_comparisons ?? [])
  .filter(row => !speechMetricKeys.includes(row.metric_key)))
const comparisonResult: Record<string, string> = {
  PENDING_CRITERIA: '판정 기준 검증 전', NOT_COMPARABLE: '비교할 수 없음', SIMILAR: '비슷함', IMPROVED: '목표 방향으로 변화',
  NEEDS_PRACTICE: '목표 반대 방향으로 변화',
}
function metricValue(value: number | null, unit: string) {
  if (value === null) return '측정 못 함'
  return unit === 'RATIO' ? `${speechNumber.format(value * 100)}%` : `${speechNumber.format(value)}회/분`
}
const nonverbalUnavailable = computed(() => ['FAILED', 'SKIPPED'].includes(status.value?.stages.nonverbal ?? ''))
const failed = computed(() => status.value?.stages.language === 'FAILED' || status.value?.status === 'FAILED')
// 언어 분석이 실패해도 비언어 관측이 끝나면 서버가 비언어만의 READY 보고서를 게시한다.
const nonverbalPending = computed(() => !['SUCCEEDED', 'FAILED', 'SKIPPED'].includes(status.value?.stages.nonverbal ?? ''))
const cancelled = computed(() => status.value?.status === 'CANCELLED')
const waitingTooLong = computed(() => (status.value?.elapsed_since_finish_ms ?? 0) >= 120_000)
const backLink = computed(() => ({ name: 'history-session', params: { sessionId: route.params.sessionId }, query: route.query }))

watch(report, current => {
  if (!current || !status.value) return
  const prefix = `interview:${status.value.round_id}`
  const uploadStarted = `${prefix}:upload-started`
  const start = performance.getEntriesByName(uploadStarted, 'mark').length ? uploadStarted : `${prefix}:ended`
  const measure = `${prefix}:${current.status.toLowerCase()}-visible`
  if (performance.getEntriesByName(start, 'mark').length && !performance.getEntriesByName(measure, 'measure').length) {
    performance.measure(measure, start)
  }
}, { flush: 'post' })

function feedbackLink(nonverbal: boolean) {
  return { name: 'history-round', params: route.params, query: { ...route.query, feedback: nonverbal ? 'nonverbal' : undefined } }
}

function discardReplay() {
  if (replay.value?.url.startsWith('blob:')) URL.revokeObjectURL(replay.value.url)
  replay.value = undefined
}

watch(mediaId, () => {
  discardReplay()
  replayError.value = ''
  showFullReplay.value = false
  activeScene.value = ''
})
onUnmounted(() => {
  openingReplay.value = false
  discardReplay()
})

watch(() => [props.nonverbal, mediaId.value, hasScenes.value], () => {
  if (props.nonverbal && hasScenes.value && !replay.value) void loadReplay()
}, { immediate: true })

async function openReplay() {
  showFullReplay.value = true
  await loadReplay()
}

/** 근거 발화의 「이 부분 다시 보기」: 저장된 답변 영상을 열어 그 발화 직전부터 재생한다. */
async function replayEvidence(startMs: number) {
  pendingSeekMs = startMs
  showFullReplay.value = true
  const smooth = !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  mediaPanel.value?.scrollIntoView({ block: 'nearest', behavior: smooth ? 'smooth' : 'auto' })
  if (!replay.value) await loadReplay()
  await nextTick()
  const video = fullPlayer.value
  if (!video) return
  video.focus({ preventScroll: true })
  if (video.readyState >= HTMLMediaElement.HAVE_METADATA) applyPendingSeek()
}

function applyPendingSeek() {
  const video = fullPlayer.value
  if (!video || pendingSeekMs === undefined) return
  const end = Number.isFinite(video.duration) ? Math.max(0, video.duration - .05) : Infinity
  video.currentTime = Math.min(replayStartSeconds(pendingSeekMs), end)
  pendingSeekMs = undefined
  // 브라우저가 자동 재생을 막으면 위치만 옮겨 두고 사용자가 재생 버튼으로 이어 본다.
  void video.play().catch(() => undefined)
}

async function loadReplay() {
  const id = mediaId.value
  if (!id || openingReplay.value) return
  openingReplay.value = true
  replayError.value = ''
  try {
    const source = await sessionApi.playback(id)
    const url = await openPlayback(source.url)
    if (openingReplay.value && mediaId.value === id) {
      discardReplay()
      replay.value = { ...source, url }
    } else if (url.startsWith('blob:')) {
      URL.revokeObjectURL(url)
    }
  } catch (failure) {
    if (mediaId.value === id) replayError.value = failure instanceof Error ? failure.message : '영상 재생을 준비하지 못했어요.'
  } finally {
    openingReplay.value = false
  }
}

async function nextAnswer(kind: 'FOLLOWUP' | 'RETRY') {
  const id = status.value?.round_id
  const source = followupStatus.value?.source_report_id
  const session = String(route.params.sessionId)
  if (!id || committing.value || (kind === 'FOLLOWUP' && !source)) return
  const input: NewRoundInput = kind === 'FOLLOWUP'
    ? { kind, parent_round_id: id, expected_report_id: source! } : { kind, retry_of_round_id: id }
  const fingerprint = JSON.stringify(input)
  if (idempotentAction?.fingerprint !== fingerprint) idempotentAction = { fingerprint, key: crypto.randomUUID() }
  committing.value = true
  actionError.value = ''
  try {
    const saved = await sessionApi.addRound(session, input, idempotentAction.key)
    followupOpen.value = false
    await router.push({ name: 'practice-setup', query: { session, round: saved.id } })
  } catch (error) {
    followupOpen.value = false
    actionError.value = error instanceof Error ? error.message : '다음 답변을 준비하지 못했어요.'
  } finally {
    committing.value = false
  }
}

async function finishSession() {
  const session = String(route.params.sessionId)
  if (committing.value) return
  committing.value = true
  actionError.value = ''
  try {
    await sessionApi.complete(session)
    await router.push({ name: 'history-session', params: { sessionId: session }, query: { completed: '1' } })
  } catch (error) {
    actionError.value = error instanceof Error ? error.message : '면접을 마치지 못했어요.'
  } finally {
    committing.value = false
  }
}

watch(() => [route.params.sessionId, route.params.roundNumber, refresh.value], async (_, __, onCleanup) => {
  let active = true
  let timer: number | undefined
  onCleanup(() => {
    active = false
    window.clearTimeout(timer)
  })
  waiting.value = true
  error.value = ''
  report.value = undefined
  status.value = undefined
  question.value = ''
  transcriptSpans.value = []
  speechMetrics.value = null
  previousAnswer.value = null
  followupStatus.value = undefined
  activeSession.value = false
  actionError.value = ''
  try {
    const session = await sessionApi.detail(String(route.params.sessionId))
    if (!active) return
    activeSession.value = session.status === 'ACTIVE'
    const round = session.rounds.find(item => String(item.sequence_no) === route.params.roundNumber)
    if (!round) throw new Error('Missing round')
    const roundId = round.id
    let comparisonRefetched = false
    question.value = round.question_text
    async function update() {
      try {
        const snapshot = await sessionApi.roundStatus(roundId)
        if (!active) return
        status.value = snapshot
        waiting.value = false
        if (snapshot.report_id) {
          if (report.value?.report_id !== snapshot.report_id) {
            const result = await sessionApi.report(roundId)
            if (!active) return
            report.value = result
            if (activeSession.value) {
              const followup = await sessionApi.followup(roundId).catch(() => undefined)
              if (active) followupStatus.value = followup
            }
            try {
              const answer = await sessionApi.transcript(roundId)
              if (active) {
                transcriptSpans.value = answer.spans
                speechMetrics.value = answer.speech_metrics ?? null
                previousAnswer.value = answer.previous_answer_comparison ?? null
              }
            } catch {
              if (active) {
                transcriptSpans.value = []
                speechMetrics.value = null
                previousAnswer.value = null
              }
            }
          }
          // 지표 비교는 READY 뒤에 ai-worker 가 붙인다. 아직 없으면 한 번만 다시 받는다.
          if (snapshot.status === 'READY' && !mockReport.value && !comparisonRefetched
            && !report.value?.metric_comparisons?.length) {
            comparisonRefetched = true
            timer = window.setTimeout(async () => {
              const again = await sessionApi.report(roundId).catch(() => undefined)
              if (active && again?.report_id === report.value?.report_id) report.value = again
            }, 5000)
            return
          }
          if (snapshot.status === 'READY' || mockReport.value || nonverbalUnavailable.value) return
        }
        if (active && (!failed.value || nonverbalPending.value) && !cancelled.value && !['CREATED', 'RECORDING'].includes(snapshot.status)
          && snapshot.elapsed_since_finish_ms < 300_000) {
          timer = window.setTimeout(() => { void update() }, route.query.media ? 500 : 3000)
        }
      } catch {
        if (!active) return
        waiting.value = false
        error.value = '분석 상태를 불러오지 못했어요.'
      }
    }
    await update()
  } catch {
    if (!active) return
    waiting.value = false
    error.value = '면접 결과를 찾을 수 없어요.'
  }
}, { immediate: true })
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>{{ props.nonverbal ? '비언어 피드백' : '언어 피드백' }}</h1><p>{{ question }}</p></div>
    <div class="report-stack">
      <nav class="feedback-nav" aria-label="피드백 화면">
        <AppButton :to="feedbackLink(false)" :variant="props.nonverbal ? 'secondary' : 'primary'">언어 피드백</AppButton>
        <AppButton :to="feedbackLink(true)" :variant="props.nonverbal ? 'primary' : 'secondary'">비언어 피드백</AppButton>
      </nav>
      <div class="review-layout">
        <div class="review-content">
          <section v-if="error" class="panel" role="alert">
            <p>{{ error }}</p><AppButton variant="secondary" @click="refresh++">다시 불러오기</AppButton>
          </section>
          <section v-else-if="waiting || !report" class="panel" aria-live="polite">
            <h2 v-if="failed">언어 분석을 완료하지 못했어요</h2>
            <h2 v-else-if="cancelled">취소된 답변이에요</h2>
            <h2 v-else-if="status?.status === 'CREATED' || status?.status === 'RECORDING'">답변이 아직 끝나지 않았어요</h2>
            <template v-else>
              <h2>{{ waiting ? '분석 상태를 불러오는 중' : '피드백 준비 중' }}</h2>
              <p v-if="waitingTooLong">분석에 시간이 더 걸리고 있어요. 면접 기록에서 다시 확인할 수 있어요.</p>
              <p v-else-if="status?.status === 'FINALIZING'">답변 종료가 저장됐어요. 분석 결과가 도착하면 여기에 표시돼요.</p>
              <AppButton v-if="waitingTooLong" variant="secondary" @click="refresh++">상태 새로고침</AppButton>
            </template>
          </section>
          <template v-else-if="!props.nonverbal">
            <p v-if="mockReport" class="preview-note">모의 분석 결과입니다. 실제 답변을 전사하거나 평가한 결과는 아니에요.</p>
            <section class="panel"><h2>종합 피드백</h2><p>{{ report.summary }}</p></section>
            <section v-if="improvements.lead" class="panel" aria-labelledby="lead-improvement-heading">
              <h2 id="lead-improvement-heading">가장 먼저 고칠 점</h2>
              <LanguageImprovementCard v-bind="improvementProps(improvements.lead)" lead
                @replay="replayEvidence" @locate="answerTranscript?.reveal($event)" />
            </section>
            <section v-if="improvements.rest.length" class="panel" aria-labelledby="more-improvements-heading">
              <h2 id="more-improvements-heading">더 고칠 점</h2>
              <div class="improvement-list">
                <LanguageImprovementCard v-for="card in improvements.rest" :key="card.id" v-bind="improvementProps(card)"
                  @replay="replayEvidence" @locate="answerTranscript?.reveal($event)" />
              </div>
            </section>
            <section v-if="report.strengths.length" class="panel">
              <h2>잘한 점</h2><ul><li v-for="(strength, index) in report.strengths" :key="index">{{ strength }}</li></ul>
            </section>
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="speech-metrics-heading">
              <h2 id="speech-metrics-heading">말하기 지표</h2>
              <dl class="speech-metrics">
                <div><dt>발화 시간</dt><dd>{{ speechNumber.format(speechMetrics.speaking_ms / 1000) }}초</dd></div>
                <div><dt>말 속도</dt><dd>{{ speechNumber.format(speechMetrics.syllables_per_min) }}음절/분</dd></div>
                <div><dt>군말</dt><dd>{{ speechMetrics.filler_count }}회</dd></div>
                <div><dt>3초 이상 침묵</dt><dd>{{ speechMetrics.long_silence_count }}회</dd></div>
              </dl>
              <p class="muted">전사에서 인식한 발화 구간 기준이며, 침묵은 발화 사이에서 셉니다.</p>
            </section>
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="previous-answer-heading">
              <h2 id="previous-answer-heading">이전 답변 비교</h2>
              <template v-if="previousAnswer && comparisonRows.length">
                <p>같은 질문에 답한 {{ answerDate.format(new Date(previousAnswer.ended_at)) }} 기록과 비교했어요.</p>
                <div class="comparison-table">
                  <table>
                    <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">차이</th></tr></thead>
                    <tbody>
                      <tr v-for="row in comparisonRows" :key="row.label">
                        <th scope="row">{{ row.label }}</th>
                        <td>{{ speechNumber.format(row.previous) }}{{ row.unit }}</td>
                        <td>{{ speechNumber.format(row.current) }}{{ row.unit }}</td>
                        <td>{{ differenceNumber.format(row.current - row.previous) }}{{ row.unit }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
                <AppButton variant="secondary" :to="{ name: 'history-round', params: { sessionId: previousAnswer.session_id, roundNumber: previousAnswer.sequence_no } }">
                  이전 보고서 열기
                </AppButton>
              </template>
              <p v-else class="muted">비교할 수 있는 같은 질문의 이전 기록이 아직 없어요.</p>
            </section>
            <section v-if="transcriptSpans.length" class="panel" aria-labelledby="answer-transcript-heading">
              <h2 id="answer-transcript-heading">답변 전문</h2>
              <AnswerTranscript ref="answerTranscript" :spans="transcriptSpans" :cited="citedSpans" />
            </section>
          </template>
          <section v-else class="panel">
            <h2>비언어 피드백</h2>
            <p v-if="mockReport">모의 면접에서는 언어 피드백과 답변 영상을 확인할 수 있어요. 비언어 관측은 제공되지 않아요.</p>
            <template v-else-if="nonverbalItems.length">
              <div v-for="card in nonverbalItems" :key="card.id" class="nonverbal-card">
                <p><strong>{{ card.observation }}</strong></p><p>{{ card.explanation }}</p><p>{{ card.suggestion }}</p>
                <BehaviorScenePreview v-if="behaviorSceneOf(card) && replay" :key="replay.url" :scene="behaviorSceneOf(card)!"
                  :url="replay.url" :active="activeScene === card.id" @play="activeScene = card.id" />
              </div>
            </template>
            <template v-else-if="nonverbalUnavailable || report.status === 'READY'">
              <p>표시할 수 있는 비언어 피드백이 없어요.</p>
              <p class="muted">얼굴이 화면에 충분히 보이지 않았거나 관찰할 수 있는 시간이 짧으면 비언어 피드백을 만들지 않아요.
                다음 답변에서는 얼굴과 어깨가 화면 가운데에 밝게 보이도록 촬영해 보세요.</p>
            </template>
            <template v-else>
              <p role="status">{{ waitingTooLong ? '비언어 분석에 시간이 더 걸리고 있어요. 면접 기록에서 다시 확인할 수 있어요.' : '비언어 피드백을 준비하고 있어요.' }}</p>
              <AppButton v-if="waitingTooLong" variant="secondary" @click="refresh++">상태 새로고침</AppButton>
            </template>
          </section>
          <section v-if="report && props.nonverbal && nonverbalComparisons.length" class="panel"
            aria-labelledby="nonverbal-comparison-heading">
            <h2 id="nonverbal-comparison-heading">같은 질문의 이전 답변과 비교</h2>
            <div class="comparison-table">
              <table>
                <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">판정</th></tr></thead>
                <tbody>
                  <tr v-for="row in nonverbalComparisons" :key="row.metric_key">
                    <th scope="row">{{ row.label }}</th>
                    <td>{{ metricValue(row.baseline_value, row.unit) }}</td>
                    <td>{{ metricValue(row.value, row.unit) }}</td>
                    <td>{{ comparisonResult[row.result] ?? row.result }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p class="muted">얼굴·손이 보인 시간 1분당 횟수예요. 판정 기준을 검증하기 전이라 좋아졌는지는 판단하지 않아요.</p>
          </section>
          <ReportChat v-if="report && !props.nonverbal" :key="report.report_id" :report-id="report.report_id" />
        </div>
        <aside v-if="mediaId" class="review-media" aria-label="답변 영상">
          <section v-if="mediaId" ref="mediaPanel" class="panel report-feedback">
            <h2>저장된 답변 영상</h2>
            <video v-if="showFullReplay && replay" ref="fullPlayer" :key="replay.url" :src="replay.url" class="report-video" controls playsinline
              preload="metadata" referrerpolicy="no-referrer" @loadedmetadata="applyPendingSeek" @error="replayError = '영상을 재생하지 못했어요. 재생 주소를 다시 받을 수 있어요.'" />
            <AppButton variant="secondary" :disabled="openingReplay" @click="openReplay">
              {{ showFullReplay && replay ? '재생 주소 갱신' : '영상 재생 열기' }}
            </AppButton>
            <p v-if="replayError" class="form-error" role="alert">{{ replayError }}</p>
          </section>
        </aside>
      </div>
      <div class="actions report-actions">
        <AppButton v-if="activeSession && followupStatus?.eligible && report && !props.nonverbal" :disabled="committing"
          @click="followupOpen = true">꼬리질문 확인</AppButton>
        <AppButton v-if="activeSession && (report || failed)" :disabled="committing" variant="secondary"
          @click="nextAnswer('RETRY')">다시 답변</AppButton>
        <AppButton v-if="activeSession && (report || failed)" :disabled="committing" @click="finishSession">면접 마치기</AppButton>
        <AppButton :to="backLink" variant="secondary">면접 기록 상세로</AppButton>
      </div>
      <p v-if="actionError" class="form-error" role="alert">{{ actionError }}</p>
      <AppDialog v-model="followupOpen" title="꼬리질문">
        <p>{{ followupStatus?.question_preview }}</p>
        <template #actions>
          <AppButton variant="secondary" @click="followupOpen = false">취소</AppButton>
          <AppButton :disabled="committing" @click="nextAnswer('FOLLOWUP')">답변 준비</AppButton>
        </template>
      </AppDialog>
    </div>
  </div>
</template>
<style scoped>
.improvement-list { display: grid; gap: 24px; }
.improvement-list > * + * { padding-top: 24px; border-top: 1px solid var(--border); }

.nonverbal-card + .nonverbal-card {
  margin-top: 1.25rem;
  padding-top: 1.25rem;
  border-top: 1px solid #dce5e1;
}

.speech-metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(125px, 1fr));
  gap: 1rem;
  margin: 1rem 0;
}

.speech-metrics dd {
  margin: .35rem 0 0;
  font-size: 1.25rem;
  font-weight: 700;
}

.comparison-table {
  overflow-x: auto;
  margin: 1rem 0;
}

.comparison-table table {
  width: 100%;
  border-collapse: collapse;
}

.comparison-table :is(th, td) {
  padding: .5rem;
  text-align: left;
  white-space: nowrap;
}

/* 근거 발화의 「이 부분 다시 보기」가 읽던 위치를 떠나지 않도록 넓은 화면에서는 영상을 옆에 붙여 둔다(샘플 보고서와 같음). */
@media (min-width: 791px) {
  .review-media { position: sticky; top: 24px; }
}
</style>
