import { PREPARATION_TEXT_LIMIT } from './preparation'
import type { createPreparationOcr } from './preparationOcr'
import { imageScale } from './imageScale'

export type PreparationFileTarget = 'posting' | 'introduction'
const MAX_FILE_BYTES = 15 * 1024 * 1024
const MAX_PDF_PAGES = 10
const MAX_IMAGE_EDGE = 2400
const SUPPORTED_IMAGES = /\.(?:jpe?g|png|webp)$/iu

function scaleFor(width: number, height: number) {
  return Math.min(1, MAX_IMAGE_EDGE / Math.max(width, height))
}

function canvasFor(width: number, height: number) {
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(width))
  canvas.height = Math.max(1, Math.round(height))
  return canvas
}

async function imageCanvas(file: File) {
  const bitmap = await createImageBitmap(file)
  try {
    const scale = imageScale(bitmap.width, bitmap.height)
    const canvas = canvasFor(bitmap.width * scale, bitmap.height * scale)
    const context = canvas.getContext('2d')
    if (!context) throw new Error('이미지를 열지 못했어요.')
    context.imageSmoothingQuality = 'high'
    context.fillStyle = '#fff'
    context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
    return canvas
  } finally {
    bitmap.close()
  }
}

async function pdfText(file: File, recognize: (canvas: HTMLCanvasElement) => Promise<string>, signal: AbortSignal) {
  const [{ GlobalWorkerOptions, getDocument }, { default: workerUrl }] = await Promise.all([
    import('pdfjs-dist'), import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
  ])
  signal.throwIfAborted()
  GlobalWorkerOptions.workerSrc = workerUrl
  const assets = new URL(import.meta.env.BASE_URL + 'preparation-assets/pdf/', location.origin)
  const data = new Uint8Array(await file.arrayBuffer())
  signal.throwIfAborted()
  const task = getDocument({
    data,
    cMapUrl: new URL('cmaps/', assets).href,
    standardFontDataUrl: new URL('standard_fonts/', assets).href,
    wasmUrl: new URL('wasm/', assets).href,
    iccUrl: new URL('iccs/', assets).href,
  })
  const abort = () => void task.destroy().catch(() => {})
  signal.addEventListener('abort', abort, { once: true })
  try {
    signal.throwIfAborted()
    const pdf = await task.promise
    if (pdf.numPages > MAX_PDF_PAGES) throw new Error('PDF는 10페이지 이하로 선택해 주세요.')
    const pages: string[] = []
    for (let number = 1; number <= pdf.numPages; number++) {
      signal.throwIfAborted()
      const page = await pdf.getPage(number)
      try {
        const content = await page.getTextContent()
        const text = content.items.flatMap(item => 'str' in item ? [item.str, item.hasEOL ? '\n' : ''] : []).join('')
        if (/[\p{L}\p{N}]/u.test(text)) {
          pages.push(text.trim())
        } else {
          const full = page.getViewport({ scale: 2.25 })
          const viewport = page.getViewport({ scale: 2.25 * scaleFor(full.width, full.height) })
          const canvas = canvasFor(viewport.width, viewport.height)
          await page.render({ canvas, viewport }).promise
          pages.push(await recognize(canvas))
        }
      } finally {
        page.cleanup()
      }
    }
    return pages.join('\n\n')
  } finally {
    signal.removeEventListener('abort', abort)
    if (!signal.aborted) await task.destroy()
  }
}

// AI 분석용 이미지. 서버(ai-worker)가 폭 1568px 조각으로 다시 자르므로 그보다 크게 보낼 필요가 없다(서버는 1200만 픽셀까지 푼다).
// 요청 상한(이미지 4장, 본문 12 MiB) 안에 들도록 PNG 가 2 MiB 를 넘으면 JPEG 로 보낸다.
const MAX_ANALYSIS_IMAGES = 4
const ANALYSIS_MAX_WIDTH = 1600
const ANALYSIS_MAX_HEIGHT = 7000
const MAX_PNG_BYTES = 2 * 1024 * 1024

function canvasBlob(canvas: HTMLCanvasElement, type: string, quality?: number) {
  return new Promise<Blob>((resolve, reject) => canvas.toBlob(blob => blob ? resolve(blob) : reject(new Error('이미지를 만들지 못했어요.')), type, quality))
}

async function base64(blob: Blob) {
  const bytes = new Uint8Array(await blob.arrayBuffer())
  let binary = ''
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000))
  return btoa(binary)
}

