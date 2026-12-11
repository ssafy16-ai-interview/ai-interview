<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import type { BehaviorScene } from '../features/interview/sessionApi'
import AppButton from './AppButton.vue'

const props = defineProps<{ url: string; scene: BehaviorScene; active: boolean }>()
const emit = defineEmits<{ play: [] }>()
const figure = ref<HTMLElement>()
const player = ref<HTMLVideoElement>()
const visible = ref(false)
const ready = ref(false)
const playing = ref(false)
const unavailable = ref(false)
const start = Math.max(0, props.scene.start_ms / 1000 - 1)
const end = Math.min(start + 8, Math.max(start + 2, props.scene.end_ms / 1000 + 1))
const timestamp = computed(() => {
  const seconds = Math.floor(props.scene.start_ms / 1000)
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
})
let observer: IntersectionObserver | undefined

onMounted(() => {
  if (!figure.value || !('IntersectionObserver' in window)) {
    visible.value = true
    return
  }
  observer = new IntersectionObserver(entries => {
    if (!entries.some(entry => entry.isIntersecting)) return
    visible.value = true
    observer?.disconnect()
  }, { rootMargin: '180px' })
  observer.observe(figure.value)
})
onUnmounted(() => observer?.disconnect())
watch(() => props.active, active => { if (!active) player.value?.pause() })
watch(() => props.url, () => {
  ready.value = false
  playing.value = false
  unavailable.value = false
})

function seekPreview(event: Event) {
  const video = event.currentTarget as HTMLVideoElement
  const center = (props.scene.start_ms + props.scene.end_ms) / 2000
  video.currentTime = Math.min(center, Math.max(0, video.duration - .05))
}

async function togglePlayback() {
  const video = player.value
  if (!video || !ready.value) return
  if (playing.value) {
    video.pause()
    return
  }
  emit('play')
  video.currentTime = start
  try {
    await video.play()
  } catch {
    playing.value = false
  }
}

function stopAtEnd() {
  const video = player.value
  if (video && playing.value && video.currentTime >= end) video.pause()
}
</script>

<template>
  <figure ref="figure" class="behavior-scene">
    <div class="behavior-scene__frame">
      <video v-if="visible" ref="player" :key="url" :src="url" muted playsinline preload="metadata"
        aria-hidden="true" referrerpolicy="no-referrer" @loadedmetadata="seekPreview" @seeked="ready = true"
        @play="playing = true" @pause="playing = false" @ended="playing = false" @timeupdate="stopAtEnd"
        @error="unavailable = true" />
      <p v-if="unavailable" role="status">이 장면을 불러오지 못했어요. 아래에서 영상 재생 주소를 갱신해 주세요.</p>
      <p v-else-if="!ready" role="status">감지 장면을 불러오는 중이에요.</p>
    </div>
    <figcaption>
      <span>처음 감지 {{ timestamp }}</span>
      <AppButton type="button" variant="secondary" :disabled="!ready || unavailable"
        @click="togglePlayback">{{ playing ? '일시 정지' : '해당 구간 재생' }}</AppButton>
    </figcaption>
  </figure>
</template>

<style scoped>
.behavior-scene {
  max-width: 28rem;
  margin: 1rem 0 0;
}
.behavior-scene__frame {
  display: grid;
  place-items: center;
  min-height: 7rem;
  border-radius: .75rem;
  overflow: hidden;
  background: #16201d;
  color: white;
}
.behavior-scene__frame > * { grid-area: 1 / 1; }
.behavior-scene__frame video { width: 100%; max-height: 19rem; display: block; }
.behavior-scene__frame p { z-index: 1; padding: 1rem; margin: 0; text-align: center; background: #16201d; }
.behavior-scene figcaption {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: .75rem;
  margin-top: .5rem;
}
</style>
