import assert from 'node:assert/strict'
import test from 'node:test'
import { createPinia } from 'pinia'
import {
  ANSWER_LIMIT_SECONDS, ANSWER_TIME_OPTIONS, COUNTDOWN_SECONDS, DEFAULT_ANSWER_TIME, TIME_WARNING_SECONDS, answerTimeLabel, choosesAnswerTime, formatTime,
  inTimeWarning, isAnswerTimeOption, remainingSeconds, sampleQuestions, useInterviewPractice,
} from '../src/features/interview/practice.ts'

function fakeDevice(kind = 'camera') {
  const track = Object.assign(new EventTarget(), {
    readyState: 'live',
    stop() { this.readyState = 'ended' },
  })
  return { track, stream: { getTracks: () => [track], getVideoTracks: () => kind === 'camera' ? [track] : [], getAudioTracks: () => kind === 'microphone' ? [track] : [] } }
}

async function connectDevices(practice) {
  const camera = fakeDevice()
  const microphone = fakeDevice('microphone')
  await practice.startDevice('camera', { getUserMedia: async () => camera.stream })
  await practice.startDevice('microphone', { getUserMedia: async () => microphone.stream })
  return { camera, microphone }
}

test('checks camera and microphone separately, preserves camera on microphone denial, and releases both', async () => {
  const practice = useInterviewPractice(createPinia())
  const camera = fakeDevice()
  const microphone = fakeDevice('microphone')
  assert.equal(practice.begin('첫 질문'), false)
  await practice.startDevice('camera', {
    getUserMedia: async constraints => {
      assert.equal(constraints.audio, false)
      return camera.stream
    },
  })
  assert.equal(practice.begin('첫 질문'), false)
  await practice.startDevice('microphone', { getUserMedia: async () => { throw new DOMException('', 'NotAllowedError') } })
  assert.equal(practice.deviceErrors.microphone, 'permission')
  assert.equal(practice.stream, camera.stream)
  assert.equal(camera.track.readyState, 'live')
  await practice.startDevice('microphone', {
    getUserMedia: async constraints => {
      assert.equal(constraints.video, false)
      assert.equal(constraints.audio, true)
      return microphone.stream
    },
  })
  assert.equal(practice.deviceErrors.microphone, null)
  assert.equal(practice.begin('   '), false)
  assert.equal(practice.begin('x'.repeat(2001)), false)
  assert.equal(practice.begin(' 첫 질문 '), true)
  assert.equal(practice.question, '첫 질문')
  practice.reset()
  assert.equal(camera.track.readyState, 'ended')
  assert.equal(microphone.track.readyState, 'ended')
  assert.equal(practice.stream, null)
  assert.equal(practice.question, '')
})

test('distinguishes a denied permission from an unavailable camera and allows retry', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.startDevice('camera', { getUserMedia: async () => { throw new DOMException('', 'NotAllowedError') } })
  assert.equal(practice.deviceErrors.camera, 'permission')
  await practice.startDevice('camera', { getUserMedia: async () => { throw new DOMException('', 'NotFoundError') } })
  assert.equal(practice.deviceErrors.camera, 'missing')
  const camera = fakeDevice()
  await practice.startDevice('camera', { getUserMedia: async () => camera.stream })
  assert.equal(practice.deviceErrors.camera, null)
  camera.track.dispatchEvent(new Event('ended'))
  assert.equal(practice.deviceErrors.camera, 'ended')
  assert.equal(practice.stream, null)
})

