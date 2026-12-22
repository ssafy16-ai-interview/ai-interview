// 면접 사전정보의 AI 공고 분석(서버 POST /preparation/posting-analysis) 결과를 화면에 쓰는 순수 함수와 문구.
// 서버(ai-worker)가 요건·근거 문장이 공고에 실제로 있는지 검증한 결과만 받는다. 여기서는 모양만 다시 확인한다.
import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT } from './preparation.ts'

export const AI_ANALYSIS_NOTICE = '「AI로 읽기」·「AI로 면접 질문 만들기」를 누르면 공고(이미지·글), 회사 이름, 지원 직무와 입력한 이력서·자기소개서 글을 외부 AI 제공자에 보내 분석해요. 이 서비스 서버에는 저장하지 않아요.'
export const AI_ANALYSIS_WAITING = 'AI 면접관이 질문 후보를 만들고, AI 면접 코치가 실제 면접에 나올 법한 질문을 골라요. 30초쯤 걸릴 수 있어요.'

/** 서버(ai-worker QuestionPlan.Type)와 같은 이름. 이 순서가 실제 면접 흐름이자 화면에 보여 주는 순서다. */
export const QUESTION_TYPES = [
  { code: 'intro', label: '자기소개', hint: '자기소개, 직무를 고른 계기, 강점' },
  { code: 'company', label: '회사·지원동기', hint: '왜 이 회사·직무인지, 입사 후 목표' },
  { code: 'job', label: '직무', hint: '공고 요건에 묶인 지식·경험·상황 질문' },
  { code: 'personality', label: '인성', hint: '협업, 갈등, 실패와 배운 점' },
  { code: 'pressure', label: '압박', hint: '반박·약점·곤란한 가정. 존댓말로 묻고 모욕하지 않아요' },
] as const
export type QuestionType = typeof QUESTION_TYPES[number]['code']
export const DEFAULT_QUESTION_TYPES: QuestionType[] = ['intro', 'company', 'job', 'personality']
/** 큰 공고 캡처는 질문 3개에 21초가 걸려(docs/research) 모델 제한 25초 안에 들도록 8개까지 둔다. */
export const QUESTION_COUNT_MIN = 1
export const QUESTION_COUNT_MAX = 8
export const DEFAULT_QUESTION_COUNT = 5
/** 공고 이미지를 보내면 옮겨 적기에 시간 대부분을 써서 서버가 5개까지만 만든다(ai-worker QuestionPlan.MAX_IMAGE_COUNT). */
export const IMAGE_QUESTION_COUNT_MAX = 5

/** 실제로 만들 질문 수. */
export function plannedQuestionCount(requested: number, hasImages: boolean) {
  return hasImages ? Math.min(requested, IMAGE_QUESTION_COUNT_MAX) : requested
}

/** 요청보다 적게 나왔을 때 화면에 보일 안내. 모자라지 않으면 빈 문자열. */
export function questionShortfall(requested: number, planned: number, made: number) {
  const notes: string[] = []
  if (planned < requested) notes.push(`공고 이미지를 AI로 읽을 때는 시간 제한 때문에 질문을 ${planned}개까지 만들어요.`)
  if (made < planned) notes.push(`${planned}개 중 검증을 통과한 ${made}개만 만들었어요. 공고에 없는 내용이나 채용에서 묻지 않는 질문은 뺐어요.`)
  return notes.join(' ')
}

/**
 * 서버 review_status 를 화면 안내로 바꾼다. REVIEWED 면 검토를 거쳤고, 검토를 못 했으면(시간 부족·실패) 그 사실을 알린다.
 * OFF(검토하지 않는 요청)나 모르는 값은 안내하지 않는다.
 */
export function reviewNotice(status: string | undefined) {
  if (status === 'REVIEWED') return 'AI 면접 코치가 후보 중에서 실제 면접에 나올 법한 질문을 골랐어요.'
  if (status && ['SKIPPED', 'TIMEOUT', 'FAILED', 'INVALID'].includes(status)) {
    return 'AI 면접 코치 검토를 마치지 못해 자동 검사만 거친 질문이에요.'
  }
  return ''
}

function questionType(value: unknown): QuestionType {
  return QUESTION_TYPES.find(type => type.code === value)?.code ?? 'job'
}

export interface PostingQuestion {
  type: QuestionType
  question: string
  requirement: string
  evidence: string
  resume_evidence: string
}

