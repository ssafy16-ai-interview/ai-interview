<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from './AppButton.vue'
import AppDialog from './AppDialog.vue'
import { interviewDate, INTERVIEW_MEMO_LIMIT, INTERVIEW_TITLE_LIMIT } from '../features/interview/history'
import { sessionApi, type ServerSession, type SessionSummary } from '../features/interview/sessionApi'

const route = useRoute()
const router = useRouter()
const detail = ref<ServerSession>()
const entries = ref<SessionSummary[]>([])
const cursor = ref<string | null>(null)
const busy = ref(false)
const error = ref('')
const editing = ref(false)
const saving = ref(false)
const notesError = ref('')
const title = ref('')
const memo = ref('')
const deleteOpen = ref(false)
const deleteBusy = ref(false)
const deleteError = ref('')
const deleteTarget = ref<{ id: string; key: string }>()
const sessionId = computed(() => String(route.params.sessionId ?? ''))
const from = computed(() => typeof route.query.from === 'string' ? route.query.from : '')
const to = computed(() => typeof route.query.to === 'string' ? route.query.to : '')
const status = computed(() => typeof route.query.status === 'string' ? route.query.status : '')
const labels: Record<string, string> = {
  ACTIVE: '진행 중', COMPLETED: '완료', CANCELLED: '취소',
  READY: '완료', PARTIAL_READY: '언어 피드백 완료', FAILED: '분석 실패',
}
// The browser-only preview records exist only for the dev preview accounts.
const devPreview = import.meta.env.DEV
let generation = 0
const clipSeconds = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })

function duration(ms: number) {
  return `${clipSeconds.format(ms / 1_000)}초`
}

async function load(append = false) {
  const request = ++generation
  busy.value = true
  error.value = ''
  try {
    if (sessionId.value) {
      const session = await sessionApi.detail(sessionId.value)
      if (request === generation) detail.value = session
      return
    }
    if (from.value && to.value && from.value > to.value) {
      error.value = '시작 날짜는 종료 날짜보다 늦을 수 없어요.'
      return
    }
    const params = new URLSearchParams()
    if (status.value) params.set('status', status.value)
    if (from.value) params.set('created_from', new Date(`${from.value}T00:00:00`).toISOString())
    if (to.value) {
      const nextDay = new Date(`${to.value}T00:00:00`)
      nextDay.setDate(nextDay.getDate() + 1)
      params.set('created_to', nextDay.toISOString())
    }
    if (append && cursor.value) params.set('cursor', cursor.value)
    const page = await sessionApi.list(params)
    if (request !== generation) return
    entries.value = append ? [...entries.value, ...page.items] : page.items
    cursor.value = page.next_cursor
  } catch {
    if (request === generation) error.value = '기록을 불러오지 못했어요. 새로고침해 주세요.'
  } finally {
    if (request === generation) busy.value = false
  }
}

watch([sessionId, from, to, status], () => {
  detail.value = undefined
  entries.value = []
  cursor.value = null
  editing.value = false
  void load()
}, { immediate: true })

function beginNotes() {
  if (!detail.value) return
  title.value = detail.value.title ?? ''
  memo.value = detail.value.memo ?? ''
  notesError.value = ''
  editing.value = true
}

async function saveNotes() {
  const record = detail.value
  if (!record || saving.value) return
  saving.value = true
  notesError.value = ''
  try {
    const saved = await sessionApi.saveNotes(record.id, title.value, memo.value)
    if (detail.value?.id === record.id) {
      detail.value = { ...detail.value, ...saved }
      editing.value = false
    }
  } catch (failure) {
    if (detail.value?.id === record.id) {
      notesError.value = failure instanceof Error ? failure.message : '제목과 메모를 저장하지 못했어요.'
    }
  } finally {
    saving.value = false
  }
}

function askToDelete(id: string) {
  deleteTarget.value = { id, key: crypto.randomUUID() }
  deleteError.value = ''
  deleteOpen.value = true
}

async function deleteRecord() {
  const target = deleteTarget.value
  if (!target || deleteBusy.value) return
  deleteBusy.value = true
  deleteError.value = ''
  try {
    await sessionApi.delete(target.id, target.key)
    deleteOpen.value = false
    if (sessionId.value === target.id) {
      await router.replace({ name: 'history' })
    } else {
      await load()
    }
  } catch (failure) {
    deleteError.value = failure instanceof Error ? failure.message : '삭제 요청을 접수하지 못했어요.'
  } finally {
    deleteBusy.value = false
  }
}

