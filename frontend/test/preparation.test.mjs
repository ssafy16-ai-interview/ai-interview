import assert from 'node:assert/strict'
import test from 'node:test'
import { summarizePreparation } from '../src/features/interview/preparation.ts'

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
