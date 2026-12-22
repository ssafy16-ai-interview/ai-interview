import assert from 'node:assert/strict'
import test from 'node:test'
import { isStaleBuildError, shouldReloadForStaleBuild, STALE_RELOAD_MIN_MS } from '../src/staleBuild.ts'

test('missing chunk errors from each browser and Vite CSS preload count as a stale build', () => {
  assert.ok(isStaleBuildError(new TypeError('Failed to fetch dynamically imported module: https://x/assets/InterviewRoomView-a.js')))
  assert.ok(isStaleBuildError(new TypeError('Importing a module script failed.')))
  assert.ok(isStaleBuildError(new TypeError('error loading dynamically imported module: https://x/assets/a.js')))
  assert.ok(isStaleBuildError(new Error('Unable to preload CSS for https://x/assets/InterviewRoomView-OfyvvcGh.css')))
})

test('other navigation errors are not treated as a stale build', () => {
  assert.equal(isStaleBuildError(new Error('Request failed with status 500')), false)
  assert.equal(isStaleBuildError(undefined), false)
  assert.equal(isStaleBuildError({ message: 'Failed to fetch dynamically imported module' }), false)
})

test('reloads once, then not again within the guard window', () => {
  const now = 1_000_000
  assert.equal(shouldReloadForStaleBuild(now, null), true)
  assert.equal(shouldReloadForStaleBuild(now, String(now - 5_000)), false)
  assert.equal(shouldReloadForStaleBuild(now, String(now - STALE_RELOAD_MIN_MS)), true)
  assert.equal(shouldReloadForStaleBuild(now, 'garbage'), true)
})
