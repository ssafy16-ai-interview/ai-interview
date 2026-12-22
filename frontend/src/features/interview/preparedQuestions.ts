import { readPostingAnalysis, type PostingAnalysis } from './postingAnalysis.ts'

// AI가 만든 면접 질문과 연습한 질문, 미리 보기 설정. 실전 모드는 질문을 숨긴 채 하나씩 꺼내므로 새로고침에도
// 남아야 한다. 사전정보 초안(preparationDraft)처럼 이 탭의 sessionStorage 에만 두고, 로그인한 사용자 id 를
// 붙여 다른 계정이 읽지 못하게 하며, 로그아웃하면 main.ts 가 지운다.
const key = 'interview-prepared-questions'

export interface PreparedQuestions {
  analysis: PostingAnalysis | null
  practiced: string[]
  preview: boolean
}

type Storage = Pick<globalThis.Storage, 'getItem' | 'setItem' | 'removeItem'>

function browserStorage(): Storage | undefined {
  try {
    return window.sessionStorage
  } catch {
    return undefined
  }
}

export function readPreparedQuestions(owner: string, storage = browserStorage()): PreparedQuestions | null {
  try {
    const raw = storage?.getItem(key)
    if (!raw) return null
    const saved = JSON.parse(raw) as Record<string, unknown> | null
    if (!owner || saved?.owner !== owner) {
      storage?.removeItem(key)
      return null
    }
    const analysis = saved.analysis ? readPostingAnalysis(saved.analysis) : null
    const meta = (saved.analysis ?? {}) as Record<string, unknown>
    if (analysis && typeof meta.requested_count === 'number') analysis.requested_count = meta.requested_count
    if (analysis && typeof meta.planned_count === 'number') analysis.planned_count = meta.planned_count
    const asked = new Set(analysis?.questions.map(question => question.question) ?? [])
    const practiced = Array.isArray(saved.practiced)
      ? saved.practiced.filter((item): item is string => typeof item === 'string' && asked.has(item)) : []
    return { analysis, practiced, preview: saved.preview === true }
  } catch {
    return null
  }
}

export function writePreparedQuestions(owner: string, value: PreparedQuestions, storage = browserStorage()) {
  try {
    if (!owner || (!value.analysis && !value.preview)) {
      storage?.removeItem(key)
      return
    }
    storage?.setItem(key, JSON.stringify({ owner, ...value }))
  } catch {
    // 저장소가 없으면 메모리에만 남는다.
  }
}

export function clearPreparedQuestions(storage = browserStorage()) {
  try {
    storage?.removeItem(key)
  } catch {
    // 지울 것이 없다.
  }
}
