import assert from 'node:assert/strict'
import test from 'node:test'
import {
  bandOf, comparablePreviousScore, deliveryScore, MIN_DETERMINED_FACTORS, needleAngle, nonverbalNote,
  OVERALL_SCORE_VERSION, overallScoreOf, scoreSummary, verdictPoints,
} from '../src/features/report/overallScore.ts'

const allMet = { OWN_ACTION: 'MET', RESULT: 'MET', SITUATION_TASK: 'MET', LEARNING: 'MET', STRUCTURE: 'MET', RELEVANCE: 'MET' }
// 60초 발화, 240음절/분, 군말 1회(분당 1), 긴 침묵 0회 → 전달력 100
const calm = { speaking_ms: 60_000, syllables_per_min: 240, filler_count: 1, long_silence_count: 0 }
const factor = (result, key) => result.factors.find(item => item.key === key).score

test('verdicts map to 100/50/0 and undetermined or unknown verdicts are not points', () => {
  assert.equal(verdictPoints('MET'), 100)
  assert.equal(verdictPoints('PARTIAL'), 50)
  assert.equal(verdictPoints('UNMET'), 0)
  assert.equal(verdictPoints('UNDETERMINED'), null)
  assert.equal(verdictPoints('EXCELLENT'), null)
  assert.equal(verdictPoints(undefined), null)
})

test('the overall score is the equal-weight mean of the five factors', () => {
  const result = overallScoreOf({ ...allMet, STRUCTURE: 'PARTIAL', RESULT: 'UNMET', RELEVANCE: 'PARTIAL' }, calm)
  assert.equal(result.version, OVERALL_SCORE_VERSION)
  assert.equal(factor(result, 'STRUCTURE'), 50)
  assert.equal(factor(result, 'SPECIFICITY'), 50) // 상황·과제 100, 결과 0
  assert.equal(factor(result, 'OWN_ROLE'), 100)
  assert.equal(factor(result, 'JOB_FIT'), 75) // 배운 점 100, 관련성 50
  assert.equal(factor(result, 'DELIVERY'), 100)
  assert.equal(result.score, 75) // (50+50+100+75+100)/5
  assert.equal(result.band.label, '좋음')
  assert.equal(result.determined, 5)
})

test('undetermined verdicts are left out of the average instead of counting as 0', () => {
  const result = overallScoreOf({ ...allMet, RESULT: 'UNDETERMINED', LEARNING: 'UNDETERMINED', RELEVANCE: 'UNDETERMINED' }, calm)
  assert.equal(factor(result, 'SPECIFICITY'), 100, 'only 상황·과제 is averaged')
  assert.equal(factor(result, 'JOB_FIT'), null, 'both inputs undetermined → 판정 못 함')
  assert.equal(result.determined, 4)
  assert.equal(result.score, 100)
})

test('too few determined factors show no number, and no verdicts at all hides the score', () => {
  const sparse = overallScoreOf({ STRUCTURE: 'MET', OWN_ACTION: 'UNMET', RESULT: 'UNDETERMINED', SITUATION_TASK: 'UNDETERMINED',
    LEARNING: 'UNDETERMINED', RELEVANCE: 'UNDETERMINED' }, null)
  assert.equal(sparse.determined, MIN_DETERMINED_FACTORS - 1)
  assert.equal(sparse.score, null)
  assert.equal(sparse.band, null)
  assert.match(scoreSummary(sparse), /계산하지 않았어요/)
  assert.equal(overallScoreOf(null, calm), null)
  assert.equal(overallScoreOf({}, calm), null)
})

test('delivery bands: rate range, fillers per minute, long silences, and too-short answers', () => {
  assert.equal(deliveryScore(calm), 100)
  assert.equal(deliveryScore({ ...calm, syllables_per_min: 400 }), 83) // (50+100+100)/3
  assert.equal(deliveryScore({ ...calm, syllables_per_min: 180 }), 100, 'range edges are inside')
  assert.equal(deliveryScore({ ...calm, syllables_per_min: 360 }), 100)
  assert.equal(deliveryScore({ ...calm, filler_count: 2 }), 100, '2 per minute is the edge')
  assert.equal(deliveryScore({ ...calm, filler_count: 3 }), 83)
  assert.equal(deliveryScore({ ...calm, filler_count: 5 }), 83)
  assert.equal(deliveryScore({ ...calm, filler_count: 6 }), 67)
  assert.equal(deliveryScore({ ...calm, long_silence_count: 2 }), 83)
  assert.equal(deliveryScore({ ...calm, long_silence_count: 3 }), 67)
  assert.equal(deliveryScore({ ...calm, speaking_ms: 9_999 }), null)
  assert.equal(deliveryScore({ ...calm, syllables_per_min: null }), null)
  assert.equal(deliveryScore(null), null)
})

