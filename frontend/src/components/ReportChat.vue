<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import AppButton from './AppButton.vue'
import { sessionRequest } from '../features/interview/sessionApi'

const props = defineProps<{ reportId: string }>()
interface Conversation { id: string }
interface Message {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  status: 'QUEUED' | 'GENERATING' | 'RETRY_WAIT' | 'COMPLETED' | 'FAILED' | 'CANCELLED'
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
let pollTimer: number | undefined
let unmounted = false
// AI 코치 답은 ai-worker 가 조금씩 저장한다. 끝날 때까지 메시지 상태를 다시 받아 이어 보여 준다.
const working = ['QUEUED', 'GENERATING', 'RETRY_WAIT']
const answering = computed(() => messages.value.some(message => working.includes(message.status)))

function schedulePoll() {
  window.clearTimeout(pollTimer)
  if (unmounted || !answering.value) return
  pollTimer = window.setTimeout(async () => {
    try {
      await Promise.all(messages.value.filter(message => working.includes(message.status)).map(async message => {
        const latest = await sessionRequest<Message>(`/chat/messages/${encodeURIComponent(message.id)}`)
        const index = messages.value.findIndex(item => item.id === latest.id)
        if (index >= 0) messages.value[index] = latest
      }))
    } catch {
      // 다음 주기에 다시 받는다
    }
    schedulePoll()
  }, 700)
}

onBeforeUnmount(() => {
  unmounted = true
  window.clearTimeout(pollTimer)
})

function speaker(message: Message) {
  if (message.role === 'USER') return '내 질문'
  if (message.model_version === 'mock-local') return '모의 답변'
  if (message.model_version?.startsWith('lexical-')) return '근거 검색 결과'
  return 'AI 코치'
}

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
  schedulePoll()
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
  if (!text || busy.value || answering.value) return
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
    <p class="muted">저장된 보고서와 면접 가이드를 근거로 답해요. 답의 [번호]는 인용 근거 순서예요.</p>
    <ol v-if="messages.length" class="report-stack" aria-live="polite">
      <li v-for="message in messages" :key="message.id">
        <strong>{{ speaker(message) }}</strong>
        <p v-if="message.content" class="answer-transcript">{{ message.content }}</p>
        <p v-if="working.includes(message.status)" class="muted" role="status">
          {{ message.status === 'RETRY_WAIT' ? '답변을 다시 만들고 있어요.' : '답변을 만드는 중이에요.' }}
        </p>
        <template v-else-if="message.role === 'ASSISTANT' && message.status === 'COMPLETED'
          && message.response_mode !== 'NO_EVIDENCE'">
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
      <AppButton type="submit" :disabled="busy || answering || !question.trim()">질문 보내기</AppButton>
      <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    </form>
  </section>
</template>
