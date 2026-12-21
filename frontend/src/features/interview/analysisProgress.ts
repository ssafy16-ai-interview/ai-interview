import type { RoundStatus } from './sessionApi'

// 답변을 마친 뒤 서버가 rounds.stage_status 에 남기는 단계만 보여 준다(backend/api EvaluationQueueMapper·VisionMapper·
// AnalysisResultMapper·NonverbalReportMapper). upload·transcript 는 평가 작업이 생길 때 SUCCEEDED 로 함께 찍히므로
// 영상 저장은 원본 영상(original_media_id)이 준비됐는지로도 본다. language 는 QUEUED → SUCCEEDED·FAILED·SKIPPED,
// nonverbal 은 관측이 끝나면 OBSERVED, 보고서에 합쳐지면 SUCCEEDED 다. nonverbal 의 FAILED·SKIPPED 는 서버가 아직 쓰지 않지만
// 보고서 화면(ServerRoundReport)이 이미 그 값을 다루므로 같은 뜻으로 보여 준다.
export type StepState = 'done' | 'active' | 'waiting' | 'skipped' | 'failed' | 'missing'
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
  done: '완료', active: '진행 중', waiting: '대기', skipped: '건너뜀', failed: '실패', missing: '결과 없음',
}

type StatusInput = Pick<RoundStatus, 'status' | 'stages'> & {
  original_media_id?: string | null
  elapsed_since_finish_ms?: number
}

/** 보고서 화면은 답변을 마친 지 이 시간이 지나면 상태를 더 묻지 않는다(ServerRoundReport). */
export const STATUS_POLL_LIMIT_MS = 300_000

const languageEnded = ['SUCCEEDED', 'FAILED', 'SKIPPED']

export function analysisSteps(input: StatusInput): ProgressStep[] {
  const stages = input.stages ?? {}
  // READY 는 아직 끝을 모르던 단계(비어 있음·QUEUED·OBSERVED)만 완료로 올린다. 말이 없던 답변이나 언어 평가 실패도
  // 비언어만으로 READY 가 되므로(NonverbalReportMapper) SKIPPED·FAILED 는 그대로 둔다.
  const all = input.status === 'READY'
  const language = stages.language
  const nonverbal = stages.nonverbal

  const uploadDone = all || stages.upload === 'SUCCEEDED' || Boolean(input.original_media_id)
  const transcriptDone = all || stages.transcript === 'SUCCEEDED' || languageEnded.includes(language ?? '')
    || language === 'QUEUED'

  let languageState: StepState = 'waiting'
  let languageNote: string | undefined
  if (language === 'SKIPPED') {
    languageState = 'skipped'
    languageNote = '인식된 말이 없어 내용 평가는 하지 않았어요.'
  } else if (language === 'FAILED') {
    languageState = 'failed'
    languageNote = '내용 평가를 마치지 못했어요.'
  } else if (all || language === 'SUCCEEDED') languageState = 'done'
  else if (language === 'QUEUED') languageState = 'active'

  let nonverbalState: StepState = 'active'
  let nonverbalNote: string | undefined
  if (nonverbal === 'SKIPPED') {
    nonverbalState = 'skipped'
    nonverbalNote = '이번 답변에서는 행동을 정리하지 않았어요.'
  } else if (nonverbal === 'FAILED') {
    nonverbalState = 'failed'
    nonverbalNote = '이번 답변에서는 행동을 정리하지 못했어요.'
  } else if (all || nonverbal === 'SUCCEEDED') nonverbalState = 'done'
  else if (language === 'SKIPPED' || language === 'FAILED') {
    nonverbalNote = '내용 평가 없이도 행동 정리 결과는 이어서 보여 드려요.'
  } else if (nonverbal === 'OBSERVED' && language !== 'SUCCEEDED') {
    nonverbalNote = '영상 관측은 끝났어요. 내용 평가가 끝나면 함께 보여 드려요.'
  }

  const steps: ProgressStep[] = [
    { key: 'upload', label: '답변 영상 저장', doing: '답변 영상을 저장하고 있어요', state: uploadDone ? 'done' : 'active' },
    // 서버는 평가 작업이 생길 때(영상 저장 뒤)에야 전사 완료를 남긴다. 영상 저장 중에는 전사를 진행 중이라 단정하지 않는다.
    { key: 'transcript', label: '말한 내용을 글로 옮기기', doing: '말한 내용을 글로 옮기고 있어요',
      state: transcriptDone ? 'done' : uploadDone ? 'active' : 'waiting' },
    { key: 'language', label: '답변 내용 평가', doing: '답변 내용을 평가하고 있어요', state: languageState, note: languageNote },
    { key: 'nonverbal', label: '시선·자세 같은 행동 정리', doing: '시선·자세 같은 행동을 정리하고 있어요',
      state: nonverbalState, note: nonverbalNote },
  ]
  // 이 시간이 지나면 화면이 상태를 더 묻지 않아 진행 중이라고 말할 근거가 없다. 라이브 관측이 돌지 않은 답변은
  // 서버가 nonverbal 을 끝내 쓰지 않는다(OBSERVED 만 쓴다).
  if ((input.elapsed_since_finish_ms ?? 0) >= STATUS_POLL_LIMIT_MS) {
    for (const step of steps) {
      if (step.state !== 'active') continue
      step.state = 'missing'
      step.note = step.key === 'nonverbal'
        ? '아직 행동 정리 결과가 없어요. 면접 기록에서 나중에 확인해 주세요.'
        : '아직 결과가 없어요. 면접 기록에서 나중에 확인해 주세요.'
    }
  }
  return steps
}

/** 지금 하고 있는 일을 한 문장으로. 단계가 바뀔 때만 달라지므로 화면 읽기 알림에 써도 시끄럽지 않다. */
export function progressHeadline(steps: ProgressStep[]) {
  const active = steps.find(step => step.state === 'active')
  if (active) return active.doing
  if (steps.some(step => step.state === 'missing')) return '아직 받지 못한 결과가 있어요'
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
