// 답변 종합 점수(overall-score-v1, C-47). 언어 내용(LLM 판정)과 말하기 전달(코드 지표)만 쓴다.
// 비언어는 점수에 넣지 않는다: 평가 기준 0절 「감점표가 아니라 관찰」(docs/spec/evaluation-criteria.md F).
// 값은 모두 검증 전 [임시]이고, 화면의 「점수 계산 방법」이 이 파일과 같은 내용을 보여 준다.

export const OVERALL_SCORE_VERSION = 'overall-score-v1'

/** 판정 점수. 판정 불가(UNDETERMINED)는 0점이 아니라 평균에서 뺀다(평가 기준 0절 「관측 못 한 것은 0이 아니다」). */
export const VERDICT_POINTS: Readonly<Record<string, number>> = { MET: 100, PARTIAL: 50, UNMET: 0 }

export type FactorKey = 'STRUCTURE' | 'SPECIFICITY' | 'OWN_ROLE' | 'JOB_FIT' | 'DELIVERY'

/** 다섯 항목, 가중치는 모두 같다 [임시]. rubric 은 평가 기준 A-1 항목(experience-v1). */
export const FACTORS: readonly { key: FactorKey; label: string; rubric: readonly string[]; basis: string }[] = [
  { key: 'STRUCTURE', label: '논리', rubric: ['STRUCTURE'], basis: '구조' },
  { key: 'SPECIFICITY', label: '구체성', rubric: ['SITUATION_TASK', 'RESULT'], basis: '상황·과제, 결과' },
  { key: 'OWN_ROLE', label: '본인 역할', rubric: ['OWN_ACTION'], basis: '본인 행동' },
  { key: 'JOB_FIT', label: '직무 연결', rubric: ['LEARNING', 'RELEVANCE'], basis: '배운 점·연결, 질문 관련성' },
  { key: 'DELIVERY', label: '전달력', rubric: [], basis: '말 속도, 군말, 3초 이상 침묵' },
]

/**
 * 전달력 구간 [임시]. 말하기 기준값은 「측정 후」(평가 기준 B)라 검증된 값이 없다.
 * 말 속도는 팀 실측 두 번(228·244음절/분, docs/research/media-02-mp4.md)을 넉넉히 감싼 범위이고,
 * 빠름·느림 어느 쪽이 나쁜지 근거가 없어 범위 밖도 0점이 아니라 50점이다.
 */
export const DELIVERY_RULES = {
  /** 이보다 짧게 말했으면 말 속도·군말 빈도가 흔들려 전달력을 판정하지 않는다. */
  minSpeakingMs: 10_000,
  rate: { min: 180, max: 360, inside: 100, outside: 50 },
  /** 분당 군말: 2회 이하 100, 5회 이하 50, 그보다 많으면 0 */
  fillersPerMin: { full: 2, half: 5 },
  /** 3초 이상 침묵: 0회 100, 2회 이하 50, 3회 이상 0 */
  longSilences: { full: 0, half: 2 },
} as const

/** 다섯 항목 중 이만큼은 판정돼야 종합 점수를 보인다 [임시]. 그보다 적으면 숫자 대신 「계산하지 않음」. */
export const MIN_DETERMINED_FACTORS = 3

/** 점수 구간 [임시]. 사람이 아니라 이번 답변에 대한 말이다. */
export const BANDS = [
  { key: 'NEEDS_WORK', label: '보완 필요', min: 0 },
  { key: 'FAIR', label: '보통', min: 40 },
  { key: 'GOOD', label: '좋음', min: 60 },
  { key: 'VERY_GOOD', label: '매우 좋음', min: 80 },
] as const

export type Band = (typeof BANDS)[number]

export interface DeliveryInput {
  speaking_ms: number
  syllables_per_min: number | null
  filler_count: number
  long_silence_count: number
}

export interface FactorScore { key: FactorKey; label: string; basis: string; score: number | null }

