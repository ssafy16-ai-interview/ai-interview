<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { EmailAuthError } from '../features/auth/emailApi'
import { COMPANY_LIMIT, PREPARATION_TEXT_LIMIT, ROLE_LIMIT, suggestPosting, suggestPreparationQuestion, summarizePreparation } from '../features/interview/preparation'
import { emptyPreparationDraft } from '../features/interview/preparationDraft'
import type { PreparationFileTarget } from '../features/interview/preparationImport'
import { pastedImage } from '../features/interview/pastedImage'
import {
  AI_ANALYSIS_NOTICE, AI_ANALYSIS_WAITING, IMAGE_QUESTION_COUNT_MAX, QUESTION_COUNT_MAX, QUESTION_COUNT_MIN, QUESTION_TYPES,
  analysisFallbackReason, chooseRole, groupQuestions, mergePostingText, nextQuestionIndex, plannedQuestionCount,
  drawQuestion, postingReader, questionShortfall, remainingQuestions, reviewNotice, typeSummary, type PostingQuestion,
} from '../features/interview/postingAnalysis'
import { readLlmConsent, recordLlmConsent, type LlmConsent } from '../features/interview/llmConsent'
import { firstBatchCount } from '../features/interview/questionFill'
import { useInterviewPractice } from '../features/interview/practice'

const router = useRouter()
const auth = usePreviewAuth()
const practice = useInterviewPractice()
// 연습을 마치고 돌아오면 앞서 AI가 만든 질문을 다시 보여 주고, 아직 연습하지 않은 질문을 먼저 고른다.
const summary = ref<ReturnType<typeof summarizePreparation> | null>(practice.preparedAnalysis
  ? { ...summarizePreparation(practice.preparation), role: practice.preparation.role.trim().slice(0, ROLE_LIMIT) }
  : null)
const summaryHeading = ref<HTMLElement | null>(null)
const formError = ref('')
const fileError = ref('')
const fileStatus = ref('')
const readingFile = ref(false)
const analyzing = ref(false)
type PostingSource = { file: File; append: boolean }
/**
 * 외부 AI 전송 동의를 기다리는 동작. 동의하기 전에는 아무 데도 보내지 않는다.
 * source: 공고 이미지·PDF(없으면 지금 글로 질문 만들기), analyze: 동의한 뒤 바로 분석할지(「AI로 읽기 켜기」는 false).
 */
const pendingAi = ref<{ source: PostingSource | null; analyze: boolean } | null>(null)
/** 지금 공고 글을 어떻게 옮겼는지. 화면에 작게 보이고 원본 확인 안내를 붙인다. */
const readBy = ref<'' | 'ai' | 'browser'>('')
const llmConsent = ref<LlmConsent | null>(null)
const consentPending = ref(false)
const analysis = computed({
  get: () => practice.preparedAnalysis,
  set: value => { practice.preparedAnalysis = value },
})
const chosenQuestion = ref(practice.preparedAnalysis
  ? nextQuestionIndex(practice.preparedAnalysis.questions, practice.practicedQuestions) : 0)
const questionCounts = Array.from({ length: QUESTION_COUNT_MAX - QUESTION_COUNT_MIN + 1 }, (_, i) => QUESTION_COUNT_MIN + i)
const importController = new AbortController()
let lastSuggestion = suggestPosting(practice.preparation.posting).role
onBeforeUnmount(() => importController.abort())

const busy = computed(() => readingFile.value || analyzing.value)
/** 실험용(미리보기) 계정은 서버로 보내지 않는다. */
const canUseAi = computed(() => Boolean(auth.user && !auth.isPreview))
/** 외부 언어 분석 동의 기록. 서버가 분석 전에 같은 기록을 다시 검사한다. 못 읽으면 동의하지 않은 것으로 본다. */
const consentLoad = canUseAi.value
  ? readLlmConsent().then(value => { llmConsent.value = value }, () => { llmConsent.value = null })
  : Promise.resolve()
const reader = computed(() => postingReader(canUseAi.value, llmConsent.value, practice.postingAiDeclined))
/** 공고가 없어도 회사 이름이나 지원 직무가 있으면 질문을 만들 수 있다. */
const canAskAi = computed(() => practice.questionTypes.length > 0
  && [practice.preparation.posting, practice.preparation.role, practice.preparation.company].some(value => value.trim()))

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
  analysis.value = null
  practice.practicedQuestions = []
  formError.value = ''
  practice.preparationConfirmed = false
}, { deep: true, flush: 'sync' })

