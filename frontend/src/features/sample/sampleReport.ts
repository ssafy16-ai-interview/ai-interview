// 가입 없이 보는 샘플 보고서(/sample)의 고정 데이터. 답변·피드백·관측은 모두 합성한 예시다(AGENTS.md 2절).
// 말하기 지표와 비언어 문장은 손으로 적지 않고 실제 서비스와 같은 규칙으로 아래 함수가 계산한다.
// 언어 카드의 근거 발화도 실제 API 처럼 전사 구간을 id 로 골라 그 구간의 글과 시각을 그대로 쓴다.
import type { MetricComparison, ReportMetric, TranscriptEvidence } from '../interview/sessionApi.ts'
import { clock } from '../report/languageEvidence.ts'
import { comparablePreviousScore, NONVERBAL_LABELS, overallScoreOf } from '../report/overallScore.ts'

export { clock }

export interface SampleSpan {
  span_id: string
  start_ms: number
  end_ms: number
  text: string
}

export interface SampleSpeechMetrics {
  speaking_ms: number
  syllables_per_min: number | null
  filler_count: number
  long_silence_count: number
}

/** 실제 API 의 언어 피드백 카드와 같은 모양(observation·explanation·suggestion·근거 발화). */
export interface SampleImprovement {
  id: string
  observation: string
  explanation: string
  suggestion: string
  evidence: TranscriptEvidence[]
}

export interface SampleBehaviorEvent {
  metric_key: 'HEAD_DOWN' | 'GAZE_AWAY' | 'HAND_NEAR_FACE'
  start_ms: number
  end_ms: number
}

export interface SampleCitation {
  source_type: 'KNOWLEDGE' | 'REPORT' | 'FEEDBACK'
  title: string
  excerpt: string
}

/**
 * 백엔드 ChatAnswerJob.excerpt 와 같은 규칙: 자료를 문장으로 나눠 질문 단어(2자 이상)가 가장 많이 든 문장을 고른다.
 * 동점이면 앞 문장, 240자까지.
 */
export function citationExcerpt(passage: string, question: string) {
  const words = [...new Set(question.toLowerCase().match(/[\p{L}\p{N}]{2,}/gu) ?? [])].slice(0, 20)
  const sentences = passage.trim().split(/(?<=[.!?。])\s+/)
  let best = sentences[0]
  let bestScore = -1
  for (const sentence of sentences) {
    const normalized = sentence.toLowerCase()
    const score = words.filter(word => normalized.includes(word)).length
    if (score > bestScore) {
      best = sentence
      bestScore = score
    }
  }
  return [...best].slice(0, 240).join('')
}

/** 백엔드 SpeechMetrics(backend/common/.../speech/SpeechMetrics.java)와 같은 규칙. */
export const LONG_SILENCE_MS = 3000
const FILLERS = new Set(['음', '어', '아', '음음', '어어', '으음'])

export function speechMetricsOf(spans: readonly SampleSpan[]): SampleSpeechMetrics {
  let speaking = 0
  let syllables = 0
  let fillers = 0
  let silences = 0
  let spokenTo: number | null = null
  for (const span of [...spans].sort((a, b) => a.start_ms - b.start_ms)) {
    const from = spokenTo === null ? span.start_ms : Math.max(span.start_ms, spokenTo)
    speaking += Math.max(0, span.end_ms - from)
    if (spokenTo !== null && span.start_ms - spokenTo >= LONG_SILENCE_MS) silences++
    spokenTo = spokenTo === null ? span.end_ms : Math.max(spokenTo, span.end_ms)
    syllables += span.text.match(/[가-힣]/g)?.length ?? 0
    fillers += (span.text.match(/[가-힣]+/g) ?? []).filter(word => FILLERS.has(word)).length
  }
  if (speaking === 0) return { speaking_ms: 0, syllables_per_min: null, filler_count: 0, long_silence_count: 0 }
  return {
    speaking_ms: speaking,
    syllables_per_min: Math.round(syllables / (speaking / 60000) * 10) / 10,
    filler_count: fillers,
    long_silence_count: silences,
  }
}

/** 백엔드 NonverbalCards 와 같은 문장 규칙. 횟수·시간·처음 시각은 이벤트에서 센다. */
const HABITS = {
  HEAD_DOWN: { what: '고개를 숙인', how: '고개가 아래로 숙여진 구간을 셌어요.' },
  GAZE_AWAY: { what: '시선이 카메라 쪽에서 벗어난', how: '시선이 처음 기준 방향에서 벗어난 채 이어진 구간을 셌어요.' },
} as const

