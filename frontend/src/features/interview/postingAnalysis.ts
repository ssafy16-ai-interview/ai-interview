// 면접 사전정보의 AI 공고 분석(서버 POST /preparation/posting-analysis) 결과를 화면에 쓰는 순수 함수와 문구.
// 서버(ai-worker)가 요건·근거 문장이 공고에 실제로 있는지 검증한 결과만 받는다. 여기서는 모양만 다시 확인한다.
import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT } from './preparation.ts'

export const AI_ANALYSIS_NOTICE = '「AI로 읽기」·「AI로 면접 질문 만들기」를 누르면 공고(이미지·글)와 입력한 이력서·자기소개서 글을 외부 AI 제공자에 보내 분석해요. 이 서비스 서버에는 저장하지 않아요.'
export const AI_ANALYSIS_WAITING = 'AI가 공고를 읽고 면접 질문을 만들고 있어요. 30초쯤 걸릴 수 있어요.'
export const QUESTION_COUNT = 3

export interface PostingQuestion {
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
}

function text(value: unknown, limit: number) {
  return typeof value === 'string' ? value.trim().slice(0, limit) : ''
}

function texts(value: unknown, limit: number, count: number) {
  return Array.isArray(value) ? value.map(item => text(item, limit)).filter(Boolean).slice(0, count) : []
}

/** 서버 응답을 화면이 쓰는 모양으로 바꾼다. 빈 질문은 버리고 최대 3개만 둔다. */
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
        question: text(q.question, 300),
        requirement: text(q.requirement, 350),
        evidence: text(q.evidence, 350),
        resume_evidence: text(q.resume_evidence, 350),
      }
    }).filter(q => q.question).slice(0, QUESTION_COUNT),
  }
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
