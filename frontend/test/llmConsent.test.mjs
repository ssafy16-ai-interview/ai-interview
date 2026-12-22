import assert from 'node:assert/strict'
import test from 'node:test'
import { postingReader } from '../src/features/interview/postingAnalysis.ts'

const accepted = { purpose: 'EXTERNAL_LLM', policy_version: 'v2.1', accepted: true }
const notYet = { ...accepted, accepted: false }

test('posting images are read by AI only with consent, and asked once otherwise', () => {
  assert.equal(postingReader(false, accepted, false), 'browser')
  assert.equal(postingReader(true, accepted, false), 'ai')
  assert.equal(postingReader(true, accepted, true), 'ai')
  assert.equal(postingReader(true, notYet, false), 'ask')
  assert.equal(postingReader(true, null, false), 'ask')
  assert.equal(postingReader(true, notYet, true), 'browser')
})
