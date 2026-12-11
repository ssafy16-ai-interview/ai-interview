import assert from 'node:assert/strict'
import test from 'node:test'
import { suggestPosting, suggestPreparationQuestion, summarizePreparation } from '../src/features/interview/preparation.ts'

test('extracts separate original excerpts, removes duplicate lines, and limits each source', () => {
  const requirements = [
    '지원 자격: Java 개발 및 협업 경험이 필요합니다.',
    '담당 업무: 결제 API를 설계하고 운영합니다.',
    '우대 사항: 데이터 분석과 성능 개선 경험이 있으면 좋아요.',
  ]
  const experience = '팀에서 API를 설계하고 배포까지 담당했습니다.'
  assert.deepEqual(summarizePreparation({
    role: ' 백엔드 개발자 ',
    posting: `공고\n- ${requirements[0]}\n* ${requirements[1]}\n1. ${requirements[2]}\n${requirements[0]}`,
    introduction: `${experience} ${experience}`,
  }), { role: '백엔드 개발자', requirements, experiences: [experience] })
})

test('keeps missing sources empty instead of inventing facts', () => {
  assert.deepEqual(summarizePreparation({ role: '기획자', posting: '\r\n', introduction: '  ' }), {
    role: '기획자', requirements: [], experiences: [],
  })
})


test('fills a role and requirements from a posting, excluding benefits and application details', () => {
  const posting = '모집 분야: AI 백엔드 개발자\n주요 업무\n- FastAPI 분석 API 개발\n지원 자격: Python 개발 경험\n복리 후생\n- 교통비 지원\n접수 방법: 이메일'
  assert.deepEqual(suggestPosting(posting), {
    role: 'AI 백엔드 개발자',
    requirements: ['FastAPI 분석 API 개발', 'Python 개발 경험'],
  })
  assert.equal(suggestPosting('[예시 기업] 데이터 엔지니어 채용 공고').role, '데이터 엔지니어')
  assert.equal(suggestPosting('모집 직무\n데이터 엔지니어\n주요 업무').role, '데이터 엔지니어')
  assert.equal(suggestPosting('Python 개발 경험이 필요합니다.').role, '')
})

test('makes a question from reviewed source text and skips email and phone details', () => {
  const question = suggestPreparationQuestion('개발자', '수정한 Python 요건\n두 번째 요건',
    'API를 배포했습니다. sample@example.test 010-1234-5678')
  assert.match(question, /수정한 Python 요건/)
  assert.match(question, /API를 배포했습니다/)
  assert.doesNotMatch(question, /example\.test|010-|두 번째/)
  assert.match(suggestPreparationQuestion('개발자', '', ''), /개발자 직무/)
})
