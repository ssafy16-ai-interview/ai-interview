<script setup lang="ts">
import { computed } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import AppButton from './AppButton.vue'
import {
  BANDS, DELIVERY_RULES, MIN_DETERMINED_FACTORS, needleAngle, nextTip, scoreSummary, type OverallScore,
} from '../features/report/overallScore'

// 종합 점수 반원 게이지(C-47). 숫자·구간·항목 점수는 SVG 밖 글로도 보여 그림 없이 읽을 수 있다.
const props = defineProps<{
  result: OverallScore
  /** 같은 판정 기준으로 계산한 이전 답변 점수. 없으면 표시하지 않는다. */
  previous?: number | null
  /** 「시선 벗어남 2회 · 고개 숙임 1회」 같은 비언어 참고 줄. 점수에 넣지 않는다. */
  nonverbalNote?: string
  nonverbalTo?: RouteLocationRaw
}>()

const CX = 150
const CY = 132
const R = 100
// 구간을 잇는 2px 틈(점수 단위). 끝끼리 붙으면 경계가 안 보인다.
const GAP = 0.7
// 보완 필요는 옅은 붉은색, 보통은 옅은 황색, 좋음부터 브랜드 초록(진영 요청 12-22). 경고가 아니라 구간이 한눈에 보이게 채도를 낮췄다.
// 글자색은 배경(--paper) 위에서 4.5:1 이상인 짙은 색을 따로 둔다.
const BAND_COLORS = ['#e7b2a5', '#ecd39b', '#8fb197', '#28533e']
const BAND_TEXT: Record<string, string> = { NEEDS_WORK: '#a3392a', FAIR: '#7a5200', GOOD: '#2f6447', VERY_GOOD: '#28533e' }

function point(score: number, radius: number) {
  const theta = Math.PI * (1 - score / 100)
  return { x: CX + radius * Math.cos(theta), y: CY - radius * Math.sin(theta) }
}
function arc(from: number, to: number) {
  const start = point(from, R)
  const end = point(to, R)
  return `M ${start.x.toFixed(2)} ${start.y.toFixed(2)} A ${R} ${R} 0 0 1 ${end.x.toFixed(2)} ${end.y.toFixed(2)}`
}

const bands = computed(() => BANDS.map((band, index) => {
  const to = BANDS[index + 1]?.min ?? 100
  return { ...band, to: to - (index < BANDS.length - 1 ? 1 : 0), color: BAND_COLORS[index],
    path: arc(band.min + (index ? GAP : 0), to - (index < BANDS.length - 1 ? GAP : 0)) }
}))
// 구간 경계 숫자는 호 안쪽에 둔다(바깥은 이전 답변 표시 자리). 0·100은 호 끝 아래.
const ticks = computed(() => [0, ...BANDS.slice(1).map(band => band.min), 100].map(value => {
  if (value === 0 || value === 100) return { value, x: point(value, R).x, y: CY + 18 }
  const at = point(value, R - 25)
  return { value, x: at.x, y: at.y + 4 }
}))
const available = computed(() => props.result.score !== null)
const needle = computed(() => `${needleAngle(props.result.score ?? 0)}deg`)
const previousMarker = computed(() => props.previous == null || !available.value ? null : `${needleAngle(props.previous)}deg`)
const summary = computed(() => scoreSummary(props.result, available.value ? props.previous ?? null : null))
const difference = computed(() => props.previous == null || props.result.score === null ? null : props.result.score - props.previous)
const tip = computed(() => nextTip(props.result))
const { rate, fillersPerMin, longSilences, minSpeakingMs } = DELIVERY_RULES
</script>

