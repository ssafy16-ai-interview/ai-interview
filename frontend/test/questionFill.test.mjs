import assert from 'node:assert/strict'
import test from 'node:test'
import { createPinia } from 'pinia'
import { plannedQuestionCount } from '../src/features/interview/postingAnalysis.ts'
import { useInterviewPractice } from '../src/features/interview/practice.ts'
import {
  appendQuestions, bigramF1, firstBatchCount, newQuestions, normalizeQuestion, questionQuotas, remainingRequest,
} from '../src/features/interview/questionFill.ts'

const DEFAULT = ['intro', 'company', 'job', 'personality']
const q = (type, question) => ({ type, question, requirement: '', evidence: '', resume_evidence: '' })
const quotas = (types, count) => Object.fromEntries(questionQuotas(types, count))
// 서로 겹치지 않는(2-gram F1 < 0.6) 질문 글. tag 마다 다른 묶음을 쓴다.
const BANK = ['자기소개를 짧게 해 주세요', '왜 우리 회사인가요', '캐시 전략을 설명해 보세요', '갈등을 풀어 본 경험은요', '마감을 놓친 적이 있나요',
  '입사하면 무엇부터 할까요', '인덱스 설계 기준은 무엇인가요', '실패에서 배운 점은요', '가장 자신 있는 기술은요', '팀에서 맡던 역할은요',
  '장애 대응 순서를 말해 주세요', '협업 도구는 무엇을 썼나요', '최근 읽은 기술 글은요', '테스트를 어떻게 작성하나요', '리뷰에서 받은 지적은요', '야근에 대한 생각은요']
const offsets = { '': 0, '추가 ': 4, '늦은 ': 8, '다시 ': 12 }
/** 서버가 question_types·question_count 를 받아 만드는 몫(QuestionPlan.distribute)대로 질문을 만든다. */
const made = (types, count, tag = '') => {
  let next = offsets[tag]
  return [...questionQuotas(types, count)].flatMap(([type, n]) => Array.from({ length: n }, () => q(type, BANK[next++ % BANK.length])))
}

test('mirrors the server split: even share, remainder job → company → personality → pressure → intro, zero dropped', () => {
  assert.deepEqual(quotas(DEFAULT, 5), { intro: 1, company: 1, job: 2, personality: 1 })
  assert.deepEqual(quotas(DEFAULT, 8), { intro: 2, company: 2, job: 2, personality: 2 })
  assert.deepEqual(quotas(DEFAULT, 3), { company: 1, job: 1, personality: 1 })
  assert.deepEqual(quotas(DEFAULT, 2), { company: 1, job: 1 })
  assert.deepEqual(quotas(['pressure', 'intro', 'pressure', 'nope'], 3), { intro: 1, pressure: 2 })
  assert.deepEqual(quotas([], 3), { job: 3 })
  // 순서는 면접 흐름(서버 enum 순서)
  assert.deepEqual([...questionQuotas(['pressure', 'job', 'intro'], 6).keys()], ['intro', 'job', 'pressure'])
})

test('first request asks for two questions, or N when N ≤ 2', () => {
  assert.equal(firstBatchCount(1), 1)
  assert.equal(firstBatchCount(2), 2)
  assert.equal(firstBatchCount(5), 2)
  assert.equal(firstBatchCount(plannedQuestionCount(8, true)), 2)
})

