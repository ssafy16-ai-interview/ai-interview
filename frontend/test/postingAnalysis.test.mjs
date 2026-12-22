import assert from 'node:assert/strict'
import test from 'node:test'
import { AI_ANALYSIS_NOTICE, analysisFallbackReason, chooseRole, groupQuestions, mergePostingText, nextQuestionIndex, plannedQuestionCount, questionShortfall, readPostingAnalysis, reviewNotice } from '../src/features/interview/postingAnalysis.ts'

test('reads the server analysis defensively and keeps at most eight questions', () => {
  const question = { question: ' Spring API 구조를 설명해 주세요. ', requirement: 'Spring 경험', evidence: 'Spring 경험', resume_evidence: null }
  const result = readPostingAnalysis({
    posting_text: ' 공고 ', roles: ['백엔드', 3, ''], role: '백엔드', requirements: ['Spring 경험', null],
    questions: [question, { question: '' }, ...Array(9).fill(question)],
  })
  assert.equal(result.posting_text, '공고')
  assert.deepEqual(result.roles, ['백엔드'])
  assert.deepEqual(result.requirements, ['Spring 경험'])
  assert.equal(result.questions.length, 8)
  assert.deepEqual(result.questions[0], { type: 'job', question: 'Spring API 구조를 설명해 주세요.', requirement: 'Spring 경험', evidence: 'Spring 경험', resume_evidence: '' })
  assert.deepEqual(readPostingAnalysis(null), { posting_text: '', roles: [], role: '', requirements: [], questions: [] })
})

test('appends a pasted transcript and replaces on file selection', () => {
  assert.equal(mergePostingText('기존 공고', ' 새 공고 ', true), '기존 공고\n\n새 공고')
  assert.equal(mergePostingText('기존 공고', '새 공고', false), '새 공고')
  assert.equal(mergePostingText('기존 공고', '  ', false), '기존 공고')
  assert.equal(mergePostingText(' ', '새 공고', true), '새 공고')
})

test('keeps a role the user typed and replaces only empty or auto-filled roles', () => {
  assert.equal(chooseRole('PM', '백엔드 개발자', 'AI 개발자'), 'PM')
  assert.equal(chooseRole('백엔드 개발자', '백엔드 개발자', 'AI 개발자'), 'AI 개발자')
  assert.equal(chooseRole('', '', 'AI 개발자'), 'AI 개발자')
  assert.equal(chooseRole('', '', ''), '')
})

test('explains why it fell back to the browser', () => {
  assert.equal(analysisFallbackReason('RATE_LIMITED', 429), 'AI 분석 횟수를 다 써서')
  assert.equal(analysisFallbackReason('TimeoutError', undefined), 'AI 분석이 늦어져서')
  assert.equal(analysisFallbackReason('ANALYSIS_UNAVAILABLE', 503), 'AI 분석을 쓸 수 없어서')
  assert.equal(analysisFallbackReason(undefined, 401), '로그인이 끝나서')
})

test('groups questions by type in interview order and picks the next unpracticed one', () => {
  const q = (type, question) => ({ type, question, requirement: '', evidence: '', resume_evidence: '' })
  const questions = [q('job', '직무 1'), q('intro', '자기소개'), q('pressure', '압박'), q('job', '직무 2')]
  const groups = groupQuestions(questions)
  assert.deepEqual(groups.map(group => group.label), ['자기소개', '직무', '압박'])
  assert.deepEqual(groups[1].items.map(item => item.index), [0, 3])
  assert.equal(readPostingAnalysis({ questions: [{ question: '질문이에요?', type: 'family' }] }).questions[0].type, 'job')
  assert.equal(nextQuestionIndex(questions, []), 1)
  assert.equal(nextQuestionIndex(questions, ['자기소개', '직무 1']), 3)
  assert.equal(nextQuestionIndex(questions, questions.map(item => item.question)), 1)
  assert.equal(nextQuestionIndex([], []), 0)
})

test('caps image requests at five and explains a shortfall', () => {
  assert.equal(plannedQuestionCount(8, true), 5)
  assert.equal(plannedQuestionCount(8, false), 8)
  assert.equal(plannedQuestionCount(3, true), 3)
  assert.equal(questionShortfall(5, 5, 5), '')
  assert.match(questionShortfall(5, 5, 2), /5개 중 2개만/)
  assert.equal(questionShortfall(8, 5, 5), '이미지 공고는 5개까지 만들어요.')
  assert.match(questionShortfall(8, 5, 4), /5개까지 만들어요\. 5개 중 4개만/)
})

test('review status is read and explained only when the review ran or failed', () => {
  assert.equal(readPostingAnalysis({ questions: [], review_status: 'REVIEWED' }).review_status, 'REVIEWED')
  assert.equal(readPostingAnalysis({ questions: [] }).review_status, undefined)
  assert.match(reviewNotice('REVIEWED'), /골랐어요/)
  assert.match(reviewNotice('TIMEOUT'), /자동 검사만/)
  assert.match(reviewNotice('INVALID'), /자동 검사만/)
  assert.equal(reviewNotice('OFF'), '')
  assert.equal(reviewNotice(undefined), '')
})

test('the external AI notice keeps every fact even when the copy is shortened', () => {
  // 보내는 것, 동의한 계정만, 서버 저장 안 함, 마이페이지에서 철회
  for (const fact of ['공고(이미지·글)', '회사 이름', '지원 직무', '이력서·자기소개서', '외부 AI 제공자', '외부 언어 분석에 동의한 계정만', '저장하지 않아요', '마이페이지', '철회']) {
    assert.ok(AI_ANALYSIS_NOTICE.includes(fact), fact)
  }
})