<template>
  <section class="panel overall-score" aria-labelledby="overall-score-heading">
    <h2 id="overall-score-heading">종합 점수</h2>
    <div class="overall-score__body">
      <div class="overall-score__gauge">
        <svg viewBox="0 0 300 152" role="img" :aria-label="summary" focusable="false">
          <path v-if="!available" :d="arc(0, 100)" class="gauge-track" />
          <template v-else>
            <path v-for="band in bands" :key="band.key" :d="band.path" :stroke="band.color" class="gauge-band" />
          </template>
          <text v-for="tick in ticks" :key="tick.value" :x="tick.x" :y="tick.y" class="gauge-tick" text-anchor="middle">{{ tick.value }}</text>
          <g v-if="previousMarker" class="gauge-previous" :style="{ '--angle': previousMarker }">
            <path :d="`M ${CX - 6} ${CY - R - 21} L ${CX + 6} ${CY - R - 21} L ${CX} ${CY - R - 12} Z`" />
          </g>
          <g v-if="available" class="gauge-needle" :style="{ '--angle': needle }">
            <path :d="`M ${CX - 4} ${CY} L ${CX} ${CY - R + 16} L ${CX + 4} ${CY} Z`" />
          </g>
          <circle :cx="CX" :cy="CY" r="7" class="gauge-pivot" />
        </svg>
        <p class="overall-score__number" aria-hidden="true">
          <template v-if="available"><strong>{{ result.score }}</strong><span>/100</span></template>
          <strong v-else>–</strong>
        </p>
        <p v-if="available && result.band" class="overall-score__band" :style="{ color: BAND_TEXT[result.band.key] }">{{ result.band.label }}</p>
        <p v-else class="overall-score__band overall-score__band--none">판정 항목 부족</p>
        <p v-if="previousMarker && difference !== null" class="overall-score__previous">
          <span class="previous-key" aria-hidden="true"></span>이전 {{ previous }}점 ·
          {{ difference === 0 ? '같음' : `${difference > 0 ? '+' : '−'}${Math.abs(difference)}` }}
        </p>
      </div>

      <div class="overall-score__factors">
        <ul class="factor-list">
          <li v-for="factor in result.factors" :key="factor.key">
            <span class="factor-label">{{ factor.label }}</span>
            <span class="factor-bar" aria-hidden="true"><span v-if="factor.score !== null" :style="{ width: `${factor.score}%` }"></span></span>
            <span class="factor-value" :class="{ 'factor-value--none': factor.score === null }">
              {{ factor.score === null ? '판정 못 함' : factor.score }}</span>
          </li>
        </ul>
        <p class="overall-score__nonverbal">
          비언어(점수 제외)<template v-if="nonverbalNote">: {{ nonverbalNote }}</template>
          <AppButton v-if="nonverbalTo" :to="nonverbalTo" variant="text">보기</AppButton>
        </p>
      </div>
    </div>

    <div v-if="tip" class="overall-score__tip">
      <p class="tip-title">다음엔 이렇게 말해 보세요 <span>· {{ tip.label }}</span></p>
      <p class="tip-text">{{ tip.text }}</p>
    </div>

    <details class="overall-score__method">
      <summary>점수 계산 방법</summary>
      <ul>
        <li>논리·구체성·본인 역할·직무 연결: AI 판정 충족 100 · 부분 50 · 미충족 0 (두 항목을 묶은 곳은 평균). 판정 못 한 항목은 빼고 계산해요.</li>
        <li>전달력: 말 속도 {{ rate.min }}~{{ rate.max }}음절/분 100(밖 50) · 분당 군말 {{ fillersPerMin.full }}회 이하 100, {{ fillersPerMin.half }}회 이하 50
          · 3초 이상 침묵 {{ longSilences.full }}회 100, {{ longSilences.half }}회 이하 50 의 평균. {{ minSpeakingMs / 1000 }}초 미만 답변은 빼요.</li>
        <li>종합: 판정한 항목의 평균. {{ MIN_DETERMINED_FACTORS }}개 미만이면 숫자를 내지 않아요.
          <template v-for="(band, index) in bands" :key="band.key">{{ index ? ' · ' : '' }}{{ band.min }}~{{ band.to }} {{ band.label }}</template></li>
        <li>비언어는 감점 기준이 없어 넣지 않아요. 이전 점수는 같은 질문·같은 기준일 때만 보여요.</li>
      </ul>
      <p class="muted">검증 전 임시 기준이에요. 합격 가능성을 뜻하지 않아요. (overall-score-v1)</p>
    </details>
  </section>
</template>

<style scoped>
.overall-score__body {
  display: grid;
  grid-template-columns: minmax(0, 300px) minmax(0, 1fr);
  align-items: center;
  gap: 20px clamp(20px, 4vw, 48px);
}
.overall-score__gauge { display: grid; justify-items: center; text-align: center; }
.overall-score__gauge svg { display: block; width: 100%; max-width: 300px; height: auto; overflow: visible; }

