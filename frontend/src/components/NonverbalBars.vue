<script setup lang="ts">
import { barDetailText, barValueText, perMinText, type NonverbalBars } from '../features/report/nonverbalBars'

defineProps<{ bars: NonverbalBars }>()
</script>

<template>
  <div class="behavior-bars">
    <h3 id="behavior-bars-heading">행동 횟수</h3>
    <p class="behavior-bars__note">점수가 아니에요. 막대는 얼굴·손이 보인 1분당 횟수예요.</p>
    <ul class="behavior-bars__list" aria-labelledby="behavior-bars-heading">
      <li v-for="row in bars.rows" :key="row.key" :class="{ 'is-unmeasured': !row.measured }">
        <span class="behavior-bars__label">{{ row.label }}</span>
        <span class="behavior-bars__track" aria-hidden="true">
          <span v-if="row.measured" class="behavior-bars__fill" :style="{ width: `${row.width}%` }"></span>
          <span v-if="row.previousAt !== null" class="behavior-bars__previous" :style="{ left: `${row.previousAt}%` }"></span>
        </span>
        <span class="behavior-bars__value">
          {{ barValueText(row) }}
          <small v-if="barDetailText(row)">{{ barDetailText(row) }}</small>
        </span>
      </li>
      <li class="behavior-bars__axis-row" aria-hidden="true">
        <span class="behavior-bars__axis"><span>0</span><span>{{ perMinText(bars.scaleMax) }}</span></span>
      </li>
    </ul>
    <p v-if="bars.hasPrevious" class="behavior-bars__legend"><span class="previous-key" aria-hidden="true"></span>같은 질문 이전 답변</p>
  </div>
</template>

<style scoped>
.behavior-bars { --count-bar: #66716b; }
.behavior-bars h3 { font-size: 1rem; }
.behavior-bars__note { margin-top: 2px; color: var(--muted); font-size: .88rem; }

/* 막대가 모든 줄에서 같은 자리에서 시작·끝나도록 목록을 3열 격자로 두고 줄은 subgrid 로 맞춘다(종합 점수 막대와 같음). */
.behavior-bars__list {
  display: grid; grid-template-columns: auto minmax(80px, 1fr) auto; align-items: center;
  gap: 12px 14px; margin: 14px 0 0; padding: 0; list-style: none;
}
.behavior-bars__list li { display: grid; grid-column: 1 / -1; grid-template-columns: subgrid; align-items: center; }
.behavior-bars__label { font-weight: 600; white-space: nowrap; }
.behavior-bars__track {
  position: relative; height: 10px; border-radius: 5px; background: var(--soft); box-shadow: inset 0 0 0 1px var(--border);
}
/* 행동 횟수는 많고 적음만 보이고 좋고 나쁨은 말하지 않으므로 점수 막대(브랜드색)와 다른 중립 회색을 쓴다. */
.behavior-bars__fill { display: block; height: 100%; min-width: 0; border-radius: 5px; background: var(--count-bar); }
.behavior-bars__previous {
  position: absolute; top: -9px; width: 0; height: 0; transform: translateX(-50%);
  border-inline: 5px solid transparent; border-top: 8px solid var(--ink);
}
.behavior-bars__value { text-align: end; font-variant-numeric: tabular-nums; font-weight: 700; white-space: nowrap; }
.behavior-bars__value small { display: block; color: var(--muted); font-size: .8rem; font-weight: 400; }
.is-unmeasured .behavior-bars__label, .is-unmeasured .behavior-bars__value { color: var(--muted); font-weight: 400; }
.is-unmeasured .behavior-bars__track { background: repeating-linear-gradient(-45deg, var(--soft) 0 6px, var(--paper) 6px 12px); }

.behavior-bars__axis-row { margin-top: -6px; }
.behavior-bars__axis {
  grid-column: 2; display: flex; justify-content: space-between; color: var(--muted); font-size: .8rem; font-variant-numeric: tabular-nums;
}
.behavior-bars__legend { margin-top: 4px; color: var(--muted); font-size: .85rem; }
.previous-key {
  display: inline-block; width: 0; height: 0; margin-inline-end: 6px; vertical-align: 1px;
  border-inline: 5px solid transparent; border-top: 8px solid var(--ink);
}

/* 좁은 화면: 이름과 값을 한 줄에, 막대를 그 아래 전체 폭으로. */
@media (max-width: 560px) {
  .behavior-bars__list { grid-template-columns: 1fr auto; gap: 4px 12px; }
  .behavior-bars__list li { grid-template-columns: subgrid; row-gap: 12px; padding-bottom: 6px; }
  .behavior-bars__track { grid-column: 1 / -1; grid-row: 2; }
  .behavior-bars__value small { display: inline; margin-inline-start: 4px; }
  .behavior-bars__axis { grid-column: 1 / -1; }
}
</style>
