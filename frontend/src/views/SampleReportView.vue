<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { clock, sampleReport as report } from '../features/sample/sampleReport'

// 이 화면은 API를 부르지 않는다. 모든 값은 합성 데이터와 그 데이터에서 계산한 값이다.
const auth = usePreviewAuth()
const start = computed(() => auth.user ? { name: 'practice-preparation' } : { name: 'signup' })
const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
const difference = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1, signDisplay: 'exceptZero' })
const spanById = new Map(report.spans.map(span => [span.id, span]))
const evidenceIds = new Set(report.improvements.flatMap(item => item.evidence.map(evidence => evidence.span_id)))
const activeSpan = ref('')
const sourcesOpen = ref(false)

const metrics = [
  { label: '발화 시간', previous: report.previousSpeech.speaking_ms / 1000, current: report.speech.speaking_ms / 1000, unit: '초' },
  { label: '말 속도', previous: report.previousSpeech.syllables_per_min ?? 0, current: report.speech.syllables_per_min ?? 0, unit: '음절/분' },
  { label: '군말', previous: report.previousSpeech.filler_count, current: report.speech.filler_count, unit: '회' },
  { label: '3초 이상 침묵', previous: report.previousSpeech.long_silence_count, current: report.speech.long_silence_count, unit: '회' },
]

function range(spanId: string) {
  const span = spanById.get(spanId)
  return span ? `${clock(span.start_ms)}–${clock(span.end_ms)}` : ''
}

async function showSpan(spanId: string) {
  activeSpan.value = spanId
  await nextTick()
  const line = document.getElementById(`sample-span-${spanId}`)
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  line?.scrollIntoView({ behavior: reduce ? 'auto' : 'smooth', block: 'center' })
  line?.focus({ preventScroll: true })
}
</script>

