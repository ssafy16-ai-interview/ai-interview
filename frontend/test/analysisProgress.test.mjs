import assert from 'node:assert/strict'
import test from 'node:test'
import { analysisSteps, elapsedLabel, progressHeadline, STATUS_POLL_LIMIT_MS } from '../src/features/interview/analysisProgress.ts'

const states = steps => Object.fromEntries(steps.map(step => [step.key, step.state]))

test('right after the answer ends, the video is saved first and later steps wait', () => {
  const steps = analysisSteps({ status: 'FINALIZING', stages: {}, original_media_id: null })
  assert.deepEqual(states(steps), { upload: 'active', transcript: 'waiting', language: 'waiting', nonverbal: 'active' })
  assert.equal(progressHeadline(steps), '답변 영상을 저장하고 있어요')
})

test('a saved original video counts as saved before the evaluation job sets the upload stage', () => {
  const steps = analysisSteps({ status: 'FINALIZING', stages: { nonverbal: 'OBSERVED' }, original_media_id: 'media-1' })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'active', language: 'waiting', nonverbal: 'active' })
  assert.equal(progressHeadline(steps), '말한 내용을 글로 옮기고 있어요')
  assert.match(steps[3].note, /내용 평가가 끝나면/)
})

test('a queued evaluation means the transcript is final and the evaluation is running', () => {
  const steps = analysisSteps({
    status: 'ANALYZING', stages: { upload: 'SUCCEEDED', transcript: 'SUCCEEDED', language: 'QUEUED' },
  })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'done', language: 'active', nonverbal: 'active' })
  assert.equal(progressHeadline(steps), '답변 내용을 평가하고 있어요')
})

test('language feedback published while behaviour notes are still being merged', () => {
  const steps = analysisSteps({
    status: 'PARTIAL_READY',
    stages: { upload: 'SUCCEEDED', transcript: 'SUCCEEDED', language: 'SUCCEEDED', nonverbal: 'OBSERVED' },
  })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'done', language: 'done', nonverbal: 'active' })
  assert.equal(steps[3].note, undefined)
  assert.equal(progressHeadline(steps), '시선·자세 같은 행동을 정리하고 있어요')
})

test('a silent answer skips the content evaluation and says why', () => {
  const steps = analysisSteps({ status: 'FINALIZING', stages: { transcript: 'SUCCEEDED', language: 'SKIPPED' }, original_media_id: 'm' })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'done', language: 'skipped', nonverbal: 'active' })
  assert.match(steps[2].note, /인식된 말이 없어/)
})

test('failed or skipped steps are shown as such, never as done', () => {
  const failed = analysisSteps({ status: 'FAILED', stages: { language: 'FAILED', nonverbal: 'FAILED' } })
  assert.equal(states(failed).language, 'failed')
  assert.equal(states(failed).nonverbal, 'failed')
  const skipped = analysisSteps({ status: 'PARTIAL_READY', stages: { language: 'SUCCEEDED', nonverbal: 'SKIPPED' } })
  assert.equal(states(skipped).nonverbal, 'skipped')
})

test('a silent answer published with behaviour notes only keeps the content step skipped', () => {
  const steps = analysisSteps({
    status: 'READY', stages: { transcript: 'SUCCEEDED', language: 'SKIPPED', nonverbal: 'SUCCEEDED' }, original_media_id: 'm',
  })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'done', language: 'skipped', nonverbal: 'done' })
  const failed = analysisSteps({ status: 'READY', stages: { language: 'FAILED', nonverbal: 'SUCCEEDED' } })
  assert.equal(states(failed).language, 'failed')
})

test('a failed content evaluation still says behaviour notes may arrive', () => {
  const steps = analysisSteps({
    status: 'FAILED', stages: { upload: 'SUCCEEDED', transcript: 'SUCCEEDED', language: 'FAILED' }, elapsed_since_finish_ms: 40_000,
  })
  assert.deepEqual(states(steps), { upload: 'done', transcript: 'done', language: 'failed', nonverbal: 'active' })
  assert.match(steps[3].note, /이어서 보여 드려요/)
})

test('once the screen stops asking, nothing is shown as still running', () => {
  const steps = analysisSteps({
    status: 'PARTIAL_READY', stages: { upload: 'SUCCEEDED', transcript: 'SUCCEEDED', language: 'SUCCEEDED' },
    elapsed_since_finish_ms: STATUS_POLL_LIMIT_MS,
  })
  assert.equal(states(steps).nonverbal, 'missing')
  assert.match(steps[3].note, /아직 행동 정리 결과가 없어요/)
  assert.ok(steps.every(step => step.state !== 'active'))
  assert.equal(progressHeadline(steps), '아직 받지 못한 결과가 있어요')
  const before = analysisSteps({
    status: 'PARTIAL_READY', stages: { language: 'SUCCEEDED' }, elapsed_since_finish_ms: STATUS_POLL_LIMIT_MS - 1,
  })
  assert.equal(states(before).nonverbal, 'active')
})

test('a ready round shows every step done while the report loads', () => {
  const steps = analysisSteps({ status: 'READY', stages: {} })
  assert.ok(steps.every(step => step.state === 'done'))
  assert.equal(progressHeadline(steps), '결과를 불러오고 있어요')
})

test('elapsed time reads in seconds, then minutes', () => {
  assert.equal(elapsedLabel(0), '방금 답변을 마쳤어요')
  assert.equal(elapsedLabel(23_400), '답변을 마친 지 23초 지났어요')
  assert.equal(elapsedLabel(60_000), '답변을 마친 지 1분 지났어요')
  assert.equal(elapsedLabel(125_999), '답변을 마친 지 2분 5초 지났어요')
  assert.equal(elapsedLabel(-5), '방금 답변을 마쳤어요')
})
