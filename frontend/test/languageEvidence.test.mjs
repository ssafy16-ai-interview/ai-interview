import assert from 'node:assert/strict'
import test from 'node:test'
import { behaviorSceneOf, citedSpanIds, clock, prioritized, replayStartSeconds, transcriptEvidenceOf } from '../src/features/report/languageEvidence.ts'

const spoken = (span_id, start_ms) => ({ source_type: 'TRANSCRIPT', span_id, start_ms, end_ms: start_ms + 900, text: span_id })

test('clock and replay start use the transcript time with a short lead-in, never before 0', () => {
  assert.equal(clock(42_900), '0:42')
  assert.equal(clock(61_300), '1:01')
  assert.equal(clock(-5), '0:00')
  assert.equal(replayStartSeconds(61_300), 60.8)
  assert.equal(replayStartSeconds(200), 0)
})

test('language evidence keeps only transcript spans in time order; scenes stay with nonverbal cards', () => {
  const scene = { source_type: 'BEHAVIOR', start_ms: 3000, end_ms: 4000 }
  const card = { evidence: [spoken('late', 9000), scene, spoken('early', 1000)] }
  assert.deepEqual(transcriptEvidenceOf(card).map(source => source.span_id), ['early', 'late'])
  assert.equal(card.evidence[0].span_id, 'late', 'input order is not mutated')
  assert.deepEqual(behaviorSceneOf(card), scene)
  assert.deepEqual(transcriptEvidenceOf({}), [])
  assert.equal(behaviorSceneOf({ evidence: [spoken('a', 0)] }), undefined)
})

test('the first card is the one to fix first, and cited spans are collected for the transcript', () => {
  assert.deepEqual(prioritized(['a', 'b', 'c']), { lead: 'a', rest: ['b', 'c'] })
  assert.deepEqual(prioritized([]), { lead: undefined, rest: [] })
  const cited = citedSpanIds([{ evidence: [spoken('s8', 61_300)] }, { evidence: [spoken('s4', 22_400), spoken('s5', 35_000)] }, {}])
  assert.deepEqual([...cited].sort(), ['s4', 's5', 's8'])
})
