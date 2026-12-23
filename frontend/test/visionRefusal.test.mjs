import assert from 'node:assert/strict'
import test from 'node:test'
import { VisionRefusedError, visionStartMessage } from '../src/features/interview/visionRefusal.ts'

test('a full live-stream server asks the user to retry a little later', () => {
  assert.equal(visionStartMessage(new VisionRefusedError('SERVER_BUSY')), '지금 면접 중인 사용자가 많아요. 잠시 뒤 다시 시도해 주세요.')
})

test('other refusals and connection failures keep the generic start message', () => {
  for (const error of [new VisionRefusedError('ANALYZER_UNAVAILABLE'), new VisionRefusedError(undefined),
    new Error('Vision connection closed'), undefined]) {
    assert.equal(visionStartMessage(error), '실시간 분석에 연결하지 못했어요. 다시 시도해 주세요.')
  }
})
