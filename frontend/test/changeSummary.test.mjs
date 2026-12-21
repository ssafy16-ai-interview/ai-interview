import assert from 'node:assert/strict'
import test from 'node:test'
import { describeChange, formatChangeDifference, formatChangeValue, nonverbalChangeRow } from '../src/features/interview/changeSummary.ts'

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
  assert.equal(describeChange([row('군말', 4, 2, '회'), row('3초 이상 침묵', 0, 1, '회')], 1), '이전 답변보다 3초 이상 침묵이 0회에서 1회로 늘었어요.')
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
  assert.equal(describeChange([row('얼굴에 손이 감', 3, 1, '회/분')]), '이전 답변보다 얼굴에 손이 감이 3에서 1회/분으로 줄었어요.')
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
  assert.deepEqual(rows[0], { label: '고개 돌림', previous: 2.1, current: 0.8, unit: '회/분', kind: 'count' })
  assert.equal(rows[2].previous, null)
  assert.equal(rows[3].current, null)
  assert.equal(formatChangeDifference(rows[1]), '+6%p')
  assert.equal(formatChangeDifference(rows[2]), '비교할 수 없음')
  assert.equal(describeChange(rows), '이전 답변보다 고개 돌림이 2.1에서 0.8회/분으로 줄었어요. 자연스러운 미소는 12%에서 18%로 늘었어요.')
})