test('releases a stream returned by an old permission prompt after leaving', async () => {
  const practice = useInterviewPractice(createPinia())
  const oldCamera = fakeDevice()
  const newCamera = fakeDevice()
  let grant
  const request = practice.startDevice('camera', { getUserMedia: () => new Promise(resolve => { grant = resolve }) })
  practice.reset()
  await practice.startDevice('camera', { getUserMedia: async () => newCamera.stream })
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

test('counts down 3-2-1 before recording and ends exactly at the deadline', () => {
  assert.equal(COUNTDOWN_SECONDS, 3)
  const deadline = 1000 + COUNTDOWN_SECONDS * 1000
  assert.deepEqual([1000, 1999, 2001, 3001, 3999, 4000].map(now => remainingSeconds(deadline, now)), [3, 3, 2, 1, 1, 0])
})

test('warns only in the last ten seconds of a longer answer', () => {
  assert.equal(TIME_WARNING_SECONDS, 10)
  assert.equal(inTimeWarning(11, 30), false)
  assert.equal(inTimeWarning(10, 30), true)
  assert.equal(inTimeWarning(1, 30), true)
  assert.equal(inTimeWarning(0, 30), false)
  assert.equal(inTimeWarning(10, 10), false)
  for (const limit of ANSWER_TIME_OPTIONS) assert.equal(inTimeWarning(limit, limit), false)
})

test('offers only the four answer time options and keeps the MP4 limit separate', async () => {
  assert.deepEqual([...ANSWER_TIME_OPTIONS], [30, 60, 90, 120])
  assert.equal(DEFAULT_ANSWER_TIME, 120)
  assert.deepEqual(ANSWER_TIME_OPTIONS.map(answerTimeLabel), ['30초', '1분', '1분 30초', '2분'])
  for (const value of ANSWER_TIME_OPTIONS) assert.equal(isAnswerTimeOption(value), true)
  for (const value of [0, 29, 45, 120.5, 121, 180, 300, '120', null, undefined, Number.NaN]) assert.equal(isAnswerTimeOption(value), false)
  assert.equal(ANSWER_LIMIT_SECONDS, 300)
  const practice = useInterviewPractice(createPinia())
  await connectDevices(practice)
  assert.equal(practice.begin('시간을 고른 질문', 60), true)
  assert.equal(practice.answerLimit, 60)
  assert.equal(practice.completeAnswer(75), true)
  assert.equal(practice.result.durationSeconds, 60)
})

test('asks for an answer time only for a new camera session', () => {
  const fresh = { retry: false, followup: false, savedSession: false, uploadingFile: false }
  assert.equal(choosesAnswerTime(fresh), true)
  for (const key of ['retry', 'followup', 'savedSession', 'uploadingFile']) {
    assert.equal(choosesAnswerTime({ ...fresh, [key]: true }), false, key)
  }
})

test('completes one answer, releases the webcam, and preserves the result until leaving', async () => {
  const practice = useInterviewPractice(createPinia())
  assert.equal(practice.completeAnswer(1), false)
  assert.equal(practice.finishSession(), false)
  const { camera, microphone } = await connectDevices(practice)
  assert.equal(practice.begin('내가 고른 질문'), true)
  assert.equal(practice.completeAnswer(23.8, 1000), true)
  assert.equal(practice.completeAnswer(48), false)
  assert.equal(practice.result.question, '내가 고른 질문')
  assert.equal(practice.result.durationSeconds, 23)
  assert.equal(practice.result.nonverbalReadyAt, 7000)
  assert.equal(camera.track.readyState, 'ended')
  assert.equal(microphone.track.readyState, 'ended')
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
  await connectDevices(practice)
  assert.equal(practice.begin(sampleQuestions[1]), true)
  assert.equal(practice.completeAnswer(10), true)
  assert.equal(practice.followupsUsed, 0)
  assert.equal(practice.nextFollowup, null)
  assert.equal(practice.prepareFollowup(), false)
})

test('charges only when a follow-up starts and caps a session at two', async () => {
  const practice = useInterviewPractice(createPinia())
  await connectDevices(practice)
  assert.equal(practice.begin(sampleQuestions[0]), true)
  assert.equal(practice.completeAnswer(20), true)
  const first = practice.nextFollowup.question
  assert.equal(practice.prepareFollowup(), true)
  assert.equal(practice.startFollowup(), false)
  await connectDevices(practice)
  const previewStream = practice.stream
  practice.cancelFollowupPreview()
  assert.equal(previewStream.getTracks()[0].readyState, 'ended')
  assert.equal(practice.followupsUsed, 0)
  assert.equal(practice.nextFollowup.question, first)

  assert.equal(practice.prepareFollowup(), true)
  await connectDevices(practice)
  assert.equal(practice.startFollowup(), true)
  assert.equal(practice.question, first)
  assert.equal(practice.startFollowup(), false)
  assert.equal(practice.followupsUsed, 1)
  assert.equal(practice.completeAnswer(15), true)
  const second = practice.nextFollowup.question
  assert.notEqual(second, first)
  assert.equal(practice.prepareFollowup(), true)
  await connectDevices(practice)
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
  await connectDevices(practice)
  assert.equal(practice.begin(sampleQuestions[0]), true)
  assert.equal(practice.completeAnswer(20), true)
  for (let attempt = 0; attempt < 3; attempt++) {
    assert.equal(practice.prepareRetry(), true)
    assert.equal(practice.startRetry(), false)
    await connectDevices(practice)
    assert.equal(practice.startRetry(), true)
    assert.equal(practice.question, sampleQuestions[0])
    assert.equal(practice.completeAnswer(10), true)
    assert.equal(practice.result.kind, 'retry')
  }
  assert.equal(practice.prepareRetry(), false)
  assert.equal(practice.followupsUsed, 0)
})

test('leaving a practice keeps the typed preparation draft but forgets the confirmed question', () => {
  const practice = useInterviewPractice(createPinia())
  practice.preparation = { role: '백엔드 개발자', posting: '주요 업무\n- API 설계', introduction: '결제 API를 개선했습니다.', requirements: 'API 설계' }
  practice.practiceRole = '백엔드 개발자'
  practice.preparedQuestion = '결제 API 개선 경험을 설명해 주세요.'
  practice.preparationConfirmed = true
  practice.reset()
  assert.equal(practice.preparation.posting, '주요 업무\n- API 설계')
  assert.equal(practice.preparation.introduction, '결제 API를 개선했습니다.')
  assert.equal(practice.preparationConfirmed, false)
  assert.equal(practice.practiceRole, '')
  assert.equal(practice.preparedQuestion, '')
})
