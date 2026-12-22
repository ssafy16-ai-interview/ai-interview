import type { StatusTone } from './statusTone'

// 녹화 전 미리보기에서 얼굴이 점선 타원 안에 있는지 판정한다. 검출(MediaPipe)은 faceDetector.ts가 맡고,
// 여기서는 얼굴 상자 → 화면 좌표 → 판정 → 깜빡임 방지까지를 순수 함수로 둔다.
//
// [임시] 기준값. vision 서버(vision/app/detectors)는 얼굴이 잡힌 프레임만 관측으로 세고(얼굴 검출률), 얼굴 상자로
// 손·머리·안경 닿음을 본다. 그래서 점검 화면도 같은 신뢰도 0.5로 얼굴을 찾고, 상자 중심과 크기만 본다.
// 측정 조건(docs/research/media-02-face-guide.md, 12-22): Windows Chrome 헤드리스, MediaPipe 1.5.0 BlazeFace
// short range, 정지 인물 사진을 미리보기 1280x720(object-fit contain, 좌우 반전)에 위치·크기를 바꿔 넣었다.
// 사진 한 장을 18곳에 놓아 원시 수치를 쟀고, 실제 웹캠·사람·조명은 미측정.

// MediaPipe·vision 서버 FaceLandmarker 기본값과 같다.
export const MIN_FACE_SCORE = 0.5
// 머리 중심이 타원 중심에서 반지름의 이 비율 안이면 「안에 있다」. 1이면 타원 테두리다. 측정에서 얼굴이 옆으로
// 타원 반폭의 74%만큼 비키면(얼굴 상자의 약 40%가 타원 밖) 0.78, 44%만큼이면 0.52였다.
export const CENTER_LIMIT = 0.6
// 얼굴 상자는 눈썹 위~턱이라 머리 중심은 상자 중심보다 위에 있다. 크기를 바꿔도 상자 높이의 15~16% 위였다.
export const HEAD_LIFT = 0.16
// 얼굴 상자 높이 / 점선 타원 높이. 이보다 작으면 멀고, 크면 가깝다. 머리가 타원을 알맞게 채울 때 0.65,
// 머리가 타원 높이의 57%일 때 0.40, 115%일 때 0.77이었다. 0.3 아래로는 BlazeFace가 얼굴을 놓쳐 「보이지 않음」이 된다.
export const MIN_FACE_RATIO = 0.45
export const MAX_FACE_RATIO = 0.85
// 판정이 이만큼 이어져야 화면을 바꾼다. 고개를 잠깐 돌리거나 한 프레임 놓쳐도 색이 깜빡이지 않게 한다.
export const FIT_HOLD_MS = 400
// 초당 약 6~7번 검출한다. 녹화 화면에서는 돌지 않는다.
export const DETECT_INTERVAL_MS = 150

export interface Size { width: number; height: number }
export interface Box { x: number; y: number; width: number; height: number }
export type FaceFit = 'inside' | 'off-center' | 'too-far' | 'too-close' | 'missing'

export const faceFitMessages: Record<FaceFit, string> = {
  inside: '좋아요. 지금 자세를 유지해 주세요',
  'off-center': '얼굴을 점선 가운데로 옮겨 주세요',
  'too-far': '카메라에 조금 더 가까이 앉아 주세요',
  'too-close': '카메라에서 조금 떨어져 앉아 주세요',
  missing: '얼굴이 보이지 않아요. 카메라 정면을 봐 주세요',
}
// 점선 색과 상태 표시 색. 안이면 초록, 고칠 수 있으면 주황, 얼굴이 없으면 빨강.
export const faceFitTones: Record<FaceFit, StatusTone> = {
  inside: 'good', 'off-center': 'fix', 'too-far': 'fix', 'too-close': 'fix', missing: 'bad',
}

// 영상 픽셀 좌표의 상자를 미리보기 요소 좌표로 옮긴다. 미리보기는 object-fit: contain에 좌우 반전이다(styles.css).
export function faceToView(face: Box, video: Size, view: Size, mirrored = true): Box {
  const scale = Math.min(view.width / video.width, view.height / video.height)
  const offsetX = (view.width - video.width * scale) / 2
  const offsetY = (view.height - video.height * scale) / 2
  const x = offsetX + face.x * scale
  const width = face.width * scale
  return {
    x: mirrored ? view.width - x - width : x,
    y: offsetY + face.y * scale,
    width,
    height: face.height * scale,
  }
}

// 얼굴이 여럿이면 가장 큰 얼굴(대개 카메라 앞 사용자)로 판정한다. 상자와 타원은 같은 좌표계(미리보기 요소)다.
// 위치는 상자에서 어림한 머리 중심으로, 크기는 상자 높이로 본다.
export function judgeFace(faces: readonly Box[], guide: Box): FaceFit {
  const face = faces.reduce<Box | undefined>((big, next) => !big || next.width * next.height > big.width * big.height ? next : big, undefined)
  if (!face || guide.width <= 0 || guide.height <= 0) return 'missing'
  const dx = (face.x + face.width / 2 - (guide.x + guide.width / 2)) / (guide.width / 2)
  const dy = (face.y + face.height * (0.5 - HEAD_LIFT) - (guide.y + guide.height / 2)) / (guide.height / 2)
  if (Math.hypot(dx, dy) > CENTER_LIMIT) return 'off-center'
  const ratio = face.height / guide.height
  if (ratio < MIN_FACE_RATIO) return 'too-far'
  if (ratio > MAX_FACE_RATIO) return 'too-close'
  return 'inside'
}

// 같은 판정이 holdMs 동안 이어질 때만 바꾼다. 첫 판정도 holdMs를 기다리며, 그 전에는 null(판정 전)이다.
export function createSettledFit(holdMs = FIT_HOLD_MS) {
  let settled: FaceFit | null = null
  let candidate: FaceFit | null = null
  let since = 0
  return {
    feed(fit: FaceFit, now: number) {
      if (fit !== candidate) {
        candidate = fit
        since = now
      }
      if (fit !== settled && now - since >= holdMs) settled = fit
      return settled
    },
  }
}
