import assert from 'node:assert/strict'
import test from 'node:test'
import { build } from 'vite'
import { frameEncoder } from '../src/features/interview/visionEncoder.ts'

function fakeCanvas() {
  const calls = []
  return { calls, toBlob: (done, type, quality) => { calls.push([type, quality]); done({ size: 1 }) } }
}

async function withGlobals(values, run) {
  const saved = Object.fromEntries(Object.keys(values).map(key => [key, globalThis[key]]))
  Object.assign(globalThis, values)
  try {
    return await run()
  } finally {
    for (const [key, value] of Object.entries(saved)) {
      if (value === undefined) delete globalThis[key]
      else globalThis[key] = value
    }
  }
}

class FakeWorker {
  static last
  constructor(url, options) {
    this.url = String(url)
    this.options = options
    this.posted = []
    this.terminated = false
    FakeWorker.last = this
  }
  postMessage(message, transfer) { this.posted.push([message, transfer]) }
  terminate() { this.terminated = true }
}

const browser = { Worker: FakeWorker, OffscreenCanvas: class {}, createImageBitmap: async () => ({ bitmap: true }) }

test('without a worker the frame is encoded on the canvas as before', async () => {
  const canvas = fakeCanvas()
  await withGlobals({ Worker: undefined }, () => {
    let blob
    frameEncoder(canvas).encode(result => { blob = result })
    assert.deepEqual(canvas.calls, [['image/jpeg', 0.65]])
    assert.equal(blob.size, 1)
  })
})

test('a worker encodes the frame off the main thread', async () => {
  const canvas = fakeCanvas()
  await withGlobals(browser, async () => {
    const encoder = frameEncoder(canvas)
    const worker = FakeWorker.last
    assert.match(worker.url, /visionEncoder\.worker\.ts$/)
    assert.equal(worker.options.type, 'module')
    const result = new Promise(resolve => encoder.encode(resolve))
    await new Promise(resolve => setTimeout(resolve))
    const [[message, transfer]] = worker.posted
    assert.deepEqual(message, { frame: { bitmap: true }, quality: 0.65 })
    assert.deepEqual(transfer, [message.frame])
    worker.onmessage({ data: { blob: { size: 7 } } })
    assert.equal((await result).size, 7)
    assert.deepEqual(canvas.calls, [])
    encoder.close()
    assert.ok(worker.terminated)
  })
})

test('a failing worker skips that frame and later frames use the canvas', async () => {
  const canvas = fakeCanvas()
  await withGlobals(browser, async () => {
    const encoder = frameEncoder(canvas)
    const worker = FakeWorker.last
    const first = new Promise(resolve => encoder.encode(resolve))
    await new Promise(resolve => setTimeout(resolve))
    worker.onerror()
    assert.equal(await first, null)
    assert.ok(worker.terminated)
    const second = await new Promise(resolve => encoder.encode(resolve))
    assert.equal(second.size, 1)
    assert.deepEqual(canvas.calls, [['image/jpeg', 0.65]])
  })
})

test('the worker draws the bitmap and replies with a JPEG', async () => {
  const replies = []
  const drawn = []
  let closed = false
  class FakeOffscreen {
    constructor(width, height) { Object.assign(this, { width, height }) }
    getContext() { return { drawImage: (frame, x, y) => drawn.push([frame.width, x, y]) } }
    async convertToBlob(options) { return { options } }
  }
  const scope = { postMessage: message => replies.push(message) }
  await withGlobals({ self: scope, OffscreenCanvas: FakeOffscreen }, async () => {
    await import('../src/features/interview/visionEncoder.worker.ts')
    await scope.onmessage({ data: { frame: { width: 640, height: 360, close: () => { closed = true } }, quality: 0.65 } })
  })
  assert.deepEqual(drawn, [[640, 0, 0]])
  assert.deepEqual(replies, [{ blob: { options: { type: 'image/jpeg', quality: 0.65 } } }])
  assert.ok(closed)
})

test('production build loads the frame encoder as a same-origin worker file', async () => {
  const result = await build({ logLevel: 'silent', build: { write: false } })
  const files = (Array.isArray(result) ? result : [result]).flatMap(bundle => bundle.output)
  const worker = files.find(file => /^assets\/visionEncoder\.worker-.*\.js$/.test(file.fileName))
  assert.ok(worker, 'Vite must emit the encoder worker as its own file')
  const room = files.find(file => file.type === 'chunk' && file.name === 'InterviewRoomView')
  assert.ok(room?.code.includes(worker.fileName.replace(/^assets\//, '')), 'the recording screen must load the emitted worker')
  assert.doesNotMatch(room.code, /blob:|data:text\/javascript/)
})
