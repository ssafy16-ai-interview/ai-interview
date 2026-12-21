<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT, suggestPosting, suggestPreparationQuestion, summarizePreparation } from '../features/interview/preparation'
import { emptyPreparationDraft } from '../features/interview/preparationDraft'
import type { PreparationFileTarget } from '../features/interview/preparationImport'
import { pastedImage } from '../features/interview/pastedImage'
import { useInterviewPractice } from '../features/interview/practice'

const router = useRouter()
const practice = useInterviewPractice()
const summary = ref<ReturnType<typeof summarizePreparation> | null>(null)
const summaryHeading = ref<HTMLElement | null>(null)
const formError = ref('')
const fileError = ref('')
const fileStatus = ref('')
const readingFile = ref(false)
const importController = new AbortController()
let lastSuggestion = suggestPosting(practice.preparation.posting).role
onBeforeUnmount(() => importController.abort())

watch(() => practice.preparation.posting, posting => {
  const suggestion = suggestPosting(posting)
  if (!practice.preparation.role.trim() || practice.preparation.role === lastSuggestion) {
    practice.preparation.role = suggestion.role
  }
  lastSuggestion = suggestion.role
  practice.preparation.requirements = suggestion.requirements.join('\n')
}, { flush: 'sync' })

watch(() => practice.preparation, () => {
  summary.value = null
  formError.value = ''
  practice.preparationConfirmed = false
}, { deep: true, flush: 'sync' })

const hasInput = computed(() => Object.values(practice.preparation).some(value => value.trim()))

function clearInput() {
  practice.preparation = emptyPreparationDraft()
  fileStatus.value = ''
  fileError.value = ''
}

const proposedQuestion = computed(() => {
  if (!summary.value) return ''
  return suggestPreparationQuestion(summary.value.role, practice.preparation.requirements,
    summary.value.experiences[0] ?? '')
})

function importFile(event: Event, target: PreparationFileTarget) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) void readFile(file, target, false)
}

/** 공고 캡처를 본문 칸에 붙여넣으면 파일 불러오기와 같은 OCR 로 읽는다. 글을 붙여넣을 때는 평소대로 둔다. */
function pastePosting(event: ClipboardEvent) {
  const image = pastedImage(event.clipboardData)
  if (!image) return
  event.preventDefault()
  if (readingFile.value) {
    fileStatus.value = '앞서 불러온 자료를 읽는 중이에요. 끝난 뒤 다시 붙여넣어 주세요.'
    return
  }
  void readFile(image, 'posting', true)
}

