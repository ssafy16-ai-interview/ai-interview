/// <reference types="node" />
import { createWorker, OEM, PSM, type Worker } from 'tesseract.js'

export async function createPreparationOcr(signal: AbortSignal) {
  signal.throwIfAborted()
  const assets = new URL(import.meta.env.BASE_URL + 'preparation-assets/ocr/', location.origin).href
  let handleError!: (error: unknown) => void
  const failed = new Promise<never>((_, reject) => { handleError = reject })
  const initializing = createWorker('kor+eng', OEM.LSTM_ONLY, {
    workerPath: assets + 'worker.min.js',
    corePath: assets,
    langPath: assets,
    workerBlobURL: false,
    errorHandler: handleError,
  })
  const interrupted = () => handleError(signal.reason)
  signal.addEventListener('abort', interrupted, { once: true })
  let worker: Worker | undefined
  try {
    worker = await Promise.race([initializing, failed])
    signal.throwIfAborted()
    await Promise.race([worker.setParameters({ tessedit_pageseg_mode: PSM.SINGLE_BLOCK }), failed])
    return worker
  } catch (error) {
    if (worker) await worker.terminate()
    else void initializing.then(value => value.terminate(), () => {})
    throw error
  } finally {
    signal.removeEventListener('abort', interrupted)
  }
}
