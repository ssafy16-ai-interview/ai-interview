<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import AnswerTranscript from '../components/AnswerTranscript.vue'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import LanguageImprovementCard from '../components/LanguageImprovementCard.vue'
import NonverbalBars from '../components/NonverbalBars.vue'
import OverallScoreGauge from '../components/OverallScoreGauge.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { describeChange, formatChangeDifference, formatChangeValue, secondsOf, type ChangeRow } from '../features/interview/changeSummary'
import { citedSpanIds } from '../features/report/languageEvidence'
import { nonverbalBarsOf } from '../features/report/nonverbalBars'
import { nonverbalNote } from '../features/report/overallScore'
import { clock, sampleReport as report, type SampleImprovement } from '../features/sample/sampleReport'

// 실제 보고서(ServerRoundReport.vue)와 같은 항목·순서로 그린다. 이 화면은 API를 부르지 않고,
// 모든 값은 합성 데이터와 그 데이터에서 계산한 값이다.
const auth = usePreviewAuth()
const route = useRoute()
const nonverbal = computed(() => route.query.feedback === 'nonverbal')
const start = computed(() => auth.user ? { name: 'practice-preparation' } : { name: 'signup' })
const answerDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium' })
const sourcesOpen = ref(false)
const followupOpen = ref(false)
const citedSpans = citedSpanIds(report.improvements)
const sampleNonverbalNote = nonverbalNote(report.nonverbal.map(card => ({ ...card, category: 'NONVERBAL', metric_key: card.id })))
const nonverbalBars = nonverbalBarsOf(report.nonverbalMetrics, report.nonverbalComparisons)
const answerTranscript = ref<InstanceType<typeof AnswerTranscript>>()

// 실제 보고서와 같은 카드. 샘플에는 영상이 없어 「이 부분 다시 보기」는 눌리지 않는다.
function improvementProps(card: SampleImprovement) {
  const { observation, explanation, suggestion, evidence } = card
  return { observation, explanation, suggestion, evidence, replay: 'disabled' as const, replayNote: '샘플에는 영상이 없어요' }
}

const comparisonRows: ChangeRow[] = [
  { label: '발화 시간', previous: secondsOf(report.previousSpeech.speaking_ms), current: secondsOf(report.speech.speaking_ms), unit: '초', kind: 'duration' },
  { label: '말 속도', previous: report.previousSpeech.syllables_per_min, current: report.speech.syllables_per_min, unit: '음절/분', kind: 'speed' },
  { label: '군말', previous: report.previousSpeech.filler_count, current: report.speech.filler_count, unit: '회', kind: 'count' },
  { label: '3초 이상 침묵', previous: report.previousSpeech.long_silence_count, current: report.speech.long_silence_count, unit: '회', kind: 'count' },
]
const speechChange = describeChange(comparisonRows, { against: '지난 면접 답변' })

function feedbackLink(toNonverbal: boolean) {
  return { name: 'sample-report', query: toNonverbal ? { feedback: 'nonverbal' } : {} }
}
</script>

