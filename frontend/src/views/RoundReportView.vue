<script setup lang="ts">
import { ref, useTemplateRef } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import { exampleFeedback, exampleTakeaway } from '../features/interview/exampleFeedback'
import { formatTime, useInterviewPractice } from '../features/interview/practice'

const practice = useInterviewPractice()
const router = useRouter()
const selected = ref(0)
const tabs = useTemplateRef<HTMLButtonElement[]>('report-tabs')

function moveTab(event: KeyboardEvent) {
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight' && event.key !== 'Home' && event.key !== 'End') return
  const count = exampleFeedback.length
  const index = {
    ArrowLeft: (selected.value + count - 1) % count,
    ArrowRight: (selected.value + 1) % count,
    Home: 0,
    End: count - 1,
  }[event.key]
  event.preventDefault()
  selected.value = index
  tabs.value?.[index]?.focus()
}

function finish() {
  if (practice.finishSession()) void router.push({ name: 'practice-complete' })
}
</script>

<template>
  <div v-if="practice.result" class="page">
    <div class="page-heading">
      <h1>내 답변을 한 번 더 돌아볼까요?</h1>
      <p>기본 질문 1 · 연습 시간 {{ formatTime(practice.result.durationSeconds) }}</p>
    </div>
    <p class="preview-note report-notice"><strong>예시 데이터</strong> · 아래 피드백과 답변 전문은 실제 답변을 분석한 결과가 아니에요.</p>
    <div class="report-grid">
      <section class="report-stack" aria-label="질문별 결과">
        <div class="actions" role="tablist" aria-label="피드백 종류" @keydown="moveTab">
          <button v-for="(tab, index) in exampleFeedback" :id="'report-tab-' + tab.key" :key="tab.key"
            ref="report-tabs" type="button" role="tab" class="button"
            :class="index === selected ? 'button--primary' : 'button--secondary'"
            :aria-controls="'report-panel-' + tab.key" :aria-selected="index === selected"
            :tabindex="index === selected ? 0 : -1" @click="selected = index">{{ tab.label }}</button>
        </div>
        <div class="report-evidence">
          <h2>이번 연습의 질문</h2>
          <p class="report-question">{{ practice.result.question }}</p>
          <p class="report-evidence-note">이 연습의 영상은 저장되지 않아 재생할 수 없어요.</p>
        </div>
        <section v-for="(tab, index) in exampleFeedback" v-show="index === selected" :id="'report-panel-' + tab.key"
          :key="tab.key" class="panel report-feedback" role="tabpanel" tabindex="0"
          :aria-labelledby="'report-tab-' + tab.key">
          <h2>{{ tab.title }}</h2>
          <p>{{ tab.text }}</p>
          <p class="muted">{{ tab.note }}</p>
        </section>
        <div class="actions">
          <AppButton @click="finish">{{ practice.sessionFinished ? '세션 종료 화면으로' : '면접 마무리' }}</AppButton>
        </div>
      </section>
      <aside class="panel report-coach" aria-label="면접 코치 예시">
        <h2>AI 면접 코치</h2>
        <p class="muted">피드백을 바탕으로 답변을 다듬는 예시예요.</p>
        <div class="coach-example">
          <h3>예시 질문</h3>
          <p>경험을 더 구체적으로 말하려면 어떻게 해야 하나요?</p>
        </div>
        <p>{{ exampleTakeaway }}</p>
      </aside>
    </div>
  </div>
</template>
