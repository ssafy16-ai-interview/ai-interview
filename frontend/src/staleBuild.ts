// 배포하면 내용 해시가 붙은 이전 화면 파일이 서버에서 사라진다. 배포 전에 열어 둔 탭은 다음 화면 파일을
// 받지 못해 이동이 조용히 멈추므로(12-22 리허설: 「이어서 시작」이 아무 반응 없음), 새 빌드로 한 번 다시 연다.
export const STALE_RELOAD_KEY = 'stale-build-reload-at'
// 다시 열어도 같은 오류가 나면(진짜로 파일이 없거나 네트워크 문제) 반복해서 새로고침하지 않는다.
export const STALE_RELOAD_MIN_MS = 30_000

const STALE_MESSAGES = [
  'Failed to fetch dynamically imported module', // Chrome·Edge
  'Importing a module script failed', // Safari
  'error loading dynamically imported module', // Firefox
  'Unable to preload CSS', // Vite 가 CSS 조각을 못 받았을 때
]

export function isStaleBuildError(error: unknown): boolean {
  const message = error instanceof Error ? error.message : typeof error === 'string' ? error : ''
  return STALE_MESSAGES.some(text => message.toLowerCase().includes(text.toLowerCase()))
}

export function shouldReloadForStaleBuild(now: number, lastReloadAt: string | null, minMs = STALE_RELOAD_MIN_MS): boolean {
  if (lastReloadAt === null) return true
  const last = Number(lastReloadAt)
  return !Number.isFinite(last) || now - last >= minMs
}
