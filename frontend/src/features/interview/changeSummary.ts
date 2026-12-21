// COMPARE-01: 같은 질문의 이전 답변과 비교한 표를 한 문장으로 요약한다.
// 판정 기준이 검증되지 않았으므로(FeedbackComparator → PENDING_CRITERIA) 좋아졌다·나빠졌다는 말 없이
// 어느 수치가 얼마에서 얼마로 바뀌었는지만 쓴다. 한쪽이라도 측정하지 못한 지표는 0으로 보지 않고 뺀다(POL-20).
import type { MetricComparison } from './sessionApi'

/** count: 늘었다/줄었다, speed: 빨라졌다/느려졌다, duration: 길어졌다/짧아졌다 */
export type ChangeKind = 'count' | 'speed' | 'duration'

export interface ChangeRow {
  label: string
  previous: number | null | undefined
  current: number | null | undefined
  /** 숫자 뒤에 붙는 단위. 표와 문장이 같은 단위를 쓴다. */
  unit: string
  kind: ChangeKind
}

const VERBS: Record<ChangeKind, readonly [up: string, down: string]> = {
  count: ['늘었어요', '줄었어요'],
  speed: ['빨라졌어요', '느려졌어요'],
  duration: ['길어졌어요', '짧아졌어요'],
}

const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
const difference = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1, signDisplay: 'exceptZero' })

function measured(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

/** 표가 보여 주는 자리(소수 첫째 자리)로 반올림한다. toFixed 는 Intl 과 같이 실제 값 기준으로 반올림한다. */
function shown(value: number) {
  return Number(value.toFixed(1))
}

export function formatChangeValue(value: number | null | undefined, unit: string) {
  return measured(value) ? `${number.format(shown(value))}${unit}` : '측정 못 함'
}

/** 표의 「차이」 칸. 보이는 두 값의 차이라 문장·표와 어긋나지 않는다. 비율(%)의 차이는 %p 로 쓴다. */
export function formatChangeDifference(row: ChangeRow) {
  if (!measured(row.previous) || !measured(row.current)) return '비교할 수 없음'
  return `${difference.format(shown(shown(row.current) - shown(row.previous)))}${row.unit === '%' ? '%p' : row.unit}`
}

/** 보고서 API 의 비언어 지표 비교 줄. 서버가 비교할 수 없다고 한 줄(정의 버전 변경 등)은 값이 있어도 비교하지 않는다. */
export function nonverbalChangeRow(row: Pick<MetricComparison, 'label' | 'unit' | 'value' | 'baseline_value' | 'result'>): ChangeRow {
  const comparable = row.result !== 'NOT_COMPARABLE' && row.unit !== 'RUBRIC'
  const scale = row.unit === 'RATIO' ? 100 : 1
  return {
    label: row.label,
    previous: comparable && measured(row.baseline_value) ? row.baseline_value * scale : null,
    current: comparable && measured(row.value) ? row.value * scale : null,
    unit: row.unit === 'RATIO' ? '%' : '회/분',
    kind: 'count',
  }
}

function finalConsonant(text: string): 'none' | 'rieul' | 'other' {
  const last = text.at(-1) ?? ''
  const code = last.charCodeAt(0)
  if (code >= 0xac00 && code <= 0xd7a3) {
    const jong = (code - 0xac00) % 28
    return jong === 0 ? 'none' : jong === 8 ? 'rieul' : 'other'
  }
  // 숫자는 읽는 소리로: 영·삼·육은 받침, 일·칠·팔은 ㄹ 받침.
  if (/[036]/.test(last)) return 'other'
  if (/[178]/.test(last)) return 'rieul'
  return 'none'
}

function subject(label: string, topic: boolean) {
  const name = label.replace(/\s*\([^)]*\)$/, '')
  const batchim = finalConsonant(name) !== 'none'
  return name + (topic ? (batchim ? '은' : '는') : (batchim ? '이' : '가'))
}

function towards(text: string) {
  return text + (finalConsonant(text) === 'other' ? '으로' : '로')
}

/**
 * 바뀐 지표 가운데 상대 변화가 큰 것부터 최대 limit 개를 골라 표 순서대로 한두 문장으로 쓴다.
 * 비교할 지표가 없으면 null, 모두 표에서 같은 값이면 「비슷했어요」 한 문장이다.
 */
export function describeChange(rows: readonly ChangeRow[], limit = 3): string | null {
  const comparable = rows.flatMap((row, index) => measured(row.previous) && measured(row.current)
    ? [{ row, index, previous: shown(row.previous), current: shown(row.current) }] : [])
  if (!comparable.length) return null
  const changed = comparable.filter(item => item.previous !== item.current)
  if (!changed.length) return '이전 답변과 비교한 수치가 모두 비슷했어요.'
  const ratio = (item: typeof changed[number]) =>
    Math.abs(item.current - item.previous) / Math.max(Math.abs(item.previous), Math.abs(item.current))
  const picked = [...changed]
    .sort((a, b) => ratio(b) - ratio(a) || a.index - b.index)
    .slice(0, Math.max(1, limit))
    .sort((a, b) => a.index - b.index)
  const groups = new Map<string, typeof picked>()
  for (const item of picked) {
    const verb = VERBS[item.row.kind][item.current > item.previous ? 0 : 1]
    groups.set(verb, [...(groups.get(verb) ?? []), item])
  }
  return [...groups].map(([verb, items], order) => {
    const clauses = items.map(({ row, previous, current }) => {
      // 「음절/분」처럼 긴 단위는 앞 숫자에서 생략한다: 203에서 216음절/분으로
      const from = `${number.format(previous)}${row.unit.includes('/') ? '' : row.unit}`
      return `${subject(row.label, order > 0)} ${from}에서 ${towards(`${number.format(current)}${row.unit}`)}`
    })
    return `${order === 0 ? '이전 답변보다 ' : ''}${clauses.join(', ')} ${verb}.`
  }).join(' ')
}
