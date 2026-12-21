// 화면 캡처 공고는 글자가 작아 그대로 읽으면 오인식이 많다. 짧은 변이 1600px 이 되도록 키우되 긴 변은 4000px 을 넘기지 않는다.
// 12-21 공고 캡처 2장 측정: 699x774 표 캡처 핵심어 26/35 → 29/35, 1425x1888 캡처는 37/41 그대로(docs/research/fe-01-preparation-import.md).
const MIN_SHORT_EDGE = 1600
const MAX_UPSCALED_EDGE = 4000
const MAX_IMAGE_EDGE = 2400

/** 사진·캡처 OCR 배율. 작은 이미지는 키우고, 큰 이미지는 지금처럼 긴 변 2400px 로 줄인다. */
export function imageScale(width: number, height: number) {
  const upscale = Math.min(MAX_UPSCALED_EDGE / Math.max(width, height), MIN_SHORT_EDGE / Math.min(width, height))
  return upscale > 1 ? upscale : Math.min(1, MAX_IMAGE_EDGE / Math.max(width, height))
}
