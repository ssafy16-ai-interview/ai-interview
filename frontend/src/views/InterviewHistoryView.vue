<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import InterviewNotesForm from '../components/InterviewNotesForm.vue'
import { interviewDate, interviewTitle, useInterviewHistory } from '../features/interview/history'
import { formatTime } from '../features/interview/practice'

const history = useInterviewHistory()
const route = useRoute()
const showDetail = computed(() => route.name === 'history-session')
const selected = computed(() => history.records.find(record => record.id === route.params.sessionId))
const editing = ref(false)
const notesSaved = ref(false)
const editButton = ref<HTMLButtonElement | null>(null)

watch(() => selected.value?.id, () => {
  editing.value = false
  notesSaved.value = false
})

function editNotes() {
  notesSaved.value = false
  editing.value = true
}

async function closeEditor(saved: boolean) {
  editing.value = false
  notesSaved.value = saved
  await nextTick()
  editButton.value?.focus()
}
</script>

<template>
  <div class="page">
    <template v-if="showDetail">
      <div class="page-heading"><h1>면접 기록 상세</h1></div>
      <p v-if="history.unavailable" class="form-error" role="alert">이 브라우저에서 면접 기록을 불러올 수 없어요.</p>
      <section v-else-if="selected" class="panel history-session">
        <div class="history-session-heading">
          <div class="history-session-summary">
            <InterviewNotesForm v-if="editing" :key="selected.id" :session="selected" inline
              @saved="closeEditor(true)" @cancel="closeEditor(false)" />
            <template v-else>
              <h2>{{ interviewTitle(selected) }}</h2>
              <p v-if="selected.memo" class="history-memo">{{ selected.memo }}</p>
            </template>
            <p v-if="selected.role" class="muted">지원 직무 · {{ selected.role }}</p>
            <p class="muted">
              <time :datetime="new Date(selected.finishedAt).toISOString()">{{ interviewDate.format(selected.finishedAt) }}</time>
              · 질문 {{ selected.rounds.length }}개 · {{ formatTime(selected.totalSeconds) }}
            </p>
            <p v-if="notesSaved" class="muted" role="status">제목과 메모를 저장했어요.</p>
          </div>
          <button v-if="!editing" ref="editButton" type="button" class="button button--secondary" @click="editNotes">
            제목·메모 수정
          </button>
        </div>
        <ol class="history-rounds">
          <li v-for="round in selected.rounds" :key="round.number">
            <div class="history-round-text">
              <strong>{{ round.number === 1 ? '기본 질문' : `꼬리질문 ${round.number - 1}` }}</strong>
              <p>{{ round.question }}</p>
            </div>
            <AppButton :to="{ name: 'history-round', params: { sessionId: selected.id, roundNumber: round.number } }"
              :aria-label="round.number === 1 ? '기본 질문 피드백 확인' : `꼬리질문 ${round.number - 1} 피드백 확인`" variant="secondary">확인</AppButton>
          </li>
        </ol>
      </section>
      <p v-else class="muted">이 세션의 기록을 찾을 수 없어요.</p>
      <div class="actions completion-actions"><AppButton :to="{ name: 'history' }" variant="secondary">내 면접 기록으로</AppButton></div>
    </template>
    <template v-else>
      <div class="page-heading">
        <h1>내 면접 기록</h1>
        <p>이 브라우저에 저장한 연습의 질문과 피드백을 다시 볼 수 있어요.</p>
      </div>
      <p v-if="history.unavailable" class="form-error" role="alert">이 브라우저에서 면접 기록을 불러올 수 없어요.</p>
      <div v-else-if="history.records.length" class="report-stack">
        <section v-for="session in history.records" :key="session.id" class="panel history-session history-list-item">
          <div>
            <h2>{{ interviewTitle(session) }}</h2>
            <p class="muted">
              <time :datetime="new Date(session.finishedAt).toISOString()">{{ interviewDate.format(session.finishedAt) }}</time>
              · 질문 {{ session.rounds.length }}개 · {{ formatTime(session.totalSeconds) }}
            </p>
          </div>
          <AppButton :to="{ name: 'history-session', params: { sessionId: session.id } }" variant="secondary">상세 보기</AppButton>
        </section>
      </div>
      <section v-else class="panel">
        <h2>저장한 면접이 없어요</h2>
        <p class="muted">첫 면접 연습을 마무리하면 이곳에서 확인할 수 있어요.</p>
        <div class="actions completion-actions"><AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton></div>
      </section>
    </template>
  </div>
</template>
