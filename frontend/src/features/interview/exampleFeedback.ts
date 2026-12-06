export const NONVERBAL_PREVIEW_DELAY_MS = 6000

export interface FollowupSuggestion {
  question: string
  reason: string
}

interface LanguageExample {
  strength: string
  coaching: string
  followup: FollowupSuggestion | null
}

const clarificationExample: LanguageExample = {
  strength: '상황과 목표를 먼저 짚어 답변의 맥락을 잡았어요.',
  coaching: '팀이 한 일과 본인이 직접 한 일을 나눠서 이야기해 보세요. 본인이 맡은 역할을 한 문장으로 밝힌 뒤, 직접 한 행동을 구체적으로 설명하면 좋아요.',
  followup: {
    question: '그 상황에서 팀의 다른 구성원과 구분되는 본인의 역할과 직접 취한 행동은 무엇이었나요?',
    reason: '팀의 행동은 설명했지만, 본인이 직접 맡은 부분이 명확하지 않은 예시예요.',
  },
}

const evidenceExample: LanguageExample = {
  strength: '직접 취한 행동을 구체적으로 설명했어요.',
  coaching: '행동 뒤에 무엇이 달라졌는지 한 문장 덧붙여 보세요. 수치가 없다면 직접 확인한 변화나 팀의 반응을 말해도 좋아요.',
  followup: {
    question: '그 행동의 결과로 무엇이 달라졌고, 그 변화를 어떻게 확인했나요?',
    reason: '실행한 행동은 설명했지만, 결과와 확인 방법이 빠진 예시예요.',
  },
}

const sufficientExample: LanguageExample = {
  strength: '본인의 역할, 직접 한 행동, 확인한 결과가 순서대로 드러났어요.',
  coaching: '다음 연습에서도 상황은 짧게 설명하고, 본인이 한 행동과 직접 확인한 결과에 시간을 써 보세요.',
  followup: null,
}

// These are explicit fixtures for contrasting outcomes. They never inspect an actual answer.
export function getLanguageExample(followupsUsed: number, alreadySpecific: boolean): LanguageExample {
  if (alreadySpecific || followupsUsed >= 2) return sufficientExample
  return followupsUsed === 1 ? evidenceExample : clarificationExample
}

export const nonverbalExample = {
  observation: '답변 도중 고개가 옆으로 돌아간 장면이 있었다고 가정한 예시예요.',
  coaching: '다음 연습에서는 화면 정면을 향해 편하게 앉아 시작해 보세요.',
  note: '고개 방향만으로 시선이나 집중도를 판단할 수 없어요.',
}
