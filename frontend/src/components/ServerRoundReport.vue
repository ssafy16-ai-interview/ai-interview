<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from './AppButton.vue'
import AppDialog from './AppDialog.vue'
import BehaviorScenePreview from './BehaviorScenePreview.vue'
import ReportChat from './ReportChat.vue'
import { openPlayback, sessionApi, type FollowupStatus, type NewRoundInput, type PreviousAnswerComparison, type RoundStatus, type ServerReport, type SpeechMetrics } from '../features/interview/sessionApi'
import { describeChange, formatChangeDifference, formatChangeValue, nonverbalChangeRow, secondsOf, type ChangeRow } from '../features/interview/changeSummary'

const props = defineProps<{ nonverbal?: boolean }>()
const route = useRoute()
const router = useRouter()
const question = ref('')
const report = ref<ServerReport>()
const status = ref<RoundStatus>()
const transcript = ref('')
const speechMetrics = ref<SpeechMetrics | null>(null)
const previousAnswer = ref<PreviousAnswerComparison | null>(null)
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
const hasScenes = computed(() => nonverbalItems.value.some(card => card.evidence?.length))
// 말하기 지표 비교는 언어 탭(이전 답변 비교)에 있으므로 비언어 탭에는 비언어 지표만 보인다.
const speechMetricKeys = ['SPEECH_RATE', 'FILLER_RATE', 'LONG_SILENCE']
const nonverbalComparisons = computed(() => (report.value?.metric_comparisons ?? [])
  .filter(row => !speechMetricKeys.includes(row.metric_key)))
// 판정 기준이 검증되지 않아(result 는 PENDING_CRITERIA) 판정 대신 보이는 두 값의 차이와 한 줄 요약만 보여 준다.
const nonverbalChangeRows = computed(() => nonverbalComparisons.value.map(nonverbalChangeRow))
// 비언어 탭은 같은 질문에 바로 전에 답한 기록(같은 면접의 다시 답변 포함)과 비교한다(ReportComparisonJob.previousReport).
const nonverbalChange = computed(() => describeChange(nonverbalChangeRows.value, { against: '바로 전 답변' }))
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
  transcript.value = ''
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
                transcript.value = answer.spans.map(span => span.text).join('\n')
                speechMetrics.value = answer.speech_metrics ?? null
                previousAnswer.value = answer.previous_answer_comparison ?? null
              }
            } catch {
              if (active) {
                transcript.value = ''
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
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="speech-metrics-heading">
              <h2 id="speech-metrics-heading">말하기 지표</h2>
              <dl class="speech-metrics">
                <div><dt>발화 시간</dt><dd>{{ formatChangeValue(secondsOf(speechMetrics.speaking_ms), '초') }}</dd></div>
                <div><dt>말 속도</dt><dd>{{ formatChangeValue(speechMetrics.syllables_per_min, '음절/분') }}</dd></div>
                <div><dt>군말</dt><dd>{{ formatChangeValue(speechMetrics.filler_count, '회') }}</dd></div>
                <div><dt>3초 이상 침묵</dt><dd>{{ formatChangeValue(speechMetrics.long_silence_count, '회') }}</dd></div>
              </dl>
              <p class="muted">전사에서 인식한 발화 구간 기준이며, 침묵은 발화 사이에서 셉니다.</p>
            </section>
            <section v-if="speechMetrics && !mockReport" class="panel" aria-labelledby="previous-answer-heading">
              <h2 id="previous-answer-heading">이전 답변 비교</h2>
              <template v-if="previousAnswer && comparisonRows.length">
                <p v-if="speechChange" class="change-summary">{{ speechChange }}</p>
                <p>지난 면접({{ answerDate.format(new Date(previousAnswer.ended_at)) }})에서 같은 질문에 처음 답한 기록과 비교했어요.</p>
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
              <p v-else class="muted">지난 면접에서 같은 질문에 처음 답한 기록이 있으면 여기서 말하기 지표를 비교해요.</p>
            </section>
            <section v-if="transcript" class="panel"><h2>답변 전문</h2><p class="answer-transcript">{{ transcript }}</p></section>
            <section v-if="report.strengths.length" class="panel">
              <h2>잘한 점</h2><ul><li v-for="(strength, index) in report.strengths" :key="index">{{ strength }}</li></ul>
            </section>
            <section v-for="card in report.items.filter(item => item.category === 'VERBAL')" :key="card.id" class="panel">
              <h2>{{ card.observation }}</h2><p>{{ card.explanation }}</p><p>{{ card.suggestion }}</p>
            </section>
          </template>
          <section v-else class="panel">
            <h2>비언어 피드백</h2>
            <p v-if="mockReport">모의 면접에서는 언어 피드백과 답변 영상을 확인할 수 있어요. 비언어 관측은 제공되지 않아요.</p>
            <template v-else-if="nonverbalItems.length">
              <div v-for="card in nonverbalItems" :key="card.id" class="nonverbal-card">
                <p><strong>{{ card.observation }}</strong></p><p>{{ card.explanation }}</p><p>{{ card.suggestion }}</p>
                <BehaviorScenePreview v-if="card.evidence?.[0] && replay" :key="replay.url" :scene="card.evidence[0]"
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
            <p v-if="nonverbalChange" class="change-summary">{{ nonverbalChange }}</p>
            <p>같은 질문에 바로 전에 답한 기록(다시 답변 포함)과 비교했어요.</p>
            <div class="comparison-table">
              <table>
                <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">차이</th></tr></thead>
                <tbody>
                  <tr v-for="(row, index) in nonverbalComparisons" :key="row.metric_key">
                    <th scope="row">{{ row.label }}</th>
                    <td>{{ metricValue(row.baseline_value, row.unit) }}</td>
                    <td>{{ metricValue(row.value, row.unit) }}</td>
                    <td>{{ formatChangeDifference(nonverbalChangeRows[index]) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="nonverbalSkipped" class="muted">한쪽에서 측정하지 못했거나 측정 기준이 바뀐 지표는 비교하지 않아요.</p>
            <p class="muted">횟수는 얼굴·손이 보인 시간 1분당, 미소·미간은 얼굴이 보인 시간 중 그 표정이 나온 비율이에요.
              좋아졌는지는 판단하지 않고 바뀐 수치만 보여 드려요.</p>
          </section>
          <ReportChat v-if="report && !props.nonverbal" :key="report.report_id" :report-id="report.report_id" />
        </div>
        <aside v-if="mediaId" class="review-media" aria-label="답변 영상">
          <section v-if="mediaId" class="panel report-feedback">
            <h2>저장된 답변 영상</h2>
            <video v-if="showFullReplay && replay" :key="replay.url" :src="replay.url" class="report-video" controls playsinline
              preload="metadata" referrerpolicy="no-referrer" @error="replayError = '영상을 재생하지 못했어요. 재생 주소를 다시 받을 수 있어요.'" />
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
</style>
