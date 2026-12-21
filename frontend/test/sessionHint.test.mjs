import assert from 'node:assert/strict'
import test from 'node:test'
import { knownSignedOut, rememberSignedOut } from '../src/features/auth/sessionHint.ts'

function memoryStorage() {
  const values = new Map()
  return {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, String(value)),
    removeItem: key => values.delete(key),
    values,
  }
}

test('signed-out flag is unknown until set, then cleared by a server sign-in', () => {
  const storage = memoryStorage()
  assert.equal(knownSignedOut(storage), false)
  rememberSignedOut(true, storage)
  assert.equal(knownSignedOut(storage), true)
  assert.deepEqual([...storage.values.values()], ['1'])
  rememberSignedOut(false, storage)
  assert.equal(knownSignedOut(storage), false)
  assert.equal(storage.values.size, 0)
})

test('unavailable storage falls back to asking the server', () => {
  const broken = {
    getItem() { throw new Error('blocked') },
    setItem() { throw new Error('blocked') },
    removeItem() { throw new Error('blocked') },
  }
  assert.doesNotThrow(() => rememberSignedOut(true, broken))
  assert.equal(knownSignedOut(broken), false)
  assert.doesNotThrow(() => rememberSignedOut(true, undefined))
  assert.equal(knownSignedOut(undefined), false)
})