function change(key: 'from' | 'to' | 'status', event: Event) {
  const value = (event.target as HTMLInputElement | HTMLSelectElement).value
  void router.replace({ name: 'history', query: { ...route.query, [key]: value || undefined } })
}
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>{{ sessionId ? '면접 기록 상세' : '내 면접 기록' }}</h1></div>
    <div v-if="detail?.status === 'COMPLETED' && route.query.completed === '1'" class="preview-note completion-note">
      <p>면접을 마쳤어요.</p>
      <AppButton :to="{ name: 'practice-preparation' }">새 면접 시작</AppButton>
    </div>
    <section v-if="!sessionId" class="panel history-filters" aria-label="면접 기록 필터">
      <label class="field">시작 날짜 <input type="date" :value="from" @change="change('from', $event)" /></label>
      <label class="field">종료 날짜 <input type="date" :value="to" @change="change('to', $event)" /></label>
      <label class="field">상태
        <select :value="status" @change="change('status', $event)">
          <option value="">전체 상태</option><option value="ACTIVE">진행 중</option>
          <option value="COMPLETED">완료</option><option value="CANCELLED">취소</option>
        </select>
      </label>
    </section>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <p v-if="busy" class="muted" role="status">불러오는 중이에요.</p>
    <section v-if="detail" class="panel history-session">
      <div v-if="!editing" class="history-session-heading">
        <div>
          <h2>{{ detail.title || detail.rounds[0]?.question_text || '면접 연습' }}</h2>
          <p v-if="detail.memo" class="history-memo">{{ detail.memo }}</p>
        </div>
        <div class="actions">
          <AppButton variant="secondary" @click="beginNotes">제목·메모 수정</AppButton>
          <AppButton variant="danger" @click="askToDelete(detail.id)">삭제</AppButton>
        </div>
      </div>
      <form v-else class="form interview-notes-form" @submit.prevent="saveNotes">
        <label class="field"><span>제목 <span class="field-optional">(선택)</span></span>
          <input v-model="title" :maxlength="INTERVIEW_TITLE_LIMIT" :placeholder="detail.rounds[0]?.question_text" />
        </label>
        <label class="field"><span>메모 <span class="field-optional">(선택)</span></span>
          <textarea v-model="memo" :maxlength="INTERVIEW_MEMO_LIMIT" rows="4"></textarea>
        </label>
        <div class="actions">
          <AppButton type="submit" :disabled="saving">저장</AppButton>
          <AppButton :disabled="saving" variant="secondary" @click="editing = false">취소</AppButton>
        </div>
        <p v-if="notesError" class="form-error" role="alert">{{ notesError }}</p>
      </form>
      <p v-if="detail.job_role" class="muted">{{ detail.job_role }}</p>
      <ol class="history-rounds">
        <li v-for="round in detail.rounds" :key="round.id">
          <div class="history-round-text">
            <strong>{{ labels[round.status] ?? '준비 중' }}</strong><p>{{ round.question_text }}</p>
          </div>
          <AppButton v-if="round.status === 'CREATED'" :to="{ name: 'practice-setup', query: { session: sessionId, round: round.id } }"
            variant="secondary">이어서 준비</AppButton>
          <AppButton v-else :to="{ name: 'history-round', params: { sessionId, roundNumber: round.sequence_no }, query: route.query }"
            variant="secondary">피드백 보기</AppButton>
        </li>
      </ol>
    </section>
    <section v-if="detail?.answer_duration_comparison" class="panel history-session history-session-heading">
      <div>
        <h2>같은 질문에 답한 시간</h2>
        <p class="muted">이전 {{ duration(detail.answer_duration_comparison.previous_duration_ms) }} · 이번 {{ duration(detail.answer_duration_comparison.current_duration_ms) }}</p>
        <p class="muted">이전 연습 {{ interviewDate.format(new Date(detail.answer_duration_comparison.previous_ended_at)) }}</p>
      </div>
      <AppButton :to="{ name: 'history-session', params: { sessionId: detail.answer_duration_comparison.previous_session_id }, query: route.query }"
        variant="secondary">이전 연습 보기</AppButton>
    </section>
    <AppButton v-if="sessionId" :to="{ name: 'history', query: route.query }" variant="secondary">목록으로</AppButton>
    <div v-else class="report-stack history-rows">
      <section v-for="item in entries" :key="item.id" class="panel history-session history-session-heading">
        <div>
          <h2>{{ item.title || `면접 연습` }}</h2>
          <p class="muted">{{ interviewDate.format(new Date(item.created_at)) }} · {{ labels[item.status] }} · 답변 {{ item.round_count }}개</p>
        </div>
        <div class="actions">
          <AppButton :to="{ name: 'history-session', params: { sessionId: item.id }, query: route.query }"
            variant="secondary">상세 보기</AppButton>
          <AppButton variant="danger" @click="askToDelete(item.id)">삭제</AppButton>
        </div>
      </section>
      <p v-if="!entries.length && !busy && !error" class="muted">{{ from || to || status ? '조건에 맞는 기록이 없어요.' : '아직 기록이 없어요.' }}</p>
      <div class="actions">
        <AppButton v-if="cursor" :disabled="busy" variant="secondary" @click="load(true)">더 보기</AppButton>
        <AppButton v-if="devPreview" :to="{ name: 'history', query: { source: 'preview' } }" variant="secondary">이 브라우저의 미리보기 기록</AppButton>
      </div>
    </div>
    <AppDialog v-model="deleteOpen" title="이 면접 기록을 삭제할까요?">
      <p>바로 목록에서 사라지고, 영상과 피드백은 차례로 삭제돼요.</p>
      <p v-if="deleteError" class="form-error" role="alert">{{ deleteError }}</p>
      <template #actions>
        <AppButton variant="secondary" :disabled="deleteBusy" @click="deleteOpen = false">취소</AppButton>
        <AppButton variant="danger" :disabled="deleteBusy" @click="deleteRecord">삭제</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
