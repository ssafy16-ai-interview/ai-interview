<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AnalysisProgress from './AnalysisProgress.vue'
import AppButton from './AppButton.vue'
import AnswerTranscript from './AnswerTranscript.vue'
import AppDialog from './AppDialog.vue'
import BehaviorScenePreview from './BehaviorScenePreview.vue'
import LanguageImprovementCard from './LanguageImprovementCard.vue'
import NonverbalBars from './NonverbalBars.vue'
import OverallScoreGauge from './OverallScoreGauge.vue'
import ReportChat from './ReportChat.vue'
import { STATUS_POLL_LIMIT_MS } from '../features/interview/analysisProgress'
import { describeChange, formatChangeDifference, formatChangeValue, nonverbalChangeRow, secondsOf, type ChangeRow } from '../features/interview/changeSummary'
import { openPlayback, sessionApi, type FollowupStatus, type NewRoundInput, type PreparedQuestionInfo, type PreviousAnswerComparison, type RoundStatus, type ReportItem, type ServerReport, type SpeechMetrics, type TranscriptSpan } from '../features/interview/sessionApi'
import { QUESTION_TYPES } from '../features/interview/postingAnalysis'
import { behaviorSceneOf, citedSpanIds, replayStartSeconds, transcriptEvidenceOf } from '../features/report/languageEvidence'
import { nonverbalBarsOf } from '../features/report/nonverbalBars'
import { comparablePreviousScore, nonverbalNote, overallScoreOf } from '../features/report/overallScore'

const props = defineProps<{ nonverbal?: boolean }>()
const route = useRoute()
const router = useRouter()
const question = ref('')
const preparedQuestion = ref<PreparedQuestionInfo | null>(null)
const preparedTypeLabel = computed(() => QUESTION_TYPES.find(item => item.code === preparedQuestion.value?.type)?.label ?? '')
const report = ref<ServerReport>()
const status = ref<RoundStatus>()
const transcriptSpans = ref<TranscriptSpan[]>([])
const speechMetrics = ref<SpeechMetrics | null>(null)
const previousAnswer = ref<PreviousAnswerComparison | null>(null)
// 전사(말하기 지표) 응답을 받은 뒤에만 종합 점수를 그린다. 먼저 그리면 전달력이 빠진 점수가 잠깐 보인다.
const transcriptSettled = ref(false)
const speechNumber = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
const answerDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium' })
const comparisonRows = computed((): ChangeRow[] => {
  const current = speechMetrics.value
  const previous = previousAnswer.value?.speech_metrics
  if (!current || !previous) return []
  return [
    { label: '발화 시간', previous: secondsOf(previous.speaking_ms), current: secondsOf(current.speaking_ms), unit: '초', kind: 'duration' },
    { label: '말 속도', previous: previous.syllables_per_min, current: current.syllables_per_min, unit: '음절/분', kind: 'speed' },
    { label: '군말', previous: previous.filler_count, current: current.filler_count, unit: '회', kind: 'count' },
    { label: '3초 이상 침묵', previous: previous.long_silence_count, current: current.long_silence_count, unit: '회', kind: 'count' },
  ]
})
// 언어 탭은 지난(완료된) 면접에서 같은 질문에 처음 답한 기록과 비교한다(ReportMapper.previousAnswer).
const speechChange = computed(() => describeChange(comparisonRows.value, { against: '지난 면접 답변' }))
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
// 언어 고칠 점은 저장 순서(priority) 그대로 보인다. 프롬프트가 중요도 내림차순을 보장하지 않아 순위를 붙이지 않는다.
const verbalItems = computed(() => report.value?.items.filter(item => item.category === 'VERBAL') ?? [])
const citedSpans = computed(() => citedSpanIds(verbalItems.value))
// 종합 점수(C-47): 서버가 검증해 저장한 항목별 판정 + 전사 말하기 지표. 판정이 없는 옛 보고서는 숨긴다.
const overallScore = computed(() => mockReport.value || !transcriptSettled.value ? null
  : overallScoreOf(report.value?.rubric_verdicts, speechMetrics.value))
