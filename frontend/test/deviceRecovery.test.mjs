import assert from 'node:assert/strict'
import test from 'node:test'
import { deviceMessages, deviceRecovery } from '../src/features/interview/practice.ts'

test('device messages stay short and do not name an operating system, browser, or development preview', () => {
  assert.deepEqual(Object.keys(deviceMessages).sort(), ['ended', 'missing', 'permission', 'unavailable', 'unsupported'])
  for (const message of Object.values(deviceMessages)) {
    assert.doesNotMatch(message, /Windows|macOS|Chrome|Edge|Safari|미리보기 주소/)
    assert.ok(message.length <= 70, message)
  }
  assert.match(deviceMessages.permission, /사이트 설정/)
})

test('offers a file answer for any device error only when the round accepts a file', () => {
  for (const error of ['permission', 'missing', 'unavailable', 'unsupported', 'ended']) {
    assert.equal(deviceRecovery([error, null], { recorderAvailable: true, fileAllowed: true }).fileFallback, true, error)
    assert.equal(deviceRecovery([null, error], { recorderAvailable: true, fileAllowed: false }).fileFallback, false, error)
    assert.equal(deviceRecovery([null, error], { recorderAvailable: true, fileAllowed: false }).blocked, true, error)
  }
})

test('stays quiet while devices are fine and retries only errors the user can fix', () => {
  assert.deepEqual(deviceRecovery([null, null], { recorderAvailable: true, fileAllowed: true }),
    { blocked: false, retry: false, fileFallback: false })
  assert.equal(deviceRecovery(['permission', null], { recorderAvailable: true, fileAllowed: true }).retry, true)
  assert.equal(deviceRecovery(['missing', 'ended'], { recorderAvailable: true, fileAllowed: true }).retry, true)
  assert.equal(deviceRecovery(['unsupported', 'unsupported'], { recorderAvailable: true, fileAllowed: true }).retry, false)
})

test('a browser without recording support is blocked without a retry but can still answer with a file', () => {
  assert.deepEqual(deviceRecovery([null, null], { recorderAvailable: false, fileAllowed: true }),
    { blocked: true, retry: false, fileFallback: true })
  assert.deepEqual(deviceRecovery(['permission', null], { recorderAvailable: false, fileAllowed: false }),
    { blocked: true, retry: false, fileFallback: false })
})
