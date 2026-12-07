import { apiRequest, EmailAuthError } from '../auth/emailApi'
import { usePreviewAuth } from '../auth/preview'

export interface ServerRound { id: string; sequence_no: number; kind: string; status: string; question_text: string }
export interface ServerSession { id: string; status: string; job_role?: string; answer_limit_sec: number; rounds: ServerRound[] }
export interface SessionSummary {
  id: string
  status: string
  created_at: string
  ended_at: string | null
  round_count: number
  ready_round_count: number
}
export interface RoundStatus {
  round_id: string
  status: string
  stages: Record<string, string>
  report_id: string | null
  elapsed_since_finish_ms: number
}
export interface ServerReport {
  report_id: string
  status: 'PARTIAL' | 'READY'
  summary: string
  strengths: string[]
  items: { id: string; category: string; observation: string; explanation: string; suggestion: string }[]
}
export interface CreatedSession { session: ServerSession; root_round: ServerRound }
export type CaptureMime = 'video/webm' | 'video/mp4'
export interface SessionInput {
  question: { source: 'CUSTOM'; text: string; category: 'GENERAL' | 'EXPERIENCE' }
  job_role?: string
  answer_limit_sec: number
}

async function request<T>(path: string, options: RequestInit = {}) {
  const auth = usePreviewAuth()
  const send = (token: string) => apiRequest<T>(path, {
    ...options, headers: { ...options.headers, Authorization: `Bearer ${token}` },
  })
  try {
    return await send(await auth.getAccessToken())
  } catch (error) {
    if (!(error instanceof EmailAuthError) || error.status !== 401) throw error
    return send(await auth.getAccessToken(true))
  }
}

export { request as sessionRequest }

export const sessionApi = {
  create: (input: SessionInput, key: string) => request<CreatedSession>('/sessions', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(input),
  }),
  detail: (id: string) => request<ServerSession>(`/sessions/${encodeURIComponent(id)}`),
  list: (filters: URLSearchParams) => request<{ items: SessionSummary[]; next_cursor: string | null }>(`/sessions?${filters}`),
  roundStatus: (id: string) => request<RoundStatus>(`/rounds/${encodeURIComponent(id)}/status`),
  report: (id: string) => request<ServerReport>(`/rounds/${encodeURIComponent(id)}/report`),
  transcript: (id: string) => request<{ spans: { span_id: string; text: string }[] }>(`/rounds/${encodeURIComponent(id)}/transcript`),
  playback: (id: string) => request<{ url: string; expires_at: string; duration_ms: number }>(`/media/${encodeURIComponent(id)}/playback`),
  startCapture: (id: string, mimeType: CaptureMime) => request<{ round_id: string; status: 'RECORDING'; started_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/start`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ video: { mime_type: mimeType } }),
    },
  ),
  endCapture: (id: string) => request<{ round_id: string; status: 'FINALIZING'; started_at: string; ended_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/end-capture`, { method: 'POST' },
  ),
  cancelRoot: (id: string) => request<{ round_id: string; status: string }>(`/rounds/${encodeURIComponent(id)}/cancel`, { method: 'POST' }),
}
