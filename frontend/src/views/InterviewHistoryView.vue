<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import InterviewAnalysis from '../components/InterviewAnalysis.vue'
import InterviewNotesForm from '../components/InterviewNotesForm.vue'
import ServerInterviewHistory from '../components/ServerInterviewHistory.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { interviewDate, interviewTitle, useInterviewHistory, type SavedInterview } from '../features/interview/history'
import { formatTime } from '../features/interview/practice'

const history = useInterviewHistory()
const route = useRoute()
const router = useRouter()
const { isPreview } = usePreviewAuth()
const showDetail = computed(() => route.name === 'history-session')
const selected = computed(() => history.records.find(record => record.id === route.params.sessionId))
const editing = ref(false)
const notesSaved = ref(false)
const editButton = ref<HTMLButtonElement | null>(null)
const confirmDelete = ref(false)
const deleteError = ref(false)
const deleteTarget = ref<SavedInterview | null>(null)
const dateFormat = new Intl.DateTimeFormat('sv-SE', { year: 'numeric', month: '2-digit', day: '2-digit' })
const hasPartialResult = (session: (typeof history.records)[number]) => session.rounds.some(round => round.scenario === 'partial')
const fromDate = computed(() => typeof route.query.from === 'string' ? route.query.from : '')
const toDate = computed(() => typeof route.query.to === 'string' ? route.query.to : '')
const state = computed(() => typeof route.query.state === 'string' ? route.query.state : '')
const dateError = computed(() => Boolean(fromDate.value && toDate.value && fromDate.value > toDate.value))
const filteredRecords = computed(() => dateError.value ? [] : history.records.filter(session => {
  const date = dateFormat.format(session.finishedAt)
  if (fromDate.value && date < fromDate.value) return false
  if (toDate.value && date > toDate.value) return false
  if (state.value === 'partial') return hasPartialResult(session)
  return state.value !== 'ready' || !hasPartialResult(session)
}))

function updateFilter(key: 'from' | 'to' | 'state', event: Event) {
  const value = (event.target as HTMLInputElement | HTMLSelectElement).value
  void router.replace({ name: 'history', query: { ...route.query, [key]: value || undefined } })
}

function askToRemove(session: SavedInterview) {
  deleteTarget.value = session
  deleteError.value = false
  confirmDelete.value = true
}

function removeSession() {
  if (!deleteTarget.value) return
  deleteError.value = !history.remove(deleteTarget.value.id)
  if (!deleteError.value) {
    confirmDelete.value = false
    if (showDetail.value) void router.replace({ name: 'history', query: route.query })
  }
}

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
  <ServerInterviewHistory v-if="!isPreview && route.query.source !== 'preview'" />
  <div v-else class="page">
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
              · 답변 {{ selected.rounds.length }}개 · {{ formatTime(selected.totalSeconds) }}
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
              <strong>{{ round.kind === 'retry' ? '다시 답변' : round.number === 1 ? '기본 질문' : '꼬리질문' }}</strong>
              <p>{{ round.question }}</p>
            </div>
            <AppButton :to="{ name: 'history-round', params: { sessionId: selected.id, roundNumber: round.number }, query: route.query }"
              :aria-label="`${round.number}번째 답변 피드백 확인`" variant="secondary">확인</AppButton>
          </li>
        </ol>
      </section>
      <p v-else class="muted">이 면접 기록을 찾을 수 없어요.</p>
      <InterviewAnalysis v-if="selected" :session="selected" />
      <div class="actions completion-actions">
        <AppButton :to="{ name: 'history', query: route.query }" variant="secondary">내 면접 기록으로</AppButton>
        <AppButton v-if="selected" variant="danger" @click="askToRemove(selected)">이 면접 기록 삭제</AppButton>
      </div>
    </template>
    <template v-else>
      <div class="page-heading">
        <h1>내 면접 기록</h1>
        <p>이 브라우저에 저장한 연습의 질문과 피드백을 다시 볼 수 있어요.</p>
        <AppButton v-if="!isPreview" :to="{ name: 'history' }" variant="secondary">서버 면접 기록</AppButton>
      </div>
      <p v-if="history.unavailable" class="form-error" role="alert">이 브라우저에서 면접 기록을 불러올 수 없어요.</p>
      <div v-else-if="history.records.length || fromDate || toDate || state" class="report-stack history-rows">
        <section class="panel history-filters" aria-label="면접 기록 필터">
          <label class="field"><span>시작 날짜</span><input type="date" :value="fromDate" @change="updateFilter('from', $event)"></label>
          <label class="field"><span>종료 날짜</span><input type="date" :value="toDate" @change="updateFilter('to', $event)"></label>
          <label class="field"><span>결과 상태</span><select :value="state" @change="updateFilter('state', $event)">
            <option value="">전체 상태</option><option value="ready">피드백 완료</option><option value="partial">일부 결과 확인 불가</option>
          </select></label>
          <AppButton v-if="fromDate || toDate || state" :to="{ name: 'history' }" variant="secondary">필터 초기화</AppButton>
        </section>
        <p v-if="dateError" role="alert" class="form-error">종료 날짜가 시작 날짜보다 앞서 있어요.</p>
        <p v-else-if="!filteredRecords.length" class="muted">조건과 일치하는 면접 기록이 없어요.</p>
        <section v-for="session in filteredRecords" :key="session.id" class="panel history-session history-list-item">
          <div>
            <h2>{{ interviewTitle(session) }}</h2>
            <p class="muted">
              <time :datetime="new Date(session.finishedAt).toISOString()">{{ interviewDate.format(session.finishedAt) }}</time>
              · 답변 {{ session.rounds.length }}개 · {{ formatTime(session.totalSeconds) }} · {{ hasPartialResult(session) ? '일부 결과 확인 불가' : '피드백 완료' }}
            </p>
          </div>
          <div class="actions history-list-actions">
            <AppButton :to="{ name: 'history-session', params: { sessionId: session.id }, query: route.query }" variant="secondary">상세 보기</AppButton>
            <AppButton variant="danger" :aria-label="`${interviewTitle(session)} 기록 삭제`" @click="askToRemove(session)">삭제</AppButton>
          </div>
        </section>
      </div>
      <section v-else class="panel">
        <h2>저장한 면접이 없어요</h2>
        <p class="muted">첫 면접 연습을 마무리하면 이곳에서 확인할 수 있어요.</p>
        <div class="actions completion-actions"><AppButton :to="{ name: 'practice-preparation' }">면접 연습 시작</AppButton></div>
      </section>
    </template>
    <AppDialog v-model="confirmDelete" title="이 면접 기록을 삭제할까요?">
      <p v-if="deleteTarget"><strong>{{ interviewTitle(deleteTarget) }}</strong></p>
      <p>이 브라우저에 저장된 이 면접 기록의 모든 답변과 제목·메모가 삭제됩니다.</p>
      <p v-if="deleteError" role="alert" class="form-error">기록을 삭제하지 못했어요. 다시 시도해 주세요.</p>
      <template #actions>
        <AppButton variant="secondary" @click="confirmDelete = false">취소</AppButton>
        <AppButton variant="danger" @click="removeSession">기록 삭제</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
