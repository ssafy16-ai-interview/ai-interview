import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { describeChange } from '../src/features/interview/changeSummary.ts'
import { citationExcerpt, clock, FOLLOWUP_GUIDE, nonverbalCardsOf, sampleReport, speechMetricsOf } from '../src/features/sample/sampleReport.ts'

test('speech metrics follow the server rules: merged overlap, 3s silences, Hangul syllables and filler words', () => {
  const metrics = speechMetricsOf([
    { span_id: 'b', start_ms: 1000, end_ms: 3000, text: '음, 네 그렇습니다' },
    { span_id: 'a', start_ms: 0, end_ms: 2000, text: '어 A1' },
    { span_id: 'c', start_ms: 6000, end_ms: 7000, text: '그 음음 저' },
  ])
  assert.deepEqual(metrics, { speaking_ms: 4000, syllables_per_min: 180, filler_count: 3, long_silence_count: 1 })
  assert.deepEqual(speechMetricsOf([]), { speaking_ms: 0, syllables_per_min: null, filler_count: 0, long_silence_count: 0 })
})

test('sample transcript is ordered, shown as plain lines, and quoted strengths come from it', () => {
  sampleReport.spans.forEach((span, index) => {
    assert.ok(span.start_ms < span.end_ms)
    if (index) assert.ok(sampleReport.spans[index - 1].end_ms <= span.start_ms)
  })
  assert.ok(sampleReport.spans.at(-1).end_ms <= sampleReport.answerMs)
  assert.equal(sampleReport.transcript, sampleReport.spans.map(span => span.text).join('\n'))
  for (const item of sampleReport.improvements) {
    assert.deepEqual(Object.keys(item).sort(), ['evidence', 'explanation', 'id', 'observation', 'suggestion'])
  }
  const transcript = sampleReport.transcript
  for (const strength of sampleReport.strengths) {
    for (const [, quoted] of strength.matchAll(/"([^"]+)"/g)) assert.ok(transcript.includes(quoted), quoted)
  }
})

test('sample metrics are computed from the transcripts, and the retry improves on the earlier answer', () => {
  assert.deepEqual(sampleReport.speech, speechMetricsOf(sampleReport.spans))
  assert.equal(sampleReport.speech.filler_count, 3)
  assert.equal(sampleReport.speech.long_silence_count, 1)
  assert.equal(sampleReport.previousSpeech.filler_count, 5)
  assert.equal(sampleReport.previousSpeech.long_silence_count, 2)
})

test('sample comparison summary uses the same helper and states only measured changes', () => {
  const before = sampleReport.previousSpeech
  const after = sampleReport.speech
  assert.equal(describeChange([
    { label: '발화 시간', previous: before.speaking_ms / 1000, current: after.speaking_ms / 1000, unit: '초', kind: 'duration' },
    { label: '말 속도', previous: before.syllables_per_min, current: after.syllables_per_min, unit: '음절/분', kind: 'speed' },
    { label: '군말', previous: before.filler_count, current: after.filler_count, unit: '회', kind: 'count' },
    { label: '3초 이상 침묵', previous: before.long_silence_count, current: after.long_silence_count, unit: '회', kind: 'count' },
  ], { against: '지난 면접 답변' }), '지난 면접 답변보다 발화 시간이 30.7초에서 67.7초로 길어졌어요. 군말은 5회에서 3회로, 3초 이상 침묵은 2회에서 1회로 줄었어요.')
  const view = readFileSync(new URL('../src/views/SampleReportView.vue', import.meta.url), 'utf8')
  assert.match(view, /describeChange\(comparisonRows, \{ against: '지난 면접 답변' \}\)/)
  assert.match(view, /지난 면접\(.*\)의 같은 질문 첫 답변과 비교했어요/)
  assert.doesNotMatch(view, /판정 기준 검증 전/)
  // 측정 못 한 값을 0으로 채우지 않는다(POL-20)
  assert.doesNotMatch(view, /\?\? 0|speaking_ms \/ 1000/)
})

