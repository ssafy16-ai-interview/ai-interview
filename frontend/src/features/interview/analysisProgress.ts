import type { RoundStatus } from './sessionApi'

// 답변을 마친 뒤 서버가 rounds.stage_status 에 남기는 단계만 보여 준다(backend/api EvaluationQueueMapper·VisionMapper·
// AnalysisResultMapper·NonverbalReportMapper). upload·transcript 는 평가 작업이 생길 때 SUCCEEDED 로 함께 찍히므로
// 영상 저장은 원본 영상(original_media_id)이 준비됐는지로도 본다. language 는 QUEUED → SUCCEEDED·FAILED·SKIPPED,
// nonverbal 은 관측이 끝나면 OBSERVED, 보고서에 합쳐지면 SUCCEEDED 다. nonverbal 의 FAILED·SKIPPED 는 서버가 아직 쓰지 않지만
// 보고서 화면(ServerRoundReport)이 이미 그 값을 다루므로 같은 뜻으로 보여 준다.
export type StepState = 'done' | 'active' | 'waiting' | 'skipped' | 'failed'
export type StepKey = 'upload' | 'transcript' | 'language' | 'nonverbal'

export interface ProgressStep {
  key: StepKey
  label: string
  /** 진행 중일 때 보여 줄 문장 */
  doing: string
  state: StepState
  note?: string
}

export const stepStateLabel: Record<StepState, string> = {
  done: '완료', active: '진행 중', waiting: '대기', skipped: '건너뜀', failed: '실패',
}

type StatusInput = Pick<RoundStatus, 'status' | 'stages'> & { original_media_id?: string | null }

const finished = ['READY']
const languageEnded = ['SUCCEEDED', 'FAILED', 'SKIPPED']

export function analysisSteps(input: StatusInput): ProgressStep[] {
  const stages = input.stages ?? {}
  const all = finished.includes(input.status)
  const language = stages.language
  const nonverbal = stages.nonverbal

  const uploadDone = all || stages.upload === 'SUCCEEDED' || Boolean(input.original_media_id)
  const transcriptDone = all || stages.transcript === 'SUCCEEDED' || language === 'QUEUED' || language === 'SUCCEEDED'

  let languageState: StepState = 'waiting'
  let languageNote: string | undefined
  if (all || language === 'SUCCEEDED') languageState = 'done'
  else if (language === 'QUEUED') languageState = 'active'
  else if (language === 'SKIPPED') {
    languageState = 'skipped'
    languageNote = '인식된 말이 없어 내용 평가는 하지 않았어요.'
  } else if (language === 'FAILED') {
    languageState = 'failed'
    languageNote = '내용 평가를 마치지 못했어요.'
  }

  let nonverbalState: StepState = 'active'
  let nonverbalNote: string | undefined
  if (all || nonverbal === 'SUCCEEDED') nonverbalState = 'done'
  else if (nonverbal === 'SKIPPED') {
    nonverbalState = 'skipped'
    nonverbalNote = '이번 답변에서는 행동을 정리하지 않았어요.'
  } else if (nonverbal === 'FAILED') {
    nonverbalState = 'failed'
    nonverbalNote = '이번 답변에서는 행동을 정리하지 못했어요.'
  } else if (nonverbal === 'OBSERVED' && !languageEnded.includes(language ?? '')) {
    nonverbalNote = '영상 관측은 끝났어요. 내용 평가가 끝나면 함께 보여 드려요.'
  }

  return [
    { key: 'upload', label: '답변 영상 저장', doing: '답변 영상을 저장하고 있어요', state: uploadDone ? 'done' : 'active' },
    { key: 'transcript', label: '말한 내용을 글로 옮기기', doing: '말한 내용을 글로 옮기고 있어요',
      state: transcriptDone ? 'done' : 'active' },
    { key: 'language', label: '답변 내용 평가', doing: '답변 내용을 평가하고 있어요', state: languageState, note: languageNote },
    { key: 'nonverbal', label: '시선·자세 같은 행동 정리', doing: '시선·자세 같은 행동을 정리하고 있어요',
      state: nonverbalState, note: nonverbalNote },
  ]
}

/** 지금 하고 있는 일을 한 문장으로. 단계가 바뀔 때만 달라지므로 화면 읽기 알림에 써도 시끄럽지 않다. */
export function progressHeadline(steps: ProgressStep[]) {
  const active = steps.find(step => step.state === 'active')
  if (active) return active.doing
  if (steps.every(step => step.state !== 'waiting')) return '결과를 불러오고 있어요'
  return '분석을 이어서 진행하고 있어요'
}

export function elapsedLabel(ms: number) {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  if (seconds < 1) return '방금 답변을 마쳤어요'
  const minutes = Math.floor(seconds / 60)
  const rest = seconds % 60
  const text = minutes ? `${minutes}분${rest ? ` ${rest}초` : ''}` : `${rest}초`
  return `답변을 마친 지 ${text} 지났어요`
}
