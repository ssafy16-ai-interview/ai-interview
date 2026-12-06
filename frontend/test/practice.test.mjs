import assert from 'node:assert/strict'
import test from 'node:test'
import { createPinia } from 'pinia'
import { formatTime, remainingSeconds, sampleQuestions, useInterviewPractice } from '../src/features/interview/practice.ts'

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

test('completes one answer, releases the webcam, and preserves the result until leaving', async () => {
  const practice = useInterviewPractice(createPinia())
  const camera = fakeCamera()
  assert.equal(practice.completeAnswer(1), false)
  assert.equal(practice.finishSession(), false)
  await practice.startCamera({ getUserMedia: async () => camera.stream })
  assert.equal(practice.begin('내가 고른 질문'), true)
  assert.equal(practice.completeAnswer(23.8, 1000), true)
  assert.equal(practice.completeAnswer(48), false)
  assert.equal(practice.result.question, '내가 고른 질문')
  assert.equal(practice.result.durationSeconds, 23)
  assert.equal(practice.result.nonverbalReadyAt, 7000)
  assert.equal(camera.track.readyState, 'ended')
  assert.equal(practice.sessionFinished, false)
  assert.equal(practice.finishSession(), true)
  assert.equal(practice.sessionFinished, true)
  assert.equal(practice.result.question, '내가 고른 질문')
  practice.reset()
  assert.equal(practice.result, null)
  assert.equal(practice.sessionFinished, false)
})

test('offers no follow-up for the example with enough detail', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.startCamera({ getUserMedia: async () => fakeCamera().stream })
  assert.equal(practice.begin(sampleQuestions[1]), true)
  assert.equal(practice.completeAnswer(10), true)
  assert.equal(practice.followupsUsed, 0)
  assert.equal(practice.nextFollowup, null)
  assert.equal(practice.prepareFollowup(), false)
})

test('charges only when a follow-up starts and caps a session at two', async () => {
  const practice = useInterviewPractice(createPinia())
  const camera = { getUserMedia: async () => fakeCamera().stream }
  await practice.startCamera(camera)
  assert.equal(practice.begin(sampleQuestions[0]), true)
  assert.equal(practice.completeAnswer(20), true)
  const first = practice.nextFollowup.question
  assert.equal(practice.prepareFollowup(), true)
  assert.equal(practice.startFollowup(), false)
  await practice.startCamera(camera)
  const previewStream = practice.stream
  practice.cancelFollowupPreview()
  assert.equal(previewStream.getTracks()[0].readyState, 'ended')
  assert.equal(practice.followupsUsed, 0)
  assert.equal(practice.nextFollowup.question, first)

  assert.equal(practice.prepareFollowup(), true)
  await practice.startCamera(camera)
  assert.equal(practice.startFollowup(), true)
  assert.equal(practice.question, first)
  assert.equal(practice.startFollowup(), false)
  assert.equal(practice.followupsUsed, 1)
  assert.equal(practice.completeAnswer(15), true)
  const second = practice.nextFollowup.question
  assert.notEqual(second, first)
  assert.equal(practice.prepareFollowup(), true)
  await practice.startCamera(camera)
  assert.equal(practice.startFollowup(), true)
  assert.equal(practice.completeAnswer(5), true)
  assert.equal(practice.followupsUsed, 2)
  assert.equal(practice.nextFollowup, null)
  assert.equal(practice.prepareFollowup(), false)
  assert.deepEqual(practice.rounds.map(round => round.question), [sampleQuestions[0], first, second])
  assert.equal(practice.totalSeconds, 40)
})

test('a retry keeps the same question and has a separate three-attempt limit', async () => {
  const practice = useInterviewPractice(createPinia())
  const camera = { getUserMedia: async () => fakeCamera().stream }
  await practice.startCamera(camera)
  assert.equal(practice.begin(sampleQuestions[0]), true)
  assert.equal(practice.completeAnswer(20), true)
  for (let attempt = 0; attempt < 3; attempt++) {
    assert.equal(practice.prepareRetry(), true)
    assert.equal(practice.startRetry(), false)
    await practice.startCamera(camera)
    assert.equal(practice.startRetry(), true)
    assert.equal(practice.question, sampleQuestions[0])
    assert.equal(practice.completeAnswer(10), true)
    assert.equal(practice.result.kind, 'retry')
  }
  assert.equal(practice.prepareRetry(), false)
  assert.equal(practice.followupsUsed, 0)
})
