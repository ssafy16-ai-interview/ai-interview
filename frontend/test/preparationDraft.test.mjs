import assert from 'node:assert/strict'
import test from 'node:test'
import { PREPARATION_TEXT_LIMIT, ROLE_LIMIT } from '../src/features/interview/preparation.ts'
import {
  clearPreparationDraft, emptyPreparationDraft, readPreparationDraft, writePreparationDraft,
} from '../src/features/interview/preparationDraft.ts'

function memoryStorage() {
  const values = new Map()
  return {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, String(value)),
    removeItem: key => values.delete(key),
    values,
  }
}

const draft = { role: '백엔드 개발자', company: '면뽀', posting: '주요 업무\n- API 설계', introduction: '결제 API를 개선했습니다.', requirements: 'API 설계' }

test('a typed preparation draft survives a reload for the same user', () => {
  const storage = memoryStorage()
  assert.equal(readPreparationDraft('user-a', storage), null)
  writePreparationDraft('user-a', draft, storage)
  assert.deepEqual(readPreparationDraft('user-a', storage), draft)
})

test('another account in the same tab never sees the draft, and it is dropped', () => {
  const storage = memoryStorage()
  writePreparationDraft('user-a', draft, storage)
  assert.equal(readPreparationDraft('user-b', storage), null)
  assert.equal(storage.values.size, 0)
  writePreparationDraft('user-a', draft, storage)
  assert.equal(readPreparationDraft('', storage), null)
  assert.equal(storage.values.size, 0)
})

test('an empty draft or a missing owner removes the stored copy', () => {
  const storage = memoryStorage()
  writePreparationDraft('user-a', draft, storage)
  writePreparationDraft('user-a', { ...emptyPreparationDraft(), posting: '   ' }, storage)
  assert.equal(storage.values.size, 0)
  writePreparationDraft('', draft, storage)
  assert.equal(storage.values.size, 0)
  writePreparationDraft('user-a', draft, storage)
  clearPreparationDraft(storage)
  assert.equal(storage.values.size, 0)
})

test('only the four text fields are kept and they are trimmed to the input limits', () => {
  const storage = memoryStorage()
  storage.setItem('interview-preparation-draft', JSON.stringify({
    owner: 'user-a', role: 'r'.repeat(ROLE_LIMIT + 5), posting: 'p'.repeat(PREPARATION_TEXT_LIMIT + 5), introduction: 7, file: 'blob:x',
  }))
  const restored = readPreparationDraft('user-a', storage)
  assert.deepEqual(Object.keys(restored).sort(), ['company', 'introduction', 'posting', 'requirements', 'role'])
  assert.equal(restored.role.length, ROLE_LIMIT)
  assert.equal(restored.posting.length, PREPARATION_TEXT_LIMIT)
  assert.equal(restored.introduction, '')
  assert.equal(restored.requirements, '')
})

test('unreadable storage or corrupt JSON falls back to no draft without throwing', () => {
  const broken = { getItem() { throw new Error('denied') }, setItem() { throw new Error('quota') }, removeItem() { throw new Error('denied') } }
  assert.equal(readPreparationDraft('user-a', broken), null)
  assert.doesNotThrow(() => writePreparationDraft('user-a', draft, broken))
  assert.doesNotThrow(() => clearPreparationDraft(broken))
  const storage = memoryStorage()
  storage.setItem('interview-preparation-draft', '{not json')
  assert.equal(readPreparationDraft('user-a', storage), null)
  storage.setItem('interview-preparation-draft', 'null')
  assert.equal(readPreparationDraft('user-a', storage), null)
})
