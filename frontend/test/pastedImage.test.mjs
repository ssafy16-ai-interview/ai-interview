import assert from 'node:assert/strict'
import test from 'node:test'
import { pastedImage } from '../src/features/interview/pastedImage.ts'

const clipboard = (text, files) => ({ getData: format => (format === 'text/plain' ? text : ''), files })

test('a pasted screenshot becomes an image file the posting import accepts', () => {
  const image = pastedImage(clipboard('', [new File([new Uint8Array([1, 2])], 'image.png', { type: 'image/png' })]))
  assert.equal(image.name, 'pasted-posting.png')
  assert.equal(image.type, 'image/png')
  assert.equal(image.size, 2)
  assert.equal(pastedImage(clipboard('', [new File(['x'], '', { type: 'image/jpeg' })])).name, 'pasted-posting.jpg')
})

test('text paste and unsupported or missing images keep the normal paste', () => {
  const png = new File(['x'], 'image.png', { type: 'image/png' })
  assert.equal(pastedImage(clipboard('담당 업무: 결제 API', [png])), null)
  assert.equal(pastedImage(clipboard('', [new File(['x'], 'a.gif', { type: 'image/gif' })])), null)
  assert.equal(pastedImage(clipboard('', [])), null)
  assert.equal(pastedImage(null), null)
})