const hasInput = computed(() => Object.values(practice.preparation).some(value => value.trim()))
const questionGroups = computed(() => groupQuestions(analysis.value?.questions ?? []))
// 나머지 질문을 만드는 중이거나 실패했으면 그 줄이 대신 알리므로 「N개 중 2개만」은 보이지 않는다.
const shortfall = computed(() => {
  const value = analysis.value
  if (!value?.requested_count) return ''
  const planned = value.planned_count ?? value.requested_count
  return questionShortfall(value.requested_count, planned, practice.questionFill ? planned : value.questions.length)
})
const reviewed = computed(() => reviewNotice(analysis.value?.review_status))
const practiced = (question: PostingQuestion) => practice.practicedQuestions.includes(question.question)

function clearInput() {
  practice.preparation = emptyPreparationDraft()
  pendingAi.value = null
  readBy.value = ''
  fileStatus.value = ''
  fileError.value = ''
}

const proposedQuestion = computed(() => {
  if (!summary.value) return ''
  return suggestPreparationQuestion(summary.value.role, practice.preparation.requirements,
    summary.value.experiences[0] ?? '')
})
const aiQuestions = computed(() => analysis.value?.questions ?? [])
const selectedQuestion = computed(() => aiQuestions.value[chosenQuestion.value]?.question || proposedQuestion.value)
const otherRoles = computed(() => {
  const role = summary.value?.role ?? ''
  return (analysis.value?.roles ?? []).filter(candidate => candidate !== role)
})

function importFile(event: Event, target: PreparationFileTarget) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (target === 'posting') choosePostingReader(file, false)
  else void readFile(file, target, false)
}

/** 공고 캡처를 본문 칸에 붙여넣으면 파일 불러오기와 같은 경로로 읽는다. 글을 붙여넣을 때는 평소대로 둔다. */
function pastePosting(event: ClipboardEvent) {
  const image = pastedImage(event.clipboardData)
  if (!image) return
  event.preventDefault()
  if (busy.value) {
    fileStatus.value = '앞 자료를 읽는 중이에요. 끝나면 다시 붙여넣어 주세요.'
    return
  }
  choosePostingReader(image, true)
}

/**
 * 공고 이미지·PDF 를 읽는 쪽을 고른다. 외부 언어 분석에 동의한 계정은 AI 로 읽고(실패하면 브라우저로 돌아감),
 * 아직 동의하지 않았으면 한 번 묻고, 이 탭에서 거절했거나 서버 계정이 아니면 브라우저에서 읽는다.
 * AI 가 표 공고를 더 잘 옮겼다(#78 실측 F1 0.880·0.927, Tesseract 0.781·0.872).
 */
async function choosePostingReader(file: File, append: boolean) {
  fileError.value = ''
  await consentLoad
  if (reader.value === 'ai') {
    void analyzeWithAi({ file, append })
  } else if (reader.value === 'ask') {
    pendingAi.value = { source: { file, append }, analyze: true }
    fileStatus.value = ''
  } else {
    void readFile(file, 'posting', append)
  }
}

/** 「AI로 면접 질문 만들기」: 동의했으면 바로, 아니면 먼저 묻는다(이 탭에서 거절했어도 직접 누르면 다시 묻는다). */
async function askAi() {
  await consentLoad
  if (llmConsent.value?.accepted) void analyzeWithAi(null)
  else pendingAi.value = { source: null, analyze: true }
}

async function acceptAi() {
  const pending = pendingAi.value
  if (!pending || consentPending.value) return
  consentPending.value = true
  fileError.value = ''
  try {
    const current = llmConsent.value ?? await readLlmConsent()
    if (!current) throw new Error('동의 항목을 불러오지 못했어요.')
    llmConsent.value = await recordLlmConsent(current, true)
    if (!llmConsent.value?.accepted) throw new Error('동의를 기록하지 못했어요.')
    practice.postingAiDeclined = false
    pendingAi.value = null
    if (pending.analyze) void analyzeWithAi(pending.source)
  } catch {
    fileError.value = '외부 AI 전송 동의를 기록하지 못해 AI로 보내지 않았어요. 잠시 뒤 다시 시도해 주세요.'
    pendingAi.value = null
    if (pending.source) void readFile(pending.source.file, 'posting', pending.source.append, '브라우저에서 읽어요. ')
  } finally {
    consentPending.value = false
  }
}