/** append: 붙여넣기처럼 이미 쓴 본문 뒤에 이어 붙인다. 파일 선택은 지금처럼 바꿔 넣는다. */
async function readFile(file: File, target: PreparationFileTarget, append: boolean) {
  if (readingFile.value) return
  const previous = practice.preparation[target]
  readingFile.value = true
  fileError.value = ''
  fileStatus.value = append ? '붙여넣은 이미지에서 글자를 읽고 있어요.' : '문서에서 텍스트를 읽고 있어요.'
  try {
    const { importPreparationFile } = await import('../features/interview/preparationImport')
    const text = await importPreparationFile(file, target, importController.signal)
    if (practice.preparation[target] !== previous) {
      fileStatus.value = append
        ? '읽는 중에 직접 수정한 내용을 유지했어요. 이미지를 다시 붙여넣으면 불러올 수 있어요.'
        : '읽는 중에 직접 수정한 내용을 유지했어요. 파일을 다시 선택하면 불러올 수 있어요.'
      return
    }
    const next = append && previous.trim() ? `${previous.trimEnd()}\n\n${text}` : text
    if (next.length > PREPARATION_TEXT_LIMIT) {
      fileStatus.value = ''
      fileError.value = '지금 본문과 합치면 16,000자를 넘어요. 필요한 부분만 남긴 뒤 다시 붙여넣어 주세요.'
      return
    }
    practice.preparation[target] = next
    fileStatus.value = '텍스트를 불러왔어요. 면접에 반영할 내용을 확인해 주세요.'
  } catch (error) {
    if (importController.signal.aborted) return
    fileStatus.value = ''
    const message = error instanceof Error ? error.message : ''
    fileError.value = /[가-힣]/u.test(message)
      ? message
      : '파일을 읽지 못했어요. 잠금이 없는 문서나 선명한 사진으로 다시 시도하거나 본문을 붙여넣어 주세요.'
  } finally {
    readingFile.value = false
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

function proceed(role: string, question = '') {
  practice.practiceRole = role
  practice.preparedQuestion = question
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
            <div class="preparation-introduction">
              <label class="field">
                <span>채용공고 본문 (선택)</span>
                <textarea v-model="practice.preparation.posting" rows="6" :maxlength="PREPARATION_TEXT_LIMIT"
                  placeholder="공고를 붙여넣으면 지원 직무와 주요 요건을 채워요. 공고 캡처 이미지도 여기에 붙여넣을 수 있어요(Ctrl+V)."
                  @paste="pastePosting"></textarea>
              </label>
              <label class="field preparation-file">
                <span>채용공고 사진·PDF 불러오기</span>
                <input type="file" accept=".jpg,.jpeg,.png,.webp,.pdf" :disabled="readingFile"
                  @change="importFile($event, 'posting')">
              </label>
              <label v-if="practice.preparation.posting.trim()" class="field">
                <span>주요 요건 (수정 가능)</span>
                <textarea v-model="practice.preparation.requirements" rows="4" :maxlength="PREPARATION_TEXT_LIMIT"
                  placeholder="추출 결과가 비어 있으면 중요한 요건을 입력하세요."></textarea>
              </label>
            </div>
            <div class="preparation-introduction">
              <label class="field">
                <span>이력서·자기소개서 (선택)</span>
                <textarea v-model="practice.preparation.introduction" rows="8" :maxlength="PREPARATION_TEXT_LIMIT"
                  placeholder="이력서나 자기소개서 내용을 붙여넣으세요."></textarea>
              </label>
              <label class="field preparation-file">
                <span>이력서 PDF·TXT 불러오기</span>
                <input type="file" accept=".pdf,.txt" :disabled="readingFile" @change="importFile($event, 'introduction')">
              </label>
            </div>
          </div>
          <p class="muted">파일은 브라우저에서 읽어요. 입력한 내용은 이 브라우저 탭에만 임시로 저장되고, 로그아웃하면 지워져요. 면접을 시작하면 확인한 직무와 질문이 기록돼요.</p>
          <p v-if="fileStatus" class="muted" role="status">{{ fileStatus }}</p>
          <p v-if="fileError" class="form-error" role="alert">{{ fileError }}</p>
          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="readingFile">핵심 내용 확인</AppButton>
            <AppButton variant="text" @click="proceed('')">사전정보 없이 연습</AppButton>
            <AppButton v-if="hasInput" variant="text" :disabled="readingFile" @click="clearInput">입력 내용 지우기</AppButton>
          </div>
        </form>
      </section>
      <section v-if="summary" class="panel preparation-summary">
        <h2 ref="summaryHeading" tabindex="-1">핵심 내용 확인</h2>
        <p class="muted">입력한 자료에서 면접 준비에 참고할 문장을 골랐어요.</p>
        <p class="preparation-role">{{ summary.role }}</p>
        <div>
          <h3>주요 요건</h3>
          <ul v-if="practice.preparation.requirements.trim()">
            <li v-for="(sentence, index) in practice.preparation.requirements.split('\n').filter(line => line.trim())"
              :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">확인할 공고 요건이 없어요.</p>
        </div>
        <div>
          <h3>이력서·자기소개서 주요 문장</h3>
          <ul v-if="summary.experiences.length">
            <li v-for="(sentence, index) in summary.experiences" :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">입력한 이력서·자기소개서가 없어요.</p>
        </div>
        <div>
          <h3>추천 면접 질문</h3>
          <p>{{ proposedQuestion }}</p>
        </div>
        <div class="actions">
          <AppButton :disabled="readingFile" @click="proceed(summary.role, proposedQuestion)">이 질문으로 연습 준비</AppButton>
        </div>
      </section>
    </div>
  </div>
</template>