export function nonverbalCardsOf(events: readonly SampleBehaviorEvent[]) {
  return (Object.keys(HABITS) as (keyof typeof HABITS)[]).flatMap(key => {
    const matched = events.filter(event => event.metric_key === key).sort((a, b) => a.start_ms - b.start_ms)
    if (!matched.length) return []
    const total = matched.reduce((sum, event) => sum + event.end_ms - event.start_ms, 0)
    const first = matched[0]
    const seconds = Math.floor(first.start_ms / 1000)
    return [{
      id: key,
      count: matched.length,
      observation: `답변 중 ${HABITS[key].what} 순간이 ${matched.length}번, 모두 ${Math.round(total / 100) / 10}초 있었어요(처음 ${Math.floor(seconds / 60)}분 ${seconds % 60}초).`,
      explanation: `${HABITS[key].how} 횟수와 시간만 센 값이고, 좋고 나쁨을 판단한 결과가 아니에요.`,
      suggestion: '같은 질문으로 다시 답변하면 이 횟수와 시간을 비교해 볼 수 있어요.',
      scene: { start_ms: first.start_ms, end_ms: first.end_ms },
    }]
  })
}

/**
 * ai-worker NonverbalReportMetrics 와 같은 규칙으로 보고서 지표 줄(C-52)을 만든다. 분모는 지표별 유효 관측 시간,
 * 값은 분당 횟수(소수 둘째 자리). 유효 시간이 0이면 0회가 아니라 측정 못 함이다.
 */
export function nonverbalMetricsOf(events: readonly SampleBehaviorEvent[], validMs: Readonly<Record<string, number>>): ReportMetric[] {
  return Object.entries(validMs).map(([key, ms]) => {
    const base = { metric_key: key, label: NONVERBAL_LABELS[key] ?? key, unit: 'COUNT_PER_MIN' as const }
    if (ms <= 0) return { ...base, status: 'NOT_MEASURABLE' as const, value: null, event_count: null, valid_duration_ms: 0 }
    const count = events.filter(event => event.metric_key === key).length
    return { ...base, status: 'MEASURED' as const, value: Math.round(count / (ms / 60000) * 100) / 100, event_count: count, valid_duration_ms: ms }
  })
}

/** 지표별 유효 관측 시간(합성). 손 지표는 손 가림도 관측으로 쳐서 얼굴 지표보다 길다. 몸 흔들림은 측정 못 한 예. */
function validMsOf(face: number, hand: number): Record<string, number> {
  return {
    GAZE_AWAY: face, HEAD_TURN: face, HEAD_DOWN: face, HEAD_DIRECTION_CHANGE: face,
    HAND_NEAR_FACE: hand, HAIR_TOUCH: hand, GLASSES_TOUCH: hand, BODY_SWAY: face,
  }
}

const spans: SampleSpan[] = [
  { span_id: 's1', start_ms: 600, end_ms: 7800, text: '네, 팀 프로젝트로 만든 스터디 모임 예약 서비스에서 있었던 일입니다.' },
  { span_id: 's2', start_ms: 8200, end_ms: 16900, text: '발표 전에 부하 테스트를 했는데, 모임 목록 조회 응답이 2초 넘게 걸렸습니다.' },
  { span_id: 's3', start_ms: 17300, end_ms: 22000, text: '음, 처음에는 서버 사양 문제라고 생각했습니다.' },
  { span_id: 's4', start_ms: 22400, end_ms: 31500, text: '그런데 쿼리 로그를 켜 보니까 목록 한 번에 쿼리가 수십 개씩 나가고 있었습니다.' },
  { span_id: 's5', start_ms: 35000, end_ms: 43600, text: '어, 모임마다 참여자 수를 따로 조회하는 N+1 문제였습니다.' },
  { span_id: 's6', start_ms: 44000, end_ms: 53800, text: '제가 조회 쿼리를 맡아서, 참여자 수를 조인과 그룹 바이로 한 번에 가져오도록 바꿨습니다.' },
  { span_id: 's7', start_ms: 54200, end_ms: 60900, text: '목록 화면에 필요한 값만 담는 응답 객체도 따로 만들었습니다.' },
  { span_id: 's8', start_ms: 61300, end_ms: 68400, text: '그 결과 같은 조건에서 응답 시간이 2초대에서 0.3초 정도로 줄었습니다.' },
  { span_id: 's9', start_ms: 68800, end_ms: 74600, text: '음, 이 일로 느릴 때는 쿼리부터 측정해 보는 습관이 생겼습니다.' },
]

