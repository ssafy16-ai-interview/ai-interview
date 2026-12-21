<script setup lang="ts">
import type { TranscriptEvidence } from '../features/interview/sessionApi'
import { clock } from '../features/report/languageEvidence'
import AppButton from './AppButton.vue'

// 언어 「고칠 점」 카드 하나. 실제 보고서와 샘플 보고서가 같이 쓴다.
// observation·explanation·suggestion 은 서버 카드 문장을 그대로 쓰고, 근거 발화는 서버가 검증한 전사 구간만 받는다.
withDefaults(defineProps<{
  observation: string
  explanation: string
  suggestion: string
  evidence: TranscriptEvidence[]
  lead?: boolean
  /** enabled: 저장된 영상에서 재생, disabled: 버튼만 보임(샘플), hidden: 영상이 없어 시각과 인용만 보임. */
  replay?: 'enabled' | 'disabled' | 'hidden'
  replayNote?: string
  canLocate?: boolean
}>(), { replay: 'hidden', canLocate: true })
const emit = defineEmits<{ replay: [startMs: number]; locate: [spanId: string] }>()
</script>

<template>
  <article class="improvement" :class="{ 'improvement--lead': lead }">
    <h3 class="improvement__title"><span class="improvement__label">관찰</span>{{ observation }}</h3>
    <dl class="improvement__parts">
      <div><dt>왜 중요한가</dt><dd>{{ explanation }}</dd></div>
      <div><dt>다음 답변에서 해 볼 것</dt><dd>{{ suggestion }}</dd></div>
    </dl>
    <div class="improvement__evidence">
      <p class="improvement__label">근거 발화</p>
      <ul v-if="evidence.length" class="improvement__quotes">
        <li v-for="source in evidence" :key="source.span_id">
          <blockquote>{{ source.text }}</blockquote>
          <div class="improvement__quote-meta">
            <span class="improvement__time"><span class="sr-only">답변 시작 후 </span>{{ clock(source.start_ms) }}</span>
            <AppButton v-if="replay !== 'hidden'" variant="text" :disabled="replay === 'disabled'"
              :aria-label="`이 부분 다시 보기, ${clock(source.start_ms)}`" @click="emit('replay', source.start_ms)">
              이 부분 다시 보기
            </AppButton>
            <span v-if="replay === 'disabled' && replayNote" class="improvement__note">{{ replayNote }}</span>
            <AppButton v-if="canLocate" variant="text" :aria-label="`답변 전문에서 보기, ${clock(source.start_ms)}`"
              @click="emit('locate', source.span_id)">답변 전문에서 보기</AppButton>
          </div>
        </li>
      </ul>
      <p v-else class="improvement__none">이 피드백에는 확인된 근거 발화가 없어요.</p>
    </div>
  </article>
</template>

<style scoped>
.improvement { display: grid; gap: 14px; }
.improvement--lead {
  padding: clamp(16px, 2.2vw, 24px);
  border-inline-start: 3px solid var(--brand);
  border-radius: 0 var(--radius) var(--radius) 0;
  background: var(--mint);
}
.improvement__label {
  display: block;
  margin-bottom: 4px;
  color: var(--muted);
  font-size: .8rem;
  font-weight: 650;
  letter-spacing: 0;
}
.improvement__title { margin: 0; font-size: 1.08rem; line-height: 1.5; letter-spacing: -.01em; overflow-wrap: anywhere; }
.improvement--lead .improvement__title { font-size: clamp(1.12rem, 1.6vw, 1.25rem); }
.improvement__parts { display: grid; gap: 10px; }
.improvement__parts dt { color: var(--muted); font-size: .8rem; font-weight: 650; }
.improvement__parts dd { margin: 2px 0 0; line-height: 1.65; overflow-wrap: anywhere; }
.improvement__evidence { padding-top: 12px; border-top: 1px solid var(--border); }
.improvement__quotes { display: grid; gap: 12px; margin: 0; padding: 0; list-style: none; }
.improvement__quotes blockquote {
  margin: 0;
  padding-inline-start: 12px;
  border-inline-start: 2px solid #9fbfa9;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.improvement__quotes blockquote::before { content: "“"; }
.improvement__quotes blockquote::after { content: "”"; }
.improvement__quote-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 0 16px; padding-inline-start: 14px; }
.improvement__quote-meta .button { padding-block: 6px; font-size: .9rem; }
.improvement__time { color: var(--brand); font-size: .9rem; font-weight: 700; font-variant-numeric: tabular-nums; }
.improvement__note, .improvement__none { color: var(--muted); font-size: .86rem; }
</style>
