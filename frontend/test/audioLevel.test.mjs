import assert from 'node:assert/strict'
import test from 'node:test'
import {
  FIRST_SOUND_MS, HEARD_MS, PRECHECK_SILENT_MS, RECORDING_SILENT_MS, SPEECH_DBFS, SPEECH_LEVEL_PERCENT, createMicCheck, createSilenceWatch,
  isSpeechLevel, levelPercent, meterBars, micCheckMessages, micCheckTones, rmsDbfs,
} from '../src/features/interview/audioLevel.ts'

const SPEECH = -25 // 측정한 합성 음성 중앙값 근처
const NOISE = -55 // −50 dBFS 백색잡음이 잡음 억제 뒤 보인 크기

function feedEvery(check, db, from, until, step = 100) {
  let state
  for (let now = from; now <= until; now += step) state = check.feed(db, now)
  return state
}

test('reads RMS level in dBFS and treats digital silence as no sound', () => {
  assert.equal(rmsDbfs(new Float32Array(2048)), -Infinity)
  assert.equal(rmsDbfs([]), -Infinity)
  assert.ok(Math.abs(rmsDbfs(new Float32Array(2048).fill(0.5)) - 20 * Math.log10(0.5)) < 1e-9)
  const sine = Float32Array.from({ length: 4800 }, (_, i) => Math.sin(2 * Math.PI * 440 * i / 48000))
  assert.ok(Math.abs(rmsDbfs(sine) - -3.01) < 0.05)
})

test('the measured speech level passes and the measured noise floor does not', () => {
  assert.ok(SPEECH >= SPEECH_DBFS)
  assert.ok(NOISE < SPEECH_DBFS)
})

test('meter fills from silence to loud speech without leaving 0..100', () => {
  assert.equal(levelPercent(-Infinity), 0)
  assert.equal(levelPercent(-120), 0)
  assert.equal(levelPercent(0), 100)
  assert.ok(levelPercent(SPEECH) > 50)
  assert.ok(levelPercent(NOISE) < 30)
})

test('pre-check passes once speech adds up to the heard time and stays passed', () => {
  const check = createMicCheck(0)
  assert.equal(check.feed(SPEECH, 100), 'listening')
  assert.equal(feedEvery(check, SPEECH, 200, HEARD_MS), 'heard')
  assert.equal(feedEvery(check, -Infinity, HEARD_MS + 100, PRECHECK_SILENT_MS * 2), 'heard')
})

test('short bursts below the heard time do not pass and noise alone never passes', () => {
  const check = createMicCheck(0)
  assert.equal(feedEvery(check, SPEECH, 100, HEARD_MS - 200), 'listening')
  assert.equal(feedEvery(check, NOISE, HEARD_MS, PRECHECK_SILENT_MS - 100), 'listening')
  assert.equal(check.feed(NOISE, PRECHECK_SILENT_MS), 'silent')
  // 안내를 본 뒤 말하면(또는 다른 마이크로 바꾸면) 통과로 바뀐다. 앞서 쌓인 300 ms에 이어진다.
  assert.equal(feedEvery(check, SPEECH, PRECHECK_SILENT_MS + 100, PRECHECK_SILENT_MS + 200), 'heard')
})

test('one loud sample after a stalled timer does not pass the pre-check', () => {
  const check = createMicCheck(0)
  check.feed(NOISE, 100)
  assert.equal(check.feed(SPEECH, 3000), 'listening')
  // 시간이 뒤로 가도 음수로 쌓이지 않는다.
  assert.equal(check.feed(SPEECH, 2900), 'listening')
  assert.equal(check.feed(SPEECH, 3100), 'listening')
  assert.equal(check.feed(SPEECH, 3200), 'heard')
})

test('a recording that never had sound warns early, before the pause limit', () => {
  assert.ok(FIRST_SOUND_MS < RECORDING_SILENT_MS)
  const watch = createSilenceWatch(0)
  assert.equal(feedEvery(watch, -Infinity, 100, FIRST_SOUND_MS - 100), false)
  assert.equal(watch.feed(-Infinity, FIRST_SOUND_MS), true)
  // 잡음만으로는 꺼지지 않고, 말소리가 들어오면 바로 꺼진다
  assert.equal(watch.feed(NOISE, FIRST_SOUND_MS + 5000), true)
  assert.equal(watch.feed(SPEECH, FIRST_SOUND_MS + 5100), false)
})

test('after speech the warning waits for the longer pause limit and clears as soon as sound returns', () => {
  const watch = createSilenceWatch(0)
  watch.feed(SPEECH, 1000)
  assert.equal(feedEvery(watch, -Infinity, 1100, 1000 + RECORDING_SILENT_MS - 100), false)
  assert.equal(watch.feed(-Infinity, 1000 + RECORDING_SILENT_MS), true)
  assert.equal(watch.feed(NOISE, 1000 + RECORDING_SILENT_MS + 5000), true)
  assert.equal(watch.feed(SPEECH, 1000 + RECORDING_SILENT_MS + 5100), false)
  assert.equal(watch.feed(-Infinity, 1000 + RECORDING_SILENT_MS + 5200), false)
  assert.equal(watch.feed(-Infinity, 1000 + RECORDING_SILENT_MS * 2 + 5100), true)
})

test('mic states have their own sentence and tone so color is not the only signal', () => {
  assert.equal(new Set(Object.values(micCheckMessages)).size, 3)
  assert.match(micCheckMessages.heard, /잘 들려요/)
  assert.match(micCheckMessages.silent, /들리지 않아요/)
  assert.deepEqual(micCheckTones, { listening: 'wait', heard: 'good', silent: 'bad' })
})

test('the meter marks the speech threshold and the room bars show any sound', () => {
  assert.equal(SPEECH_LEVEL_PERCENT, levelPercent(SPEECH_DBFS))
  assert.ok(isSpeechLevel(SPEECH))
  assert.ok(!isSpeechLevel(NOISE))
  assert.ok(!isSpeechLevel(-Infinity))
  assert.equal(meterBars(0), 0)
  assert.equal(meterBars(Number.NaN), 0)
  assert.equal(meterBars(1), 1)
  assert.equal(meterBars(levelPercent(SPEECH)), 4)
  assert.equal(meterBars(100), 5)
  assert.equal(meterBars(250), 5)
})

test('pauses shorter than the silent time while answering never warn', () => {
  const watch = createSilenceWatch(0)
  for (let start = 0; start < 120_000; start += 8000) {
    assert.equal(feedEvery(watch, SPEECH, start, start + 1000), false)
    assert.equal(feedEvery(watch, -Infinity, start + 1100, start + 7900), false)
  }
})
