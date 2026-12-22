import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT } from './preparation.ts'

// Posting and résumé text the user typed or imported stays in this tab's sessionStorage so a page
// change or reload does not lose it. The draft itself never leaves the browser (the privacy page promises
// that; only an explicit 「AI로 읽기」·「AI로 면접 질문 만들기」 click sends posting/résumé text for analysis),
// is tagged with the signed-in user's id so another account in the same tab cannot read it, and is
// removed when every field is empty or the user signs out.
const draftKey = 'interview-preparation-draft'

export interface PreparationDraft {
  role: string
  posting: string
  introduction: string
  requirements: string
}

type DraftStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

function browserStorage(): DraftStorage | undefined {
  try {
    return window.sessionStorage
  } catch {
    return undefined
  }
}

export function emptyPreparationDraft(): PreparationDraft {
  return { role: '', posting: '', introduction: '', requirements: '' }
}

function text(value: unknown, limit: number) {
  return typeof value === 'string' ? value.slice(0, limit) : ''
}

export function readPreparationDraft(owner: string, storage = browserStorage()): PreparationDraft | null {
  try {
    const raw = storage?.getItem(draftKey)
    if (!raw) return null
    const saved = JSON.parse(raw) as Record<string, unknown> | null
    if (!owner || saved?.owner !== owner) {
      storage?.removeItem(draftKey)
      return null
    }
    return {
      role: text(saved.role, ROLE_LIMIT),
      posting: text(saved.posting, PREPARATION_TEXT_LIMIT),
      introduction: text(saved.introduction, PREPARATION_TEXT_LIMIT),
      requirements: text(saved.requirements, PREPARATION_TEXT_LIMIT),
    }
  } catch {
    return null
  }
}

export function writePreparationDraft(owner: string, draft: PreparationDraft, storage = browserStorage()) {
  try {
    const { role, posting, introduction, requirements } = draft
    if (!owner || ![role, posting, introduction, requirements].some(value => value.trim())) {
      storage?.removeItem(draftKey)
      return
    }
    storage?.setItem(draftKey, JSON.stringify({ owner, role, posting, introduction, requirements }))
  } catch {
    // Without storage (or over quota) the draft still lives in memory until the page reloads.
  }
}

export function clearPreparationDraft(storage = browserStorage()) {
  try {
    storage?.removeItem(draftKey)
  } catch {
    // Nothing was stored.
  }
}
