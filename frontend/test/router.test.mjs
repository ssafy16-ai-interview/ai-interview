import assert from 'node:assert/strict'
import test from 'node:test'
import { createMemoryHistory } from 'vue-router'
import { createAppRouter } from '../src/router.ts'

test('the home URL resolves to the application entry view', () => {
  const router = createAppRouter(createMemoryHistory())
  assert.equal(router.resolve('/').name, 'home')
})
