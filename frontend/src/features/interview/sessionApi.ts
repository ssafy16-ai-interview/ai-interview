import { apiRequest, EmailAuthError } from '../auth/emailApi'
import { usePreviewAuth } from '../auth/preview'

export interface ServerRound { id: string; sequence_no: number; kind: string; status: string; question_text: string }
export interface ServerSession {
  id: string
  status: string
  job_role?: string
  answer_limit_sec: number
  rounds: ServerRound[]
  /** AI가 공고로 만든 질문으로 시작했을 때 그 유형과 근거. 첫 질문(과 같은 질문의 다시 답변)에 해당한다. */
  prepared_question?: PreparedQuestionInfo | null
  title?: string
  memo?: string
  answer_duration_comparison?: {
    previous_session_id: string
    previous_ended_at: string
    previous_duration_ms: number
    current_duration_ms: number
  } | null
}
export interface SessionSummary {
  id: string
  status: string
  created_at: string
  ended_at: string | null
  round_count: number
  ready_round_count: number
  title?: string
}
export interface RoundStatus {
  round_id: string
  status: string
  stages: Record<string, string>
  report_id: string | null
  original_media_id?: string | null
  elapsed_since_finish_ms: number
}
export interface FollowupStatus { eligible: boolean; source_report_id: string | null; question_preview: string | null }
export type NewRoundInput =
  | { kind: 'FOLLOWUP'; parent_round_id: string; expected_report_id: string }
  | { kind: 'RETRY'; retry_of_round_id: string }
export interface BehaviorScene { source_type: 'BEHAVIOR'; start_ms: number; end_ms: number }
/** 언어 카드의 근거 발화. 서버가 저장 때 검증한 전사 구간이고, 시각은 녹화 시작 기준 전사 구간의 값이다. */
export interface TranscriptEvidence { source_type: 'TRANSCRIPT'; span_id: string; start_ms: number; end_ms: number; text: string }
export interface TranscriptSpan { span_id: string; sequence: number; start_ms: number; end_ms: number; text: string }
export interface ReportItem {
  id: string
  category: string
  observation: string
  explanation: string
  suggestion: string
  evidence?: (BehaviorScene | TranscriptEvidence)[]
  /** 비언어 카드의 지표(GAZE_AWAY 등). 언어 카드는 null. */
  metric_key?: string | null
}
/** 평가 기준 A-1 항목별 판정. 서버가 저장 때 항목·판정값을 검사했다(C-47). */
export type RubricVerdicts = Record<string, 'MET' | 'PARTIAL' | 'UNMET' | 'UNDETERMINED'>
export interface ServerReport {
  report_id: string
  status: 'PARTIAL' | 'READY'
  summary: string
  strengths: string[]
  items: ReportItem[]
  versions?: { model: string; prompt?: string; rubric?: string }
  metric_comparisons?: MetricComparison[]
  /** 이번 답변의 지표 값(C-52). ai-worker 가 READY 뒤에 붙이므로 처음엔 비어 있을 수 있다. 옛 서버는 보내지 않는다. */
  metrics?: ReportMetric[]
  /** 옛 보고서·비언어만 보고서·모의 분석은 null 이고, 화면은 종합 점수를 숨긴다. */
  rubric_verdicts?: RubricVerdicts | null
}
/** 직전 답변(같은 질문) 대비 지표. 판정 기준 검증 전에는 result 가 PENDING_CRITERIA 다. */
export interface MetricComparison {
  metric_key: string
  label: string
  unit: 'COUNT_PER_MIN' | 'RATIO' | 'RUBRIC'
  value: number | null
  baseline_value: number | null
  result: 'IMPROVED' | 'SIMILAR' | 'NEEDS_PRACTICE' | 'NOT_COMPARABLE' | 'PENDING_CRITERIA'
  /** 측정 기준(비언어 판정 규칙 등)이 바뀌어 비교하지 않았다. 이때 baseline_value 는 비어 있다(C-44). */
  definition_changed?: boolean
}
/** 보고서 지표 한 줄. 측정하지 못한 줄은 value·event_count 가 null 이다(관측 못 함 ≠ 0). */
export interface ReportMetric {
  metric_key: string
  label: string
  unit: 'COUNT_PER_MIN' | 'RATIO' | 'RUBRIC'
  status: 'MEASURED' | 'NOT_MEASURABLE' | 'FAILED'
  value: number | null
  /** 횟수 지표(COUNT_PER_MIN)의 이번 답변 횟수. 다른 단위는 null. */
  event_count: number | null
  valid_duration_ms: number
}
/** 발화가 없으면 API(ReportController.SpeechSummary)는 이 객체 전체를 null 로 보낸다. 값이 비면 화면은 0이 아니라 「측정 못 함」을 보인다. */
export interface SpeechMetrics {
  speaking_ms: number
  syllables_per_min: number
  filler_count: number
  long_silence_count: number
}
export interface PreviousAnswerComparison {
  session_id: string
  sequence_no: number
  ended_at: string
  speech_metrics: SpeechMetrics
  /** 종합 점수는 판정 기준(rubric_version)이 같을 때만 비교한다. */
  rubric_version?: string | null
  rubric_verdicts?: RubricVerdicts | null
}
export interface CreatedSession { session: ServerSession; root_round: ServerRound }
export type CaptureMime = 'video/webm' | 'video/mp4'
export interface VisionTicket { ticket: string; stream_id: string; ws_path: string }
export interface PreparedQuestionInfo { type: string; requirement?: string; evidence?: string }
export interface SessionInput {
  question: { source: 'CUSTOM'; text: string; category: 'GENERAL' | 'EXPERIENCE' }
  prepared_question?: PreparedQuestionInfo
  job_role?: string
  answer_limit_sec: number
}

