// Encodes analysis frames to JPEG off the main thread.
// Chrome runs canvas.toBlob in the page's idle time, so a busy recording page held each frame for up to
// about 1 s and the capture loop skipped the frames in between (docs/research/media-02-browser.md).

interface EncodeRequest { frame: ImageBitmap, quality: number }

const scope = self as unknown as {
  onmessage: ((event: MessageEvent<EncodeRequest>) => void) | null
  postMessage(message: { blob: Blob | null }): void
}

let canvas: OffscreenCanvas | undefined
let paint: OffscreenCanvasRenderingContext2D | null = null

scope.onmessage = async ({ data }) => {
  const { frame, quality } = data
  try {
    if (!canvas || canvas.width !== frame.width || canvas.height !== frame.height) {
      canvas = new OffscreenCanvas(frame.width, frame.height)
      paint = canvas.getContext('2d')
    }
    if (!paint) throw new Error('2D context unavailable')
    paint.drawImage(frame, 0, 0)
    scope.postMessage({ blob: await canvas.convertToBlob({ type: 'image/jpeg', quality }) })
  } catch {
    scope.postMessage({ blob: null })
  } finally {
    frame.close()
  }
}