test('nonverbal sentences count events and report the first one like the server cards', () => {
  const cards = nonverbalCardsOf([
    { metric_key: 'HEAD_DOWN', start_ms: 36000, end_ms: 37600 },
    { metric_key: 'HEAD_DOWN', start_ms: 32100, end_ms: 33900 },
  ])
  assert.equal(cards.length, 1)
  assert.equal(cards[0].observation, '답변 중 고개를 숙인 순간이 2번, 모두 3.4초 있었어요(처음 0분 32초).')
  assert.deepEqual(cards[0].scene, { start_ms: 32100, end_ms: 33900 })
  assert.equal(cards[0].count, 2)
  assert.equal(clock(61300), '1:01')
})

test('citation excerpts pick the sentence with the most question words, like the server', () => {
  assert.equal(citationExcerpt('첫 문장이다. 측정 방법을 말한다. 끝.', '측정 방법을 알려 줘'), '측정 방법을 말한다.')
  assert.equal(citationExcerpt('하나. 둘.', '관계없는 질문'), '하나.')
  assert.equal([...citationExcerpt('가'.repeat(300), '가가')].length, 240)
})

test('coach citations have the server shape and quote the report card and the real interview guide', () => {
  const [feedback, guide] = sampleReport.coach.citations
  const card = sampleReport.improvements[0]
  assert.equal(feedback.source_type, 'FEEDBACK')
  assert.equal(feedback.title, card.observation)
  assert.ok(`${card.observation} ${card.explanation} ${card.suggestion}`.includes(feedback.excerpt))
  assert.equal(guide.source_type, 'KNOWLEDGE')
  const source = readFileSync(new URL('../../backend/ai-worker/src/main/resources/knowledge/seed/followup-questions.md', import.meta.url), 'utf8').replace(/\r\n/g, '\n')
  assert.ok(source.includes(`# ${guide.title}\n\n${FOLLOWUP_GUIDE.text}`))
  assert.ok(FOLLOWUP_GUIDE.text.includes(guide.excerpt))
  assert.match(guide.excerpt, /확실한 범위/)
})

test('sample language evidence has the API shape and quotes whole transcript spans with their own times', () => {
  const byId = new Map(sampleReport.spans.map(span => [span.span_id, span]))
  // 평가 프롬프트 v5 처럼 카드마다 근거 발화가 1~2개 붙는다.
  for (const card of sampleReport.improvements) assert.ok(card.evidence.length >= 1 && card.evidence.length <= 2, card.id)
  for (const card of sampleReport.improvements) {
    card.evidence.forEach((source, index) => {
      assert.deepEqual(Object.keys(source).sort(), ['end_ms', 'source_type', 'span_id', 'start_ms', 'text'])
      assert.equal(source.source_type, 'TRANSCRIPT')
      const span = byId.get(source.span_id)
      assert.ok(span, source.span_id)
      assert.equal(source.text, span.text)
      assert.equal(source.start_ms, span.start_ms)
      assert.equal(source.end_ms, span.end_ms)
      assert.ok(sampleReport.transcript.includes(source.text))
      assert.ok(source.end_ms <= sampleReport.answerMs)
      if (index) assert.ok(card.evidence[index - 1].start_ms <= source.start_ms)
    })
  }
  // 첫 카드는 결과 문장을 근거로 든다. 첫 화면 미리보기도 이 근거를 쓴다.
  assert.deepEqual(sampleReport.improvements[0].evidence.map(source => clock(source.start_ms)), ['1:01'])
  assert.match(sampleReport.improvements[0].evidence[0].text, /0\.3초/)
})

test('sample overall score uses the same rule as the real report and both pages place the gauge, then the cards, then the summary', async () => {
  const { overallScoreOf } = await import('../src/features/report/overallScore.ts')
  const sample = sampleReport.overallScore
  assert.equal(sample.score, 88)
  assert.equal(sample.factors.find(factor => factor.key === 'DELIVERY').score, overallScoreOf({ STRUCTURE: 'MET' }, sampleReport.speech).factors.at(-1).score)
  assert.equal(sampleReport.previousOverallScore, 60)
  for (const page of ['../src/views/SampleReportView.vue', '../src/components/ServerRoundReport.vue']) {
    const view = readFileSync(new URL(page, import.meta.url), 'utf8')
    const gauge = view.indexOf('<OverallScoreGauge')
    const cards = view.indexOf('id="improvements-heading"')
    const summary = view.indexOf('<h2>요약</h2>')
    assert.ok(gauge >= 0 && cards >= 0 && summary >= 0, page)
    assert.ok(gauge < cards && cards < summary, page)
  }
})