<template>
  <div class="page sample-page">
    <div class="sample-banner" role="note">
      <p><strong>샘플 보고서 · 합성한 예시 답변이에요</strong>
        실제 사람의 답변이 아니고, 화면 구성을 보여 드리려고 만든 예시예요.</p>
      <div class="actions">
        <AppButton :to="start">내 답변으로 해 보기</AppButton>
        <AppButton v-if="!auth.user" :to="{ name: 'login' }" variant="secondary">로그인</AppButton>
      </div>
    </div>

    <div class="page-heading">
      <p class="page-kicker">면접 보고서</p>
      <h1>{{ report.question }}</h1>
    </div>

    <div class="report-stack">
      <nav class="feedback-nav" aria-label="보고서 구성">
        <a class="button button--secondary" href="#sample-verbal">언어 피드백</a>
        <a class="button button--secondary" href="#sample-nonverbal">비언어 관측</a>
        <a class="button button--secondary" href="#sample-coach">면접 코치</a>
      </nav>
      <div class="review-layout">
        <div class="review-content">
          <section id="sample-verbal" class="panel">
            <h2>종합 피드백</h2>
            <p>{{ report.summary }}</p>
          </section>

          <section class="panel" aria-labelledby="sample-metrics-heading">
            <h2 id="sample-metrics-heading">말하기 지표</h2>
            <dl class="sample-metrics">
              <div><dt>발화 시간</dt><dd>{{ number.format(report.speech.speaking_ms / 1000) }}초</dd></div>
              <div><dt>말 속도</dt><dd>{{ number.format(report.speech.syllables_per_min ?? 0) }}음절/분</dd></div>
              <div><dt>군말</dt><dd>{{ report.speech.filler_count }}회</dd></div>
              <div><dt>3초 이상 침묵</dt><dd>{{ report.speech.long_silence_count }}회</dd></div>
            </dl>
            <p class="muted">AI가 매긴 점수가 아니라 전사에서 코드가 센 값이에요. 침묵은 발화 사이에서 셉니다.</p>
          </section>

          <section class="panel" aria-labelledby="sample-strengths-heading">
            <h2 id="sample-strengths-heading">잘한 점</h2>
            <ul><li v-for="strength in report.strengths" :key="strength">{{ strength }}</li></ul>
          </section>

          <section class="panel" aria-labelledby="sample-improvements-heading">
            <h2 id="sample-improvements-heading">다음 답변에서 보완할 점</h2>
            <article v-for="item in report.improvements" :key="item.id" class="sample-improvement">
              <h3>{{ item.observation }}</h3>
              <p>{{ item.explanation }}</p>
              <p class="sample-suggestion">{{ item.suggestion }}</p>
              <div class="sample-evidence">
                <p class="sample-evidence-label">근거가 된 발화</p>
                <blockquote v-for="evidence in item.evidence" :key="evidence.span_id">
                  <button type="button" class="sample-time" :aria-label="`전문에서 ${range(evidence.span_id)} 발화 보기`"
                    @click="showSpan(evidence.span_id)">{{ range(evidence.span_id) }}</button>
                  <p>“{{ evidence.quote }}”</p>
                </blockquote>
              </div>
            </article>
          </section>

          <section class="panel" aria-labelledby="sample-transcript-heading">
            <h2 id="sample-transcript-heading">답변 전문</h2>
            <ol class="sample-transcript">
              <li v-for="span in report.spans" :id="`sample-span-${span.id}`" :key="span.id" tabindex="-1"
                :class="{ 'is-evidence': evidenceIds.has(span.id), 'is-active': activeSpan === span.id }">
                <span class="sample-transcript-time">{{ clock(span.start_ms) }}</span>
                <span>{{ span.text }}</span>
              </li>
            </ol>
            <p class="muted">밑줄 친 문장은 위 피드백의 근거로 쓰인 발화예요.</p>
          </section>

          <section class="panel" aria-labelledby="sample-compare-heading">
            <h2 id="sample-compare-heading">같은 질문의 이전 답변과 비교</h2>
            <p>같은 질문에 먼저 답했던 기록과 말하기 지표를 비교했어요.</p>
            <div class="comparison-table">
              <table>
                <thead><tr><th scope="col">지표</th><th scope="col">이전</th><th scope="col">이번</th><th scope="col">차이</th></tr></thead>
                <tbody>
                  <tr v-for="row in metrics" :key="row.label">
                    <th scope="row">{{ row.label }}</th>
                    <td>{{ number.format(row.previous) }}{{ row.unit }}</td>
                    <td>{{ number.format(row.current) }}{{ row.unit }}</td>
                    <td>{{ difference.format(row.current - row.previous) }}{{ row.unit }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>

          <section id="sample-nonverbal" class="panel" aria-labelledby="sample-nonverbal-heading">
            <h2 id="sample-nonverbal-heading">비언어 관측</h2>
            <div v-for="card in report.nonverbal" :key="card.id" class="sample-nonverbal-card">
              <p><strong>{{ card.observation }}</strong></p>
              <p>{{ card.explanation }}</p>
              <p>{{ card.suggestion }}</p>
              <figure class="sample-scene">
                <div class="sample-scene-frame">
                  <p>실제 보고서에서는 이 자리에서 감지 장면과 앞뒤 구간을 재생해요. 샘플에는 영상이 없어요.</p>
                </div>
                <figcaption>처음 감지 {{ clock(card.scene.start_ms) }}</figcaption>
              </figure>
            </div>
            <p class="muted">고개 방향만으로 시선이나 집중도를, 행동만으로 감정이나 성격을 판단하지 않아요.</p>
          </section>

          <section class="panel panel--tint" aria-labelledby="sample-followup-heading">
            <h2 id="sample-followup-heading">이어지는 꼬리질문</h2>
            <p><strong>{{ report.followup.question }}</strong></p>
            <p class="muted">{{ report.followup.reason }}</p>
            <p class="muted">실제 연습에서는 이 질문에 이어서 답하거나, 같은 질문에 다시 답할 수 있어요.</p>
          </section>

          <section id="sample-coach" class="panel" aria-labelledby="sample-coach-heading">
            <h2 id="sample-coach-heading">보고서에 질문하기</h2>
            <p class="muted">저장된 보고서와 면접 가이드를 근거로 답해요. 답의 [번호]는 인용 근거 순서예요.</p>
            <ol class="sample-chat">
              <li><strong>내 질문</strong><p>{{ report.coach.question }}</p></li>
              <li>
                <strong>AI 코치</strong><p>{{ report.coach.answer }}</p>
                <AppButton variant="secondary" :aria-expanded="sourcesOpen" aria-controls="sample-citations"
                  @click="sourcesOpen = !sourcesOpen">{{ sourcesOpen ? '근거 접기' : '인용 근거 보기' }}</AppButton>
                <ol v-show="sourcesOpen" id="sample-citations" class="sample-citations">
                  <li v-for="source in report.coach.citations" :key="source.title">
                    <strong>{{ source.source_type === 'KNOWLEDGE' ? '면접 가이드' : '내 보고서' }} · {{ source.title }}</strong>
                    <blockquote>{{ source.excerpt }}</blockquote>
                  </li>
                </ol>
              </li>
            </ol>
          </section>
        </div>

        <aside class="review-media" aria-label="질문과 답변 영상">
          <section class="report-evidence sample-facts">
            <h2>이번 답변</h2>
            <dl>
              <div><dt>지원 직무</dt><dd>{{ report.jobRole }}</dd></div>
              <div><dt>질문</dt><dd>기본 질문</dd></div>
              <div><dt>답변 길이</dt><dd>{{ clock(report.answerMs) }}</dd></div>
              <div><dt>같은 질문 기록</dt><dd>이전 답변 1개</dd></div>
            </dl>
          </section>
          <section class="panel sample-video">
            <h2>저장된 답변 영상</h2>
            <div class="sample-video-frame">
              <p>샘플에는 영상이 없어요</p>
              <span aria-hidden="true">0:00 / {{ clock(report.answerMs) }}</span>
            </div>
            <p class="muted">실제 보고서에서는 본인 답변 영상을 30일 동안 다시 볼 수 있어요. 샘플은 합성한 전사라 영상이 없어요.</p>
          </section>
        </aside>
      </div>

      <div class="actions report-actions">
        <AppButton :to="start">내 답변으로 해 보기</AppButton>
        <AppButton :to="{ name: auth.user ? 'home' : 'login' }" variant="secondary">{{ auth.user ? '홈으로' : '첫 화면으로' }}</AppButton>
      </div>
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
.sample-page .page-heading h1 { max-width: 34ch; text-wrap: balance; word-break: keep-all; }
.sample-facts dl { display: grid; gap: 10px; margin-top: 12px; }
.sample-facts dl > div { display: flex; justify-content: space-between; gap: 12px; padding-top: 10px; border-top: 1px solid rgb(255 253 248 / 18%); }
.sample-facts dt { color: #c9d9cc; font-size: .88rem; }
.sample-facts dd { margin: 0; font-weight: 650; text-align: end; }
.sample-page .page-kicker { margin-bottom: 0; }
.feedback-nav a.button { text-decoration: none; }

.sample-metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(125px, 1fr)); gap: 1rem; margin: 1rem 0; }
.sample-metrics dt { color: var(--muted); font-size: .9rem; }
.sample-metrics dd { margin: .35rem 0 0; font-size: 1.25rem; font-weight: 700; font-variant-numeric: tabular-nums; }