/** 같은 질문에 먼저 답했던 합성 답변. 지표 비교에만 쓴다. */
const previousSpans: SampleSpan[] = [
  { span_id: 'p1', start_ms: 900, end_ms: 6200, text: '음, 스터디 예약 서비스를 만들 때 조회가 느렸던 적이 있습니다.' },
  { span_id: 'p2', start_ms: 6800, end_ms: 13000, text: '어, 그래서 쿼리를 좀 고쳐서 빠르게 만들었습니다.' },
  { span_id: 'p3', start_ms: 16400, end_ms: 23500, text: '음, 정확히는 참여자 수를 가져오는 부분이 문제였던 것 같습니다.' },
  { span_id: 'p4', start_ms: 24000, end_ms: 30200, text: '어, 조인으로 바꿔서 한 번에 가져오게 했고요.' },
  { span_id: 'p5', start_ms: 34100, end_ms: 40000, text: '음, 그래서 속도가 많이 빨라졌습니다.' },
]

const behaviorEvents: SampleBehaviorEvent[] = [
  { metric_key: 'HEAD_DOWN', start_ms: 32100, end_ms: 33900 },
  { metric_key: 'HEAD_DOWN', start_ms: 36000, end_ms: 37600 },
  { metric_key: 'GAZE_AWAY', start_ms: 22600, end_ms: 24000 },
]
/** 같은 질문 이전 답변의 감지 구간(합성). 비언어 막대의 「이전」 표식에만 쓴다. */
const previousBehaviorEvents: SampleBehaviorEvent[] = [
  { metric_key: 'HEAD_DOWN', start_ms: 5200, end_ms: 6800 },
  { metric_key: 'HEAD_DOWN', start_ms: 14100, end_ms: 15500 },
  { metric_key: 'HEAD_DOWN', start_ms: 31000, end_ms: 32300 },
  { metric_key: 'GAZE_AWAY', start_ms: 9000, end_ms: 10400 },
  { metric_key: 'GAZE_AWAY', start_ms: 24500, end_ms: 26000 },
  { metric_key: 'HAND_NEAR_FACE', start_ms: 17000, end_ms: 18200 },
]
const nonverbalMetrics = nonverbalMetricsOf(behaviorEvents, { ...validMsOf(72_000, 75_000), BODY_SWAY: 0 })
const previousNonverbalMetrics = nonverbalMetricsOf(previousBehaviorEvents, validMsOf(42_000, 42_000))
/** 서버 metric_comparisons 와 같은 모양. 기준 검증 전이라 판정 없이 PENDING_CRITERIA 다. */
const nonverbalComparisons: MetricComparison[] = nonverbalMetrics.map(row => ({
  metric_key: row.metric_key, label: row.label, unit: row.unit, value: row.value,
  baseline_value: previousNonverbalMetrics.find(before => before.metric_key === row.metric_key)?.value ?? null,
  result: 'PENDING_CRITERIA', definition_changed: false,
}))

/** 서버 ReportController 처럼 인용한 전사 구간을 시간순으로, 구간의 글·시각 그대로 근거로 붙인다. */
function evidenceOf(...ids: string[]): TranscriptEvidence[] {
  return spans.filter(span => ids.includes(span.span_id)).sort((a, b) => a.start_ms - b.start_ms)
    .map(({ span_id, start_ms, end_ms, text }) => ({ source_type: 'TRANSCRIPT', span_id, start_ms, end_ms, text }))
}

const improvements: SampleImprovement[] = [
  {
    id: 'result-measure',
    observation: '줄어든 응답 시간을 어떻게 측정했는지가 빠져 있습니다.',
    explanation: '응답 시간이 2초대에서 0.3초 정도로 줄었다고 했지만, 어떤 도구로 어떤 조건에서 잰 값인지는 말하지 않았어요. 숫자가 있는 결과일수록 측정 방법을 묻는 질문이 이어지기 쉬워요.',
    suggestion: '결과 문장 뒤에 측정 도구와 조건을 한 문장 덧붙여 보세요. 실제로 확인한 조건만 말하면 돼요.',
    evidence: evidenceOf('s8'),
  },
  {
    id: 'root-cause',
    observation: '원인을 좁힌 과정이 짧게 지나가요.',
    explanation: '쿼리가 수십 개씩 나간다는 것을 본 뒤 바로 N+1 문제라고 결론 내려, 모임마다 참여자 수를 따로 조회한다는 것을 어떻게 확인했는지는 드러나지 않아요.',
    suggestion: '로그에서 확인한 사실 하나를 말한 뒤 원인으로 넘어가 보세요. 문제를 푸는 순서가 더 잘 보여요.',
    // 평가 프롬프트 v5 는 카드마다 관련 발화 1~2개를 요구한다(AI-03 5차). 원인을 단정한 두 발화를 인용한다.
    evidence: evidenceOf('s4', 's5'),
  },
]