export interface OverallScore {
  version: typeof OVERALL_SCORE_VERSION
  /** 판정 항목이 모자라면 null(0점이 아니다). */
  score: number | null
  band: Band | null
  factors: FactorScore[]
  determined: number
}

const mean = (values: number[]) => values.reduce((sum, value) => sum + value, 0) / values.length

export function verdictPoints(verdict: unknown): number | null {
  return typeof verdict === 'string' && verdict in VERDICT_POINTS ? VERDICT_POINTS[verdict] : null
}

export function deliveryScore(metrics: DeliveryInput | null | undefined): number | null {
  if (!metrics || metrics.syllables_per_min == null || metrics.speaking_ms < DELIVERY_RULES.minSpeakingMs) return null
  const { rate, fillersPerMin, longSilences } = DELIVERY_RULES
  const ratePoints = metrics.syllables_per_min >= rate.min && metrics.syllables_per_min <= rate.max
    ? rate.inside : rate.outside
  const fillers = metrics.filler_count / (metrics.speaking_ms / 60_000)
  const fillerPoints = fillers <= fillersPerMin.full ? 100 : fillers <= fillersPerMin.half ? 50 : 0
  const silences = metrics.long_silence_count
  const silencePoints = silences <= longSilences.full ? 100 : silences <= longSilences.half ? 50 : 0
  return Math.round(mean([ratePoints, fillerPoints, silencePoints]))
}

export function bandOf(score: number): Band {
  let found: Band = BANDS[0]
  for (const band of BANDS) if (score >= band.min) found = band
  return found
}

/**
 * 항목별 판정(rubric_verdicts)과 말하기 지표로 종합 점수를 낸다. 판정 자체가 없으면(옛 보고서·비언어만 보고서·모의 분석) null:
 * 화면은 점수 칸을 숨긴다. 모르는 항목이나 판정값은 판정 불가로 본다.
 */
export function overallScoreOf(verdicts: Readonly<Record<string, unknown>> | null | undefined,
  metrics: DeliveryInput | null | undefined): OverallScore | null {
  if (!verdicts || typeof verdicts !== 'object' || !Object.keys(verdicts).length) return null
  const factors = FACTORS.map(({ key, label, basis, rubric }): FactorScore => {
    if (key === 'DELIVERY') return { key, label, basis, score: deliveryScore(metrics) }
    const points = rubric.map(item => verdictPoints(verdicts[item])).filter((value): value is number => value !== null)
    return { key, label, basis, score: points.length ? Math.round(mean(points)) : null }
  })
  const scored = factors.flatMap(factor => factor.score === null ? [] : [factor.score])
  const score = scored.length >= MIN_DETERMINED_FACTORS ? Math.round(mean(scored)) : null
  return { version: OVERALL_SCORE_VERSION, score, band: score === null ? null : bandOf(score), factors, determined: scored.length }
}

export interface PreviousScoreInput {
  rubric_version?: string | null
  rubric_verdicts?: Readonly<Record<string, unknown>> | null
  speech_metrics?: DeliveryInput | null
}

/**
 * 이전 답변 점수. 판정 기준(rubric_version)이 같고 두 점수가 모두 계산됐을 때만 비교한다
 * (평가 기준 0절 「기준이 바뀐 결과끼리는 비교하지 않는다」). 아니면 null.
 */
export function comparablePreviousScore(currentRubric: string | null | undefined, current: OverallScore | null,
  previous: PreviousScoreInput | null | undefined): number | null {
  if (!currentRubric || current?.score == null || !previous || previous.rubric_version !== currentRubric) return null
  return overallScoreOf(previous.rubric_verdicts, previous.speech_metrics)?.score ?? null
}

/** 반원 게이지 바늘 각도(도). 0점은 왼쪽 끝 -90°, 100점은 오른쪽 끝 90°. 범위를 벗어나면 끝에 붙인다. */
export function needleAngle(score: number) {
  return Math.min(100, Math.max(0, score)) * 1.8 - 90
}

