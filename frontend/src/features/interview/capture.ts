export function recordAnswer(stream: MediaStream) {
  const recorder = new MediaRecorder(stream)
  const chunks: Blob[] = []
  const finished = new Promise<Blob | null>(resolve => {
    recorder.addEventListener('dataavailable', event => {
      if (event.data.size) chunks.push(event.data)
    })
    recorder.addEventListener('stop', () => {
      resolve(chunks.length ? new Blob(chunks, { type: recorder.mimeType }) : null)
    }, { once: true })
    recorder.addEventListener('error', () => resolve(null), { once: true })
  })
  recorder.start(1000)
  return () => {
    if (recorder.state !== 'inactive') recorder.stop()
    return finished
  }
}

export const previewScenarios = {
  normal: '정상 분석',
  partial: '비언어 분석 불가',
  'upload-error': '업로드 실패 후 재시도',
  'analysis-error': '분석 실패 후 재시도',
  expired: '영상 근거 만료',
} as const

export type PreviewScenario = keyof typeof previewScenarios

export function previewPhase(scenario: PreviewScenario, attempt: number, elapsed: number) {
  if (elapsed < 800) return 'uploading'
  if (attempt === 1 && scenario === 'upload-error') return 'upload-error'
  if (elapsed < 1600) return 'analyzing'
  if (attempt === 1 && scenario === 'analysis-error') return 'analysis-error'
  return 'ready'
}