function declineAi() {
  const pending = pendingAi.value
  pendingAi.value = null
  practice.postingAiDeclined = true
  if (pending?.source) void readFile(pending.source.file, 'posting', pending.source.append)
}

/** 「브라우저에서만 읽기」로 바꾸면 동의를 철회한 기록을 남긴다(마이페이지 처리 동의와 같은 기록). */
async function turnOffAi() {
  if (!llmConsent.value || consentPending.value) return
  consentPending.value = true
  fileError.value = ''
  try {
    llmConsent.value = await recordLlmConsent(llmConsent.value, false)
    practice.postingAiDeclined = true
  } catch {
    fileError.value = '동의 철회를 기록하지 못했어요. 마이페이지 처리 동의에서 다시 시도해 주세요.'
  } finally {
    consentPending.value = false
  }
}

/** append: 붙여넣기처럼 이미 쓴 본문 뒤에 이어 붙인다. 파일 선택은 지금처럼 바꿔 넣는다. */
async function readFile(file: File, target: PreparationFileTarget, append: boolean, prefix = '') {
  if (readingFile.value) return
  const previous = practice.preparation[target]
  readingFile.value = true
  fileError.value = ''
  fileStatus.value = prefix + (append ? '이미지 글자를 읽고 있어요.' : '문서를 읽고 있어요.')
  try {
    const { importPreparationFile } = await import('../features/interview/preparationImport')
    const text = await importPreparationFile(file, target, importController.signal)
    if (practice.preparation[target] !== previous) {
      fileStatus.value = append
        ? '읽는 중에 고친 내용을 그대로 뒀어요. 다시 붙여넣으면 불러와요.'
        : '읽는 중에 고친 내용을 그대로 뒀어요. 파일을 다시 고르면 불러와요.'
      return
    }
    const next = append && previous.trim() ? `${previous.trimEnd()}\n\n${text}` : text
    if (next.length > PREPARATION_TEXT_LIMIT) {
      fileStatus.value = ''
      fileError.value = '지금 본문과 합치면 16,000자를 넘어요. 필요한 부분만 남긴 뒤 다시 붙여넣어 주세요.'
      return
    }
    practice.preparation[target] = next
    if (target === 'posting') readBy.value = 'browser'
    fileStatus.value = prefix + '글을 불러왔어요. 내용을 확인해 주세요.'
  } catch (error) {
    if (importController.signal.aborted) return
    fileStatus.value = ''
    const message = error instanceof Error ? error.message : ''
    fileError.value = /[가-힣]/u.test(message)
      ? message
      : '파일을 읽지 못했어요. 잠금 없는 문서나 선명한 사진을 쓰거나 글을 붙여넣어 주세요.'
  } finally {
    readingFile.value = false
  }
}

/**
 * 서버(외부 AI)로 공고를 분석한다. file 이 있으면 그 이미지·PDF 를, 없으면 지금 공고 본문을 보낸다.
 * 실패하거나 늦으면 브라우저 OCR(파일)이나 규칙 추출(글)로 돌아간다.
 */
