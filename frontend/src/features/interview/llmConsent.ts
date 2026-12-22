import { sessionRequest } from './sessionApi'

/**
 * 외부 언어 분석(EXTERNAL_LLM) 동의. 서버(api ConsentVersions.EXTERNAL_LLM)가 공고 AI 읽기 전에 같은 기록을 검사한다.
 * 사전정보 화면은 처음 AI 로 보내기 전에 한 번 묻고, 동의하면 이 기록으로 남겨 다음부터 묻지 않는다.
 * 마이페이지 처리 동의에서 철회할 수 있다.
 */
export const LLM_PURPOSE = 'EXTERNAL_LLM'

export interface LlmConsent { purpose: string; policy_version: string; accepted: boolean }

function pick(items: LlmConsent[] | undefined) {
  return items?.find(item => item.purpose === LLM_PURPOSE) ?? null
}

export async function readLlmConsent() {
  return pick((await sessionRequest<{ items: LlmConsent[] }>('/consents/current')).items)
}

export async function recordLlmConsent(current: LlmConsent, accepted: boolean) {
  return pick((await sessionRequest<{ items: LlmConsent[] }>('/consents', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ purpose: LLM_PURPOSE, policy_version: current.policy_version, accepted }),
  })).items)
}
