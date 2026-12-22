import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { barDetailText, barValueText, nonverbalBarsOf, niceCeil } from '../src/features/report/nonverbalBars.ts'
import { NONVERBAL_LABELS } from '../src/features/report/overallScore.ts'
import { sampleReport } from '../src/features/sample/sampleReport.ts'

const metric = (metric_key, value, event_count, status = 'MEASURED') => ({
  metric_key, label: metric_key, unit: 'COUNT_PER_MIN', status, value, event_count, valid_duration_ms: 60_000,
})
const compared = (metric_key, baseline_value, extra = {}) => ({
  metric_key, label: metric_key, unit: 'COUNT_PER_MIN', value: null, baseline_value, result: 'PENDING_CRITERIA', ...extra,
})
const row = (bars, key) => bars.rows.find(item => item.key === key)

test('no nonverbal metric rows (old report, mock, not computed yet) hides the bars', () => {
  assert.equal(nonverbalBarsOf(undefined), null)
  assert.equal(nonverbalBarsOf([]), null)
  // 말하기·미소 지표만 있으면 행동 막대는 그리지 않는다.
  assert.equal(nonverbalBarsOf([metric('SPEECH_RATE', 240, 300), { ...metric('SMILE', 0.2, null), unit: 'RATIO' }]), null)
})

test('every behaviour gets a row in a fixed order; missing or unmeasurable rows say 측정 안 됨, never 0', () => {
  const bars = nonverbalBarsOf([
    metric('HEAD_DOWN', 1.67, 2),
    metric('GAZE_AWAY', 0, 0),
    metric('BODY_SWAY', null, null, 'NOT_MEASURABLE'),
    metric('HEAD_TURN', null, null, 'FAILED'),
  ])
  assert.deepEqual(bars.rows.map(item => item.key), Object.keys(NONVERBAL_LABELS))
  assert.deepEqual(bars.rows.map(item => item.label), Object.values(NONVERBAL_LABELS))
  assert.equal(barValueText(row(bars, 'HEAD_DOWN')), '2회')
  assert.equal(barDetailText(row(bars, 'HEAD_DOWN')), '분당 1.7회')
  // 관측했고 한 번도 없었으면 0회다.
  assert.equal(row(bars, 'GAZE_AWAY').measured, true)
  assert.equal(barValueText(row(bars, 'GAZE_AWAY')), '0회')
  assert.equal(barDetailText(row(bars, 'GAZE_AWAY')), '', 'nothing to add to 0회')
  for (const key of ['BODY_SWAY', 'HEAD_TURN', 'HAIR_TOUCH']) {
    assert.equal(row(bars, key).measured, false, key)
    assert.equal(row(bars, key).count, null, key)
    assert.equal(row(bars, key).width, 0, key)
    assert.equal(barValueText(row(bars, key)), '측정 안 됨', key)
    assert.equal(barDetailText(row(bars, key)), '', key)
  }
})

test('bars share one axis that is a round number, not a norm', () => {
  assert.equal(niceCeil(0.4), 0.5)
  assert.equal(niceCeil(1), 1)
  assert.equal(niceCeil(1.67), 2)
  assert.equal(niceCeil(4.29), 5)
  assert.equal(niceCeil(12), 20)
  const bars = nonverbalBarsOf([metric('HEAD_DOWN', 1.67, 2), metric('GAZE_AWAY', 0.83, 1)])
  // 분당 1회 미만만 있어도 축은 1에서 시작해 한 번 센 행동이 꽉 찬 막대로 보이지 않는다.
  assert.equal(nonverbalBarsOf([metric('GAZE_AWAY', 0.4, 1)]).scaleMax, 1)
  assert.equal(bars.scaleMax, 2)
  assert.equal(row(bars, 'HEAD_DOWN').width, 83.5)
  assert.equal(row(bars, 'GAZE_AWAY').width, 41.5)
})

test('previous answer is a marker only when both answers were measured under the same rules', () => {
  const bars = nonverbalBarsOf(
    [metric('HEAD_DOWN', 1.67, 2), metric('GAZE_AWAY', 0.83, 1), metric('HEAD_TURN', null, null, 'NOT_MEASURABLE'), metric('HAND_NEAR_FACE', 0, 0)],
    [compared('HEAD_DOWN', 4.29), compared('GAZE_AWAY', null, { definition_changed: true }), compared('HEAD_TURN', 2), compared('HAND_NEAR_FACE', null)],
  )
  assert.equal(bars.scaleMax, 5, 'the previous value widens the shared axis')
  assert.equal(row(bars, 'HEAD_DOWN').previousPerMin, 4.29)
  assert.equal(row(bars, 'HEAD_DOWN').previousAt, 85.8)
  assert.equal(barDetailText(row(bars, 'HEAD_DOWN')), '분당 1.7회 · 이전 4.3회')
  assert.equal(row(bars, 'GAZE_AWAY').previousAt, null, 'rules changed')
  assert.equal(row(bars, 'HEAD_TURN').previousAt, null, 'this answer not measured')
  assert.equal(row(bars, 'HAND_NEAR_FACE').previousAt, null, 'previous answer not measured')
  const zeros = nonverbalBarsOf([metric('HEAD_DOWN', 0, 0), metric('GAZE_AWAY', 0, 0), metric('HEAD_TURN', 1, 1)],
    [compared('HEAD_DOWN', 0), compared('GAZE_AWAY', 1.4), compared('HEAD_TURN', 0)])
  assert.equal(row(zeros, 'HEAD_DOWN').previousAt, null, 'both 0: no marker piled on the start')
  assert.equal(barDetailText(row(zeros, 'HEAD_DOWN')), '')
  assert.equal(barDetailText(row(zeros, 'GAZE_AWAY')), '분당 0회 · 이전 1.4회')
  assert.equal(row(zeros, 'HEAD_TURN').previousAt, 0, 'previously none, now some: marker at 0')
  assert.equal(bars.hasPrevious, true)
  assert.equal(nonverbalBarsOf([metric('HEAD_DOWN', 1, 1)]).hasPrevious, false)
})

test('sample report draws the same bars from synthetic events with the server rule', () => {
  const bars = nonverbalBarsOf(sampleReport.nonverbalMetrics, sampleReport.nonverbalComparisons)
  // 카드와 같은 횟수: 고개 숙임 2번, 시선 1번(관측 72초).
  for (const card of sampleReport.nonverbal) assert.equal(row(bars, card.id).count, card.count, card.id)
  assert.equal(barValueText(row(bars, 'HEAD_DOWN')), '2회')
  assert.equal(row(bars, 'BODY_SWAY').measured, false)
  assert.equal(row(bars, 'HEAD_DOWN').previousPerMin, 4.29)
  assert.equal(bars.scaleMax, 5)
})

test('both report pages show the bars inside the nonverbal panel and no score words', () => {
  for (const page of ['../src/views/SampleReportView.vue', '../src/components/ServerRoundReport.vue']) {
    const view = readFileSync(new URL(page, import.meta.url), 'utf8')
    assert.match(view, /<NonverbalBars v-if="nonverbalBars" :bars="nonverbalBars" \/>/, page)
  }
  const component = readFileSync(new URL('../src/components/NonverbalBars.vue', import.meta.url), 'utf8')
  const template = component.slice(component.indexOf('<template>'), component.indexOf('</template>'))
  assert.match(template, /점수가 아니에요/)
  assert.doesNotMatch(template, /점수:|\/100|좋음|나쁨|보통 범위/)
})
