import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { build } from 'vite'

test('vision audio sends one-second PCM buffers and flushes the remainder', () => {
  const messages = []
  let Processor
  runInNewContext(readFileSync(new URL('../src/features/interview/visionAudio.worklet.js', import.meta.url), 'utf8'), {
    AudioWorkletProcessor: class {
      port = { postMessage: data => messages.push(data) }
    },
    registerProcessor: (name, type) => {
      assert.equal(name, 'interview-pcm')
      Processor = type
    },
  })
  const processor = new Processor()
  processor.port.onmessage({ data: 'start' })
  const samples = new Float32Array(16001)
  samples[0] = -1
  samples[1] = 1
  samples[16000] = 0.5
  processor.process([[samples]])
  processor.port.onmessage({ data: 'flush' })
  assert.deepEqual(messages.map(message => message.type), ['pcm', 'pcm', 'flushed'])
  assert.equal(messages[0].pcm.byteLength, 32000)
  assert.equal(new DataView(messages[0].pcm).getInt16(0, true), -32768)
  assert.equal(new DataView(messages[0].pcm).getInt16(2, true), 32767)
  assert.equal(messages[1].captureMs, 1000)
  assert.equal(new DataView(messages[1].pcm).getInt16(0, true), 16383)
})

test('production build references the audio worklet as a same-origin file', async () => {
  const result = await build({ logLevel: 'silent', build: { write: false } })
  const files = (Array.isArray(result) ? result : [result]).flatMap(bundle => bundle.output)
  const worklet = files.find(file => file.type === 'asset' && /^assets\/visionAudio\.worklet-.*\.js$/.test(file.fileName))
  assert.ok(worklet, 'Vite must emit a standalone worklet asset')
  const room = files.find(file => file.type === 'chunk' && file.name === 'InterviewRoomView')
  assert.ok(room?.code.includes('/' + worklet.fileName), 'the recording screen must load the emitted file')
  assert.doesNotMatch(room.code, /data:text\/javascript/)
})
