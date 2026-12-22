import assert from 'node:assert/strict'
import test from 'node:test'
import { isNetworkError, isRetryable, withRetry } from '../src/features/interview/retry.ts'

class HttpError extends Error {
  constructor(status) { super(`HTTP ${status}`); this.status = status }
}

function harness({ online = () => true } = {}) {
  const sleeps = []
  const retries = []
  let waits = 0
  return {
    sleeps, retries, get waits() { return waits },
    options: (signal = new AbortController().signal) => ({
      signal,
      isOnline: online,
      sleep: async (ms) => { sleeps.push(ms) },
      waitForOnline: async () => { waits += 1 },
      onRetry: (_error, delay) => { retries.push(delay) },
    }),
  }
}

function failing(errors, value = 'ok') {
  let calls = 0
  const action = async () => {
    const error = errors[calls++]
    if (error) throw error
    return value
  }
  return { action, get calls() { return calls } }
}

test('네트워크 실패·시간 초과·5xx·408·429는 다시 보내고 4xx 검증 오류는 아니다', () => {
  assert.equal(isRetryable(new TypeError('Failed to fetch')), true)
  assert.equal(isRetryable(new DOMException('timed out', 'TimeoutError')), true)
  assert.equal(isRetryable(new DOMException('aborted', 'AbortError')), true)
  for (const status of [408, 429, 500, 502, 503, 504]) assert.equal(isRetryable(new HttpError(status)), true, status)
  for (const status of [400, 401, 403, 404, 409, 413, 422]) assert.equal(isRetryable(new HttpError(status)), false, status)
  assert.equal(isRetryable(new Error('영상 크기가 업로드 제한을 벗어났어요.')), false)
  assert.equal(isNetworkError(new HttpError(503)), false)
  assert.equal(isNetworkError(new TypeError('Failed to fetch')), true)
})

test('사용자가 멈춘 뒤의 실패는 네트워크 실패로 보지 않는다', () => {
  const controller = new AbortController()
  controller.abort()
  assert.equal(isRetryable(new DOMException('aborted', 'AbortError'), controller.signal), false)
  assert.equal(isNetworkError(new TypeError('Failed to fetch'), controller.signal), false)
})

test('네트워크 실패는 1·2·4초… 간격으로 다시 보내 성공하면 그 값을 돌려준다', async () => {
  const h = harness()
  const run = failing([new TypeError('Failed to fetch'), new DOMException('t', 'TimeoutError'), new HttpError(503)])
  assert.equal(await withRetry(run.action, { ...h.options(), delays: [1000, 2000, 4000, 8000] }), 'ok')
  assert.equal(run.calls, 4)
  assert.deepEqual(h.sleeps, [1000, 2000, 4000])
  assert.deepEqual(h.retries, [1000, 2000, 4000])
})

test('4xx 검증 오류는 다시 보내지 않고 바로 던진다', async () => {
  const h = harness()
  const error = new HttpError(422)
  const run = failing([error])
  await assert.rejects(withRetry(run.action, h.options()), error)
  assert.equal(run.calls, 1)
  assert.deepEqual(h.sleeps, [])
})

test('온라인인데 계속 실패하면 정한 횟수만 다시 보내고 마지막 오류를 던진다', async () => {
  const h = harness()
  const errors = Array.from({ length: 10 }, () => new TypeError('Failed to fetch'))
  const run = failing(errors)
  await assert.rejects(withRetry(run.action, { ...h.options(), delays: [1, 2, 3] }), errors[3])
  assert.equal(run.calls, 4)
  assert.deepEqual(h.sleeps, [1, 2, 3])
})

test('오프라인이면 보내지 않고 연결을 기다리며, 기다린 것은 횟수에 들어가지 않는다', async () => {
  const states = [false, false, true, false, true, true]
  let index = 0
  const h = harness({ online: () => states[Math.min(index++, states.length - 1)] })
  // 1) 오프라인 → 기다림 2) 아직 오프라인 → 기다림 3) 온라인 → 보냄, 실패 4) 실패 직후 오프라인 → 횟수를 쓰지 않고 처음으로
  // 5) 온라인 → 보냄, 성공. delays 가 비어 있어도(다시 보낼 횟수 0) 오프라인 실패는 끝내지 않는다.
  const run = failing([new TypeError('Failed to fetch')])
  assert.equal(await withRetry(run.action, { ...h.options(), delays: [] }), 'ok')
  assert.equal(run.calls, 2)
  assert.equal(h.waits, 2)
  assert.deepEqual(h.sleeps, [])
  assert.deepEqual(h.retries, [null])
})

test('기본 대기는 online 이벤트가 오면 이어서 보낸다', async () => {
  let online = false
  const target = new EventTarget()
  const original = { add: globalThis.addEventListener, remove: globalThis.removeEventListener }
  globalThis.addEventListener = target.addEventListener.bind(target)
  globalThis.removeEventListener = target.removeEventListener.bind(target)
  try {
    const run = failing([])
    const pending = withRetry(run.action, { signal: new AbortController().signal, isOnline: () => online })
    await new Promise(resolve => setTimeout(resolve, 10))
    assert.equal(run.calls, 0)
    online = true
    target.dispatchEvent(new Event('online'))
    assert.equal(await pending, 'ok')
    assert.equal(run.calls, 1)
  } finally {
    globalThis.addEventListener = original.add
    globalThis.removeEventListener = original.remove
  }
})

test('사용자가 멈추면 기다리던 중이어도 바로 멈춘다', async () => {
  const offline = new AbortController()
  const waiting = withRetry(async () => 'never', {
    signal: offline.signal, isOnline: () => false,
    waitForOnline: signal => new Promise((_, reject) => signal.addEventListener('abort', () => reject(signal.reason))),
  })
  offline.abort()
  await assert.rejects(waiting, { name: 'AbortError' })

  const sleeping = new AbortController()
  let calls = 0
  const backoff = withRetry(async () => { calls += 1; throw new TypeError('Failed to fetch') },
    { signal: sleeping.signal, isOnline: () => true, delays: [60_000] })
  await new Promise(resolve => setTimeout(resolve, 10))
  sleeping.abort()
  await assert.rejects(backoff, { name: 'AbortError' })
  assert.equal(calls, 1)

  const stopped = new AbortController()
  stopped.abort()
  let sent = 0
  await assert.rejects(withRetry(async () => { sent += 1 }, { signal: stopped.signal, isOnline: () => true }), { name: 'AbortError' })
  assert.equal(sent, 0)
})

test('요청 중 사용자가 멈춰 생긴 AbortError 는 다시 보내지 않는다', async () => {
  const controller = new AbortController()
  let calls = 0
  await assert.rejects(withRetry(async () => {
    calls += 1
    controller.abort()
    throw new DOMException('aborted', 'AbortError')
  }, { signal: controller.signal, isOnline: () => true, sleep: async () => {} }), { name: 'AbortError' })
  assert.equal(calls, 1)
})
