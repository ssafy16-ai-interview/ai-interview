import type { VisionTicket } from './sessionApi'

type StreamMessage = { type?: string; code?: string }

function messageFrom(event: MessageEvent): StreamMessage | undefined {
  if (typeof event.data !== 'string') return
  try {
    const data: unknown = JSON.parse(event.data)
    if (data && typeof data === 'object') return data as StreamMessage
  } catch {
    return
  }
}

function visionSocket(ticket: VisionTicket) {
  const url = new URL(ticket.ws_path, location.origin)
  if (url.origin !== location.origin || url.pathname !== '/ws/video' || url.search || url.hash) {
    throw new Error('Invalid vision path')
  }
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return new WebSocket(url)
}

export async function analyzeOriginal(ticket: VisionTicket, signal: AbortSignal) {
  signal.throwIfAborted()
  const socket = visionSocket(ticket)
  try {
    await new Promise<void>((resolve, reject) => {
      const events = new AbortController()
      const options = { signal: events.signal }
      function fail(message: string) {
        events.abort()
        reject(new Error(message))
      }
      const unavailable = () => fail('영상 분석을 완료하지 못했어요. 다시 시도해 주세요.')
      signal.addEventListener('abort', unavailable, options)
      socket.addEventListener('error', unavailable, options)
      socket.addEventListener('close', unavailable, options)
      socket.addEventListener('open', () => socket.send(JSON.stringify({ type: 'auth', ticket: ticket.ticket })), options)
      socket.addEventListener('message', event => {
        const message = messageFrom(event)
        if (message?.type === 'done') {
          events.abort()
          resolve()
        } else if (message?.type === 'error') {
          if (message.code === 'ANALYZER_BUSY') fail('분석 서버가 다른 영상을 처리 중이에요. 잠시 뒤 다시 시도해 주세요.')
          else if (message.code === 'INVALID_MP4') fail('재생 가능한 영상과 말소리가 들어 있는 MP4 파일을 선택해 주세요.')
          else unavailable()
        }
      }, options)
    })
  } finally {
    socket.close()
  }
}