test('asks only for what the full plan still misses, and nothing when N ≤ 2', () => {
  for (const n of [1, 2]) assert.equal(remainingRequest(DEFAULT, n, made(DEFAULT, n)), null)
  // N=3: 첫 2개가 직무·회사 → 인성 1개
  assert.deepEqual(remainingRequest(DEFAULT, 3, made(DEFAULT, 2)), { question_types: ['personality'], question_count: 1 })
  // N=5: 첫 2개가 직무·회사 → 자기소개·직무·인성 3개(서버가 1개씩 나눠 전체 계획과 같아진다)
  const five = remainingRequest(DEFAULT, 5, made(DEFAULT, 2))
  assert.deepEqual(five, { question_types: ['intro', 'job', 'personality'], question_count: 3 })
  assert.deepEqual(quotas(five.question_types, five.question_count), { intro: 1, job: 1, personality: 1 })
  // N=8: 6개를 네 유형 모두에 — 고른 유형이 하나도 빠지지 않는다
  const eight = remainingRequest(DEFAULT, 8, made(DEFAULT, 2))
  assert.deepEqual(eight, { question_types: ['intro', 'company', 'job', 'personality'], question_count: 6 })
  const total = [...made(DEFAULT, 2), ...made(eight.question_types, eight.question_count, '추가 ')]
  assert.equal(total.length, 8)
  for (const type of DEFAULT) assert.ok(total.some(item => item.type === type), type)
  // 한 유형만: 직무 5개 → 직무 3개
  assert.deepEqual(remainingRequest(['job'], 5, made(['job'], 2)), { question_types: ['job'], question_count: 3 })
})

test('image cap: the text-only remainder never goes past what one image request would have made', () => {
  const planned = plannedQuestionCount(8, true)
  assert.equal(planned, 5)
  assert.deepEqual(remainingRequest(DEFAULT, planned, made(DEFAULT, 2)), { question_types: ['intro', 'job', 'personality'], question_count: 3 })
  assert.equal(remainingRequest(DEFAULT, planned, made(DEFAULT, 5)), null)
})

test('fills the shortfall when the first request came back short or off-type', () => {
  // 첫 요청이 1개만 → 나머지 4개
  assert.deepEqual(remainingRequest(DEFAULT, 5, [q('job', 'a')]), { question_types: DEFAULT, question_count: 4 })
  // 고르지 않은 유형만 받았으면 고른 유형 전체에서
  assert.deepEqual(remainingRequest(['intro'], 3, [q('job', 'a'), q('job', 'b')]), { question_types: ['intro'], question_count: 1 })
})

test('de-duplicates by normalized text and by char-bigram F1 ≥ 0.6, keeping order', () => {
  assert.equal(normalizeQuestion(' Spring  API를, 설명해 주세요! '), 'springapi를설명해주세요')
  assert.equal(bigramF1('abcd', 'abcd'), 1)
  assert.equal(bigramF1('', 'abcd'), 0)
  const existing = [q('job', 'Spring API에서 느린 쿼리를 찾은 방법을 설명해 주세요.')]
  const incoming = [
    q('job', 'spring api 에서 느린 쿼리를 찾은 방법을 설명해 주세요'), // 정규화하면 같다
    q('job', 'Spring API에서 느린 쿼리를 찾았던 방법을 설명해 주실 수 있나요?'), // 비슷하다
    q('personality', '팀원과 의견이 달랐던 경험을 말해 주세요.'),
    q('personality', '팀원과 의견이 달랐던 경험을 말해 주세요!'), // 새 질문끼리 겹침
    q('intro', ''),
  ]
  assert.ok(bigramF1(normalizeQuestion(existing[0].question), normalizeQuestion(incoming[1].question)) >= 0.6)
  assert.deepEqual(newQuestions(existing, incoming).map(item => item.question), ['팀원과 의견이 달랐던 경험을 말해 주세요.'])
})

test('appends after the first questions without moving them, capped at the planned count', () => {
  const first = { posting_text: '공고', roles: [], role: '백엔드', requirements: [], review_status: 'REVIEWED', requested_count: 8, planned_count: 5,
    questions: made(DEFAULT, 2) }
  const more = { posting_text: '', roles: [], role: '', requirements: [], review_status: 'REVIEWED',
    questions: [...made(DEFAULT, 4, '추가 '), first.questions[0]] }
  const merged = appendQuestions(first, more)
  assert.equal(merged.questions.length, 5)
  assert.deepEqual(merged.questions.slice(0, 2), first.questions)
  assert.equal(merged.planned_count, 5)
  assert.equal(merged.requested_count, 8)
  assert.equal(merged.review_status, 'REVIEWED')
  assert.equal(appendQuestions(first, { ...more, review_status: 'TIMEOUT' }).review_status, 'TIMEOUT')
})

