import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { usePreviewAuth } from '../auth/preview'
import type { PracticeResult } from './practice'

export interface SavedInterview {
  id: string
  finishedAt: number
  totalSeconds: number
  rounds: PracticeResult[]
  role?: string
  title?: string
  memo?: string
}

export const INTERVIEW_TITLE_LIMIT = 100
export const INTERVIEW_MEMO_LIMIT = 2000
export const interviewDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })

export function interviewTitle(session: SavedInterview) {
  return session.title || session.rounds[0]?.question || '면접 연습'
}

function readHistory(prefix: string): SavedInterview[] {
  const storage = window.localStorage
  const records = []
  for (const key of Object.keys(storage)) {
    if (!key.startsWith(prefix)) continue
    const raw = storage.getItem(key)
    if (raw === null) continue
    const session = JSON.parse(raw) as SavedInterview
    if (!session || typeof session.id !== 'string' || !Number.isFinite(session.finishedAt)
      || !Array.isArray(session.rounds) || !session.rounds.length
      || session.rounds.some(round => !round?.language || !round.nonverbal)) {
      throw new Error('Invalid interview history')
    }
    records.push(session)
  }
  return records.sort((first, second) => second.finishedAt - first.finishedAt)
}

export const useInterviewHistory = defineStore('interview-history', () => {
  const auth = usePreviewAuth()
  const records = ref<SavedInterview[]>([])
  const unavailable = ref(false)

  function storagePrefix() {
    return auth.enabled && auth.user ? `interview-preview-history:v1:${auth.user.id}:` : null
  }

  watch(() => auth.user?.id, () => {
    const prefix = storagePrefix()
    try {
      records.value = prefix ? readHistory(prefix) : []
      unavailable.value = false
    } catch {
      records.value = []
      unavailable.value = true
    }
  }, { immediate: true, flush: 'sync' })

  function save(rounds: PracticeResult[], totalSeconds: number, role: string) {
    const prefix = storagePrefix()
    if (!prefix || !rounds.length) return null
    try {
      const session: SavedInterview = {
        id: crypto.randomUUID(),
        finishedAt: Date.now(),
        totalSeconds,
        role: role || undefined,
        rounds: rounds.map(round => ({ ...round })),
      }
      const previous = readHistory(prefix)
      window.localStorage.setItem(`${prefix}${session.id}`, JSON.stringify(session))
      records.value = [session, ...previous]
      unavailable.value = false
      return session.id
    } catch {
      return null
    }
  }

  function updateNotes(id: string, title: string, memo: string) {
    const prefix = storagePrefix()
    const nextTitle = title.trim()
    const nextMemo = memo.trim()
    if (!prefix || nextTitle.length > INTERVIEW_TITLE_LIMIT || nextMemo.length > INTERVIEW_MEMO_LIMIT) return false
    try {
      const current = readHistory(prefix)
      const session = current.find(record => record.id === id)
      if (!session) return false
      session.title = nextTitle || undefined
      session.memo = nextMemo || undefined
      window.localStorage.setItem(`${prefix}${id}`, JSON.stringify(session))
      records.value = current
      unavailable.value = false
      return true
    } catch {
      return false
    }
  }

  function remove(id: string) {
    const prefix = storagePrefix()
    if (!prefix) return false
    try {
      const current = readHistory(prefix)
      if (!current.some(record => record.id === id)) return false
      window.localStorage.removeItem(`${prefix}${id}`)
      records.value = current.filter(record => record.id !== id)
      return true
    } catch {
      return false
    }
  }

  function clear() {
    const prefix = storagePrefix()
    if (!prefix) return false
    try {
      const storage = window.localStorage
      Object.keys(storage).filter(key => key.startsWith(prefix)).forEach(key => storage.removeItem(key))
      records.value = []
      unavailable.value = false
      return true
    } catch {
      return false
    }
  }

  return { records, unavailable, save, updateNotes, remove, clear }
})