const previousOverallScore = computed(() =>
  comparablePreviousScore(report.value?.versions?.rubric, overallScore.value, previousAnswer.value))
const overallNonverbalNote = computed(() => nonverbalNote(report.value?.items ?? []))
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
// 판정 기준이 검증되지 않아(result 는 PENDING_CRITERIA) 판정 대신 보이는 두 값의 차이만 보여 준다.
// 비언어 탭은 같은 질문에 바로 전에 답한 기록(같은 면접의 다시 답변 포함)과 비교한다(ReportComparisonJob.previousReport).
// 한 줄 요약은 두지 않는다: 최소 관측 시간이 정해지지 않아 몇 초 관측한 분당 횟수도 단정하게 된다(DECISIONS).
const nonverbalChangeRows = computed(() => nonverbalComparisons.value.map(nonverbalChangeRow))
const nonverbalRulesChanged = computed(() => nonverbalComparisons.value.some(row => row.definition_changed))
// 행동 횟수 막대(C-52): 점수 없이 이번 답변의 분당 횟수, 직전 답변 값은 표식으로만.
const nonverbalBars = computed(() => mockReport.value ? null
  : nonverbalBarsOf(report.value?.metrics, nonverbalComparisons.value))
const nonverbalSkipped = computed(() => nonverbalChangeRows.value.some(row => row.previous == null || row.current == null))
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
  pendingSeekMs = undefined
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
  // 직접 열거나 주소를 갱신할 때는 예전 근거 발화 위치로 건너뛰지 않는다.
  pendingSeekMs = undefined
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
  if (!video) {
    pendingSeekMs = undefined
    return
  }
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