/** 면접 가이드 원문(backend/ai-worker/src/main/resources/knowledge/seed/followup-questions.md 「대응 방법」). */
export const FOLLOWUP_GUIDE = {
  title: '대응 방법',
  text: '질문이 무엇을 확인하려는지 먼저 파악하고, 그 부분만 짧고 구체적으로 답한다. 처음 답변을 처음부터 다시 말하지 않는다. 기억이 정확하지 않은 숫자나 사실은 지어내지 말고 "정확한 수치는 기억나지 않지만 대략 ~ 정도였다"처럼 확실한 범위만 말한다.',
}

const coachQuestion = '측정 수치를 정확히 기억 못 하면 꼬리질문에 어떻게 답하죠?'

/** 합성 답변에 붙인 항목별 판정(평가 기준 A-1). 실제 서비스에서는 AI가 판정하고 서버가 검사해 저장한다. */
const RUBRIC_VERSION = 'experience-v1'
const rubricVerdicts = {
  STRUCTURE: 'MET', SITUATION_TASK: 'MET', OWN_ACTION: 'MET',
  // 결과 수치는 말했지만 어떻게 쟀는지가 빠져 부분 충족
  RESULT: 'PARTIAL', LEARNING: 'MET', RELEVANCE: 'MET',
} as const
/** 이전 답변: 본인 역할·결과가 흐리고, 배운 점은 말하지 않아 근거가 없으니 판정 못 함(0점이 아님). */
const previousRubricVerdicts = {
  STRUCTURE: 'PARTIAL', SITUATION_TASK: 'PARTIAL', OWN_ACTION: 'PARTIAL',
  RESULT: 'PARTIAL', LEARNING: 'UNDETERMINED', RELEVANCE: 'MET',
} as const
const speech = speechMetricsOf(spans)
const previousSpeech = speechMetricsOf(previousSpans)
const overallScore = overallScoreOf(rubricVerdicts, speech)

export const sampleReport = {
  jobRole: '백엔드 개발자 신입',
  question: '프로젝트에서 직접 해결한 기술적인 문제 하나를 소개해 주세요.',
  answerMs: 75_000,
  /** 같은 질문에 먼저 답한 날(합성). */
  previousAnsweredAt: '2026-12-18T10:30:00+09:00',
  summary: '목록 조회가 느렸던 상황, N+1이라는 원인, 본인이 바꾼 조회 쿼리, 줄어든 응답 시간까지 순서대로 답했어요. 다만 원인을 어떻게 좁혔는지와 결과를 어떻게 측정했는지가 짧아, 이 두 곳을 묻는 꼬리질문이 이어질 수 있어요.',
  strengths: [
    '"제가 조회 쿼리를 맡아서"라고 본인이 한 일을 분명히 밝혔어요.',
    '상황, 원인, 해결, 결과 순서로 말해 듣는 사람이 따라가기 쉬웠어요.',
    '마지막에 이 경험으로 생긴 습관을 덧붙여 배운 점을 남겼어요.',
  ],
  spans,
  /** 실제 화면처럼 전사 구간을 줄바꿈으로 이어 붙인 답변 전문. */
  transcript: spans.map(span => span.text).join('\n'),
  improvements,
  speech,
  previousSpeech,
  /** 종합 점수도 실제 보고서와 같은 함수로 계산한다. */
  overallScore,
  previousOverallScore: comparablePreviousScore(RUBRIC_VERSION, overallScore,
    { rubric_version: RUBRIC_VERSION, rubric_verdicts: previousRubricVerdicts, speech_metrics: previousSpeech }),
  nonverbal: nonverbalCardsOf(behaviorEvents),
  nonverbalMetrics,
  nonverbalComparisons,
  /** 실제 화면의 꼬리질문 확인 대화상자는 질문 미리보기만 보여 준다. */
  followupPreview: '응답 시간이 0.3초 정도로 줄었다고 하셨는데, 어떤 도구로 어떤 조건에서 측정하셨나요?',
  coach: {
    question: coachQuestion,
    answer: '보고서에서 줄어든 응답 시간을 어떻게 측정했는지가 빠져 있다고 짚었어요[1]. 꼬리질문에서 정확한 수치가 기억나지 않으면 지어내지 말고, 기억나는 확실한 범위만 말해 주세요[2].',
    // 서버처럼 피드백 카드 출처의 제목은 관찰 문장, 본문은 관찰·설명·제안을 이은 글이다.
    citations: [
      {
        source_type: 'FEEDBACK',
        title: improvements[0].observation,
        excerpt: citationExcerpt(`${improvements[0].observation} ${improvements[0].explanation} ${improvements[0].suggestion}`, coachQuestion),
      },
      { source_type: 'KNOWLEDGE', title: FOLLOWUP_GUIDE.title, excerpt: citationExcerpt(FOLLOWUP_GUIDE.text, coachQuestion) },
    ] satisfies SampleCitation[],
  },
}
