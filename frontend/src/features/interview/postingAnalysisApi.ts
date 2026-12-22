import { apiRequest, EmailAuthError } from '../auth/emailApi'
import { usePreviewAuth } from '../auth/preview'
import { readPostingAnalysis } from './postingAnalysis'

/** 서버는 모델 25초 + 여유로 35초까지 기다린다. 화면은 그보다 조금 더 기다린 뒤 브라우저 처리로 돌아간다. */
const ANALYSIS_TIMEOUT_MS = 45_000

export interface PostingAnalysisInput {
  role: string
  company: string
  question_types: string[]
  question_count: number
  posting_text: string
  resume_text: string
  images: string[]
}

/** 로그인한 서버 계정만 쓴다. 실패하면 EmailAuthError(상태·코드 포함)나 시간 초과 오류를 던진다. */
export async function requestPostingAnalysis(input: PostingAnalysisInput, signal: AbortSignal) {
  const auth = usePreviewAuth()
  const send = async (token: string) => apiRequest<unknown>('/preparation/posting-analysis', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
    signal: AbortSignal.any([signal, AbortSignal.timeout(ANALYSIS_TIMEOUT_MS)]),
  })
  let data: unknown
  try {
    data = await send(await auth.getAccessToken())
  } catch (error) {
    if (!(error instanceof EmailAuthError) || error.status !== 401) throw error
    data = await send(await auth.getAccessToken(true))
  }
  return readPostingAnalysis(data)
}
