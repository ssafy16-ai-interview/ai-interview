import { apiRequest, EmailAuthError } from '../auth/emailApi'
import { usePreviewAuth } from '../auth/preview'

interface ServerRound { id: string; kind: string; status: string; question_text: string }
export interface ServerSession { id: string; status: string; answer_limit_sec: number; rounds: ServerRound[] }
export interface CreatedSession { session: ServerSession; root_round: ServerRound }
export type CaptureMime = 'video/webm' | 'video/mp4'
export interface SessionInput {
  question: { source: 'CUSTOM'; text: string; category: 'GENERAL' | 'EXPERIENCE' }
  job_role?: string
  answer_limit_sec: number
}

export async function sessionRequest<T>(path: string, options: RequestInit = {}) {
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

export const sessionApi = {
  create: (input: SessionInput, key: string) => sessionRequest<CreatedSession>('/sessions', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(input),
  }),
  detail: (id: string) => sessionRequest<ServerSession>(`/sessions/${encodeURIComponent(id)}`),
  startCapture: (id: string, mimeType: CaptureMime) => sessionRequest<{ round_id: string; status: 'RECORDING'; started_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/start`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ video: { mime_type: mimeType } }),
    },
  ),
  endCapture: (id: string) => sessionRequest<{ round_id: string; status: 'FINALIZING'; started_at: string; ended_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/end-capture`, { method: 'POST' },
  ),
  cancelRoot: (id: string) => sessionRequest<{ round_id: string; status: string }>(`/rounds/${encodeURIComponent(id)}/cancel`, { method: 'POST' }),
}
