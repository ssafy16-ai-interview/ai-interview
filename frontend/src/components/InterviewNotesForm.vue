<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import AppButton from './AppButton.vue'
import {
  INTERVIEW_MEMO_LIMIT, INTERVIEW_TITLE_LIMIT, useInterviewHistory, type SavedInterview,
} from '../features/interview/history'

const props = defineProps<{ session: SavedInterview; inline?: boolean }>()
const emit = defineEmits<{ saved: []; cancel: [] }>()
const history = useInterviewHistory()
const title = ref(props.session.title ?? '')
const memo = ref(props.session.memo ?? '')
const titleInput = ref<HTMLInputElement | null>(null)
const feedback = ref<'saved' | 'failed' | null>(null)
const titlePlaceholder = props.session.rounds[0]?.question

onMounted(() => {
  if (props.inline) titleInput.value?.focus()
})

watch([title, memo], () => { feedback.value = null })

function save() {
  if (!history.updateNotes(props.session.id, title.value, memo.value)) {
    feedback.value = 'failed'
    return
  }
  feedback.value = 'saved'
  emit('saved')
}
</script>

<template>
  <form class="form interview-notes-form" @submit.prevent="save">
    <label class="field">
      <span>제목 <span class="field-optional">(선택)</span></span>
      <input ref="titleInput" v-model="title" type="text" :maxlength="INTERVIEW_TITLE_LIMIT" :placeholder="titlePlaceholder">
    </label>
    <label class="field">
      <span>메모 <span class="field-optional">(선택)</span></span>
      <textarea v-model="memo" rows="4" :maxlength="INTERVIEW_MEMO_LIMIT" placeholder="다음에 기억할 점"></textarea>
    </label>
    <div class="actions">
      <AppButton type="submit">저장</AppButton>
      <AppButton v-if="inline" variant="secondary" @click="emit('cancel')">취소</AppButton>
    </div>
    <p v-if="feedback === 'failed'" class="form-error" role="alert">저장하지 못했어요. 다시 시도해 주세요.</p>
    <p v-else-if="feedback === 'saved'" class="muted" role="status">저장했어요.</p>
  </form>
</template>
