// 보고서 화면의 면접 코치 문구와 처음 묻기 좋은 질문.
// 코치 프롬프트(ai-worker report-chat-v3)는 보고서·면접 가이드에 근거가 있는 질문에만 답하고,
// 글 첨삭·대신 써 주기는 거절하며 없는 경험을 만들지 않는다(POL-25). 그래서 제안 질문은
// 자기 답변을 어떻게 고치고 줄일지 묻는 말로 쓰고, 새 답변을 써 달라는 말은 넣지 않는다.
export const COACH_HEADING = '면접 코치에게 물어보기'
export const COACH_HELP = '이 보고서와 면접 가이드에 있는 내용으로 답해요. 답에 붙은 [1], [2]는 근거 번호예요. 「인용 근거 보기」를 누르면 같은 번호의 원문을 볼 수 있어요.'
export const COACH_SUGGESTIONS = [
  '가장 먼저 고칠 점이 뭐예요?',
  '이 답변을 1분 안에 말하려면 무엇을 줄일까요?',
  '어떤 꼬리질문이 나올 수 있을까요?',
] as const
// 서버(`ReportChat.send`)가 받는 질문 길이.
export const COACH_QUESTION_LIMIT = 2000

// 제안 질문은 아직 아무것도 묻지 않은 대화에서만 보인다. 저장된 대화를 불러오는 중이거나
// 질문을 보내는 중·답을 만드는 중에는 누를 수 없다. 불러오기에 실패하면 이미 물은 것이 있는지 몰라 숨긴다.
export function coachSuggestionState(state: {
  loaded: boolean; loadFailed: boolean; messageCount: number; busy: boolean; answering: boolean
}) {
  return {
    show: !state.loadFailed && state.messageCount === 0,
    disabled: !state.loaded || state.busy || state.answering,
  }
}
