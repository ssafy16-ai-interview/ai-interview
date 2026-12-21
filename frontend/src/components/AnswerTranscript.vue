<script setup lang="ts">
import { nextTick, ref, useId } from 'vue'

// 답변 전문. 고칠 점 카드가 근거로 인용한 전사 구간만 표시하고, 나머지는 받아쓴 그대로 보인다.
// 실제 보고서와 샘플 보고서가 같이 쓴다.
const props = defineProps<{ spans: readonly { span_id: string; text: string }[]; cited: ReadonlySet<string> }>()
const prefix = useId()
const active = ref('')

function anchor(spanId: string) {
  return `${prefix}-${spanId}`
}

/** 카드의 「답변 전문에서 보기」: 인용 구간으로 스크롤하고 초점을 옮긴다. */
async function reveal(spanId: string) {
  if (!props.cited.has(spanId)) return
  active.value = spanId
  await nextTick()
  const target = document.getElementById(anchor(spanId))
  if (!target) return
  const smooth = !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  target.scrollIntoView({ block: 'center', behavior: smooth ? 'smooth' : 'auto' })
  target.focus({ preventScroll: true })
}

defineExpose({ reveal })
</script>

<template>
  <p v-if="cited.size" class="answer-legend muted"><mark class="answer-cited">표시한 문장</mark>은 고칠 점의 근거로 쓰인 발화예요.</p>
  <p class="answer-transcript">
    <span v-for="span in spans" :key="span.span_id" class="answer-line"><mark v-if="cited.has(span.span_id)"
      :id="anchor(span.span_id)" tabindex="-1" class="answer-cited"
      :class="{ 'answer-cited--active': active === span.span_id }">{{ span.text }}</mark><template
      v-else>{{ span.text }}</template></span>
  </p>
</template>

<style scoped>
.answer-legend { font-size: .86rem; }
.answer-legend + .answer-transcript { margin-top: 10px; }
.answer-line { display: block; }
.answer-cited {
  padding: 1px 2px;
  border-radius: 3px;
  background: #dfeccf;
  color: inherit;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  scroll-margin-block: 96px;
}
.answer-cited--active { background: #c5dfae; box-shadow: 0 0 0 2px var(--brand); }
.answer-cited:focus-visible { outline: 3px solid var(--brand); outline-offset: 2px; }
</style>
