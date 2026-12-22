// 미리보기 얼굴 검출. 설정 화면에서만 동적으로 불러와 MediaPipe 코드·wasm·모델이 다른 화면 번들에 섞이지 않게 한다.
// wasm·모델은 외부 CDN 대신 빌드 자산(/assets, 같은 출처)으로 받는다. 운영 CSP(script-src 'self' 'wasm-unsafe-eval',
// connect-src 'self')를 그대로 쓴다.
import { FaceDetector } from '@mediapipe/tasks-vision'
import wasmLoaderPath from '@mediapipe/tasks-vision/vision_wasm_internal.js?url&no-inline'
import wasmBinaryPath from '@mediapipe/tasks-vision/vision_wasm_internal.wasm?url&no-inline'
// BlazeFace short range float16 v1, Apache-2.0(huggingface.co/litert-community/MediaPipe-FaceDetector-BlazeFace-Short-Range 모델 카드).
// sha256 b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f
import modelAssetPath from '../../assets/models/blaze_face_short_range.tflite?url&no-inline'
import { MIN_FACE_SCORE, type Box } from './faceGuide'

export interface FaceFinder {
  detect(video: HTMLVideoElement, now: number): Box[]
  close(): void
}

export async function createFaceFinder(): Promise<FaceFinder> {
  const detector = await FaceDetector.createFromOptions({ wasmLoaderPath, wasmBinaryPath }, {
    // 작은 모델이라 CPU로 충분하고, WebGL이 없는 기기에서도 같은 결과를 낸다.
    baseOptions: { modelAssetPath, delegate: 'CPU' },
    runningMode: 'VIDEO',
    minDetectionConfidence: MIN_FACE_SCORE,
  })
  return {
    detect(video, now) {
      return detector.detectForVideo(video, now).detections.flatMap(({ boundingBox: box }) =>
        box ? [{ x: box.originX, y: box.originY, width: box.width, height: box.height }] : [])
    },
    close() { detector.close() },
  }
}
