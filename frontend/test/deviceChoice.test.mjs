import assert from 'node:assert/strict'
import test from 'node:test'
import { createPinia } from 'pinia'
import { activeDeviceId, deviceOptions } from '../src/features/interview/mediaDevices.ts'
import { PERMISSION_HINT_MS, permissionWaitMessage, useInterviewPractice } from '../src/features/interview/practice.ts'

function fakeStream(kind, deviceId = 'default') {
  const track = Object.assign(new EventTarget(), {
    readyState: 'live',
    stop() { this.readyState = 'ended' },
    getSettings: () => ({ deviceId }),
  })
  return { track, stream: { getTracks: () => [track], getVideoTracks: () => kind === 'camera' ? [track] : [], getAudioTracks: () => kind === 'microphone' ? [track] : [] } }
}

test('lists only devices that can be chosen and names unnamed ones by number', () => {
  const list = [
    { kind: 'videoinput', deviceId: '', label: '' },
    { kind: 'audioinput', deviceId: 'default', label: '기본값 - 마이크 배열' },
    { kind: 'videoinput', deviceId: 'cam-usb', label: 'USB Camera (1234:5678)' },
    { kind: 'audiooutput', deviceId: 'speaker', label: '스피커' },
    { kind: 'audioinput', deviceId: 'mic-usb', label: '' },
  ]
  assert.deepEqual(deviceOptions(list, 'videoinput'), [{ id: 'cam-usb', label: 'USB Camera (1234:5678)' }])
  assert.deepEqual(deviceOptions(list, 'audioinput'), [
    { id: 'default', label: '기본값 - 마이크 배열' }, { id: 'mic-usb', label: '마이크 2' },
  ])
  assert.deepEqual(deviceOptions([], 'audioinput'), [])
})

test('reads the id of the device a stream is using', () => {
  assert.equal(activeDeviceId(fakeStream('camera', 'cam-usb').stream), 'cam-usb')
  assert.equal(activeDeviceId(null), '')
})

test('switching a connected device reopens only that device with the chosen id', async () => {
  const practice = useInterviewPractice(createPinia())
  const builtIn = fakeStream('camera', 'cam-built-in')
  const microphone = fakeStream('microphone')
  await practice.startDevice('camera', { getUserMedia: async () => builtIn.stream })
  await practice.startDevice('microphone', { getUserMedia: async () => microphone.stream })
  const usb = fakeStream('camera', 'cam-usb')
  const requests = []
  await practice.chooseDevice('camera', 'cam-usb', {
    getUserMedia: async constraints => { requests.push(constraints); return usb.stream },
  })
  assert.deepEqual(requests, [{ audio: false, video: { deviceId: { exact: 'cam-usb' }, width: { ideal: 1280 }, height: { ideal: 720 } } }])
  assert.equal(builtIn.track.readyState, 'ended')
  assert.equal(practice.stream, usb.stream)
  assert.equal(practice.devices.microphone, microphone.stream)
  assert.equal(microphone.track.readyState, 'live')
  assert.equal(practice.devicesReady, true)
})

test('choosing a device while it is off only remembers it for the next start', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.chooseDevice('microphone', 'mic-usb', { getUserMedia: async () => assert.fail('should not open') })
  assert.equal(practice.chosenDevices.microphone, 'mic-usb')
  const requests = []
  await practice.startDevice('microphone', {
    getUserMedia: async constraints => { requests.push(constraints); return fakeStream('microphone', 'mic-usb').stream },
  })
  assert.deepEqual(requests, [{ audio: { deviceId: { exact: 'mic-usb' } }, video: false }])
})

test('an unplugged chosen device falls back to the browser default once', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.chooseDevice('microphone', 'mic-gone')
  const requests = []
  const fallback = fakeStream('microphone')
  await practice.startDevice('microphone', {
    getUserMedia: async constraints => {
      requests.push(constraints)
      if (requests.length === 1) throw new DOMException('', 'OverconstrainedError')
      return fallback.stream
    },
  })
  assert.deepEqual(requests.map(request => request.audio), [{ deviceId: { exact: 'mic-gone' } }, true])
  assert.equal(practice.chosenDevices.microphone, '')
  assert.equal(practice.devices.microphone, fallback.stream)
  assert.equal(practice.deviceErrors.microphone, null)
})

test('a blocked permission on a chosen device is reported without retrying', async () => {
  const practice = useInterviewPractice(createPinia())
  await practice.chooseDevice('camera', 'cam-usb')
  let calls = 0
  await practice.startDevice('camera', { getUserMedia: async () => { calls++; throw new DOMException('', 'NotAllowedError') } })
  assert.equal(calls, 1)
  assert.equal(practice.deviceErrors.camera, 'permission')
  assert.equal(practice.chosenDevices.camera, 'cam-usb')
})

test('the permission wait hint points at the address bar without naming a browser', () => {
  assert.ok(PERMISSION_HINT_MS >= 1000)
  assert.match(permissionWaitMessage, /주소창/)
  assert.doesNotMatch(permissionWaitMessage, /Windows|macOS|Chrome|Edge|Safari/)
  assert.ok(permissionWaitMessage.length <= 70)
})