function playerFailed() {
  pendingSeekMs = undefined
  replayError.value = '영상을 재생하지 못했어요. 「재생 주소 갱신」을 눌러 주세요.'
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
    pendingSeekMs = undefined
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
  preparedQuestion.value = null
  transcriptSpans.value = []
  speechMetrics.value = null
  previousAnswer.value = null
  transcriptSettled.value = false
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
    // 첫 질문이 AI가 공고로 만든 질문이면 유형과 근거를 서버에 함께 저장했다. 같은 질문(다시 답변)에도 보여 준다.
    const root = session.rounds.find(item => item.kind === 'ROOT')
    preparedQuestion.value = session.prepared_question && root?.question_text === round.question_text ? session.prepared_question : null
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
            if (active) transcriptSettled.value = true
          }
          // 지표 값·비교는 READY 뒤에 ai-worker 가 한 번에 붙인다. 둘 다 아직 없으면 한 번만 다시 받는다.
          if (snapshot.status === 'READY' && !mockReport.value && !comparisonRefetched
            && !report.value?.metrics?.length && !report.value?.metric_comparisons?.length) {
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
          && snapshot.elapsed_since_finish_ms < STATUS_POLL_LIMIT_MS) {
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
    <div class="page-heading">
      <h1>{{ props.nonverbal ? '비언어 피드백' : '언어 피드백' }}</h1><p>{{ question }}</p>
      <template v-if="preparedQuestion">
        <p class="muted">준비한 질문 · {{ preparedTypeLabel }}</p>
        <p v-if="preparedQuestion.requirement" class="muted">요건: {{ preparedQuestion.requirement }}</p>
        <p v-if="preparedQuestion.evidence" class="muted">공고 근거: “{{ preparedQuestion.evidence }}”</p>
      </template>
    </div>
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
            <template v-if="failed">
              <h2>언어 분석을 완료하지 못했어요</h2>
              <AnalysisProgress v-if="status && nonverbalPending" :status="status" :too-long="waitingTooLong"
                :video-available="!!status.original_media_id" @refresh="refresh++" />
            </template>
            <h2 v-else-if="cancelled">취소된 답변이에요</h2>
            <h2 v-else-if="status?.status === 'CREATED' || status?.status === 'RECORDING'">답변이 아직 끝나지 않았어요</h2>
            <AnalysisProgress v-else :status="status" :title="waiting ? '분석 상태를 불러오는 중' : '피드백을 준비하고 있어요'"
              :too-long="waitingTooLong" :video-available="!!status?.original_media_id" @refresh="refresh++" />
          </section>
          <template v-else-if="!props.nonverbal">
            <p v-if="mockReport" class="preview-note">모의 분석 결과예요. 실제 답변을 받아쓰거나 평가하지 않았어요.</p>
            <OverallScoreGauge v-if="overallScore" :result="overallScore" :previous="previousOverallScore"
              :nonverbal-note="overallNonverbalNote" :nonverbal-to="feedbackLink(true)" />
            <section v-if="verbalItems.length" class="panel" aria-labelledby="improvements-heading">
              <h2 id="improvements-heading">고칠 점</h2>
              <div class="improvement-list">
                <LanguageImprovementCard v-for="card in verbalItems" :key="card.id" v-bind="improvementProps(card)"
                  @replay="replayEvidence" @locate="answerTranscript?.reveal($event)" />
              </div>
            </section>
            <section class="panel"><h2>요약</h2><p>{{ report.summary }}</p></section>
            <section v-if="report.strengths.length" class="panel">
              <h2>잘한 점</h2><ul><li v-for="(strength, index) in report.strengths" :key="index">{{ strength }}</li></ul>
            </section>
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="speech-metrics-heading">
              <h2 id="speech-metrics-heading">말하기 지표</h2>
              <dl class="speech-metrics">
                <div><dt>발화 시간</dt><dd>{{ formatChangeValue(secondsOf(speechMetrics.speaking_ms), '초') }}</dd></div>
                <div><dt>말 속도</dt><dd>{{ formatChangeValue(speechMetrics.syllables_per_min, '음절/분') }}</dd></div>
                <div><dt>군말</dt><dd>{{ formatChangeValue(speechMetrics.filler_count, '회') }}</dd></div>
                <div><dt>3초 이상 침묵</dt><dd>{{ formatChangeValue(speechMetrics.long_silence_count, '회') }}</dd></div>
              </dl>
              <p class="muted">받아쓴 발화 기준 · 침묵은 발화 사이에서 세요.</p>
            </section>
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="previous-answer-heading">
              <h2 id="previous-answer-heading">이전 답변 비교</h2>
              <template v-if="previousAnswer && comparisonRows.length">
                <p v-if="speechChange" class="change-summary">{{ speechChange }}</p>
                <p>지난 면접({{ answerDate.format(new Date(previousAnswer.ended_at)) }})의 같은 질문 첫 답변과 비교했어요.</p>
                <div class="comparison-table">
                  <table>
                    <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">차이</th></tr></thead>
                    <tbody>
                      <tr v-for="row in comparisonRows" :key="row.label">
                        <th scope="row">{{ row.label }}</th>
                        <td>{{ formatChangeValue(row.previous, row.unit) }}</td>
                        <td>{{ formatChangeValue(row.current, row.unit) }}</td>
                        <td>{{ formatChangeDifference(row) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
                <AppButton variant="secondary" :to="{ name: 'history-round', params: { sessionId: previousAnswer.session_id, roundNumber: previousAnswer.sequence_no } }">
                  이전 보고서 열기
                </AppButton>
              </template>
              <p v-else class="muted">지난 면접에 같은 질문이 있으면 여기서 비교해요.</p>
            </section>
            <section v-if="transcriptSpans.length" class="panel" aria-labelledby="answer-transcript-heading">
              <h2 id="answer-transcript-heading">답변 전문</h2>
              <AnswerTranscript ref="answerTranscript" :spans="transcriptSpans" :cited="citedSpans" />
            </section>
          </template>
          <section v-else class="panel">
            <h2>비언어 피드백</h2>
            <NonverbalBars v-if="nonverbalBars" :bars="nonverbalBars" />
            <p v-if="mockReport">모의 면접에는 비언어 관측이 없어요.</p>
            <template v-else-if="nonverbalItems.length">
              <div v-for="card in nonverbalItems" :key="card.id" class="nonverbal-card">
                <p><strong>{{ card.observation }}</strong></p><p>{{ card.explanation }}</p><p>{{ card.suggestion }}</p>
                <BehaviorScenePreview v-if="behaviorSceneOf(card) && replay" :key="replay.url" :scene="behaviorSceneOf(card)!"
                  :url="replay.url" :active="activeScene === card.id" @play="activeScene = card.id" />
              </div>
            </template>
            <template v-else-if="nonverbalUnavailable || report.status === 'READY'">
              <p v-if="nonverbalBars" class="muted">따로 짚을 장면은 없어요.</p>
              <template v-else>
                <p>표시할 수 있는 비언어 피드백이 없어요.</p>
                <p class="muted">얼굴이 잘 안 보였거나 관측 시간이 짧으면 만들지 않아요. 얼굴과 어깨가 가운데에 밝게 보이게 찍어 보세요.</p>
              </template>
            </template>
            <AnalysisProgress v-else :status="status" :too-long="waitingTooLong" :language-link="feedbackLink(false)"
              @refresh="refresh++" />
          </section>
          <section v-if="report && props.nonverbal && nonverbalComparisons.length" class="panel"
            aria-labelledby="nonverbal-comparison-heading">
            <h2 id="nonverbal-comparison-heading">이전 답변 비교</h2>
            <p>같은 질문에 바로 전에 답한 기록(다시 답변 포함)과 비교했어요.</p>
            <div class="comparison-table">
              <table>
                <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">차이</th></tr></thead>
                <tbody>
                  <tr v-for="(row, index) in nonverbalComparisons" :key="row.metric_key">
                    <th scope="row">{{ row.label }}</th>
                    <td>{{ row.definition_changed ? '기준 바뀜' : metricValue(row.baseline_value, row.unit) }}</td>
                    <td>{{ metricValue(row.value, row.unit) }}</td>
                    <td>{{ formatChangeDifference(nonverbalChangeRows[index]) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="nonverbalSkipped" class="muted">한쪽이 측정 못 했거나 기준이 바뀐 지표는 비교하지 않아요.</p>
            <p v-if="nonverbalRulesChanged" class="muted">「기준 바뀜」은 더 짧은 동작까지 세도록 기준이 바뀌어 이번 수치만 보여요.</p>
            <p class="muted">횟수는 얼굴·손이 보인 1분당, 미소·미간은 얼굴이 보인 시간 중 비율이에요. 좋고 나쁨은 판단하지 않아요.</p>
          </section>
          <ReportChat v-if="report && !props.nonverbal" :key="report.report_id" :report-id="report.report_id" />
        </div>
        <aside v-if="mediaId" class="review-media" aria-label="답변 영상">
          <section v-if="mediaId" ref="mediaPanel" class="panel report-feedback">
            <h2>답변 영상</h2>
            <video v-if="showFullReplay && replay" ref="fullPlayer" :key="replay.url" :src="replay.url" class="report-video" controls playsinline
              preload="metadata" referrerpolicy="no-referrer" @loadedmetadata="applyPendingSeek" @error="playerFailed" />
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
        <AppButton :to="backLink" variant="secondary">면접 기록으로</AppButton>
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
.improvement-list { display: grid; gap: 16px; }

.behavior-bars + * { margin-top: 1.5rem; padding-top: 1.25rem; border-top: 1px solid #dce5e1; }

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

.change-summary {
  color: var(--ink);
  font-weight: 600;
}

.change-summary + p {
  margin-top: .35rem;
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
