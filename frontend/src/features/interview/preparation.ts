export const ROLE_LIMIT = 80
export const COMPANY_LIMIT = 50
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


const roleLabel = /^(?:지원\s*직무|채용\s*직무|모집\s*(?:직무|분야|부문|포지션)|직무|포지션|직책|job\s*title|position|role)\s*(?:[:：]\s*|$)/iu
const roleEnding = /(?:개발자|엔지니어|디자이너|분석가|기획자|매니저|컨설턴트|연구원|프로그래머|specialist|developer|engineer|designer|analyst|manager)\s*$/iu
const requirementHeading = /^(?:주요\s*업무|담당\s*업무|자격\s*요건|지원\s*자격|필수\s*(?:자격|요건)|우대\s*(?:사항|요건)|requirements|qualifications|responsibilities)\s*[:：]?\s*/iu
const otherHeading = /^(?:근무\s*조건|전형\s*절차|접수\s*(?:기간|방법)|복리\s*후생|회사\s*소개|채용\s*절차|benefits|about us)\s*[:：]?\s*/iu
const bullet = /^(?:[-*•·▪◦]|\d+[.)])\s*/u

export function suggestPosting(posting: string) {
  const lines = posting.slice(0, PREPARATION_TEXT_LIMIT).split(/\r?\n/u)
    .map(line => line.trim().replace(bullet, '')).filter(Boolean)
  const labeled = lines.findIndex(line => roleLabel.test(line))
  const cleanRole = (line: string) => line.replace(roleLabel, '')
    .replace(/^(?:\[[^\]]+\]\s*)+/u, '').replace(/\s*(?:채용\s*공고|채용|모집)\s*$/u, '').trim()
  const candidate = labeled >= 0
    ? cleanRole(lines[labeled]!) || cleanRole(lines[labeled + 1] ?? '')
    : lines.slice(0, 4).map(cleanRole).find(line => roleEnding.test(line)) ?? ''
  const role = candidate.length <= ROLE_LIMIT && !requirementHeading.test(candidate) ? candidate : ''
  const requirements: string[] = []
  let inRequirements = false
  for (const line of lines) {
    if (otherHeading.test(line)) inRequirements = false
    const heading = requirementHeading.exec(line)
    if (heading) inRequirements = true
    if (!inRequirements || roleLabel.test(line)) continue
    const content = heading ? line.slice(heading[0].length).trim() : line
    if (content) requirements.push(content)
  }
  const relevant = requirements.length ? [...new Set(requirements)].slice(0, 6)
    : extractSentences(lines.filter(line => line !== candidate && !roleLabel.test(line)
      && !otherHeading.test(line) && line.search(postingTerms) >= 0).join('\n'), postingTerms)
  return { role, requirements: relevant.map(line => line.slice(0, 350)) }
}

function questionExcerpt(text: string) {
  return text.replace(/[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.[\p{L}]{2,}/gu, '')
    .replace(/(?:\+82[\s-]?|0)\d{1,2}[\s-]?\d{3,4}[\s-]?\d{4}\b/gu, '')
    .replace(/\s+/gu, ' ').trim().slice(0, 150)
}

export function suggestPreparationQuestion(role: string, requirements: string, experience: string) {
  const requirement = questionExcerpt(requirements.split(/\r?\n/u).map(line => line.trim()).find(Boolean) ?? '')
  const example = questionExcerpt(experience)
  if (requirement && example) {
    return '공고 요건 “' + requirement + '”과 연결해, 이력서·자기소개서의 “' + example
      + '”에서 본인이 맡은 역할과 결과를 구체적으로 설명해 주세요.'
  }
  if (requirement) {
    return '공고 요건 “' + requirement + '”과 관련된 경험이나 배운 내용이 있다면, 본인이 맡은 역할이나 적용 방법을 설명해 주세요.'
  }
  if (example) {
    return '이력서·자기소개서에 적은 “' + example + '” 경험에서 본인이 한 일과 그 결과를 설명해 주세요.'
  }
  return role ? role + ' 직무에 지원한 이유와 그 직무를 위해 준비한 경험을 설명해 주세요.' : ''
}