async function analyzeWithAi(source: { file: File; append: boolean } | null) {
  if (busy.value || !canUseAi.value) return
  if (!practice.questionTypes.length) {
    formError.value = '질문 유형을 하나 이상 골라 주세요.'
    return
  }
  pendingAi.value = null
  analyzing.value = true
  fileError.value = ''
  formError.value = ''
  fileStatus.value = AI_ANALYSIS_WAITING
  const before = { ...practice.preparation }
  const autoRole = lastSuggestion
  const types = [...practice.questionTypes]
  try {
    // 서버는 사용자마다 분석을 한 번에 1건만 받으므로 앞선 나머지 질문 요청이 끝나기를 기다린다(끝나면 지금 목록에 붙는다).
    await practice.questionFillSettled()
    let basePosting = before.posting
    let images: string[] = []
    if (source) {
      const { preparePostingForAnalysis } = await import('../features/interview/preparationImport')
      const prepared = await preparePostingForAnalysis(source.file, importController.signal)
      images = prepared.images
      basePosting = mergePostingText(source.append ? before.posting : '', prepared.text, source.append)
    }
    const planned = plannedQuestionCount(practice.questionCount, images.length > 0)
    const { requestPostingAnalysis } = await import('../features/interview/postingAnalysisApi')
    // 먼저 2개만 만들어 바로 연습할 수 있게 하고, 나머지는 아래에서 이미지 없이 뒤에서 만든다(questionFill.ts).
    const result = await requestPostingAnalysis({
      role: before.role.trim() === autoRole ? '' : before.role.trim(),
      company: before.company.trim(),
      question_types: types,
      question_count: firstBatchCount(planned),
      posting_text: basePosting,
      resume_text: before.introduction,
      images,
    }, importController.signal)
    if (JSON.stringify(practice.preparation) !== JSON.stringify(before)) {
      fileStatus.value = '분석 중에 고친 내용을 그대로 뒀어요. 다시 누르면 지금 내용으로 만들어요.'
      return
    }
    const posting = images.length ? mergePostingText(basePosting, result.posting_text, Boolean(basePosting.trim())) : basePosting
    if (posting.length > PREPARATION_TEXT_LIMIT) throw new Error('지금 본문과 합치면 16,000자를 넘어요. 필요한 부분만 남긴 뒤 다시 시도해 주세요.')
    practice.preparation.posting = posting
    const role = chooseRole(before.role, autoRole, result.role)
    practice.preparation.role = role
    lastSuggestion = role === before.role ? lastSuggestion : role
    if (result.requirements.length) practice.preparation.requirements = result.requirements.join('\n')
    // 위의 값 변경이 요약을 지우므로 마지막에 채운다
    summary.value = { ...summarizePreparation(practice.preparation), role: role.trim().slice(0, ROLE_LIMIT) }
    analysis.value = {
      ...result,
      requested_count: practice.questionCount,
      planned_count: planned,
    }
    practice.fillQuestions({
      role: role.trim(),
      company: before.company.trim(),
      posting_text: posting,
      resume_text: before.introduction,
      question_types: types,
    })
    chosenQuestion.value = nextQuestionIndex(result.questions, [])
    if (images.length) readBy.value = 'ai'
    fileStatus.value = images.length ? 'AI가 공고를 읽고 면접 질문을 만들었어요.' : 'AI가 면접 질문을 만들었어요.'
    if (!role.trim()) formError.value = '지원 직무를 입력해 주세요.'
    await nextTick()
    summaryHeading.value?.focus()
  } catch (error) {
    if (importController.signal.aborted) return
    const status = error instanceof EmailAuthError ? error.status : undefined
    const code = error instanceof EmailAuthError ? error.code : error instanceof DOMException ? error.name : undefined
    const message = error instanceof Error && !(error instanceof EmailAuthError) && /[가-힣]/u.test(error.message)
      ? error.message : ''
    if (code === 'CONSENT_REQUIRED' && llmConsent.value) llmConsent.value = { ...llmConsent.value, accepted: false }
    const reason = message || `${analysisFallbackReason(code, status)} 브라우저에서 처리했어요.`
    analyzing.value = false
    if (source) {
      await readFile(source.file, 'posting', source.append, `${reason} `)
    } else {
      fileStatus.value = reason
      await review()
    }
  } finally {
    analyzing.value = false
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

/** 실전 모드: AI 질문을 보이지 않고 유형별 개수와 남은 수만 보인다. 「질문 미리 보기」를 켜면 지금처럼 보고 고른다. */
const hiddenMode = computed(() => aiQuestions.value.length > 0 && !practice.questionPreview)
const remaining = computed(() => remainingQuestions(aiQuestions.value, practice.practicedQuestions))
const practicedList = computed(() => aiQuestions.value.filter(item => practice.practicedQuestions.includes(item.question)))
const typeLabel = (type: string) => QUESTION_TYPES.find(item => item.code === type)?.label ?? ''

/** 남은 질문 중 하나를 무작위로(덜 연습한 유형 먼저) 꺼내 질문을 숨긴 채 연습 준비로 간다. */
function startHidden() {
  const index = drawQuestion(aiQuestions.value, practice.practicedQuestions)
  const question = aiQuestions.value[index]?.question
  if (summary.value && question) proceed(summary.value.role, question, true)
}

// 「연습함」은 여기서 세지 않는다. 면접실에서 답변 녹화를 마쳐야 센다(practice.markPracticed).
function proceed(role: string, question = '', hidden = false) {
  practice.practiceRole = role
  practice.preparedQuestion = question
  practice.preparedHidden = hidden && Boolean(question)
  practice.preparationConfirmed = true
  void router.push({ name: 'practice-setup' })
}
</script>

<template>
  <div class="page preparation-page">
    <div class="page-heading">
      <h1>면접 사전정보</h1>
      <p>직무와 자료를 넣으면 맞춤 질문을 만들어요.</p>
    </div>
    <div class="preparation-grid">
      <section class="panel">
        <h2>지원 정보</h2>
        <form class="form" @submit.prevent="review">
          <AppField v-model="practice.preparation.role" label="지원 직무" mark="required" :maxlength="ROLE_LIMIT"
            placeholder="예: 백엔드 개발자" />
          <AppField v-model="practice.preparation.company" label="지원 회사" mark="optional" :maxlength="COMPANY_LIMIT"
            placeholder="예: 면뽀" />
          <div class="preparation-sources">
            <div class="preparation-introduction">
              <label class="field">
                <span>채용공고 <span class="field-optional">(선택)</span></span>
                <textarea v-model="practice.preparation.posting" rows="6" :maxlength="PREPARATION_TEXT_LIMIT"
                  placeholder="공고 글이나 캡처 이미지를 붙여넣어 주세요(Ctrl+V)."
                  :readonly="analyzing" @paste="pastePosting"></textarea>
              </label>
              <p v-if="readBy && practice.preparation.posting.trim()" class="muted preparation-read-by">
                {{ readBy === 'ai' ? 'AI가 옮긴 글이에요.' : '브라우저가 옮긴 글이에요.' }} 원본과 다르면 고쳐 주세요.
              </p>
              <label class="field preparation-file">
                <span>공고 사진·PDF 불러오기</span>
                <input type="file" accept=".jpg,.jpeg,.png,.webp,.pdf" :disabled="busy"
                  @change="importFile($event, 'posting')">
              </label>
              <p v-if="canUseAi && !pendingAi" class="muted preparation-reader-mode">
                {{ reader === 'ai' ? '사진·캡처는 AI로 읽어요.' : '사진·캡처는 이 브라우저에서 읽어요.' }}
                <AppButton v-if="reader === 'ai'" variant="text" :disabled="busy || consentPending" @click="turnOffAi">브라우저에서만 읽기</AppButton>
                <AppButton v-else variant="text" :disabled="busy || consentPending"
                  @click="pendingAi = { source: null, analyze: false }">AI로 읽기 켜기</AppButton>
              </p>
              <div v-if="pendingAi" class="preparation-reader" role="group" aria-labelledby="posting-reader-title">
                <p id="posting-reader-title"><strong>외부 AI에 보낼까요?</strong></p>
                <p class="muted">공고(이미지·글)·회사 이름·지원 직무·이력서·자기소개서 글을 외부 AI 제공자에 보내요. 서버에는 저장하지 않아요.</p>
                <details class="preparation-details">
                  <summary>자세히</summary>
                  <p class="muted">표 공고도 칸을 섞지 않고 옮기고 질문도 함께 만들어요. 동의는 계정에 남아 다음부터 묻지 않고, 마이페이지 처리 동의(외부 언어 분석)에서 언제든 철회할 수 있어요.</p>
                </details>
                <div class="actions">
                  <AppButton :disabled="consentPending" @click="acceptAi">{{ pendingAi.analyze ? '동의하고 AI로 읽기' : '동의하기' }}</AppButton>
                  <AppButton v-if="pendingAi.source" variant="secondary" :disabled="consentPending" @click="declineAi">브라우저에서만 읽기</AppButton>
                  <AppButton variant="text" :disabled="consentPending" @click="pendingAi = null">취소</AppButton>
                </div>
              </div>
              <label v-if="practice.preparation.posting.trim()" class="field">
                <span>주요 요건</span>
                <textarea v-model="practice.preparation.requirements" rows="4" :maxlength="PREPARATION_TEXT_LIMIT"
                  :readonly="analyzing" placeholder="중요한 요건을 적어 주세요."></textarea>
              </label>
            </div>
            <div class="preparation-introduction">
              <label class="field">
                <span>이력서·자기소개서 <span class="field-optional">(선택)</span></span>
                <textarea v-model="practice.preparation.introduction" rows="8" :maxlength="PREPARATION_TEXT_LIMIT"
                  :readonly="analyzing" placeholder="내용을 붙여넣어 주세요."></textarea>
              </label>
              <label class="field preparation-file">
                <span>이력서 PDF·TXT 불러오기</span>
                <input type="file" accept=".pdf,.txt" :disabled="busy" @change="importFile($event, 'introduction')">
              </label>
            </div>
          </div>
          <fieldset v-if="canUseAi" class="preparation-options">
            <legend>AI 면접 질문</legend>
            <div class="preparation-types">
              <label v-for="type in QUESTION_TYPES" :key="type.code" class="preparation-type">
                <input v-model="practice.questionTypes" type="checkbox" :value="type.code" :disabled="busy">
                <strong>{{ type.label }}</strong>
              </label>
            </div>
            <label class="field preparation-count">
              <span>질문 수</span>
              <select v-model.number="practice.questionCount" :disabled="busy">
                <option v-for="count in questionCounts" :key="count" :value="count">{{ count }}개</option>
              </select>
            </label>
            <p class="muted">이미지 공고는 {{ IMAGE_QUESTION_COUNT_MAX }}개까지 만들어요.</p>
            <p v-if="!practice.questionTypes.length" class="form-error" role="alert">질문 유형을 하나 이상 골라 주세요.</p>
          </fieldset>
          <p v-if="canUseAi" class="muted">AI 기능은 입력한 공고(이미지·글)·이력서를 외부 AI에 보내요(동의한 계정만, 서버 저장 없음).</p>
          <details class="preparation-details">
            <summary>자세히</summary>
            <p class="muted">브라우저 글자 인식과 「핵심 내용 확인」은 이 브라우저에서만 처리해요. 입력 내용은 이 탭에만 잠시 두고 로그아웃하면 지워요. 면접을 시작하면 확인한 직무와 질문이 기록돼요.</p>
            <p v-if="canUseAi" class="muted">{{ AI_ANALYSIS_NOTICE }}</p>
          </details>
          <p v-if="fileStatus" class="muted" role="status" :aria-busy="analyzing">{{ fileStatus }}</p>
          <p v-if="fileError" class="form-error" role="alert">{{ fileError }}</p>
          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="busy">핵심 내용 확인</AppButton>
            <AppButton v-if="canUseAi" variant="secondary" :disabled="busy || !canAskAi"
              @click="askAi">{{ analyzing ? 'AI 분석 중' : 'AI로 면접 질문 만들기' }}</AppButton>
            <AppButton variant="text" @click="proceed('')">사전정보 없이 연습</AppButton>
            <AppButton v-if="hasInput" variant="text" :disabled="busy" @click="clearInput">입력 지우기</AppButton>
          </div>
        </form>
      </section>
      <section v-if="summary" class="panel preparation-summary">
        <h2 ref="summaryHeading" tabindex="-1">핵심 내용 확인</h2>
        <p class="muted">{{ analysis ? '공고에 있는 요건·근거만 쓰고, 사생활 질문은 뺐어요.' : '입력한 자료에서 고른 문장이에요.' }}</p>
        <p class="preparation-role">{{ summary.role || '지원 직무 미입력' }}</p>
        <p v-if="otherRoles.length" class="muted">공고의 다른 직무: {{ otherRoles.join(', ') }}. 지원 직무를 바꿔 다시 만들 수 있어요.</p>
        <div>
          <h3>주요 요건</h3>
          <ul v-if="practice.preparation.requirements.trim()">
            <li v-for="(sentence, index) in practice.preparation.requirements.split('\n').filter(line => line.trim())"
              :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">공고 요건이 없어요.</p>
        </div>
        <div>
          <h3>이력서·자기소개서</h3>
          <ul v-if="summary.experiences.length">
            <li v-for="(sentence, index) in summary.experiences" :key="index">{{ sentence }}</li>
          </ul>
          <p v-else class="muted">입력한 내용이 없어요.</p>
        </div>
        <label v-if="aiQuestions.length" class="preparation-preview-toggle">
          <input v-model="practice.questionPreview" type="checkbox"> 질문 미리 보고 고르기
        </label>
        <div v-if="hiddenMode" class="preparation-questions">
          <h3>실전 면접</h3>
          <p>{{ typeSummary(aiQuestions) }} 준비됐어요.</p>
          <p class="muted" role="status">{{ aiQuestions.length }}문항 중 {{ remaining }}문항 남음</p>
          <p v-if="practice.questionFill === 'filling'" class="muted" role="status">나머지 질문 만드는 중…</p>
          <p v-if="practice.questionFill === 'failed'" class="form-error preparation-fill-failed" role="alert">
            나머지 질문을 만들지 못했어요
            <AppButton variant="text" @click="practice.retryQuestionFill()">다시 만들기</AppButton>
          </p>
          <p v-if="remaining" class="muted">질문은 녹화 직전에 공개돼요.</p>
          <p v-else-if="practice.questionFill !== 'filling'" class="muted">모두 연습했어요. 「AI로 면접 질문 만들기」로 새로 만들어 주세요.</p>
          <p v-if="shortfall" class="muted">{{ shortfall }}</p>
          <details v-if="practicedList.length" class="preparation-review">
            <summary>연습한 질문 ({{ practicedList.length }})</summary>
            <ul>
              <li v-for="item in practicedList" :key="item.question">
                <span class="muted">{{ typeLabel(item.type) }}</span> {{ item.question }}
                <span v-if="item.requirement" class="muted">요건: {{ item.requirement }}</span>
                <span v-if="item.evidence" class="muted">공고 근거: “{{ item.evidence }}”</span>
              </li>
            </ul>
          </details>
        </div>
        <fieldset v-else-if="aiQuestions.length" class="preparation-questions">
          <legend><h3>질문 고르기</h3></legend>
          <p v-if="reviewed" class="muted">{{ reviewed }}</p>
          <p v-if="shortfall" class="muted" role="status">{{ shortfall }}</p>
          <p v-if="practice.questionFill === 'filling'" class="muted" role="status">나머지 질문 만드는 중…</p>
          <p v-if="practice.questionFill === 'failed'" class="form-error preparation-fill-failed" role="alert">
            나머지 질문을 만들지 못했어요
            <AppButton variant="text" @click="practice.retryQuestionFill()">다시 만들기</AppButton>
          </p>
          <div v-for="group in questionGroups" :key="group.type" class="preparation-question-group" role="group"
            :aria-labelledby="`question-group-${group.type}`">
            <h4 :id="`question-group-${group.type}`">{{ group.label }} <span class="muted">{{ group.items.length }}개</span></h4>
            <label v-for="item in group.items" :key="item.index" class="preparation-question">
              <input v-model="chosenQuestion" type="radio" name="prepared-question" :value="item.index">
              <span>
                <span class="preparation-question-text">{{ item.question.question }}</span>
                <span v-if="practiced(item.question)" class="preparation-question-done">연습함</span>
                <span v-if="item.question.requirement" class="muted">요건: {{ item.question.requirement }}</span>
                <span v-if="item.question.evidence" class="muted">공고 근거: “{{ item.question.evidence }}”</span>
                <span v-if="item.question.resume_evidence" class="muted">이력서 근거: “{{ item.question.resume_evidence }}”</span>
              </span>
            </label>
          </div>
        </fieldset>
        <div v-else>
          <h3>추천 면접 질문</h3>
          <p>{{ proposedQuestion }}</p>
        </div>
        <div class="actions">
          <AppButton v-if="hiddenMode" :disabled="busy || !remaining" @click="startHidden">실전 면접 준비</AppButton>
          <AppButton v-else :disabled="busy" @click="proceed(summary.role, selectedQuestion)">이 질문으로 연습 준비</AppButton>
        </div>
      </section>
    </div>
  </div>
</template>
