<script setup lang="ts">
import { ref, useTemplateRef, watch } from 'vue'
import type { FaceFinder } from '../features/interview/faceDetector'
import { createSettledFit, DETECT_INTERVAL_MS, faceToView, judgeFace, type FaceFit } from '../features/interview/faceGuide'

const props = defineProps<{ stream: MediaStream | null; hidden?: boolean; guide?: boolean }>()
// 점선 안내가 있을 때만 얼굴 위치 판정을 알린다. null이면 판정 전이거나 검출을 쓸 수 없다.
const emit = defineEmits<{ fit: [FaceFit | null] }>()
const video = useTemplateRef('video')
const guideShape = useTemplateRef('guideShape')
const fit = ref<FaceFit | null>(null)

watch([video, () => props.stream], ([element, next], _, onCleanup) => {
  if (!element) return
  element.srcObject = next
  onCleanup(() => { element.srcObject = null })
}, { flush: 'post', immediate: true })

watch(fit, next => emit('fit', next))

// 얼굴 검출은 점선 안내가 보이는 동안만 돈다. 장치를 끄거나 화면을 떠나면 멈추고 모델을 해제한다.
watch(() => props.guide ? video.value : null, (element, _, onCleanup) => {
  fit.value = null
  if (!element) return
  let stopped = false
  let timer = 0
  let finder: FaceFinder | undefined
  const settled = createSettledFit()
  const stop = () => {
    stopped = true
    window.clearTimeout(timer)
    finder?.close()
    finder = undefined
  }
  const judge = (found: FaceFinder) => {
    const shape = guideShape.value
    if (!shape || document.hidden || element.readyState < HTMLMediaElement.HAVE_CURRENT_DATA || !element.videoWidth) return
    const now = performance.now()
    const view = element.getBoundingClientRect()
    const ring = shape.getBoundingClientRect()
    const guide = { x: ring.x - view.x, y: ring.y - view.y, width: ring.width, height: ring.height }
    const size = { width: element.videoWidth, height: element.videoHeight }
    const faces = found.detect(element, now).map(face => faceToView(face, size, view))
    fit.value = settled.feed(judgeFace(faces, guide), now)
  }
  const tick = () => {
    if (stopped || !finder) return
    try {
      judge(finder)
    } catch (error) {
      console.warn('얼굴 위치 안내를 멈춥니다.', error)
      stop()
      fit.value = null
      return
    }
    timer = window.setTimeout(tick, DETECT_INTERVAL_MS)
  }
  import('../features/interview/faceDetector')
    .then(module => module.createFaceFinder())
    .then(created => {
      if (stopped) return created.close()
      finder = created
      tick()
    })
    .catch(error => { if (!stopped) console.warn('얼굴 위치 안내를 켜지 못해 점선만 보입니다.', error) })
  onCleanup(stop)
}, { flush: 'post', immediate: true })
</script>

<template>
  <div class="camera-preview">
    <video v-if="stream && !hidden" ref="video" autoplay muted playsinline aria-label="웹캠 미리보기"></video>
    <!-- 자리 잡기 안내선. 얼굴 위치 판정은 색으로만 보이고, 같은 내용을 화면 밖 문장(fit 이벤트)으로 따로 준다. -->
    <div v-if="guide && stream && !hidden" class="camera-guide" :class="fit && (fit === 'inside' ? 'is-inside' : 'is-outside')" aria-hidden="true">
      <span ref="guideShape"></span>
    </div>
    <div v-if="!stream || hidden" class="camera-preview-copy">
      <h2><slot name="title">카메라 미리보기</slot></h2>
      <p><slot>얼굴과 양손이 화면에 들어오게 앉아 주세요.</slot></p>
    </div>
  </div>
</template>
