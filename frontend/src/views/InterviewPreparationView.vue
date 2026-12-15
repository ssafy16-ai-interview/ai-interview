<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT, summarizePreparation } from '../features/interview/preparation'
import { useInterviewPractice } from '../features/interview/practice'

const router = useRouter()
const practice = useInterviewPractice()
const summary = ref<ReturnType<typeof summarizePreparation> | null>(null)
const summaryHeading = ref<HTMLElement | null>(null)
const formError = ref('')
const fileError = ref('')
let fileRequest = 0
onBeforeUnmount(() => { fileRequest++ })

watch(() => practice.preparation, () => {
  summary.value = null
  formError.value = ''
  practice.preparationConfirmed = false
}, { deep: true, flush: 'sync' })

async function importIntroduction(event: Event) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const request = ++fileRequest
  fileError.value = ''
  if (!file) return
  if (!/\.txt$/iu.test(file.name) || file.size > PREPARATION_TEXT_LIMIT * 4) {
    fileError.value = '16,000자 이하의 .txt 파일을 선택해 주세요.'
    return
  }
  const previous = practice.preparation.introduction
  try {
    const text = new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer()).trim()
    if (request !== fileRequest || practice.preparation.introduction !== previous) return
    if (!text || text.includes('\0') || text.length > PREPARATION_TEXT_LIMIT) {
      fileError.value = '내용이 있는 16,000자 이하의 UTF-8 텍스트 파일을 선택해 주세요.'
      return
    }
    practice.preparation.introduction = text
  } catch {
    if (request === fileRequest) fileError.value = '파일을 읽을 수 없어요. UTF-8로 저장한 .txt 파일을 선택해 주세요.'
  }
}

async function review() {
  const result = summarizePreparation(practice.preparation)
  if (!result.role) {
    formError.value = '지원 직무를 입력해 주세요.'
    return
  }
  summary.value = result
  await nextTick()
  summaryHeading.value?.focus()
}

function proceed(role: string) {
  practice.practiceRole = role
  practice.preparationConfirmed = true
  void router.push({ name: 'practice-setup' })
}
</script>

<template>
  <div class="page preparation-page">
    <div class="page-heading">
      <h1>면접 사전정보</h1>
      <p>지원 직무와 자료를 입력하고, 답변에서 짚어볼 내용을 확인해 보세요.</p>
    </div>
    <div class="preparation-grid">
      <section class="panel">
        <h2>지원 정보 입력</h2>
        <form class="form" @submit.prevent="review">
          <AppField v-model="practice.preparation.role" label="지원 직무" :maxlength="ROLE_LIMIT"
            placeholder="예: 백엔드 개발자" />
          <div class="preparation-sources">
            <label class="field">
              <span>채용공고 본문 (선택)</span>
              <textarea v-model="practice.preparation.posting" rows="8" :maxlength="PREPARATION_TEXT_LIMIT"
                placeholder="공고의 담당 업무나 지원 자격을 붙여넣으세요."></textarea>
            </label>
            <div class="preparation-introduction">
              <label class="field">
                <span>자기소개서 (선택)</span>
                <textarea v-model="practice.preparation.introduction" rows="8" :maxlength="PREPARATION_TEXT_LIMIT"
                  placeholder="자기소개서의 내용을 붙여넣으세요."></textarea>
              </label>
              <label class="field preparation-file">
                <span>자기소개서 .txt 불러오기</span>
                <input type="file" accept=".txt,text/plain" @change="importIntroduction">
              </label>
              <p v-if="fileError" class="form-error" role="alert">{{ fileError }}</p>
            </div>
          </div>
          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
          <div class="actions">
            <AppButton type="submit">핵심 내용 확인</AppButton>
            <AppButton variant="text" @click="proceed('')">사전정보 없이 연습</AppButton>
          </div>
        </form>
      </section>
      <section v-if="summary" class="panel preparation-summary">
        <h2 ref="summaryHeading" tabindex="-1">핵심 내용 확인</h2>
        <p class="muted">입력한 자료에서 면접 준비에 참고할 문장을 골랐어요.</p>
        <p class="preparation-role">{{ summary.role }}</p>
        <div>
          <h3>채용공고 주요 문장</h3>
          <ul v-if="summary.requirements.length">
            <li v-for="(sentence, index) in summary.requirements" :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">입력한 공고가 없어요.</p>
        </div>
        <div>
          <h3>자기소개서 주요 문장</h3>
          <ul v-if="summary.experiences.length">
            <li v-for="(sentence, index) in summary.experiences" :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">입력한 자기소개서가 없어요.</p>
        </div>
        <div class="actions">
          <AppButton @click="proceed(summary.role)">질문·카메라 설정으로</AppButton>
        </div>
      </section>
    </div>
  </div>
</template>
