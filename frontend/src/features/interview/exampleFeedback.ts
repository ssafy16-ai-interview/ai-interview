export const NONVERBAL_PREVIEW_DELAY_MS = 6000

export interface FollowupSuggestion {
  question: string
  reason: string
}

interface LanguageExample {
  transcript: string
  strength: string
  coaching: string
  followup: FollowupSuggestion | null
}

const clarificationExample: LanguageExample = {
  transcript: '팀 과제를 할 때 기능을 더 추가하자는 의견과 오류부터 정리하자는 의견이 갈렸습니다. 마감까지 시간이 많지 않아서 팀원들과 남은 작업을 정리했습니다. 회의 끝에 공통으로 꼭 필요한 기능부터 완성하고 나머지는 우선순위를 다시 정하기로 했습니다.',
  strength: '상황과 목표를 먼저 짚어 답변의 맥락을 잡았어요.',
  coaching: '팀이 한 일과 본인이 직접 한 일을 나눠서 이야기해 보세요. 본인이 맡은 역할을 한 문장으로 밝힌 뒤, 직접 한 행동을 구체적으로 설명하면 좋아요.',
  followup: {
    question: '그 상황에서 팀의 다른 구성원과 구분되는 본인의 역할과 직접 취한 행동은 무엇이었나요?',
    reason: '팀의 행동은 설명했지만, 본인이 직접 맡은 부분이 명확하지 않은 예시예요.',
  },
}

const evidenceExample: LanguageExample = {
  transcript: '저는 회의에서 나온 작업을 표에 옮긴 뒤, 제출에 꼭 필요한 기능과 여유가 있으면 할 기능으로 나눴습니다. 각 작업에 필요한 시간도 담당자에게 물어서 적었습니다. 그 표를 화면에 띄우고 어떤 기능부터 맡을지 팀원들에게 하나씩 확인했습니다.',
  strength: '직접 취한 행동을 구체적으로 설명했어요.',
  coaching: '행동 뒤에 무엇이 달라졌는지 한 문장 덧붙여 보세요. 수치가 없다면 직접 확인한 변화나 팀의 반응을 말해도 좋아요.',
  followup: {
    question: '그 행동의 결과로 무엇이 달라졌고, 그 변화를 어떻게 확인했나요?',
    reason: '실행한 행동은 설명했지만, 결과와 확인 방법이 빠진 예시예요.',
  },
}

const sufficientExample: LanguageExample = {
  transcript: '회의가 끝난 뒤에는 합의한 작업만 팀 보드에 옮기고 담당자와 완료 조건을 적었습니다. 제출 전에는 제가 각 작업의 완료 조건을 하나씩 확인했습니다. 필수 기능이 모두 실행되는 것을 확인했고, 추가 기능은 다음 작업으로 남겨 두었습니다.',
  strength: '본인의 역할, 직접 한 행동, 확인한 결과가 순서대로 드러났어요.',
  coaching: '다음 연습에서도 상황은 짧게 설명하고, 본인이 한 행동과 직접 확인한 결과에 시간을 써 보세요.',
  followup: null,
}

const problemSolvingExample: LanguageExample = {
  ...sufficientExample,
  transcript: '발표를 하루 앞두고 테스트 서버에서 파일 첨부가 동작하지 않았습니다. 저는 요청 로그를 비교해 서버에서만 업로드 경로가 다르다는 걸 확인했습니다. 환경 설정을 맞추고 다른 팀원에게도 업로드와 다운로드를 반복해 달라고 요청했습니다. 두 계정에서 같은 파일을 확인한 뒤 수정 내용을 배포했습니다.',
}

// These are explicit fixtures for contrasting outcomes. They never inspect an actual answer.
export function getLanguageExample(followupsUsed: number, alreadySpecific: boolean): LanguageExample {
  if (alreadySpecific) return problemSolvingExample
  if (followupsUsed >= 2) return sufficientExample
  return followupsUsed === 1 ? evidenceExample : clarificationExample
}

export const nonverbalExample = {
  observation: '답변 도중 고개가 옆으로 돌아간 장면이 있었다고 가정한 예시예요.',
  coaching: '다음 연습에서는 화면 정면을 향해 편하게 앉아 시작해 보세요.',
  note: '고개 방향만으로 시선이나 집중도를 판단할 수 없어요.',
}
