<script setup lang="ts">
import { computed } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import AppButton from './AppButton.vue'
import { analysisSteps, elapsedLabel, progressHeadline, stepStateLabel } from '../features/interview/analysisProgress'
import type { RoundStatus } from '../features/interview/sessionApi'

const props = defineProps<{
  /** 아직 상태를 받기 전이면 비어 있다 */
  status?: RoundStatus
  title?: string
  tooLong?: boolean
  /** 저장된 답변 영상 칸이 화면에 있을 때 */
  videoAvailable?: boolean
  /** 언어 피드백이 이미 나왔을 때 그 화면으로 가는 링크 */
  languageLink?: RouteLocationRaw
}>()
defineEmits<{ refresh: [] }>()

const steps = computed(() => props.status ? analysisSteps(props.status) : [])
const headline = computed(() => props.status ? progressHeadline(steps.value) : '')
const elapsed = computed(() => props.status ? elapsedLabel(props.status.elapsed_since_finish_ms) : '')
</script>

<template>
  <div class="analysis-progress">
    <h2 v-if="title">{{ title }}</h2>
    <!-- 바깥 영역이 aria-live 여도 경과 시간·단계 목록은 매번 읽지 않는다. 지금 하는 일 한 문장과 오래 걸린다는 안내만
         각자의 알림 영역으로 한 번씩 알린다. -->
    <div aria-live="off">
      <p v-if="headline" class="analysis-progress__headline" aria-live="polite" aria-atomic="true">{{ headline }}</p>
      <p v-if="elapsed" class="analysis-progress__elapsed muted">{{ elapsed }}</p>
      <ol v-if="steps.length" class="analysis-progress__steps" role="list">
        <li v-for="step in steps" :key="step.key" class="analysis-step" :class="`is-${step.state}`">
          <span class="analysis-step__mark" aria-hidden="true" />
          <span class="analysis-step__label">{{ step.label }}</span>
          <span class="analysis-step__state">{{ stepStateLabel[step.state] }}</span>
          <span v-if="step.note" class="analysis-step__note">{{ step.note }}</span>
        </li>
      </ol>
      <div v-if="tooLong" class="analysis-progress__late">
        <p role="status">분석에 시간이 더 걸리고 있어요. 면접 기록에서 나중에 다시 확인할 수 있어요.</p>
        <AppButton variant="secondary" @click="$emit('refresh')">상태 새로고침</AppButton>
      </div>
    </div>
    <p v-if="languageLink || videoAvailable" class="analysis-progress__meanwhile">
      {{ languageLink ? '언어 피드백은 먼저 볼 수 있어요.' : '그동안 저장된 답변 영상을 먼저 볼 수 있어요.' }}
    </p>
    <AppButton v-if="languageLink" variant="secondary" :to="languageLink">언어 피드백 보기</AppButton>
  </div>
</template>

<style scoped>
.analysis-progress > h2 + * { margin-top: 14px; }

.analysis-progress__headline { font-weight: 650; }
.analysis-progress__elapsed { margin-top: 2px; font-size: .9rem; font-variant-numeric: tabular-nums; }

.analysis-progress__steps {
  display: grid;
  gap: 0;
  margin: 18px 0 0;
  padding: 0;
  list-style: none;
}

.analysis-step {
  position: relative;
  display: grid;
  grid-template-columns: 22px minmax(0, 1fr) auto;
  align-items: center;
  column-gap: 12px;
  padding: 10px 0;
}

/* 단계 사이를 잇는 세로선 */
.analysis-step + .analysis-step::before {
  content: "";
  position: absolute;
  top: -12px;
  left: 10px;
  height: 24px;
  border-left: 2px solid var(--border);
}

.analysis-step__mark {
  position: relative;
  z-index: 1;
  width: 22px;
  height: 22px;
  border: 2px solid var(--border);
  border-radius: 50%;
  background: var(--paper);
}

.analysis-step__label { min-width: 0; overflow-wrap: anywhere; }

.analysis-step__state {
  font-size: .85rem;
  color: var(--muted);
  white-space: nowrap;
}

.analysis-step__note {
  grid-column: 2 / -1;
  margin-top: 2px;
  font-size: .88rem;
  color: var(--muted);
}

.analysis-step.is-done .analysis-step__mark { border-color: var(--brand); background: var(--brand); }
.analysis-step.is-done .analysis-step__mark::after {
  content: "";
  position: absolute;
  left: 6px;
  top: 2px;
  width: 6px;
  height: 11px;
  border: solid #fff;
  border-width: 0 2px 2px 0;
  transform: rotate(45deg);
}

.analysis-step.is-active .analysis-step__label { font-weight: 650; }
.analysis-step.is-active .analysis-step__state { color: var(--brand); font-weight: 600; }
.analysis-step.is-active .analysis-step__mark { border-color: var(--brand); }
.analysis-step.is-active .analysis-step__mark::after {
  content: "";
  position: absolute;
  inset: 4px;
  border-radius: 50%;
  background: var(--brand);
  animation: analysis-pulse 1.6s ease-in-out infinite;
}

.analysis-step.is-waiting .analysis-step__label { color: var(--muted); }

.analysis-step.is-skipped .analysis-step__mark,
.analysis-step.is-missing .analysis-step__mark { border-style: dashed; }
.analysis-step.is-missing .analysis-step__label { color: var(--muted); }
.analysis-step.is-skipped .analysis-step__label { color: var(--muted); }

.analysis-step.is-failed .analysis-step__mark { border-color: #a62424; }
.analysis-step.is-failed .analysis-step__state { color: #a62424; font-weight: 600; }

.analysis-progress__late { margin-top: 18px; }
.analysis-progress__late .button { margin-top: 12px; }

.analysis-progress__meanwhile {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border);
  color: var(--muted);
}
.analysis-progress__meanwhile + .button { margin-top: 12px; }

@keyframes analysis-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: .35; }
}

@media (prefers-reduced-motion: reduce) {
  .analysis-step.is-active .analysis-step__mark::after { animation: none; }
}
</style>
