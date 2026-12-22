import assert from 'node:assert/strict'
import test from 'node:test'
import { imageScale } from '../src/features/interview/imageScale.ts'

test('small posting captures are enlarged until the short edge reaches 1600px', () => {
  assert.equal(Math.round(699 * imageScale(699, 774)), 1600)
  assert.equal(Math.round(1425 * imageScale(1425, 1888)), 1600)
})

test('enlarging stops at a 4000px long edge, and large images still shrink to 2400px', () => {
  assert.equal(Math.round(3000 * imageScale(1000, 3000)), 4000)
  assert.equal(imageScale(2000, 1600), 1)
  assert.equal(Math.round(5000 * imageScale(1000, 5000)), 2400)
  assert.equal(Math.round(4000 * imageScale(3000, 4000)), 2400)
})
