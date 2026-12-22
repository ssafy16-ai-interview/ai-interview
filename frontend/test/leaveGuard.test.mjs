import assert from 'node:assert/strict'
import test from 'node:test'
import { blocksUnload, leaveGuard } from '../src/features/interview/leaveGuard.ts'

const phases = ['countdown', 'starting', 'recording', 'ending', 'uploading', 'upload-error', 'start-error', 'end-error', 'device-error']

test('녹화 전·녹화 중·저장 중에만 나가기를 묻는다', () => {
  assert.deepEqual(Object.fromEntries(phases.map(phase => [phase, leaveGuard(phase)])), {
    countdown: 'before-recording',
    starting: 'before-recording',
    recording: 'recording',
    ending: 'saving',
    uploading: 'saving',
    'upload-error': 'none',
    'start-error': 'none',
    'end-error': 'none',
    'device-error': 'none',
  })
})

test('저장에 실패했어도 녹화한 답변이 남아 있으면 나가기를 묻는다', () => {
  assert.deepEqual(Object.fromEntries(phases.map(phase => [phase, leaveGuard(phase, true)])), {
    countdown: 'before-recording',
    starting: 'before-recording',
    recording: 'recording',
    ending: 'saving',
    uploading: 'saving',
    'upload-error': 'unsaved',
    'start-error': 'none',
    'end-error': 'unsaved',
    'device-error': 'none',
  })
})

test('탭 닫기 확인은 녹화한 것이 사라지는 단계에서만 건다', () => {
  assert.deepEqual(phases.filter(phase => blocksUnload(phase)), ['recording', 'ending', 'uploading'])
  assert.deepEqual(phases.filter(phase => blocksUnload(phase, true)),
    ['recording', 'ending', 'uploading', 'upload-error', 'end-error'])
})