/** 화면 읽기 프로그램용 한 문장. 그림과 같은 내용(점수·구간·이전 점수·항목 점수)을 글로 준다. */
export function scoreSummary(result: OverallScore, previous: number | null = null) {
  const parts = result.factors.map(factor => `${factor.label} ${factor.score === null ? '판정 못 함' : `${factor.score}점`}`)
  const head = result.score === null || !result.band
    ? `종합 점수를 계산하지 않았어요. 판정한 항목이 ${result.determined}개라 ${MIN_DETERMINED_FACTORS}개보다 적어요.`
    : `종합 점수 100점 중 ${result.score}점, ${result.band.label} 구간.${previous === null ? '' : ` 이전 답변 ${previous}점.`}`
  return `${head} ${parts.join(', ')}.`
}

/**
 * 「다음엔 이렇게 말해 보세요」 예시 [임시]. 가장 낮은 항목 하나에 맞춘 한 줄(약 40자)이다.
 * ○○는 본인 경험으로 채울 자리다: 없는 경험·수치를 지어내지 않는다(POL-25).
 * 언어 카드의 suggestion 은 어느 항목에 대한 것인지 저장되지 않아(카드에 rubric key 가 없다) 고를 수 없고,
 * LLM 출력을 늘리면 프롬프트 버전 비교가 깨져서 고정 문장을 쓴다.
 */
export const NEXT_TIPS: Readonly<Record<FactorKey, string>> = {
  STRUCTURE: '결론부터 말하면 ○○입니다. 이유는 두 가지입니다.',
  SPECIFICITY: '○○ 상황에서 ○○가 문제였고, 그 결과 ○○가 ○% 줄었습니다.',
  OWN_ROLE: '제가 맡은 일은 ○○였고, 직접 ○○를 바꿨습니다.',
  JOB_FIT: '이 경험에서 배운 ○○를 지원 직무의 ○○에 쓰겠습니다.',
  DELIVERY: '“음” 대신 잠깐 멈추고, 한 문장씩 짧게 끊어 말해 보세요.',
}

/** 판정한 항목 중 가장 낮은 것(같으면 FACTORS 순서 앞) 하나의 예시. 모두 100점이거나 판정이 없으면 null. */
export function nextTip(result: OverallScore | null) {
  let lowest: FactorScore | null = null
  for (const factor of result?.factors ?? []) {
    if (factor.score !== null && factor.score < 100 && (lowest === null || factor.score < (lowest.score ?? 100))) lowest = factor
  }
  return lowest ? { key: lowest.key, label: lowest.label, text: NEXT_TIPS[lowest.key] } : null
}

/** 비언어 카드의 짧은 이름(점수 옆 참고 줄). 문장은 서버 NonverbalCards 가 만든다. */
export const NONVERBAL_LABELS: Readonly<Record<string, string>> = {
  GAZE_AWAY: '시선 벗어남',
  HEAD_TURN: '고개 돌림',
  HEAD_DOWN: '고개 숙임',
  HEAD_DIRECTION_CHANGE: '고개 좌우 흔듦',
  HAND_NEAR_FACE: '얼굴 쪽 손',
  HAIR_TOUCH: '머리 만짐',
  GLASSES_TOUCH: '안경 고쳐 씀',
  BODY_SWAY: '몸 흔들림',
}

/**
 * 비언어 관찰을 「시선 벗어남 2회 · 고개 숙임 1회」처럼 줄인다. 점수가 아니라 참고 줄이다.
 * 횟수는 서버가 센 카드 문장(「…순간이 N번」)에서 읽고, 모르는 카드·미소 비율은 넣지 않는다.
 */
export function nonverbalNote(items: readonly { category: string; observation: string; metric_key?: string | null }[]) {
  return items.flatMap(item => {
    const label = item.category === 'NONVERBAL' && item.metric_key ? NONVERBAL_LABELS[item.metric_key] : undefined
    const count = item.observation.match(/순간이 (\d+)번/)?.[1]
    return label && count ? [`${label} ${count}회`] : []
  }).join(' · ')
}
