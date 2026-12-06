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
}

export const interviewDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })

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
    if (!prefix || !rounds.length) return false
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
      return true
    } catch {
      return false
    }
  }

  return { records, unavailable, save }
})