function deferred() {
  let resolve, reject
  const promise = new Promise((res, rej) => { resolve = res; reject = rej })
  return { promise, resolve, reject }
}
const INPUT = { role: '백엔드', company: '면뽀', posting_text: '이미지에서 옮긴 공고', resume_text: '이력서', question_types: DEFAULT }
const firstAnalysis = () => ({ posting_text: '이미지에서 옮긴 공고', roles: [], role: '백엔드', requirements: [], review_status: 'REVIEWED',
  requested_count: 5, planned_count: 5, questions: made(DEFAULT, 2) })
const reply = questions => ({ posting_text: '', roles: [], role: '', requirements: [], review_status: 'REVIEWED', questions })

test('store: sends the remainder without images and appends it, keeping practiced questions', async () => {
  const practice = useInterviewPractice(createPinia())
  practice.preparedAnalysis = firstAnalysis()
  practice.markPracticed(practice.preparedAnalysis.questions[0].question)
  const calls = []
  const pending = deferred()
  practice.fillQuestions(INPUT, (input, signal) => { calls.push(input); assert.ok(signal); return pending.promise })
  assert.equal(practice.questionFill, 'filling')
  assert.deepEqual(calls, [{ ...INPUT, question_types: ['intro', 'job', 'personality'], question_count: 3, images: [] }])
  pending.resolve(reply(made(['intro', 'job', 'personality'], 3, '추가 ')))
  await practice.questionFillSettled()
  assert.equal(practice.questionFill, '')
  assert.equal(practice.preparedAnalysis.questions.length, 5)
  assert.deepEqual(practice.practicedQuestions, [firstAnalysis().questions[0].question])
})

test('store: drops a late result when the questions were replaced or cleared (edit, regenerate, sign-out)', async () => {
  for (const change of [
    practice => { practice.preparedAnalysis = null },
    practice => { practice.preparedAnalysis = { ...firstAnalysis(), questions: [q('job', '새로 만든 질문이에요')] } },
    practice => { practice.preparation = { requirements: '', role: '', company: '', posting: '', introduction: '' } },
  ]) {
    const practice = useInterviewPractice(createPinia())
    practice.preparedAnalysis = firstAnalysis()
    const pending = deferred()
    practice.fillQuestions(INPUT, () => pending.promise)
    const before = practice.preparedAnalysis
    change(practice)
    assert.equal(practice.questionFill, '')
    const after = practice.preparedAnalysis
    pending.resolve(reply(made(DEFAULT, 3, '늦은 ')))
    await practice.questionFillSettled()
    assert.equal(practice.preparedAnalysis, after)
    assert.notEqual(practice.preparedAnalysis, before)
    assert.equal(practice.questionFill, '')
  }
})

test('store: a failed fill keeps the first questions and retries only the remainder', async () => {
  const practice = useInterviewPractice(createPinia())
  practice.preparedAnalysis = firstAnalysis()
  const calls = []
  let fail = true
  practice.fillQuestions(INPUT, async input => {
    calls.push(input)
    if (fail) throw new Error('503')
    return reply(made(input.question_types, input.question_count, '다시 '))
  })
  await practice.questionFillSettled()
  assert.equal(practice.questionFill, 'failed')
  assert.equal(practice.preparedAnalysis.questions.length, 2)
  fail = false
  practice.retryQuestionFill()
  assert.equal(practice.questionFill, 'filling')
  await practice.questionFillSettled()
  assert.equal(practice.questionFill, '')
  assert.equal(practice.preparedAnalysis.questions.length, 5)
  assert.equal(calls.length, 2)
  assert.deepEqual(calls[1], calls[0])
  assert.deepEqual(calls[1].images, [])
})

test('store: nothing to fill when the first request already made them all', async () => {
  const practice = useInterviewPractice(createPinia())
  practice.preparedAnalysis = { ...firstAnalysis(), requested_count: 2, planned_count: 2 }
  let called = false
  practice.fillQuestions(INPUT, async () => { called = true; return reply([]) })
  await practice.questionFillSettled()
  assert.equal(called, false)
  assert.equal(practice.questionFill, '')
})
