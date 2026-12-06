export const ROLE_LIMIT = 80
export const PREPARATION_TEXT_LIMIT = 16000

export interface InterviewPreparation {
  role: string
  posting: string
  introduction: string
}

const postingTerms = /담당|업무|필수|자격|우대|요건|경험|역량|기술|개발|설계|분석|협업|운영|책임|주도/gu
const introductionTerms = /경험|역할|담당|주도|만들|개발|설계|분석|개선|해결|구현|조율|협업|성과|결과|달성|배포|완료/gu

function extractSentences(text: string, terms: RegExp) {
  const candidates = text
    .slice(0, PREPARATION_TEXT_LIMIT)
    .split(/\r?\n/u)
    .flatMap(line => line.trim().replace(/^(?:[-*•·]|\d+[.)])\s+/u, '').split(/(?<=[.!?。！？])\s+/u))
    .map(sentence => sentence.trim())
    .filter(sentence => sentence.length > 0)

  return [...new Set(candidates)]
    .map((sentence, index) => ({
      sentence,
      index,
      score: new Set(sentence.match(terms)).size + Number(sentence.length >= 12),
    }))
    .sort((a, b) => b.score - a.score || a.index - b.index)
    .slice(0, 3)
    .sort((a, b) => a.index - b.index)
    .map(({ sentence }) => sentence.length > 350 ? `${sentence.slice(0, 350).trimEnd()}…` : sentence)
}

export function summarizePreparation(input: InterviewPreparation) {
  return {
    role: input.role.trim().slice(0, ROLE_LIMIT),
    requirements: extractSentences(input.posting, postingTerms),
    experiences: extractSentences(input.introduction, introductionTerms),
  }
}