test('band boundaries', () => {
  assert.equal(bandOf(0).label, '보완 필요')
  assert.equal(bandOf(39).label, '보완 필요')
  assert.equal(bandOf(40).label, '보통')
  assert.equal(bandOf(59).label, '보통')
  assert.equal(bandOf(60).label, '좋음')
  assert.equal(bandOf(79).label, '좋음')
  assert.equal(bandOf(80).label, '매우 좋음')
  assert.equal(bandOf(100).label, '매우 좋음')
})

test('the previous marker appears only for the same rubric version with a computed score', () => {
  const current = overallScoreOf(allMet, calm)
  const previous = { rubric_version: 'experience-v1', rubric_verdicts: { ...allMet, STRUCTURE: 'UNMET' }, speech_metrics: calm }
  assert.equal(comparablePreviousScore('experience-v1', current, previous), 80)
  assert.equal(comparablePreviousScore('experience-v2', current, previous), null, 'other rubric version')
  assert.equal(comparablePreviousScore('experience-v1', current, { ...previous, rubric_verdicts: null }), null, 'old report')
  assert.equal(comparablePreviousScore('experience-v1', current, null), null)
  assert.equal(comparablePreviousScore(undefined, current, previous), null)
  const unavailable = overallScoreOf({ STRUCTURE: 'MET' }, null)
  assert.equal(comparablePreviousScore('experience-v1', unavailable, previous), null, 'nothing to compare against')
})

test('needle angle spans the half circle and clamps', () => {
  assert.equal(needleAngle(0), -90)
  assert.equal(needleAngle(50), 0)
  assert.equal(needleAngle(100), 90)
  assert.equal(needleAngle(140), 90)
  assert.equal(needleAngle(-5), -90)
})

test('text alternative lists the score, band, previous score and every factor', () => {
  const text = scoreSummary(overallScoreOf({ ...allMet, LEARNING: 'UNDETERMINED', RELEVANCE: 'UNDETERMINED' }, null), 62)
  assert.match(text, /100점 중 100점, 매우 좋음 구간/)
  assert.match(text, /이전 답변 62점/)
  assert.match(text, /직무 연결 판정 못 함, 전달력 판정 못 함/)
})

test('nonverbal note counts only known habit cards and never scores them', () => {
  const note = nonverbalNote([
    { category: 'VERBAL', observation: '순간이 9번', metric_key: null },
    { category: 'NONVERBAL', observation: '답변 중 시선이 카메라 쪽에서 벗어난 순간이 2번, 모두 3.1초 있었어요(처음 0분 5초).', metric_key: 'GAZE_AWAY' },
    { category: 'NONVERBAL', observation: '웃는 표정이 나온 시간은 모두 4초, 얼굴이 보인 시간의 10%였어요.', metric_key: 'SMILE' },
    { category: 'NONVERBAL', observation: '답변 중 고개를 숙인 순간이 1번, 모두 1.2초 있었어요(처음 0분 9초).', metric_key: 'HEAD_DOWN' },
    { category: 'QUALITY', observation: '얼굴이나 손이 화면에 충분히 보이지 않아 일부 동작은 세지 않았어요.' },
  ])
  assert.equal(note, '시선 벗어남 2회 · 고개 숙임 1회')
  assert.equal(nonverbalNote([]), '')
})

test('next tip picks the lowest determined factor, earlier factor on ties, and stays short', async () => {
  const { NEXT_TIPS, nextTip } = await import('../src/features/report/overallScore.ts')
  const tip = nextTip(overallScoreOf({ ...allMet, OWN_ACTION: 'PARTIAL', RESULT: 'UNMET' }, calm))
  assert.equal(tip.key, 'SPECIFICITY') // 구체성·본인 역할 모두 50, 같으면 앞 항목
  assert.equal(nextTip(overallScoreOf({ ...allMet, OWN_ACTION: 'UNMET' }, calm)).key, 'OWN_ROLE')
  assert.equal(nextTip(overallScoreOf(allMet, calm)), null, 'nothing to improve')
  assert.equal(nextTip(overallScoreOf({ ...allMet, STRUCTURE: 'UNDETERMINED' }, { ...calm, filler_count: 9 })).key, 'DELIVERY')
  assert.equal(nextTip(null), null)
  for (const text of Object.values(NEXT_TIPS)) assert.ok([...text].length <= 42, text)
})
