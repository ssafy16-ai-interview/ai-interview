/** vision 이 ready 전에 error 로 거절한 실시간 촬영. code 는 contracts/realtime/video-frame.schema.json 의 오류 코드다. */
export class VisionRefusedError extends Error {
  readonly code: string | undefined

  constructor(code: string | undefined) {
    super('Vision connection refused')
    this.code = code
  }
}

const START_FAILED = '실시간 분석에 연결하지 못했어요. 다시 시도해 주세요.'
// vision 이 동시 실시간 촬영 한도(MAX_LIVE_STREAMS)를 넘겨 받지 않았다. 녹화는 아직 시작 전이라 다시 시도하면 된다.
const SERVER_BUSY = '지금 면접 중인 사용자가 많아요. 잠시 뒤 다시 시도해 주세요.'

/** 촬영 시작 실패(start-error) 화면 문구. */
export function visionStartMessage(error: unknown) {
  return error instanceof VisionRefusedError && error.code === 'SERVER_BUSY' ? SERVER_BUSY : START_FAILED
}
