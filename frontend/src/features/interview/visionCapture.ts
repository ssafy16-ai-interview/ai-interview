// The production CSP allows same-origin scripts, so Vite must emit this as a file.
import workletUrl from './visionAudio.worklet.js?url&no-inline'
import type { VisionTicket } from './sessionApi'
import { frameEncoder } from './visionEncoder'
import { VisionRefusedError } from './visionRefusal'

const MAX_FRAME_BYTES = 256 * 1024
const MAX_BUFFERED = 512 * 1024
const FRAME_INTERVAL = 100

export async function prepareVision(
  stream: MediaStream, ticket: VisionTicket, signal: AbortSignal, interrupted: () => void,
) {
  if (ticket.ws_path !== '/ws/video') throw new Error('Unexpected Vision endpoint')
  const endpoint = new URL(ticket.ws_path, window.location.origin)
  endpoint.protocol = endpoint.protocol === 'https:' ? 'wss:' : 'ws:'
  const context = new AudioContext({ sampleRate: 16000 })
  const camera = document.createElement('video')
  camera.srcObject = stream
  camera.muted = true
  camera.playsInline = true
  const canvas = document.createElement('canvas')
  const paint = canvas.getContext('2d')
  const encoder = frameEncoder(canvas)
  let socket: WebSocket | undefined
  let processor: AudioWorkletNode | undefined
  let frameTimer: number | undefined
  let closeTimer: number | undefined
  let closed = false
  let finishing = false
  let ended = false
  let cancelled = false
  let sequence = 0
  let audioSequence = 0
  let encoding = false
  let flushed: (() => void) | undefined

  function close() {
    if (closed) return
    closed = true
    window.clearInterval(frameTimer)
    window.clearTimeout(closeTimer)
    signal.removeEventListener('abort', abort)
    if (processor) processor.port.onmessage = null
    encoder.close()
    camera.pause()
    camera.srcObject = null
    void context.close().catch(() => {})
    socket?.close()
    flushed?.()
  }

  function abort() {
    if (ended) return
    cancelled = true
    close()
  }

  function sendPair(header: object, data: Blob | ArrayBuffer) {
    if (socket?.readyState !== WebSocket.OPEN || ended) return
    socket.send(JSON.stringify(header))
    socket.send(data)
  }

  try {
    signal.throwIfAborted()
    signal.addEventListener('abort', abort, { once: true })
    if (!paint || context.sampleRate !== 16000) throw new Error('Analysis capture unavailable')
    await Promise.all([context.audioWorklet.addModule(workletUrl), context.resume(), camera.play()])
    signal.throwIfAborted()
    const microphone = context.createMediaStreamSource(stream)
    const audio = new AudioWorkletNode(context, 'interview-pcm', { channelCount: 1, channelCountMode: 'explicit' })
    processor = audio
    // The processor emits silence to the destination while tapping the microphone.
    microphone.connect(audio).connect(context.destination)
    const ws = new WebSocket(endpoint)
    socket = ws
    await new Promise<void>((resolve, reject) => {
      const timeout = window.setTimeout(() => reject(new Error('Vision connection timed out')), 5000)
      let ready = false
      ws.onopen = () => ws.send(JSON.stringify({ type: 'auth', ticket: ticket.ticket }))
      ws.onmessage = ({ data }) => {
        if (typeof data !== 'string') return
        let message: { type?: string; code?: string }
        try {
          message = JSON.parse(data)
        } catch {
          return
        }
        if (message.type === 'ready' && !ready) {
          ready = true
          window.clearTimeout(timeout)
          resolve()
        } else if (message.type === 'done') {
          close()
        } else if (message.type === 'error') {
          if (ready && !cancelled) interrupted()
          else reject(new VisionRefusedError(message.code))
        }
      }
      ws.onclose = () => {
        window.clearTimeout(timeout)
        if (!ready) reject(new Error('Vision connection closed'))
        else if (!closed && !cancelled) interrupted()
        close()
      }
    })
    signal.throwIfAborted()
    audio.port.onmessage = ({ data }) => {
      if (data.type === 'flushed') {
        flushed?.()
      } else if (data.type === 'pcm' && data.pcm instanceof ArrayBuffer && !closed) {
        if (ws.bufferedAmount > 4 * MAX_BUFFERED) {
          interrupted()
          close()
          return
        }
        sendPair({
          type: 'audio', stream_id: ticket.stream_id, sequence: audioSequence++, capture_ms: data.captureMs,
          sample_rate: 16000, channels: 1, byte_count: data.pcm.byteLength,
        }, data.pcm)
      }
    }
    return {
      start(startedAt: number) {
        audio.port.postMessage('start')
        frameTimer = window.setInterval(() => {
          if (closed || finishing || !camera.videoWidth) return
          const frame = sequence++
          if (encoding || ws.bufferedAmount > MAX_BUFFERED) return
          const scale = Math.min(1, 640 / Math.max(camera.videoWidth, camera.videoHeight))
          const width = Math.max(1, Math.round(camera.videoWidth * scale))
          const height = Math.max(1, Math.round(camera.videoHeight * scale))
          const captureMs = Math.max(0, Math.round(performance.now() - startedAt))
          if (canvas.width !== width) canvas.width = width
          if (canvas.height !== height) canvas.height = height
          paint.drawImage(camera, 0, 0, width, height)
          encoding = true
          encoder.encode(blob => {
            encoding = false
            if (!blob || !blob.size || blob.size > MAX_FRAME_BYTES || finishing || closed) return
            sendPair({
              type: 'frame', stream_id: ticket.stream_id, sequence: frame, capture_ms: captureMs,
              width, height, rotation_deg: 0, byte_count: blob.size,
            }, blob)
          })
        }, FRAME_INTERVAL)
      },
      async stopSampling() {
        if (finishing || closed) return
        finishing = true
        window.clearInterval(frameTimer)
        await new Promise<void>(resolve => {
          const timeout = window.setTimeout(resolve, 500)
          flushed = () => { window.clearTimeout(timeout); resolve() }
          audio.port.postMessage('flush')
        })
        flushed = undefined
        if (!closed) await context.suspend().catch(() => {})
      },
      finish() {
        if (closed || ended) return
        if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ type: 'end' }))
        ended = true
        closeTimer = window.setTimeout(close, 120_000)
      },
      abort,
    }
  } catch (failure) {
    close()
    throw failure
  }
}