export interface PostingAnalysis {
  posting_text: string
  roles: string[]
  role: string
  requirements: string[]
  questions: PostingQuestion[]
  /** 서버가 준 검토 단계 결과(REVIEWED·OFF·SKIPPED·TIMEOUT·FAILED·INVALID). 옛 응답에는 없다. */
  review_status?: string
  /** 화면이 붙이는 값: 고른 질문 수와 실제로 만들 질문 수. */
  requested_count?: number
  planned_count?: number
}

function text(value: unknown, limit: number) {
  return typeof value === 'string' ? value.trim().slice(0, limit) : ''
}

function texts(value: unknown, limit: number, count: number) {
  return Array.isArray(value) ? value.map(item => text(item, limit)).filter(Boolean).slice(0, count) : []
}

/** 서버 응답을 화면이 쓰는 모양으로 바꾼다. 빈 질문은 버리고 최대 8개만 둔다. */
export function readPostingAnalysis(data: unknown): PostingAnalysis {
  const value = (data ?? {}) as Record<string, unknown>
  const questions = Array.isArray(value.questions) ? value.questions : []
  return {
    posting_text: text(value.posting_text, PREPARATION_TEXT_LIMIT),
    roles: texts(value.roles, ROLE_LIMIT, 5),
    role: text(value.role, ROLE_LIMIT),
    requirements: texts(value.requirements, 350, 8),
    questions: questions.map(item => {
      const q = (item ?? {}) as Record<string, unknown>
      return {
        type: questionType(q.type),
        question: text(q.question, 300),
        requirement: text(q.requirement, 350),
        evidence: text(q.evidence, 350),
        resume_evidence: text(q.resume_evidence, 350),
      }
    }).filter(q => q.question).slice(0, QUESTION_COUNT_MAX),
    ...(text(value.review_status, 20) ? { review_status: text(value.review_status, 20) } : {}),
  }
}

/** 유형별로 묶는다. index 는 analysis.questions 안의 자리(고르기 값)다. 빈 유형은 뺀다. */
export function groupQuestions(questions: PostingQuestion[]) {
  return QUESTION_TYPES.map(type => ({
    type: type.code,
    label: type.label,
    items: questions.map((question, index) => ({ question, index })).filter(item => item.question.type === type.code),
  })).filter(group => group.items.length)
}

/** 아직 연습하지 않은 첫 질문(면접 순서). 모두 연습했으면 첫 질문. */
export function nextQuestionIndex(questions: PostingQuestion[], practiced: readonly string[]) {
  const ordered = groupQuestions(questions).flatMap(group => group.items)
  return (ordered.find(item => !practiced.includes(item.question.question)) ?? ordered[0])?.index ?? 0
}

/** 이미지에서 옮긴 공고 글을 지금 본문에 합친다. 붙여넣기(append)는 이어 붙이고, 파일 선택은 바꿔 넣는다. */
export function mergePostingText(previous: string, transcribed: string, append: boolean) {
  const next = transcribed.trim()
  if (!next) return previous
  return append && previous.trim() ? `${previous.trimEnd()}\n\n${next}` : next
}

/**
 * 직무 칸에 쓸 값. 사용자가 직접 쓴 직무는 그대로 두고, 비어 있거나 자동으로 채운 값이면 AI 가 고른 직무를 쓴다.
 * AI 도 직무를 못 고르면 지금 값을 둔다.
 */
export function chooseRole(current: string, autoFilled: string, analyzed: string) {
  const typed = current.trim() && current !== autoFilled
  return typed || !analyzed ? current : analyzed
}

/** 서버 오류 코드별로, 브라우저 처리로 돌아갈 때 보여 줄 짧은 이유. */
export function analysisFallbackReason(code: string | undefined, status: number | undefined) {
  if (code === 'RATE_LIMITED') return 'AI 분석 횟수를 다 써서'
  if (code === 'ANALYSIS_IN_PROGRESS') return '앞선 AI 분석이 아직 끝나지 않아'
  if (code === 'PAYLOAD_TOO_LARGE') return '이미지가 너무 커서'
  if (code === 'INVALID_IMAGE') return '이미지를 AI가 읽지 못해'
  if (code === 'ANALYSIS_TIMEOUT' || code === 'TimeoutError') return 'AI 분석이 늦어져서'
  if (status === 401) return '로그인이 끝나서'
  return 'AI 분석을 쓸 수 없어서'
}
