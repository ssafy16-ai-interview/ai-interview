import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import { describeChange, formatChangeDifference, formatChangeValue, NONVERBAL_ACTIONS, nonverbalChangeRow, secondsOf } from '../src/features/interview/changeSummary.ts'

const row = (label, previous, current, unit, kind = 'count') => ({ label, previous, current, unit, kind })

test('decreases sharing a verb become one clause list, other directions get their own sentence', () => {
  assert.equal(describeChange([
    row('군말', 5, 3, '회'),
    row('3초 이상 침묵', 2, 1, '회'),
    row('말 속도', 203, 216, '음절/분', 'speed'),
  ]), '이전 답변보다 군말이 5회에서 3회로, 3초 이상 침묵이 2회에서 1회로 줄었어요. 말 속도는 203에서 216음절/분으로 빨라졌어요.')
})

test('increases use 늘었/빨라졌/길어졌 and decreases use 줄었/느려졌/짧아졌', () => {
  assert.equal(describeChange([row('군말', 1, 4, '회')]), '이전 답변보다 군말이 1회에서 4회로 늘었어요.')
  assert.equal(describeChange([row('말 속도', 250, 200, '음절/분', 'speed')]), '이전 답변보다 말 속도가 250에서 200음절/분으로 느려졌어요.')
  assert.equal(describeChange([row('발화 시간', 30.7, 67.7, '초', 'duration')]), '이전 답변보다 발화 시간이 30.7초에서 67.7초로 길어졌어요.')
  assert.equal(describeChange([row('발화 시간', 60, 45, '초', 'duration')]), '이전 답변보다 발화 시간이 60초에서 45초로 짧아졌어요.')
})

test('keeps at most three of the largest relative changes, in table order, and never judges', () => {
  const sentence = describeChange([
    row('발화 시간', 50, 51, '초', 'duration'),
    row('말 속도', 200, 260, '음절/분', 'speed'),
    row('군말', 4, 2, '회'),
    row('3초 이상 침묵', 0, 1, '회'),
  ])
  assert.equal(sentence, '이전 답변보다 말 속도가 200에서 260음절/분으로 빨라졌어요. 군말은 4회에서 2회로 줄었어요. 3초 이상 침묵은 0회에서 1회로 늘었어요.')
  assert.doesNotMatch(sentence, /좋아|나빠|개선|악화|잘했/)
  assert.equal(describeChange([row('군말', 4, 2, '회'), row('3초 이상 침묵', 0, 1, '회')], { limit: 1 }), '이전 답변보다 3초 이상 침묵이 0회에서 1회로 늘었어요.')
})

test('equal values say 비슷했어요 only when nothing changed, and are left out otherwise', () => {
  assert.equal(describeChange([row('군말', 3, 3, '회'), row('말 속도', 210, 210, '음절/분', 'speed')]), '이전 답변과 비교한 수치가 모두 비슷했어요.')
  assert.equal(describeChange([row('군말', 3, 3, '회'), row('3초 이상 침묵', 2, 1, '회')]), '이전 답변보다 3초 이상 침묵이 2회에서 1회로 줄었어요.')
})

test('a metric missing on either side is skipped, never read as 0', () => {
  assert.equal(describeChange([row('말 속도', null, 216, '음절/분', 'speed'), row('군말', 5, 3, '회')]), '이전 답변보다 군말이 5회에서 3회로 줄었어요.')
  assert.equal(describeChange([row('말 속도', 203, undefined, '음절/분', 'speed')]), null)
  assert.equal(describeChange([row('말 속도', null, null, '음절/분', 'speed'), row('군말', Number.NaN, 2, '회')]), null)
  assert.equal(describeChange([]), null)
  assert.equal(formatChangeValue(null, '음절/분'), '측정 못 함')
  assert.equal(formatChangeDifference(row('말 속도', null, 216, '음절/분', 'speed')), '비교할 수 없음')
  assert.equal(secondsOf(null), null)
  assert.equal(secondsOf(67700), 67.7)
  assert.equal(formatChangeValue(secondsOf(undefined), '초'), '측정 못 함')
})

test('rounds like the table (one decimal place) for the sentence, equality and the difference column', () => {
  // 1.15 는 실제로 1.149… 라 표(Intl)에서 1.1 로 보인다. 1.14 도 1.1 이므로 같은 값이다.
  assert.equal(formatChangeValue(1.15, '회/분'), '1.1회/분')
  assert.equal(describeChange([row('고개 돌림', 1.15, 1.14, '회/분')]), '이전 답변과 비교한 수치가 모두 비슷했어요.')
  assert.equal(describeChange([row('발화 시간', 30.66, 67.71, '초', 'duration')]), '이전 답변보다 발화 시간이 30.7초에서 67.7초로 길어졌어요.')
  assert.equal(formatChangeDifference(row('발화 시간', 1.06, 1.14, '초', 'duration')), '0초')
  assert.equal(formatChangeDifference(row('발화 시간', 30.66, 67.71, '초', 'duration')), '+37초')
  assert.equal(formatChangeDifference(row('군말', 5, 3, '회')), '-2회')
  assert.equal(formatChangeValue(1234.56, '초'), '1,234.6초')
})