<template>
  <div class="page sample-page">
    <div class="sample-banner" role="note">
      <p><strong>샘플 보고서 · 합성한 답변이에요</strong>
        실제 사람의 답변이 아니고 영상은 없어요.</p>
      <div class="actions">
        <AppButton :to="start">내 답변으로 해 보기</AppButton>
        <AppButton v-if="!auth.user" :to="{ name: 'login' }" variant="secondary">로그인</AppButton>
      </div>
    </div>

    <div class="page-heading"><h1>{{ nonverbal ? '비언어 피드백' : '언어 피드백' }}</h1><p>{{ report.question }}</p></div>
    <div class="report-stack">
      <nav class="feedback-nav" aria-label="피드백 화면">
        <AppButton :to="feedbackLink(false)" :variant="nonverbal ? 'secondary' : 'primary'">언어 피드백</AppButton>
        <AppButton :to="feedbackLink(true)" :variant="nonverbal ? 'primary' : 'secondary'">비언어 피드백</AppButton>
      </nav>
      <div class="review-layout">
        <div class="review-content">
          <template v-if="!nonverbal">
            <OverallScoreGauge v-if="report.overallScore" :result="report.overallScore" :previous="report.previousOverallScore"
              :nonverbal-note="sampleNonverbalNote" :nonverbal-to="feedbackLink(true)" />
            <section class="panel" aria-labelledby="improvements-heading">
              <h2 id="improvements-heading">고칠 점</h2>
              <div class="sample-improvement-list">
                <LanguageImprovementCard v-for="card in report.improvements" :key="card.id" v-bind="improvementProps(card)"
                  @locate="answerTranscript?.reveal($event)" />
              </div>
            </section>
            <section class="panel"><h2>요약</h2><p>{{ report.summary }}</p></section>
            <section class="panel">
              <h2>잘한 점</h2><ul><li v-for="strength in report.strengths" :key="strength">{{ strength }}</li></ul>
            </section>
            <section class="panel" aria-labelledby="speech-metrics-heading">
              <h2 id="speech-metrics-heading">말하기 지표</h2>
              <dl class="sample-metrics">
                <div><dt>발화 시간</dt><dd>{{ formatChangeValue(secondsOf(report.speech.speaking_ms), '초') }}</dd></div>
                <div><dt>말 속도</dt><dd>{{ formatChangeValue(report.speech.syllables_per_min, '음절/분') }}</dd></div>
                <div><dt>군말</dt><dd>{{ formatChangeValue(report.speech.filler_count, '회') }}</dd></div>
                <div><dt>3초 이상 침묵</dt><dd>{{ formatChangeValue(report.speech.long_silence_count, '회') }}</dd></div>
              </dl>
              <p class="muted">받아쓴 발화 기준 · 침묵은 발화 사이에서 세요.</p>
            </section>
            <section class="panel" aria-labelledby="previous-answer-heading">
              <h2 id="previous-answer-heading">이전 답변 비교</h2>
              <p v-if="speechChange" class="change-summary">{{ speechChange }}</p>
              <p>지난 면접({{ answerDate.format(new Date(report.previousAnsweredAt)) }})의 같은 질문 첫 답변과 비교했어요.</p>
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
              <div class="sample-inline-action">
                <AppButton variant="secondary" disabled aria-describedby="previous-report-note">이전 보고서 열기</AppButton>
                <span id="previous-report-note" class="muted">샘플에서는 열 수 없어요</span>
              </div>
            </section>
            <section class="panel" aria-labelledby="answer-transcript-heading">
              <h2 id="answer-transcript-heading">답변 전문</h2>
              <AnswerTranscript ref="answerTranscript" :spans="report.spans" :cited="citedSpans" />
            </section>

            <section class="panel" aria-labelledby="sample-coach-heading">
              <h2 id="sample-coach-heading">보고서에 질문하기</h2>
              <p class="muted">이 보고서와 면접 가이드로만 답해요. [번호]는 근거 번호예요.</p>
              <ol class="sample-chat">
                <li><strong>내 질문</strong><p class="answer-transcript">{{ report.coach.question }}</p></li>
                <li>
                  <strong>AI 코치</strong><p class="answer-transcript">{{ report.coach.answer }}</p>
                  <AppButton variant="secondary" :aria-expanded="sourcesOpen" aria-controls="sample-citations"
                    @click="sourcesOpen = !sourcesOpen">{{ sourcesOpen ? '근거 접기' : '인용 근거 보기' }}</AppButton>
                  <ul v-show="sourcesOpen" id="sample-citations" class="sample-citations">
                    <li v-for="source in report.coach.citations" :key="source.title">
                      <strong>{{ source.source_type === 'KNOWLEDGE' ? '면접 가이드' : '내 보고서' }} · {{ source.title }}</strong>
                      <blockquote>{{ source.excerpt }}</blockquote>
                    </li>
                  </ul>
                </li>
              </ol>
              <form class="form sample-chat-form" @submit.prevent>
                <label class="field">내 질문<textarea rows="2" disabled aria-describedby="sample-chat-note"></textarea></label>
                <AppButton type="submit" disabled>질문 보내기</AppButton>
                <p id="sample-chat-note" class="muted">샘플에서는 보낼 수 없어요. 가입하면 내 보고서로 물어볼 수 있어요.</p>
              </form>
            </section>
          </template>

          <section v-else class="panel">
            <h2>비언어 피드백</h2>
            <NonverbalBars v-if="nonverbalBars" :bars="nonverbalBars" />
            <div v-for="card in report.nonverbal" :key="card.id" class="sample-nonverbal-card">
              <p><strong>{{ card.observation }}</strong></p><p>{{ card.explanation }}</p><p>{{ card.suggestion }}</p>
              <figure class="sample-scene">
                <div class="sample-scene-frame">
                  <p>실제 보고서에선 여기에 감지된 장면이 보여요.</p>
                </div>
                <figcaption>
                  <span>처음 감지 {{ clock(card.scene.start_ms) }}</span>
                  <AppButton variant="secondary" disabled>장면 재생</AppButton>
                </figcaption>
              </figure>
            </div>
          </section>
        </div>

        <aside class="review-media" aria-label="답변 영상">
          <section class="panel report-feedback sample-video">
            <h2>답변 영상</h2>
            <div class="sample-video-frame">
              <p>샘플에는 영상이 없어요</p>
              <span aria-hidden="true">0:00 / {{ clock(report.answerMs) }}</span>
            </div>
            <p class="muted">실제 보고서에선 30일 동안 다시 볼 수 있어요.</p>
          </section>
        </aside>
      </div>

      <div class="actions report-actions">
        <AppButton v-if="!nonverbal" @click="followupOpen = true">꼬리질문 확인</AppButton>
        <AppButton :to="start" :variant="nonverbal ? 'primary' : 'secondary'">내 답변으로 해 보기</AppButton>
        <AppButton :to="{ name: auth.user ? 'home' : 'login' }" variant="secondary">{{ auth.user ? '홈으로' : '첫 화면으로' }}</AppButton>
      </div>
      <AppDialog v-model="followupOpen" title="꼬리질문">
        <p>{{ report.followupPreview }}</p>
        <p class="muted">실제 연습에선 이 질문에 이어서 답해요.</p>
        <template #actions>
          <AppButton variant="secondary" @click="followupOpen = false">닫기</AppButton>
          <AppButton :to="start">내 답변으로 해 보기</AppButton>
        </template>
      </AppDialog>
    </div>
  </div>
