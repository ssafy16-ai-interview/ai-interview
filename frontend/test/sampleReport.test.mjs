import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { clock, nonverbalCardsOf, sampleReport, speechMetricsOf } from '../src/features/sample/sampleReport.ts'

test('speech metrics follow the server rules: merged overlap, 3s silences, Hangul syllables and filler words', () => {
  const metrics = speechMetricsOf([
    { id: 'b', start_ms: 1000, end_ms: 3000, text: '음, 네 그렇습니다' },
    { id: 'a', start_ms: 0, end_ms: 2000, text: '어 A1' },
    { id: 'c', start_ms: 6000, end_ms: 7000, text: '그 음음 저' },
  ])
  assert.deepEqual(metrics, { speaking_ms: 4000, syllables_per_min: 180, filler_count: 3, long_silence_count: 1 })
  assert.deepEqual(speechMetricsOf([]), { speaking_ms: 0, syllables_per_min: null, filler_count: 0, long_silence_count: 0 })
})

test('sample transcript is ordered and every quoted evidence is taken from its span', () => {
  const byId = new Map(sampleReport.spans.map(span => [span.id, span]))
  sampleReport.spans.forEach((span, index) => {
    assert.ok(span.start_ms < span.end_ms)
    if (index) assert.ok(sampleReport.spans[index - 1].end_ms <= span.start_ms)
  })
  assert.ok(sampleReport.spans.at(-1).end_ms <= sampleReport.answerMs)
  for (const item of sampleReport.improvements) {
    assert.ok(item.evidence.length > 0, item.id)
    for (const evidence of item.evidence) assert.ok(byId.get(evidence.span_id)?.text.includes(evidence.quote), evidence.quote)
  }
  const transcript = sampleReport.spans.map(span => span.text).join(' ')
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

test('nonverbal sentences count events and report the first one like the server cards', () => {
  const cards = nonverbalCardsOf([
    { metric_key: 'HEAD_DOWN', start_ms: 36000, end_ms: 37600 },
    { metric_key: 'HEAD_DOWN', start_ms: 32100, end_ms: 33900 },
  ])
  assert.equal(cards.length, 1)
  assert.equal(cards[0].observation, '답변 중 고개를 숙인 순간이 2번, 모두 3.4초 있었어요(처음 0분 32초).')
  assert.deepEqual(cards[0].scene, { start_ms: 32100, end_ms: 33900 })
  assert.equal(clock(61300), '1:01')
})

test('coach citations quote the sample report and the real interview guide verbatim', () => {
  const [report, guide] = sampleReport.coach.citations
  assert.equal(report.excerpt, sampleReport.improvements[0].explanation)
  const source = readFileSync(new URL('../../backend/ai-worker/src/main/resources/knowledge/seed/followup-questions.md', import.meta.url), 'utf8')
  assert.ok(source.includes(`title: ${guide.title}`))
  assert.ok(source.includes(guide.excerpt))
})