async function analysisImage(source: HTMLCanvasElement) {
  const scale = Math.min(1, ANALYSIS_MAX_WIDTH / source.width, ANALYSIS_MAX_HEIGHT / source.height)
  let canvas = source
  if (scale < 1) {
    canvas = canvasFor(source.width * scale, source.height * scale)
    const context = canvas.getContext('2d')
    if (!context) throw new Error('이미지를 열지 못했어요.')
    context.imageSmoothingQuality = 'high'
    context.drawImage(source, 0, 0, canvas.width, canvas.height)
  }
  try {
    let blob = await canvasBlob(canvas, 'image/png')
    if (blob.size > MAX_PNG_BYTES) blob = await canvasBlob(canvas, 'image/jpeg', 0.92)
    return await base64(blob)
  } finally {
    if (canvas !== source) canvas.width = canvas.height = 0
  }
}

async function originalCanvas(file: File) {
  const bitmap = await createImageBitmap(file)
  try {
    const canvas = canvasFor(bitmap.width, bitmap.height)
    const context = canvas.getContext('2d')
    if (!context) throw new Error('이미지를 열지 못했어요.')
    context.fillStyle = '#fff'
    context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(bitmap, 0, 0)
    return canvas
  } finally {
    bitmap.close()
  }
}

/**
 * AI 공고 분석에 보낼 내용을 만든다. 사진·캡처는 PNG(크면 JPEG) base64, PDF 는 글자 층이 있는 쪽은 글로,
 * 스캔한 쪽은 이미지로 보낸다. 브라우저 OCR 은 쓰지 않는다.
 */
export async function preparePostingForAnalysis(file: File, signal: AbortSignal) {
  if (!file.size || file.size > MAX_FILE_BYTES) throw new Error('내용이 있는 15 MiB 이하의 파일을 선택해 주세요.')
  const images: string[] = []
  async function keep(canvas: HTMLCanvasElement) {
    signal.throwIfAborted()
    if (images.length >= MAX_ANALYSIS_IMAGES) throw new Error('AI로 읽을 수 있는 스캔 페이지는 4쪽까지예요.')
    try {
      images.push(await analysisImage(canvas))
    } finally {
      canvas.width = canvas.height = 0
    }
    return ''
  }
  let text = ''
  if (/\.pdf$/iu.test(file.name)) {
    text = (await pdfText(file, keep, signal)).trim()
  } else if (SUPPORTED_IMAGES.test(file.name)) {
    await keep(await originalCanvas(file))
  } else {
    throw new Error('공고 PDF 또는 JPG·PNG·WebP 이미지를 선택해 주세요.')
  }
  signal.throwIfAborted()
  if (text.length > PREPARATION_TEXT_LIMIT) throw new Error('추출한 글이 16,000자를 넘어요. 필요한 부분만 복사해 붙여넣어 주세요.')
  if (!text && !images.length) throw new Error('읽을 수 있는 내용이 없어요. 본문을 복사해 붙여넣어 주세요.')
  return { text, images }
}

export async function importPreparationFile(file: File, target: PreparationFileTarget, signal: AbortSignal) {
  if (!file.size || file.size > MAX_FILE_BYTES) throw new Error('내용이 있는 15 MiB 이하의 파일을 선택해 주세요.')
  signal = AbortSignal.any([signal, AbortSignal.timeout(150_000)])
  let worker: Awaited<ReturnType<typeof createPreparationOcr>> | undefined
  async function recognize(canvas: HTMLCanvasElement) {
    signal.throwIfAborted()
    worker ??= await (await import('./preparationOcr')).createPreparationOcr(signal)
    signal.throwIfAborted()
    let interrupt!: () => void
    const interrupted = new Promise<never>((_, reject) => {
      interrupt = () => reject(signal.reason)
      signal.addEventListener('abort', interrupt, { once: true })
    })
    try {
      const result = await Promise.race([worker.recognize(canvas), interrupted])
      return result.data.text
    } finally {
      signal.removeEventListener('abort', interrupt)
      canvas.width = canvas.height = 0
    }
  }
  try {
    let text: string
    if (target === 'introduction' && /\.txt$/iu.test(file.name)) {
      text = new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer())
    } else if (/\.pdf$/iu.test(file.name)) {
      text = await pdfText(file, recognize, signal)
    } else if (target === 'posting' && SUPPORTED_IMAGES.test(file.name)) {
      text = await recognize(await imageCanvas(file))
    } else {
      throw new Error(target === 'posting' ? '공고 PDF 또는 JPG·PNG·WebP 이미지를 선택해 주세요.' : '이력서 PDF 또는 UTF-8 TXT를 선택해 주세요.')
    }
    signal.throwIfAborted()
    text = text.trim()
    if (!text || text.includes('\0')) throw new Error('읽을 수 있는 글자가 없어요. 본문을 복사해 붙여넣어 주세요.')
    if (text.length > PREPARATION_TEXT_LIMIT) throw new Error('추출한 글이 16,000자를 넘어요. 필요한 부분만 복사해 붙여넣어 주세요.')
    return text
  } finally {
    if (worker) await worker.terminate()
  }
}