</template>

<style scoped>
.sample-banner {
  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px 24px;
  margin-bottom: clamp(24px, 3vw, 36px); padding: 14px 18px;
  border-inline-start: 3px solid var(--brand); border-radius: 0 var(--radius) var(--radius) 0; background: var(--mint);
}
.sample-banner p { flex: 1 1 22rem; color: var(--muted); font-size: .92rem; }
.sample-banner strong { display: block; color: var(--ink); font-size: 1rem; }

.sample-metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(125px, 1fr)); gap: 1rem; margin: 1rem 0; }
.sample-metrics dt { color: var(--muted); font-size: .9rem; }
.sample-metrics dd { margin: .35rem 0 0; font-size: 1.25rem; font-weight: 700; font-variant-numeric: tabular-nums; }

.change-summary { color: var(--ink); font-weight: 600; }
.change-summary + p { margin-top: .35rem; }
.comparison-table { overflow-x: auto; margin: 1rem 0; }
.comparison-table table { width: 100%; border-collapse: collapse; }
.comparison-table :is(th, td) { padding: .5rem; text-align: left; white-space: nowrap; font-variant-numeric: tabular-nums; }
.sample-inline-action { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; }
.sample-inline-action .muted { font-size: .88rem; }

.sample-improvement-list { display: grid; gap: 16px; }

.sample-chat { display: grid; gap: 16px; margin: 16px 0 0; padding: 0; list-style: none; }
.sample-chat > li > p { margin-top: 4px; }
.sample-chat .button { margin-top: 10px; }
.sample-citations { display: grid; gap: 12px; margin: 12px 0 0; }
.sample-citations blockquote { margin-top: 4px; padding-inline-start: 12px; border-inline-start: 2px solid var(--border); color: var(--muted); }
.sample-chat-form { margin-top: 20px; }
.sample-chat-form .button { justify-self: start; }
.sample-chat-form .muted { font-size: .88rem; }

.behavior-bars + .sample-nonverbal-card { margin-top: 1.5rem; padding-top: 1.25rem; border-top: 1px solid var(--border); }
.sample-nonverbal-card + .sample-nonverbal-card { margin-top: 1.25rem; padding-top: 1.25rem; border-top: 1px solid var(--border); }
.sample-nonverbal-card p + p { margin-top: 6px; }
.sample-scene { max-width: 28rem; margin-top: 1rem; }
.sample-scene-frame { display: grid; place-items: center; min-height: 7rem; padding: 1rem; border-radius: .75rem; background: #16201d; color: #e2ece2; text-align: center; font-size: .88rem; }
.sample-scene figcaption { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-top: .5rem; font-variant-numeric: tabular-nums; }

.sample-video-frame {
  display: grid; grid-template-rows: 1fr auto; place-items: center; aspect-ratio: 16 / 9; margin-top: 14px; padding: 10px 12px;
  border-radius: 12px; background: #20372d; color: #e2ece2; font-size: .85rem; font-variant-numeric: tabular-nums;
}
.sample-video-frame span { justify-self: start; }
.sample-video .muted { margin-top: 10px; font-size: .88rem; }

@media (min-width: 791px) {
  .review-media { position: sticky; top: 24px; }
}
@media (max-width: 560px) {
  .comparison-table :is(th, td) { padding: .45rem .3rem; white-space: normal; font-size: .9rem; }
}
</style>
