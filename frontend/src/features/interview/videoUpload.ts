import { withRetry } from './retry'
import { sessionRequest, type CaptureMime } from './sessionApi'

export const VIDEO_STORAGE_CONSENT = 'video-storage-gcs-v1'
interface UploadInit { media_id: string; max_chunk_bytes: number; max_chunks: number }
interface UploadStatus { received_sequences: number[] }
interface SavedVideo { media_id: string; status: 'READY'; size_bytes: number; duration_ms: number }

// 시작·조각 현황 요청에 거는 시간 제한. 응답 없이 멈춘 연결도 다시 보내기로 넘어가게 한다. [임시]
const REQUEST_TIMEOUT_MS = 30_000

/**
 * 녹화 영상을 조각으로 나눠 올린다. 네트워크가 끊기거나 서버가 잠깐 실패하면 요청마다 다시 보낸다(retry.ts).
 * 서버는 같은 라운드의 업로드 시작을 다시 받으면 같은 media 를 돌려주고, 이미 받은 조각은 duplicate 로 받아 준다.
 */
export async function uploadAnswerVideo(roundId: string, recording: Blob, mime: CaptureMime, durationMs: number,
  signal: AbortSignal, onProgress: (percent: number) => void, parallelChunks = 1,
  onStart?: (mediaId: string, uploadBytes: number, chunkBytes: number) => void,
  onRetry?: (error: unknown, delayMs: number | null) => void) {
  const retry = <T>(action: () => Promise<T>) => withRetry(action, { signal, onRetry })
  const begin = await retry(() => sessionRequest<UploadInit>(`/rounds/${encodeURIComponent(roundId)}/uploads`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ kind: 'ORIGINAL_VIDEO', mime_type: mime, consent_version: VIDEO_STORAGE_CONSENT,
      ...(mime === 'video/mp4' ? { size_bytes: recording.size } : {}) }),
    signal: AbortSignal.any([signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)]),
  }))
  const path = `/uploads/${encodeURIComponent(begin.media_id)}`
  const count = Math.ceil(recording.size / begin.max_chunk_bytes)
  if (!count || count > begin.max_chunks) throw new Error('영상 크기가 업로드 제한을 벗어났어요.')
  onStart?.(begin.media_id, recording.size, begin.max_chunk_bytes)
  const previous = await retry(() => sessionRequest<UploadStatus>(path, {
    signal: AbortSignal.any([signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)]),
  }))
  const received = new Set(previous.received_sequences)
  async function uploadChunk(sequence: number) {
    signal.throwIfAborted()
    const start = sequence * begin.max_chunk_bytes
    const bytes = await recording.slice(start, start + begin.max_chunk_bytes).arrayBuffer()
    const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))
    const sha256 = Array.from(hash, byte => byte.toString(16).padStart(2, '0')).join('')
    if (!received.has(sequence)) {
      await retry(() => sessionRequest(`${path}/chunks/${sequence}`, {
        method: 'PUT', headers: { 'Content-Type': 'application/octet-stream', 'X-Content-SHA256': sha256 },
        body: bytes, signal: AbortSignal.any([signal, AbortSignal.timeout(90_000)]),
      }))
    }
    return { sequence, sha256 }
  }
  const manifest: { sequence: number; sha256: string }[] = []
  for (let first = 0; first < count; first += parallelChunks) {
    const width = Math.min(parallelChunks, count - first)
    const uploads = await Promise.allSettled(Array.from({ length: width }, (_, index) => uploadChunk(first + index)))
    for (const upload of uploads) {
      if (upload.status === 'rejected') throw upload.reason
      manifest.push(upload.value)
    }
    onProgress(Math.floor(manifest.length / count * 100))
  }
  return retry(() => sessionRequest<SavedVideo>(`${path}/complete`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ expected_chunks: count, duration_ms: durationMs, manifest }),
    signal: AbortSignal.any([signal, AbortSignal.timeout(180_000)]),
  }))
}
