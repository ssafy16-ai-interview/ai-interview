<script setup lang="ts">
import { computed } from 'vue'
import type { StatusTone } from '../features/interview/statusTone'

// 장치 상태 한 줄. 색만으로 뜻을 전하지 않게 아이콘과 문장을 함께 둔다. 알림(role)은 부르는 쪽이 감싼다.
type Icon = 'check' | 'arrow' | 'x' | 'dots' | 'mic-off'
const props = defineProps<{ tone: StatusTone; icon?: Icon }>()
const defaultIcons: Record<StatusTone, Icon> = { good: 'check', fix: 'arrow', bad: 'x', wait: 'dots' }
const shape = computed(() => props.icon ?? defaultIcons[props.tone])
</script>

<template>
  <span class="status-pill" :class="`is-${tone}`">
    <svg class="status-pill__icon" :class="{ 'is-line': shape === 'mic-off' }" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <circle v-if="shape !== 'mic-off'" cx="12" cy="12" r="11" />
      <path v-if="shape === 'check'" d="M7 12.5l3.2 3.2L17 9" />
      <path v-else-if="shape === 'arrow'" d="M7 12h9M13 8l4 4-4 4" />
      <path v-else-if="shape === 'x'" d="M8.5 8.5l7 7M15.5 8.5l-7 7" />
      <path v-else-if="shape === 'dots'" class="is-dots" d="M7.5 12h.01M12 12h.01M16.5 12h.01" />
      <template v-else>
        <path d="M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 5.1 2.1M15 10V6a3 3 0 0 0-5.7-1.3" />
        <path d="M5.5 11a6.5 6.5 0 0 0 10.4 5.2M18.5 11a6.4 6.4 0 0 1-.6 2.7M12 17.5V21M3 3l18 18" />
      </template>
    </svg>
    <span><slot /></span>
  </span>
</template>

<style scoped>
.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-inline-size: 100%;
  padding: 7px 14px 7px 9px;
  border: 1px solid var(--pill-border);
  border-radius: 20px;
  background: var(--pill-bg);
  color: var(--pill-ink);
  font-size: .95rem;
  font-weight: 700;
  line-height: 1.35;
  --pill-bg: var(--soft);
  --pill-border: var(--border);
  --pill-ink: var(--muted);
  --pill-icon: #8a948a;
}
.status-pill.is-good { --pill-bg: #e4f2e8; --pill-border: #b9dcc4; --pill-ink: #1f4a34; --pill-icon: #2f7a4f; }
.status-pill.is-fix { --pill-bg: #fff4e0; --pill-border: #f0d09a; --pill-ink: #5c3600; --pill-icon: #b26b00; }
.status-pill.is-bad { --pill-bg: #fdeceb; --pill-border: #f1c1bd; --pill-ink: #7d1f19; --pill-icon: #b3362d; }
.status-pill.is-wait { font-weight: 600; }
.status-pill__icon { flex: none; inline-size: 22px; block-size: 22px; }
.status-pill__icon circle { fill: var(--pill-icon); }
.status-pill__icon path { fill: none; stroke: white; stroke-width: 2.4; stroke-linecap: round; stroke-linejoin: round; }
.status-pill__icon path.is-dots { stroke-width: 3.2; }
.status-pill__icon.is-line path { stroke: var(--pill-icon); stroke-width: 2; }
</style>
