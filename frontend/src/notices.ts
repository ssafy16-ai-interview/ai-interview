interface Notice {
  id: string
  date: string
  title: string
  paragraphs: readonly string[]
}

export const notices: readonly Notice[] = [
  {
    id: 'interview-practice-guide',
    date: '2026-12-22',
    title: '면뽀 면접 연습 이용 안내',
    paragraphs: [
      '면접 연습에서 질문을 고르고 답변을 녹화하거나 MP4 파일을 제출할 수 있습니다.',
      '피드백을 본 뒤 ‘면접 마치기’를 누르면 내 면접 기록에서 영상과 피드백을 다시 볼 수 있습니다.',
    ],
  },
]
