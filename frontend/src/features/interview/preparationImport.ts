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
