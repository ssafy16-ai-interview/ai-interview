/**
 * 잠깐 끊긴 네트워크·서버 오류에서 같은 요청을 다시 보낸다. 영상 저장(답변 종료·조각 전송)에 쓴다.
 * 12-22 운영에서 답변 종료 직후 인터넷이 끊겨 첫 조각 전송이 한 번 실패하자 그 답변을 잃었다.
 */

/** 다시 보내기 전 기다리는 시간. 온라인인데 실패할 때만 쓴다. 7번 다시 보내면 약 1분. [임시] 측정 근거 없음 */
export const RETRY_DELAYS_MS: readonly number[] = [1000, 2000, 4000, 8000, 15000, 15000, 15000]

export interface RetryOptions {
  /** 사용자가 멈춘 경우(화면을 떠남). 이 신호가 끊기면 다시 보내지 않는다. */
  signal: AbortSignal
  delays?: readonly number[]
  /** 다시 보내기 직전에 부른다. 오프라인이라 연결을 기다리면 delayMs 는 null. */
  onRetry?: (error: unknown, delayMs: number | null) => void
  isOnline?: () => boolean
  waitForOnline?: (signal: AbortSignal) => Promise<void>
  sleep?: (ms: number, signal: AbortSignal) => Promise<void>
}

/** 응답을 못 받은 실패: fetch 의 TypeError, 요청마다 건 시간 제한. 사용자가 멈춘 것은 아니다. */
export function isNetworkError(error: unknown, signal?: AbortSignal) {
  if (signal?.aborted) return false
  if (error instanceof TypeError) return true
  const name = (error as { name?: unknown } | null)?.name
  return name === 'TimeoutError' || name === 'AbortError'
}

/** 다시 보내면 될 수 있는 실패. 4xx 검증 오류(408·429 빼고)는 몇 번 보내도 같으므로 아니다. */
export function isRetryable(error: unknown, signal?: AbortSignal) {
  if (signal?.aborted) return false
  if (isNetworkError(error, signal)) return true
  const status = (error as { status?: unknown } | null)?.status
  return typeof status === 'number' && (status === 408 || status === 429 || status >= 500)
}

export async function withRetry<T>(action: () => Promise<T>, options: RetryOptions): Promise<T> {
  const { signal, delays = RETRY_DELAYS_MS, onRetry } = options
  const isOnline = options.isOnline ?? browserOnline
  const waitForOnline = options.waitForOnline ?? waitForBrowserOnline
  const sleep = options.sleep ?? abortableSleep
  let retries = 0
  for (;;) {
    signal.throwIfAborted()
    // 오프라인이면 보내 봐야 실패하므로 횟수를 쓰지 않고 연결이 돌아올 때까지 기다린다.
    if (!isOnline()) {
      await waitForOnline(signal)
      continue
    }
    try {
      return await action()
    } catch (error) {
      if (!isRetryable(error, signal)) throw error
      if (!isOnline()) {
        onRetry?.(error, null)
        continue
      }
      if (retries >= delays.length) throw error
      const delay = delays[retries++]
      onRetry?.(error, delay)
      await sleep(delay, signal)
    }
  }
}

function browserOnline() {
  return typeof navigator === 'undefined' || navigator.onLine !== false
}

function waitForBrowserOnline(signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const done = () => {
      signal.removeEventListener('abort', stop)
      globalThis.removeEventListener('online', done)
      resolve()
    }
    const stop = () => {
      globalThis.removeEventListener('online', done)
      reject(signal.reason)
    }
    globalThis.addEventListener('online', done, { once: true })
    signal.addEventListener('abort', stop, { once: true })
  })
}

function abortableSleep(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', stop)
      resolve()
    }, ms)
    const stop = () => {
      clearTimeout(timer)
      reject(signal.reason)
    }
    signal.addEventListener('abort', stop, { once: true })
  })
}
