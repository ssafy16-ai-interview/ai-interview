import assert from 'node:assert/strict'
import test from 'node:test'
import { createPinia } from 'pinia'
import { formatTime, remainingSeconds, useInterviewPractice } from '../src/features/interview/practice.ts'

function fakeCamera() {
  const track = Object.assign(new EventTarget(), {
    readyState: 'live',
    stop() { this.readyState = 'ended' },
  })
  return { track, stream: { getTracks: () => [track], getVideoTracks: () => [track] } }
}

test('requests only video, accepts a question, and releases the track when reset', async () => {
  const practice = useInterviewPractice(createPinia())
  const camera = fakeCamera()
  assert.equal(practice.begin('첫 질문'), false)
  await practice.startCamera({
    getUserMedia: async constraints => {
      assert.equal(constraints.audio, false)
      return camera.stream
    },
  })
  assert.equal(practice.begin('   '), false)
  assert.equal(practice.begin('x'.repeat(2001)), false)
  assert.equal(practice.begin(' 첫 질문 '), true)
  assert.equal(practice.question, '첫 질문')
  practice.reset()
  assert.equal(camera.track.readyState, 'ended')
  assert.equal(practice.stream, null)
  assert.equal(practice.question, '')
})

test('distinguishes a denied permission from an unavailable camera and allows retry', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.startCamera({ getUserMedia: async () => { throw new DOMException('', 'NotAllowedError') } })
  assert.equal(practice.cameraError, 'permission')
  await practice.startCamera({ getUserMedia: async () => { throw new DOMException('', 'NotFoundError') } })
  assert.equal(practice.cameraError, 'missing')
  const camera = fakeCamera()
  await practice.startCamera({ getUserMedia: async () => camera.stream })
  assert.equal(practice.cameraError, null)
  camera.track.dispatchEvent(new Event('ended'))
  assert.equal(practice.cameraError, 'ended')
  assert.equal(practice.stream, null)
})

test('releases a stream returned by an old permission prompt after leaving', async () => {
  const practice = useInterviewPractice(createPinia())
  const oldCamera = fakeCamera()
  const newCamera = fakeCamera()
  let grant
  const request = practice.startCamera({ getUserMedia: () => new Promise(resolve => { grant = resolve }) })
  practice.reset()
  await practice.startCamera({ getUserMedia: async () => newCamera.stream })
  grant(oldCamera.stream)
  await request
  assert.equal(oldCamera.track.readyState, 'ended')
  assert.equal(practice.stream, newCamera.stream)
  assert.equal(newCamera.track.readyState, 'live')
  practice.reset()
})

test('uses the remaining deadline and never displays negative time', () => {
  assert.equal(formatTime(remainingSeconds(300000, 0)), '05:00')
  assert.equal(formatTime(remainingSeconds(300000, 12110)), '04:48')
  assert.equal(formatTime(remainingSeconds(300000, 300001)), '00:00')
})
