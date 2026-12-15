import { ANSWER_LIMIT_SECONDS } from './practice'

export const MAX_MP4_MIB = 300
const MAX_FILE_BYTES = MAX_MP4_MIB * 1024 * 1024

export async function checkRecordedVideo(file: File) {
  if (!/\.mp4$/i.test(file.name)) throw new Error('MP4 파일만 올릴 수 있어요. 확장자가 .mp4인 파일을 선택해 주세요.')
  if (!file.size) throw new Error('빈 파일이에요. 영상이 들어 있는 MP4 파일을 선택해 주세요.')
  if (file.size > MAX_FILE_BYTES) throw new Error(`${MAX_MP4_MIB} MiB 이하의 MP4 파일을 선택해 주세요.`)
  const video = document.createElement('video')
  const url = URL.createObjectURL(file)
  const timeout = AbortSignal.timeout(8000)
  const events = new AbortController()
  try {
    const duration = await new Promise<number>((resolve, reject) => {
      const invalid = () => reject(new Error('이 MP4 영상의 길이를 읽을 수 없어요.'))
      const options = { signal: events.signal, once: true }
      video.addEventListener('error', invalid, options)
      timeout.addEventListener('abort', invalid, options)
      video.addEventListener('loadedmetadata', () => resolve(video.duration), options)
      video.preload = 'metadata'
      video.src = url
    })
    const durationMs = Math.round(duration * 1000)
    if (!Number.isFinite(durationMs) || durationMs < 1 || durationMs > ANSWER_LIMIT_SECONDS * 1000) {
      throw new Error('5분 이하의 MP4 파일을 선택해 주세요.')
    }
    return durationMs
  } finally {
    events.abort()
    URL.revokeObjectURL(url)
  }
}
