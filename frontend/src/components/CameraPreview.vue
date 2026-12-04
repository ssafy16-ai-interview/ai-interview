<script setup lang="ts">
import { useTemplateRef, watch } from 'vue'

const props = defineProps<{ stream: MediaStream | null; hidden?: boolean }>()
const video = useTemplateRef('video')

watch([video, () => props.stream], ([element, next], _, onCleanup) => {
  if (!element) return
  element.srcObject = next
  onCleanup(() => { element.srcObject = null })
}, { flush: 'post', immediate: true })
</script>

<template>
  <div class="camera-preview">
    <video v-if="stream && !hidden" ref="video" autoplay muted playsinline aria-label="웹캠 미리보기"></video>
    <div v-else class="camera-preview-copy">
      <h2><slot name="title">카메라 미리보기</slot></h2>
      <p><slot>얼굴과 양손이 화면에 들어오게 앉아 주세요.</slot></p>
    </div>
  </div>
</template>
