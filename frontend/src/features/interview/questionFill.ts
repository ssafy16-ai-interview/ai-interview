// 「AI로 면접 질문 만들기」를 두 번에 나눠 만든다. 먼저 2개를 받아 바로 연습할 수 있게 하고, 나머지는 이미지 없이
// (첫 응답이 옮긴 공고 글로) 뒤에서 만들어 같은 목록 뒤에 붙인다. 서버는 바꾸지 않는다.
import { QUESTION_COUNT_MAX, QUESTION_TYPES, type PostingAnalysis, type PostingQuestion, type QuestionType } from './postingAnalysis.ts'

/** 첫 요청에서 만들 질문 수. */
export const FIRST_BATCH_COUNT = 2

/** ai-worker QuestionPlan.REMAINDER_ORDER 와 같다. 나누어떨어지지 않는 몫을 이 순서로 준다. */
const REMAINDER_ORDER: QuestionType[] = ['job', 'company', 'personality', 'pressure', 'intro']

/** 서버(QuestionPlan.of·distribute)와 같은 방식으로 유형별 개수를 정한다. 0개인 유형은 뺀다. */
export function questionQuotas(types: readonly string[], count: number) {
  const chosen = QUESTION_TYPES.map(type => type.code).filter(code => types.includes(code))
  const order: QuestionType[] = chosen.length ? chosen : ['job']
  const quotas = new Map<QuestionType, number>(order.map(type => [type, Math.floor(count / order.length)]))
  let rest = count % order.length
  for (const type of REMAINDER_ORDER) {
    if (!rest) break
    if (quotas.has(type)) {
      quotas.set(type, quotas.get(type)! + 1)
      rest--
    }
  }
  for (const [type, quota] of quotas) if (!quota) quotas.delete(type)
  return quotas
}

/** 첫 요청의 question_count. 만들 수(planned)가 2개 이하면 그대로. */
export function firstBatchCount(planned: number) {
  return Math.min(planned, FIRST_BATCH_COUNT)
}

/**
 * 나머지 요청의 유형·개수. 전체 계획(planned 개)의 유형별 몫에서 이미 받은 질문을 빼고, 모자란 유형만 보낸다.
 * 모자란 몫을 모두 채웠으면 null.
 */
export function remainingRequest(types: readonly string[], planned: number, made: readonly PostingQuestion[]) {
  const count = Math.min(planned, QUESTION_COUNT_MAX) - made.length
  if (count <= 0) return null
  const missing = [...questionQuotas(types, planned)]
    .filter(([type, quota]) => made.filter(question => question.type === type).length < quota)
    .map(([type]) => type)
  return { question_types: missing.length ? missing : [...questionQuotas(types, planned).keys()], question_count: count }
}

/** ai-worker PostingAnalysisValidator.normalize 와 같다: NFKC, 소문자, 글자·숫자만. */
export function normalizeQuestion(text: string) {
  return [...text.normalize('NFKC').toLowerCase()].filter(char => /[\p{L}\p{N}]/u.test(char)).join('')
}

function bigrams(text: string) {
  const chars = [...text]
  const counts = new Map<string, number>()
  for (let i = 0; i + 1 < chars.length; i++) {
    const gram = chars[i]! + chars[i + 1]!
    counts.set(gram, (counts.get(gram) ?? 0) + 1)
  }
  return counts
}

/** 글자 2-gram F1(ai-worker 측정용 bigramF1 과 같은 정의). */
export function bigramF1(a: string, b: string) {
  const left = bigrams(a)
  const right = bigrams(b)
  let overlap = 0
  for (const [gram, count] of left) overlap += Math.min(count, right.get(gram) ?? 0)
  const na = [...left.values()].reduce((sum, value) => sum + value, 0)
  const nb = [...right.values()].reduce((sum, value) => sum + value, 0)
  if (!na || !nb || !overlap) return 0
  const precision = overlap / nb
  const recall = overlap / na
  return 2 * precision * recall / (precision + recall)
}

/** 서버 QuestionOverlap.SIMILAR_F1 과 같은 기준. */
export const SIMILAR_F1 = 0.6

/** 이미 있는 질문과 같거나(정규화 후) 비슷한(2-gram F1 0.6 이상) 질문을 뺀다. 새 질문끼리도 같은 기준으로 뺀다. */
export function newQuestions(existing: readonly PostingQuestion[], incoming: readonly PostingQuestion[]) {
  const kept: string[] = existing.map(question => normalizeQuestion(question.question))
  const out: PostingQuestion[] = []
  for (const question of incoming) {
    const text = normalizeQuestion(question.question)
    if (!text || kept.some(other => other === text || bigramF1(other, text) >= SIMILAR_F1)) continue
    kept.push(text)
    out.push(question)
  }
  return out
}

/**
 * 나머지 질문을 목록 뒤에 붙인다. 있던 질문의 자리(index)는 그대로라 고른 질문·연습함이 바뀌지 않는다.
 * 전체는 처음 계획한 수(planned_count)를 넘기지 않는다. 검토를 못 한 응답이 섞이면 그 상태를 알린다.
 */
export function appendQuestions(analysis: PostingAnalysis, more: PostingAnalysis): PostingAnalysis {
  const limit = Math.min(analysis.planned_count ?? QUESTION_COUNT_MAX, QUESTION_COUNT_MAX)
  const added = newQuestions(analysis.questions, more.questions).slice(0, Math.max(0, limit - analysis.questions.length))
  const unreviewed = more.review_status && !['REVIEWED', 'OFF'].includes(more.review_status)
  return {
    ...analysis,
    questions: [...analysis.questions, ...added],
    ...(unreviewed ? { review_status: more.review_status } : {}),
  }
}
