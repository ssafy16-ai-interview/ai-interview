const JPEG_QUALITY = 0.65

type EncodeDone = (blob: Blob | null) => void

// Chrome encodes canvas.toBlob in the page's idle time. On a busy page that took up to about 1 s per frame,
// and the capture loop in visionCapture.ts skips frames while one is encoding (12-21 rehearsal: about 2 fps).
// A worker encodes on its own thread. Without one, or if it fails, frames are encoded as before.
export function frameEncoder(canvas: Pick<HTMLCanvasElement, 'toBlob'> & CanvasImageSource) {
  let worker: Worker | undefined
  let pending: EncodeDone | undefined
  const settle = (blob: Blob | null) => {
    const done = pending
    pending = undefined
    done?.(blob)
  }
  if (typeof Worker !== 'undefined' && typeof OffscreenCanvas !== 'undefined' && typeof createImageBitmap === 'function') {
    try {
      worker = new Worker(new URL('./visionEncoder.worker.ts', import.meta.url), { type: 'module' })
      worker.onmessage = ({ data }: MessageEvent<{ blob: Blob | null }>) => settle(data?.blob ?? null)
      worker.onerror = () => {
        worker?.terminate()
        worker = undefined
        settle(null)
      }
    } catch {
      worker = undefined
    }
  }
  return {
    encode(done: EncodeDone) {
      const current = worker
      if (!current) {
        canvas.toBlob(done, 'image/jpeg', JPEG_QUALITY)
        return
      }
      // The bitmap copies the canvas now, so the next tick may draw over it.
      createImageBitmap(canvas).then(frame => {
        if (worker !== current) {
          frame.close()
          canvas.toBlob(done, 'image/jpeg', JPEG_QUALITY)
          return
        }
        pending = done
        current.postMessage({ frame, quality: JPEG_QUALITY }, [frame])
      }, () => canvas.toBlob(done, 'image/jpeg', JPEG_QUALITY))
    },
    close() {
      worker?.terminate()
      worker = undefined
      pending = undefined
    },
  }
}
