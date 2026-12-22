import type { MetricComparison, ReportMetric } from '../interview/sessionApi.ts'
import { NONVERBAL_LABELS } from './overallScore.ts'

/**
 * 비언어 행동 막대(C-52). 점수·등급·좋고 나쁨을 내지 않고, 이번 답변에서 센 횟수만 그린다(DECISIONS 12-14).
 * 막대 길이는 얼굴·손이 보인 1분당 횟수(report_metrics.value)다. 답변 길이와 지표마다 관측 시간이 달라서
 * 횟수가 아니라 분당 값으로 같은 축에 놓는다. 「보통 범위」는 측정한 근거가 없어 그리지 않는다
 * (metric_definitions.thresholds 가 모두 NULL·UNVALIDATED).
 */
export interface NonverbalBar {
  key: string
  label: string
  /** false 면 「측정 안 됨」: 서버가 측정하지 못했거나 이 지표 줄이 없다. 0으로 그리지 않는다. */
  measured: boolean
  count: number | null
  perMin: number | null
  /** 같은 질문 직전 답변의 분당 횟수. 기준이 바뀌었거나 한쪽이 측정 못 했으면 null. */
  previousPerMin: number | null
  /** 축 끝(scaleMax) 대비 막대 길이 %. */
  width: number
  previousAt: number | null
}

export interface NonverbalBars {
  rows: NonverbalBar[]
  /** 모든 막대가 같이 쓰는 축의 끝(분당 횟수). 기준값이 아니라 눈금일 뿐이다. */
  scaleMax: number
  hasPrevious: boolean
}

/** 1·2·2.5·5×10ⁿ 중 x 이상인 가장 작은 값. 축 끝을 읽기 쉬운 숫자로 둔다. */
export function niceCeil(x: number) {
  if (!(x > 0)) return 1
  const pow = 10 ** Math.floor(Math.log10(x))
  for (const step of [1, 2, 2.5, 5, 10]) if (step * pow >= x - 1e-9) return step * pow
  return 10 * pow
}

const percent = (value: number, max: number) => Math.round(Math.min(value / max, 1) * 1000) / 10

/** 보고서에 비언어 지표 줄이 하나도 없으면(옛 보고서·모의 분석·아직 계산 전) null 이고, 화면은 막대를 숨긴다. */
export function nonverbalBarsOf(metrics: readonly ReportMetric[] | undefined,
  comparisons: readonly MetricComparison[] | undefined = []): NonverbalBars | null {
  const keys = Object.keys(NONVERBAL_LABELS)
  const byKey = new Map((metrics ?? []).filter(row => keys.includes(row.metric_key)).map(row => [row.metric_key, row]))
  if (!byKey.size) return null
  const rows = keys.map(key => {
    const row = byKey.get(key)
    const measured = row?.status === 'MEASURED' && row.value != null && row.event_count != null
    const before = comparisons?.find(item => item.metric_key === key)
    const previousPerMin = measured && before && !before.definition_changed && before.baseline_value != null
      ? Number(before.baseline_value) : null
    return {
      key, label: NONVERBAL_LABELS[key], measured,
      count: measured ? row!.event_count : null,
      perMin: measured ? Number(row!.value) : null,
      previousPerMin, width: 0, previousAt: null as number | null,
    }
  })
  const scaleMax = niceCeil(Math.max(1, ...rows.flatMap(row => [row.perMin ?? 0, row.previousPerMin ?? 0])))
  for (const row of rows) {
    if (row.perMin != null) row.width = percent(row.perMin, scaleMax)
    // 이번·이전 모두 0이면 표식을 0 자리에 겹쳐 그리지 않는다(글자도 비운다, barDetailText).
    if (row.previousPerMin != null && (row.previousPerMin > 0 || (row.perMin ?? 0) > 0)) {
      row.previousAt = percent(row.previousPerMin, scaleMax)
    }
  }
  return { rows, scaleMax, hasPrevious: rows.some(row => row.previousAt != null) }
}

const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
export const perMinText = (value: number) => `분당 ${number.format(value)}회`

/** 막대 옆 큰 글자: 이번 답변에서 센 횟수. 색이나 길이만으로 값을 알리지 않도록 늘 숫자를 쓴다. */
export function barValueText(row: NonverbalBar) {
  return row.measured ? `${row.count}회` : '측정 안 됨'
}

/** 막대 옆 작은 글자: 막대 길이인 분당 값과, 있으면 직전 답변의 분당 값. 둘 다 0이면 「0회」만으로 충분해 비운다. */
export function barDetailText(row: NonverbalBar) {
  if (!row.measured || (row.perMin === 0 && !row.previousPerMin)) return ''
  const previous = row.previousPerMin == null ? '' : ` · 이전 ${number.format(row.previousPerMin)}회`
  return `${perMinText(row.perMin!)}${previous}`
}
