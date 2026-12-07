import assert from 'node:assert/strict'
import test from 'node:test'
import { previewPhase } from '../src/features/interview/capture.ts'

test('upload and analysis failures occur at their own stages and recover on retry', () => {
  assert.equal(previewPhase('upload-error', 1, 700), 'uploading')
  assert.equal(previewPhase('upload-error', 1, 1000), 'upload-error')
  assert.equal(previewPhase('upload-error', 2, 1700), 'ready')
  assert.equal(previewPhase('analysis-error', 1, 900), 'analyzing')
  assert.equal(previewPhase('analysis-error', 1, 1700), 'analysis-error')
  assert.equal(previewPhase('analysis-error', 2, 1700), 'ready')
  assert.equal(previewPhase('partial', 1, 1700), 'ready')
})
