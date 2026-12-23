import { sessionRequest } from './sessionApi'

/**
 * 외부 전사 처리(EXTERNAL_STT) 동의. 선택 항목이다.
 * 동의하면 답변이 끝난 뒤 답변 음성을 Google Gemini API(무료 등급)로 보내 전사 글자를 고친다(AI-01 12차, 12-23 GMS → Google 직접).
 * 서버(api ConsentVersions.EXTERNAL_STT)가 vision 입장권을 발급할 때 이 기록을 읽으므로, 다음 답변부터 반영된다.
 */
export const STT_PURPOSE = 'EXTERNAL_STT'

export interface SttConsent { purpose: string; policy_version: string; accepted: boolean }

export function pickSttConsent(items: SttConsent[] | undefined) {
  return items?.find(item => item.purpose === STT_PURPOSE) ?? null
}

export async function readSttConsent() {
  return pickSttConsent((await sessionRequest<{ items: SttConsent[] }>('/consents/current')).items)
}

export async function recordSttConsent(current: SttConsent, accepted: boolean) {
  return pickSttConsent((await sessionRequest<{ items: SttConsent[] }>('/consents', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ purpose: STT_PURPOSE, policy_version: current.policy_version, accepted }),
  })).items)
}
