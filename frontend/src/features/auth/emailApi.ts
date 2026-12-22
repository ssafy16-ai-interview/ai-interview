interface ResponseData<T> { data: T }
interface TokenResponse { access_token: string; expires_in: number }
interface ApiUser { id: string; display_name: string | null; email: string | null; social_providers?: string[] }

export class EmailAuthError extends Error {
  constructor(readonly status: number, message: string, readonly code?: string,
    readonly details?: Record<string, unknown>) { super(message) }
}

export async function apiRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(`/api/v1${path}`, {
    credentials: 'same-origin', cache: 'no-store', signal: AbortSignal.timeout(8000), ...options,
  })
  if (response.status === 204) return undefined as T
  const body = await response.json().catch(() => null) as (ResponseData<T> & {
    error?: { message?: string; code?: string; details?: Record<string, unknown> }
  }) | null
  if (!response.ok || !body?.data) {
    throw new EmailAuthError(response.status, body?.error?.message ?? '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.',
      body?.error?.code, body?.error?.details)
  }
  return body.data
}

async function post<T>(path: string, body?: unknown) {
  const csrf = await apiRequest<{ token: string; header_name: string }>('/auth/csrf')
  return apiRequest<T>(`/auth/${path}`, {
    method: 'POST', headers: { [csrf.header_name]: csrf.token, ...(body === undefined ? {} : { 'Content-Type': 'application/json' }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
}

export async function withAuthLock<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request('interview-email-auth', action) : action()
}

interface SocialAccountChoice {
  confirmation_id: string
  provider: 'naver' | 'kakao'
  display_name: string | null
}

export const socialConfirmationApi = {
  get: () => apiRequest<SocialAccountChoice>('/auth/social/confirmation'),
  decide: (id: string, confirmed: boolean) =>
    post<{ location: string }>('social/confirmation', { confirmation_id: id, confirmed }),
}

export const emailApi = {
  signup: (name: string, email: string, password: string, termsAccepted: boolean, privacyAccepted: boolean) =>
    post<ApiUser>('signup', { display_name: name, email, password, terms_accepted: termsAccepted, privacy_accepted: privacyAccepted }),
  login: (email: string, password: string) => post<TokenResponse>('login', { email, password }),
  refresh: () => post<TokenResponse>('refresh'),
  logout: () => post<void>('logout'),
  me: (token: string) => apiRequest<ApiUser>('/me', { headers: { Authorization: `Bearer ${token}` } }),
  update: (token: string, name: string, current?: string, replacement?: string) => apiRequest<ApiUser>('/me', {
    method: 'PATCH', headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ display_name: name, current_password: replacement ? current : undefined, new_password: replacement || undefined }),
  }),
  remove: (token: string, key: string, current: string) => apiRequest<{ job_id: string }>('/me', {
    method: 'DELETE', headers: {
      Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', 'Idempotency-Key': key,
    },
    body: JSON.stringify({ current_password: current }),
  }),
}

export function authErrorMessage(error: unknown) {
  return error instanceof EmailAuthError ? error.message : '인증 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.'
}
