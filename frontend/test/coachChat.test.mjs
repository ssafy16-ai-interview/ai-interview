import assert from 'node:assert/strict'
import test from 'node:test'
import { COACH_QUESTION_LIMIT, COACH_SUGGESTIONS, coachSuggestionState } from '../src/features/interview/coachChat.ts'

const length = text => [...text].length

test('suggested coach questions are valid chat inputs', () => {
  assert.equal(COACH_SUGGESTIONS.length, 3)
  assert.equal(new Set(COACH_SUGGESTIONS).size, 3)
  for (const question of COACH_SUGGESTIONS) {
    assert.equal(question, question.trim())
    assert.ok(length(question) >= 1 && length(question) <= COACH_QUESTION_LIMIT)
  }
})

test('suggested questions ask about the saved answer, not for new content (POL-25)', () => {
  // 코치는 대신 써 주기·첨삭을 거절하고 없는 경험을 만들지 않는다.
  for (const question of COACH_SUGGESTIONS) assert.doesNotMatch(question, /써\s*(줘|주세요|줄래)|대신|만들어|지어|예시 답변/)
})

test('shows suggestions only for an empty conversation and blocks them while busy', () => {
  const idle = { loaded: true, loadFailed: false, messageCount: 0, busy: false, answering: false }
  assert.deepEqual(coachSuggestionState(idle), { show: true, disabled: false })
  assert.deepEqual(coachSuggestionState({ ...idle, loaded: false }), { show: true, disabled: true })
  assert.equal(coachSuggestionState({ ...idle, busy: true }).disabled, true)
  assert.equal(coachSuggestionState({ ...idle, answering: true }).disabled, true)
  assert.equal(coachSuggestionState({ ...idle, messageCount: 2 }).show, false)
  assert.equal(coachSuggestionState({ ...idle, loadFailed: true }).show, false)
})