async function withAccess<T>(send: (token: string) => Promise<T>) {
  const auth = usePreviewAuth()
  try {
    return await send(await auth.getAccessToken())
  } catch (error) {
    if (!(error instanceof EmailAuthError) || error.status !== 401) throw error
    return send(await auth.getAccessToken(true))
  }
}

function request<T>(path: string, options: RequestInit = {}) {
  return withAccess(token => apiRequest<T>(path, {
    ...options, headers: { ...options.headers, Authorization: `Bearer ${token}` },
  }))
}

export async function openPlayback(url: string): Promise<string> {
  if (!url.startsWith('/api/v1/media/')) return url
  return withAccess(async token => {
    const response = await fetch(url, { headers: { Authorization: `Bearer ${token}` }, cache: 'no-store' })
    if (!response.ok) throw new EmailAuthError(response.status, '저장한 영상을 불러오지 못했어요.')
    return URL.createObjectURL(await response.blob())
  })
}

export { request as sessionRequest }

export const sessionApi = {
  create: (input: SessionInput, key: string) => request<CreatedSession>('/sessions', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(input),
  }),
  detail: (id: string) => request<ServerSession>(`/sessions/${encodeURIComponent(id)}`),
  saveNotes: (id: string, title: string, memo: string) => request<{ title: string; memo: string }>(
    `/sessions/${encodeURIComponent(id)}/notes`, {
      method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ title, memo }),
    },
  ),
  delete: (id: string, key: string) => request<{ job_id: string; status_url: string }>(`/sessions/${encodeURIComponent(id)}`, {
    method: 'DELETE', headers: { 'Idempotency-Key': key },
  }),
  list: (filters: URLSearchParams) => request<{ items: SessionSummary[]; next_cursor: string | null }>(`/sessions?${filters}`),
  roundStatus: (id: string) => request<RoundStatus>(`/rounds/${encodeURIComponent(id)}/status`),
  report: (id: string) => request<ServerReport>(`/rounds/${encodeURIComponent(id)}/report`),
  transcript: (id: string) => request<{
    spans: TranscriptSpan[]
    speech_metrics?: SpeechMetrics | null
    previous_answer_comparison?: PreviousAnswerComparison | null
  }>(`/rounds/${encodeURIComponent(id)}/transcript`),
  followup: (id: string) => request<FollowupStatus>(`/rounds/${encodeURIComponent(id)}/followup-status`),
  addRound: (session: string, input: NewRoundInput, key: string) => request<ServerRound>(`/sessions/${encodeURIComponent(session)}/rounds`, {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key }, body: JSON.stringify(input),
  }),
  complete: (session: string) => request<{ id: string; status: string }>(`/sessions/${encodeURIComponent(session)}/complete`, { method: 'POST' }),
  playback: (id: string) => request<{ url: string; expires_at: string; duration_ms: number }>(`/media/${encodeURIComponent(id)}/playback`),
  /** restart: 녹화 중에 멈춘 라운드를 처음부터 다시 녹화한다(C-53). 서버가 입력 버전을 올리고 이전 시도의 전사를 지운다. */
  startCapture: (id: string, mimeType: CaptureMime, restart = false) => request<{ round_id: string; status: 'RECORDING'; started_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/start`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(restart ? { video: { mime_type: mimeType }, restart: true } : { video: { mime_type: mimeType } }),
    },
  ),
  endCapture: (id: string) => request<{ round_id: string; status: 'FINALIZING'; started_at: string; ended_at: string; input_revision: number }>(
    `/rounds/${encodeURIComponent(id)}/end-capture`, { method: 'POST' },
  ),
  visionTicket: (id: string, signal: AbortSignal, mediaId?: string,
    upload?: { bytes: number; chunkBytes: number }) => {
    const query = new URLSearchParams()
    if (mediaId) query.set('media_id', mediaId)
    if (upload) {
      query.set('upload_bytes', String(upload.bytes))
      query.set('chunk_bytes', String(upload.chunkBytes))
    }
    return request<VisionTicket>(
      `/rounds/${encodeURIComponent(id)}/vision-ticket${query.size ? `?${query}` : ''}`,
      { method: 'POST', cache: 'no-store', signal },
    )
  },
  cancelRoot: (id: string) => request<{ round_id: string; status: string }>(`/rounds/${encodeURIComponent(id)}/cancel`, { method: 'POST' }),
}