.gauge-band, .gauge-track { fill: none; stroke-width: 22; }
.gauge-track { stroke: var(--border); }
.gauge-tick { fill: var(--muted); font-size: 11px; font-variant-numeric: tabular-nums; }
.gauge-needle, .gauge-previous { transform-box: view-box; transform-origin: 150px 132px; transform: rotate(var(--angle)); }
.gauge-needle path { fill: var(--ink); }
.gauge-previous path { fill: var(--paper); stroke: var(--muted); stroke-width: 2; stroke-linejoin: round; }
.gauge-pivot { fill: var(--ink); stroke: var(--paper); stroke-width: 3; }
@media (prefers-reduced-motion: no-preference) {
  .gauge-needle { animation: needle-in 700ms cubic-bezier(.2, .7, .3, 1) both; }
}
@keyframes needle-in { from { transform: rotate(-90deg); } }

.overall-score__number { margin-top: -6px; line-height: 1.1; font-variant-numeric: tabular-nums; }
.overall-score__number strong { font-size: 2.6rem; letter-spacing: -.04em; }
.overall-score__number span { margin-inline-start: 3px; color: var(--muted); font-size: 1rem; }
.overall-score__band { margin-top: 4px; color: var(--brand); font-weight: 700; }
.overall-score__band--none { color: var(--muted); font-weight: 600; }
.overall-score__previous { margin-top: 6px; color: var(--muted); font-size: .88rem; font-variant-numeric: tabular-nums; }
.previous-key {
  display: inline-block; width: 0; height: 0; margin-inline-end: 6px; vertical-align: 1px;
  border-inline: 5px solid transparent; border-top: 8px solid var(--muted);
}

.overall-score__factors { display: grid; gap: 14px; min-width: 0; }
.factor-list { display: grid; grid-template-columns: auto minmax(60px, 1fr) auto; align-items: center; gap: 10px 12px; margin: 0; padding: 0; list-style: none; }
/* 행마다 값 칸 너비가 달라도 막대가 같은 줄에서 시작·끝나도록 목록 자체를 3열 격자로 둔다. */
.factor-list li { display: grid; grid-column: 1 / -1; grid-template-columns: subgrid; align-items: center; }
.factor-label { font-weight: 600; }
.factor-bar { height: 8px; border-radius: 4px; background: var(--soft); box-shadow: inset 0 0 0 1px var(--border); overflow: hidden; }
.factor-bar span { display: block; height: 100%; border-radius: 4px; background: var(--brand); }
.factor-value { text-align: end; font-variant-numeric: tabular-nums; font-weight: 700; }
.factor-value--none { color: var(--muted); font-weight: 400; font-size: .88rem; }
.overall-score__nonverbal { padding-top: 12px; border-top: 1px solid var(--border); color: var(--muted); font-size: .9rem; }
.overall-score__nonverbal strong { color: var(--ink); font-weight: 600; }
.overall-score__nonverbal .button { min-height: 32px; margin-inline-start: 8px; padding-block: 2px; font-size: .9rem; }

.overall-score__tip { margin-top: 18px; padding: 12px 14px; border-inline-start: 3px solid var(--brand); border-radius: 0 var(--radius) var(--radius) 0; background: var(--mint); }
.tip-title { font-size: .85rem; font-weight: 700; color: var(--brand); }
.tip-title span { color: var(--muted); font-weight: 600; }
.tip-text { margin-top: 2px; font-size: 1.02rem; font-weight: 600; color: var(--ink); }

.overall-score__method { margin-top: 16px; border-top: 1px solid var(--border); padding-top: 12px; }
.overall-score__method summary { cursor: pointer; min-height: 32px; color: var(--brand); font-weight: 700; }
.overall-score__method ul { display: grid; gap: 8px; margin: 10px 0; padding-inline-start: 1.2em; font-size: .92rem; }
.overall-score__method .muted { font-size: .85rem; }

@media (max-width: 640px) {
  .overall-score__body { grid-template-columns: minmax(0, 1fr); }
  .overall-score__gauge svg { max-width: 280px; }
}
</style>
