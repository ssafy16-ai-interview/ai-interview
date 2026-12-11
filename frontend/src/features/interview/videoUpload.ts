import { sessionRequest, type CaptureMime } from './sessionApi'

export const VIDEO_STORAGE_CONSENT = 'video-storage-gcs-v1'
interface UploadInit { media_id: string; max_chunk_bytes: number; max_chunks: number }
interface UploadStatus { received_sequences: number[] }
interface SavedVideo { media_id: string; status: 'READY'; size_bytes: number; duration_ms: number }

export async function uploadAnswerVideo(roundId: string, recording: Blob, mime: CaptureMime, durationMs: number,
  signal: AbortSignal, onProgress: (percent: number) => void, parallelChunks = 1,
  onStart?: (mediaId: string, uploadBytes: number, chunkBytes: number) => void) {
  const begin = await sessionRequest<UploadInit>(`/rounds/${encodeURIComponent(roundId)}/uploads`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ kind: 'ORIGINAL_VIDEO', mime_type: mime, consent_version: VIDEO_STORAGE_CONSENT,
      ...(mime === 'video/mp4' ? { size_bytes: recording.size } : {}) }),
    signal,
  })
  const path = `/uploads/${encodeURIComponent(begin.media_id)}`
  const count = Math.ceil(recording.size / begin.max_chunk_bytes)
  if (!count || count > begin.max_chunks) throw new Error('영상 크기가 업로드 제한을 벗어났어요.')
  onStart?.(begin.media_id, recording.size, begin.max_chunk_bytes)
  const previous = await sessionRequest<UploadStatus>(path, { signal })
  const received = new Set(previous.received_sequences)
  async function uploadChunk(sequence: number) {
    signal.throwIfAborted()
    const start = sequence * begin.max_chunk_bytes
    const bytes = await recording.slice(start, start + begin.max_chunk_bytes).arrayBuffer()
    const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))
    const sha256 = Array.from(hash, byte => byte.toString(16).padStart(2, '0')).join('')
    if (!received.has(sequence)) {
      await sessionRequest(`${path}/chunks/${sequence}`, {
        method: 'PUT', headers: { 'Content-Type': 'application/octet-stream', 'X-Content-SHA256': sha256 },
        body: bytes, signal: AbortSignal.any([signal, AbortSignal.timeout(90_000)]),
      })
    }
    return { sequence, sha256 }
  }
  const manifest = []
  for (let first = 0; first < count; first += parallelChunks) {
    const width = Math.min(parallelChunks, count - first)
    const uploads = await Promise.allSettled(Array.from({ length: width }, (_, index) => uploadChunk(first + index)))
    for (const upload of uploads) {
      if (upload.status === 'rejected') throw upload.reason
      manifest.push(upload.value)
    }
    onProgress(Math.floor(manifest.length / count * 100))
  }
  return sessionRequest<SavedVideo>(`${path}/complete`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ expected_chunks: count, duration_ms: durationMs, manifest }),
    signal: AbortSignal.any([signal, AbortSignal.timeout(180_000)]),
  })
}
