<script setup lang="ts">
import { ref } from 'vue'
import AppButton from './AppButton.vue'
import AppDialog from './AppDialog.vue'
import { formatTime } from '../features/interview/practice'

const props = defineProps<{ src?: string; seconds: number; expired?: boolean }>()
const video = ref<HTMLVideoElement | null>(null)
const limit = Math.min(8, Math.max(1, props.seconds))
const playingExcerpt = ref(false)
const showExpired = ref(false)
const playbackError = ref(false)

async function playExcerpt() {
  if (props.expired) {
    showExpired.value = true
    return
  }
  if (!video.value) return
  video.value.currentTime = 0
  playingExcerpt.value = true
  try {
    await video.value.play()
  } catch {
    playbackError.value = true
    playingExcerpt.value = false
  }
}

function checkExcerpt() {
  if (!video.value || !playingExcerpt.value || video.value.currentTime < limit) return
  video.value.pause()
  playingExcerpt.value = false
}
</script>

<template>
  <section class="panel report-feedback">
    <h2>연습 영상</h2>
    <p v-if="!src && !expired" class="muted">재생할 녹화가 없어요. 미리보기 영상은 방금 답한 결과에서만 볼 수 있어요.</p>
    <template v-else>
      <video v-if="src && !expired" ref="video" class="report-video" :src="src" controls playsinline preload="metadata"
        @timeupdate="checkExcerpt" @pause="playingExcerpt = false" @error="playbackError = true"></video>
      <p v-if="playbackError" class="form-error" role="alert">이 브라우저에서 녹화를 재생할 수 없어요.</p>
      <div class="actions completion-actions">
        <AppButton variant="secondary" @click="playExcerpt">{{ expired ? '영상 근거 확인' : `예시 구간 재생 · 00:00–${formatTime(limit)}` }}</AppButton>
      </div>
    </template>
    <AppDialog v-model="showExpired" title="영상 근거가 만료됐어요">
      <p>만료 예시예요. 글 피드백은 계속 볼 수 있어요.</p>
    </AppDialog>
  </section>
</template>
