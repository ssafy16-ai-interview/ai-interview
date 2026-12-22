/** 면접 진행 화면의 단계. */
export type RoomPhase = 'countdown' | 'starting' | 'recording' | 'ending' | 'uploading'
  | 'upload-error' | 'start-error' | 'end-error' | 'device-error'

/**
 * 화면을 떠나려 할 때 묻는 방식.
 * - before-recording: 아직 녹화 전(카운트다운·촬영 준비). 나가기 / 계속
 * - recording: 녹화 중. 지금까지 저장하고 나가기 / 저장하지 않고 나가기 / 계속 녹화
 * - saving: 답변 종료·영상 저장 중. 나가면 이 답변이 사라진다. 기다리기 / 나가기
 * - none: 묻지 않는다(오류 화면 등 떠나도 잃을 것이 없거나 이미 다시 준비해야 하는 단계)
 */
export type LeaveGuard = 'none' | 'before-recording' | 'recording' | 'saving'

export function leaveGuard(phase: RoomPhase): LeaveGuard {
  if (phase === 'countdown' || phase === 'starting') return 'before-recording'
  if (phase === 'recording') return 'recording'
  if (phase === 'ending' || phase === 'uploading') return 'saving'
  return 'none'
}

/** 탭 닫기·새로고침 때 브라우저 확인 창을 띄울 단계. 녹화한 것이 사라지는 단계만. */
export function blocksUnload(phase: RoomPhase) {
  return phase === 'recording' || phase === 'ending' || phase === 'uploading'
}
