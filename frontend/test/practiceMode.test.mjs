import assert from 'node:assert/strict'
import test from 'node:test'
import { drawQuestion, remainingQuestions, typeSummary } from '../src/features/interview/postingAnalysis.ts'
import { readPreparedQuestions, writePreparedQuestions } from '../src/features/interview/preparedQuestions.ts'

const q = (type, question) => ({ type, question, requirement: '', evidence: '', resume_evidence: '' })
const questions = [q('job', 'J1'), q('job', 'J2'), q('job', 'J3'), q('personality', 'P1'), q('pressure', 'X1')]

test('practice mode shows only counts per type and what is left', () => {
  assert.equal(typeSummary(questions), '직무 3개, 인성 1개, 압박 1개')
  assert.equal(remainingQuestions(questions, ['J1', 'P1']), 3)
})

test('draws an unpracticed question from the least practiced type', () => {
  // 직무를 이미 하나 했으면 다음은 인성·압박 중 하나다
  for (const r of [0, 0.4, 0.99]) {
    const index = drawQuestion(questions, ['J1'], () => r)
    assert.ok(['personality', 'pressure'].includes(questions[index].type), `random ${r}`)
  }
  // 모든 유형을 한 번씩 했으면 남은 직무 중에서 고른다
  const index = drawQuestion(questions, ['J1', 'P1', 'X1'], () => 0.99)
  assert.equal(questions[index].question, 'J3')
  assert.equal(drawQuestion(questions, questions.map(item => item.question)), -1)
})

function memory() {
  const data = new Map()
  return { getItem: k => data.get(k) ?? null, setItem: (k, v) => data.set(k, v), removeItem: k => data.delete(k) }
}

test('prepared questions survive a reload for the same user only', () => {
  const storage = memory()
  const analysis = { posting_text: '', roles: [], role: '백엔드', requirements: [], questions, requested_count: 5, planned_count: 5 }
  writePreparedQuestions('u1', { analysis, practiced: ['J1', 'gone'], preview: false }, storage)
  const back = readPreparedQuestions('u1', storage)
  assert.deepEqual(back.analysis.questions.map(item => item.question), ['J1', 'J2', 'J3', 'P1', 'X1'])
  assert.equal(back.analysis.requested_count, 5)
  assert.deepEqual(back.practiced, ['J1'])
  assert.equal(back.preview, false)
  assert.equal(readPreparedQuestions('u2', storage), null)
  assert.equal(readPreparedQuestions('u1', storage), null)
})

test('counts a question as practiced only when it is an AI question not yet counted', async () => {
  const { withPracticed, preparedQuestionInfo } = await import('../src/features/interview/postingAnalysis.ts')
  assert.deepEqual(withPracticed(questions, ['J1'], 'J2'), ['J1', 'J2'])
  assert.deepEqual(withPracticed(questions, ['J1'], 'J1'), ['J1'])
  assert.deepEqual(withPracticed(questions, ['J1'], '꼬리질문'), ['J1'])
  const withEvidence = [{ ...questions[0], requirement: '배포 경험', evidence: '배포해 본 분' }, questions[3]]
  assert.deepEqual(preparedQuestionInfo(withEvidence, 'J1'), { type: 'job', requirement: '배포 경험', evidence: '배포해 본 분' })
  assert.deepEqual(preparedQuestionInfo(withEvidence, 'P1'), { type: 'personality' })
  assert.equal(preparedQuestionInfo(withEvidence, '직접 입력'), undefined)
})
