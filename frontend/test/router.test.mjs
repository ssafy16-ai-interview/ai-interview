import assert from 'node:assert/strict'
import test from 'node:test'
import { createMemoryHistory } from 'vue-router'
import { createAppRouter, pageTitle, scrollBehavior } from '../src/router.ts'

test('the four account screens resolve to their designated URLs', () => {
  const router = createAppRouter(createMemoryHistory())
  assert.equal(router.resolve('/').name, 'login')
  assert.equal(router.resolve('/signup').name, 'signup')
  assert.equal(router.resolve('/home').name, 'home')
  assert.equal(router.resolve('/account').name, 'account')
})

test('only login and registration are guest routes', () => {
  const router = createAppRouter(createMemoryHistory())
  assert.equal(router.resolve('/').meta.guest, true)
  assert.equal(router.resolve('/signup').meta.guest, true)
  assert.equal(router.resolve('/home').meta.account, true)
  assert.equal(router.resolve('/account').meta.account, true)
})

test('question setup and practice room are both protected routes', () => {
  const router = createAppRouter(createMemoryHistory())
  for (const [path, name] of [['/practice/preparation', 'practice-preparation'], ['/practice/setup', 'practice-setup'], ['/practice/room', 'practice-room']]) {
    const match = router.resolve(path)
    assert.equal(match.name, name)
    assert.equal(match.meta.account, true)
  }
})

test('the result and completion screens have protected URLs', () => {
  const router = createAppRouter(createMemoryHistory())
  for (const name of ['result', 'complete']) {
    const match = router.resolve('/practice/' + name)
    assert.equal(match.name, 'practice-' + name)
    assert.equal(match.meta.account, true)
  }
  const nonverbal = router.resolve('/practice/result/nonverbal')
  assert.equal(nonverbal.name, 'practice-nonverbal')
  assert.equal(nonverbal.meta.account, true)
  assert.equal(nonverbal.meta.report, true)
  const followup = router.resolve('/practice/followup')
  assert.equal(followup.name, 'practice-followup')
  assert.equal(followup.meta.account, true)
})

test('saved interviews and their feedback have protected URLs', () => {
  const router = createAppRouter(createMemoryHistory())
  const history = router.resolve('/history')
  const details = router.resolve('/history/session-id')
  const feedback = router.resolve('/history/session-id/2?feedback=nonverbal')
  assert.equal(history.name, 'history')
  assert.equal(history.meta.account, true)
  assert.equal(details.name, 'history-session')
  assert.equal(details.meta.account, true)
  assert.equal(feedback.name, 'history-round')
  assert.equal(feedback.meta.account, true)
  assert.equal(feedback.meta.report, undefined)
  assert.deepEqual({ ...feedback.params }, { sessionId: 'session-id', roundNumber: '2' })
  assert.equal(feedback.query.feedback, 'nonverbal')
})

test('every named screen has its own tab title', () => {
  const router = createAppRouter(createMemoryHistory())
  for (const route of router.getRoutes()) {
    if (!route.name) continue
    assert.equal(typeof route.meta.title, 'string', String(route.name))
    assert.match(pageTitle(route.meta), / · 면뽀$/u)
  }
  assert.equal(pageTitle(router.resolve('/history').meta), '내 면접 기록 · 면뽀')
  assert.equal(pageTitle({}), '면뽀 · AI 면접 연습')
})

test('back and forward restore the position, anchors scroll to their target, new pages start at the top', () => {
  const page = (path, hash = '') => ({ path, hash })
  assert.deepEqual(scrollBehavior(page('/history'), page('/home'), { left: 0, top: 640 }), { left: 0, top: 640 })
  assert.deepEqual(scrollBehavior(page('/home', '#content'), page('/home'), null), { el: '#content' })
  assert.deepEqual(scrollBehavior(page('/history'), page('/home'), null), { top: 0 })
  assert.equal(scrollBehavior(page('/history'), page('/history'), null), false)
})

test('the sample report is neither an account nor a guest route, so the guard lets everyone in', () => {
  const sample = createAppRouter(createMemoryHistory()).resolve('/sample')
  assert.equal(sample.name, 'sample-report')
  assert.equal(sample.meta.account, undefined)
  assert.equal(sample.meta.guest, undefined)
  assert.equal(sample.meta.title, '샘플 보고서')
})
