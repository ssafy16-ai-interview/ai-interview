<script setup lang="ts">
import { onMounted, ref } from 'vue'
import AppButton from './AppButton.vue'
import { sessionRequest } from '../features/interview/sessionApi'

const props = defineProps<{ reportId: string }>()
interface Conversation { id: string }
interface Message {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  response_mode: string | null
  model_version: string | null
}
interface Citation { id: string; source_type: string; title: string; excerpt: string }
const conversation = ref<Conversation>()
const messages = ref<Message[]>([])
const question = ref('')
const busy = ref(false)
const error = ref('')
const citations = ref<Record<string, Citation[]>>({})
const openedSource = ref('')
const citationError = ref('')
let pending: { question: string; key: string } | undefined

async function showSources(id: string) {
  if (openedSource.value === id) {
    openedSource.value = ''
    return
  }
  openedSource.value = id
  citationError.value = ''
  if (citations.value[id]) return
  try {
    citations.value[id] = await sessionRequest<Citation[]>(`/chat/messages/${encodeURIComponent(id)}/citations`)
  } catch {
    if (openedSource.value === id) citationError.value = '인용 근거를 불러오지 못했어요.'
  }
}

async function load() {
  if (!conversation.value) return
  const path = `/chat/conversations/${conversation.value.id}/messages`
  const all: Message[] = []
  let cursor: string | null = null
  do {
    const page: { items: Message[]; next_cursor: string | null } = await sessionRequest(
      cursor === null ? path : `${path}?cursor=${encodeURIComponent(cursor)}`,
    )
    all.push(...page.items)
    cursor = page.next_cursor
  } while (cursor !== null)
  messages.value = all
}

onMounted(async () => {
  try {
    const page = await sessionRequest<{ items: Conversation[] }>(
      `/chat/conversations?context_report_id=${encodeURIComponent(props.reportId)}`,
    )
    conversation.value = page.items[0]
    await load()
  } catch {
    error.value = '저장된 질문을 불러오지 못했어요.'
  }
})

async function send() {
  const text = question.value.trim()
  if (!text || busy.value) return
  error.value = ''
  busy.value = true
  if (pending?.question !== text) pending = { question: text, key: crypto.randomUUID() }
  try {
    conversation.value ??= await sessionRequest<Conversation>('/chat/conversations', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': props.reportId },
      body: JSON.stringify({ context_report_id: props.reportId }),
    })
    await sessionRequest(`/chat/conversations/${conversation.value.id}/messages`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': pending.key },
      body: JSON.stringify({ content: text }),
    })
    await load()
    pending = undefined
    question.value = ''
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '질문을 전송하지 못했어요.'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="panel">
    <h2>보고서에 질문하기</h2>
    <p class="muted">저장된 보고서와 면접 가이드에서 질문과 관련된 문장을 찾아 보여드려요.</p>
    <ol v-if="messages.length" class="report-stack" aria-live="polite">
      <li v-for="message in messages" :key="message.id">
        <strong>{{ message.role === 'USER' ? '내 질문' : message.model_version === 'mock-local' ? '모의 답변' : '근거 검색 결과' }}</strong>
        <p class="answer-transcript">{{ message.content }}</p>
        <template v-if="message.role === 'ASSISTANT' && message.response_mode !== 'NO_EVIDENCE'">
          <AppButton variant="secondary" :aria-expanded="openedSource === message.id" @click="showSources(message.id)">
            {{ openedSource === message.id ? '근거 접기' : '인용 근거 보기' }}
          </AppButton>
          <template v-if="openedSource === message.id">
            <p v-if="citationError" role="alert">{{ citationError }}</p>
            <ul v-else-if="citations[message.id]?.length">
              <li v-for="source in citations[message.id]" :key="source.id">
                <strong>{{ source.source_type === 'KNOWLEDGE' ? '면접 가이드' : '내 보고서' }} · {{ source.title }}</strong>
                <blockquote>{{ source.excerpt }}</blockquote>
              </li>
            </ul>
            <p v-else-if="!citations[message.id]" role="status">인용 근거를 불러오는 중이에요.</p>
          </template>
        </template>
      </li>
    </ol>
    <form class="form" @submit.prevent="send">
      <label class="field">내 질문<textarea v-model="question" rows="2" maxlength="2000" :disabled="busy"></textarea></label>
      <AppButton type="submit" :disabled="busy || !question.trim()">질문 보내기</AppButton>
      <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    </form>
  </section>
</template>