test('Korean particles follow the last syllable or digit reading', () => {
  assert.equal(describeChange([row('말 속도', 213, 216, '음절/분', 'speed')]), '이전 답변보다 말 속도가 213에서 216음절/분으로 빨라졌어요.')
  assert.equal(describeChange([row('자연스러운 미소', 12, 18, '%')]), '이전 답변보다 자연스러운 미소가 12%에서 18%로 늘었어요.')
  assert.equal(describeChange([row('미간 찌푸림(참고값)', 10, 4, '%')]), '이전 답변보다 미간 찌푸림이 10%에서 4%로 줄었어요.')
})

test('nonverbal API rows keep units, scale ratios to %, and drop rows the server marked not comparable', () => {
  const rows = [
    { metric_key: 'HEAD_TURN', label: '고개 돌림', unit: 'COUNT_PER_MIN', value: 0.8, baseline_value: 2.1, result: 'PENDING_CRITERIA' },
    { metric_key: 'SMILE', label: '자연스러운 미소', unit: 'RATIO', value: 0.18, baseline_value: 0.12, result: 'PENDING_CRITERIA' },
    { metric_key: 'GAZE_AWAY', label: '시선 이탈', unit: 'COUNT_PER_MIN', value: 3, baseline_value: 1, result: 'NOT_COMPARABLE' },
    { metric_key: 'HEAD_DOWN', label: '고개 숙임', unit: 'COUNT_PER_MIN', value: null, baseline_value: 1, result: 'PENDING_CRITERIA' },
  ].map(nonverbalChangeRow)
  assert.deepEqual(rows[0], {
    label: '고개 돌림', previous: 2.1, current: 0.8, unit: '회/분', kind: 'count',
    phrase: { subject: '고개를 돌린 횟수', prefix: '분당 ', unit: '회' },
  })
  assert.equal(rows[2].previous, null)
  assert.equal(rows[3].current, null)
  assert.equal(formatChangeDifference(rows[1]), '+6%p')
  assert.equal(formatChangeDifference(rows[2]), '비교할 수 없음')
  assert.equal(describeChange(rows), '이전 답변보다 고개를 돌린 횟수가 분당 2.1회에서 0.8회로 줄었어요. 미소 지은 시간 비율은 12%에서 18%로 늘었어요.')
})

// V7__nonverbal_metrics.sql 의 라벨과 단위. 표는 이 라벨을 그대로 쓰고, 문장은 행동 표현을 쓴다.
const NONVERBAL = [
  ['HAND_NEAR_FACE', '얼굴에 손이 감', 'COUNT_PER_MIN', '얼굴 쪽으로 손이 간 횟수가', '얼굴 쪽으로 손이 간 횟수는'],
  ['HEAD_TURN', '고개 돌림', 'COUNT_PER_MIN', '고개를 돌린 횟수가', '고개를 돌린 횟수는'],
  ['HEAD_DOWN', '고개 숙임', 'COUNT_PER_MIN', '고개를 숙인 횟수가', '고개를 숙인 횟수는'],
  ['GAZE_AWAY', '시선 이탈', 'COUNT_PER_MIN', '시선이 벗어난 횟수가', '시선이 벗어난 횟수는'],
  ['HAIR_TOUCH', '머리 만지기', 'COUNT_PER_MIN', '머리를 만진 횟수가', '머리를 만진 횟수는'],
  ['GLASSES_TOUCH', '안경 고쳐 쓰기', 'COUNT_PER_MIN', '안경을 고쳐 쓴 횟수가', '안경을 고쳐 쓴 횟수는'],
  ['HEAD_DIRECTION_CHANGE', '고개 흔들림', 'COUNT_PER_MIN', '고개를 흔든 횟수가', '고개를 흔든 횟수는'],
  ['BODY_SWAY', '몸 흔들림', 'COUNT_PER_MIN', '몸이 흔들린 횟수가', '몸이 흔들린 횟수는'],
  ['SMILE', '자연스러운 미소', 'RATIO', '미소 지은 시간 비율이', '미소 지은 시간 비율은'],
  ['BROW_DOWN', '미간 찌푸림(참고값)', 'RATIO', '미간을 찌푸린 시간 비율이', '미간을 찌푸린 시간 비율은'],
]