.sample-improvement + .sample-improvement { margin-top: 1.5rem; padding-top: 1.5rem; border-top: 1px solid var(--border); }
.sample-improvement h3 { font-size: 1.05rem; }
.sample-improvement > p { margin-top: 8px; }
.sample-suggestion { color: var(--brand); font-weight: 600; }
.sample-evidence { display: grid; gap: 8px; margin-top: 14px; padding: 12px 14px; border-radius: 6px; background: var(--soft); }
.sample-evidence-label { color: var(--muted); font-size: .82rem; font-weight: 650; }
.sample-evidence blockquote { display: flex; align-items: baseline; gap: 10px; }
.sample-evidence blockquote p { line-height: 1.6; }
.sample-time {
  flex: 0 0 auto; min-height: 32px; padding: 2px 8px; border: 1px solid var(--border); border-radius: 4px;
  background: var(--paper); color: var(--brand); font-size: .82rem; font-weight: 700; font-variant-numeric: tabular-nums;
}
.sample-time:hover { border-color: var(--brand); }

.sample-transcript { display: grid; gap: 2px; margin: 14px 0 12px; padding: 0; list-style: none; }
.sample-transcript li { display: grid; grid-template-columns: 3.2em minmax(0, 1fr); gap: 10px; padding: 6px 8px; border-radius: 4px; line-height: 1.7; scroll-margin: 96px; }
.sample-transcript-time { color: var(--muted); font-size: .85rem; font-variant-numeric: tabular-nums; padding-top: .15em; }
.sample-transcript .is-evidence span + span { text-decoration: underline; text-decoration-color: #8fb39b; text-decoration-thickness: 2px; text-underline-offset: 4px; }
.sample-transcript .is-active { background: var(--mint); }
.sample-transcript li:focus-visible { outline-offset: 1px; }

.sample-nonverbal-card + .sample-nonverbal-card { margin-top: 1.25rem; padding-top: 1.25rem; border-top: 1px solid var(--border); }
.sample-nonverbal-card p + p { margin-top: 6px; }
.sample-nonverbal-card + .muted { margin-top: 1.25rem; }
.sample-scene { max-width: 28rem; margin-top: 1rem; }
.sample-scene-frame { display: grid; place-items: center; min-height: 7rem; padding: 1rem; border-radius: .75rem; background: #16201d; color: #e2ece2; text-align: center; font-size: .88rem; }
.sample-scene figcaption { margin-top: .5rem; color: var(--muted); font-size: .88rem; font-variant-numeric: tabular-nums; }

.panel--tint p + p { margin-top: 8px; }

.sample-chat { display: grid; gap: 16px; margin: 16px 0 0; padding: 0; list-style: none; }
.sample-chat > li > p { margin-top: 4px; line-height: 1.7; }
.sample-chat .button { margin-top: 10px; }
.sample-citations { display: grid; gap: 12px; margin: 12px 0 0; padding-inline-start: 1.3em; }
.sample-citations blockquote { margin-top: 4px; padding-inline-start: 12px; border-inline-start: 2px solid var(--border); color: var(--muted); }

.sample-video h2 { font-size: 1rem; }
.sample-video-frame {
  display: grid; grid-template-rows: 1fr auto; place-items: center; aspect-ratio: 16 / 9; margin-top: 12px; padding: 10px 12px;
  border-radius: 12px; background: #20372d; color: #e2ece2; font-size: .85rem; font-variant-numeric: tabular-nums;
}
.sample-video-frame span { justify-self: start; }
.sample-video .muted { margin-top: 10px; font-size: .88rem; }

.comparison-table { overflow-x: auto; margin: 1rem 0 0; }
.comparison-table table { width: 100%; border-collapse: collapse; }
.comparison-table :is(th, td) { padding: .5rem; text-align: left; white-space: nowrap; font-variant-numeric: tabular-nums; }

@media (min-width: 791px) {
  .review-media { position: sticky; top: 24px; }
}
@media (max-width: 560px) {
  .sample-evidence blockquote { flex-direction: column; gap: 4px; }
  .sample-transcript li { grid-template-columns: minmax(0, 1fr); gap: 0; }
  .comparison-table :is(th, td) { padding: .45rem .3rem; white-space: normal; font-size: .9rem; }
}
</style>
