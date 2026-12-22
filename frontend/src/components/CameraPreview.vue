<script setup lang="ts">
import { useTemplateRef, watch } from 'vue'

const props = defineProps<{ stream: MediaStream | null; hidden?: boolean; guide?: boolean }>()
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
    <!-- 자리 잡기 안내선. 얼굴을 자동으로 찾지는 않으며, 설명은 화면 밖 문장으로 따로 준다. -->
    <div v-if="guide && stream && !hidden" class="camera-guide" aria-hidden="true"><span></span></div>
    <div v-if="!stream || hidden" class="camera-preview-copy">
      <h2><slot name="title">카메라 미리보기</slot></h2>
      <p><slot>얼굴과 양손이 화면에 들어오게 앉아 주세요.</slot></p>
    </div>
  </div>
</template>