test('every nonverbal metric in the vision contract has a sentence phrase', () => {
  const contract = readFileSync(new URL('../../contracts/openapi/internal.yaml', import.meta.url), 'utf8')
  const keys = contract.match(/MetricKey:[\s\S]*?enum: \[([^\]]+)\]/)[1].split(',').map(key => key.trim())
  assert.deepEqual([...keys].sort(), Object.keys(NONVERBAL_ACTIONS).sort())
  const migration = readFileSync(new URL('../../backend/api/src/main/resources/db/migration/V7__nonverbal_metrics.sql', import.meta.url), 'utf8')
  for (const [key, label, unit] of NONVERBAL) {
    assert.ok(migration.includes(`'${key}',`) && migration.includes(`'${label}',`), key)
    assert.match(migration, new RegExp(`'${key}',[^\\n]*'${unit}'`), key)
  }
  assert.deepEqual(NONVERBAL.map(([key]) => key).sort(), [...keys].sort())
})

test('each nonverbal metric reads as natural Korean with the right particles, units and verbs', () => {
  for (const [metric_key, label, unit, asSubject, asTopic] of NONVERBAL) {
    const ratio = unit === 'RATIO'
    const [before, after] = ratio ? [0.12, 0.05] : [3, 1]
    const changeRow = nonverbalChangeRow({ metric_key, label, unit, value: after, baseline_value: before, result: 'PENDING_CRITERIA' })
    const values = ratio ? '12%에서 5%로' : '분당 3회에서 1회로'
    assert.equal(describeChange([changeRow]), `이전 답변보다 ${asSubject} ${values} 줄었어요.`)
    // 두 번째 문장(다른 방향)에서는 은/는
    const other = row('군말', 1, 4, '회')
    assert.equal(describeChange([other, changeRow]), `이전 답변보다 군말이 1회에서 4회로 늘었어요. ${asTopic} ${values} 줄었어요.`)
    assert.equal(formatChangeDifference(changeRow), ratio ? '-7%p' : '-2회/분')
    assert.doesNotMatch(describeChange([changeRow]), new RegExp(label.replace(/[()]/g, '\\$&')))
  }
})

test('an unknown nonverbal metric falls back to a quoted label so particles stay grammatical', () => {
  const unknown = nonverbalChangeRow({ metric_key: 'NEW_METRIC', label: '어깨 들썩임', unit: 'COUNT_PER_MIN', value: 2, baseline_value: 1, result: 'PENDING_CRITERIA' })
  assert.equal(describeChange([unknown]), '이전 답변보다 「어깨 들썩임」 지표가 분당 1회에서 2회로 늘었어요.')
})

test('the sentence names what it was compared against', () => {
  assert.equal(describeChange([row('군말', 5, 3, '회')], { against: '지난 면접 답변' }), '지난 면접 답변보다 군말이 5회에서 3회로 줄었어요.')
  assert.equal(describeChange([row('군말', 3, 3, '회')], { against: '지난 면접 답변' }), '지난 면접 답변과 비교한 수치가 모두 비슷했어요.')
  assert.equal(describeChange([row('군말', 3, 3, '회')], { against: '바로 전 답변' }), '바로 전 답변과 비교한 수치가 모두 비슷했어요.')
  assert.equal(describeChange([row('군말', 3, 3, '회')], { against: '지난 기록' }), '지난 기록과 비교한 수치가 모두 비슷했어요.')
  assert.equal(describeChange([row('군말', 3, 3, '회')], { against: '전 회차' }), '전 회차와 비교한 수치가 모두 비슷했어요.')
})

test('the report keeps the speech summary but writes no nonverbal headline until a minimum observation time exists', () => {
  const view = readFileSync(new URL('../src/components/ServerRoundReport.vue', import.meta.url), 'utf8')
  assert.match(view, /describeChange\(comparisonRows\.value, \{ against: '지난 면접 답변' \}\)/)
  assert.doesNotMatch(view, /describeChange\(nonverbal/)
  assert.match(view, /같은 질문에 바로 전에 답한 기록\(다시 답변 포함\)과 비교했어요/)
  assert.match(view, /formatChangeDifference\(nonverbalChangeRows\[index\]\)/)
})

test('a nonverbal metric counted under changed rules shows the rule change instead of a missing value', () => {
  const view = readFileSync(new URL('../src/components/ServerRoundReport.vue', import.meta.url), 'utf8')
  assert.match(view, /row\.definition_changed \? '기준 바뀜' : metricValue\(row\.baseline_value, row\.unit\)/)
  assert.match(view, /v-if="nonverbalRulesChanged"/)
  // 비교하지 않은 줄은 차이를 계산하지 않는다
  const changed = nonverbalChangeRow({ metric_key: 'GAZE_AWAY', label: '시선 이탈', unit: 'COUNT_PER_MIN', value: 2,
    baseline_value: null, result: 'NOT_COMPARABLE', definition_changed: true })
  assert.equal(changed.previous, null)
  assert.equal(formatChangeDifference(changed), '비교할 수 없음')
})
