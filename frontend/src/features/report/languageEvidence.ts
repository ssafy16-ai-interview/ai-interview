// 보고서 화면(ServerRoundReport)과 샘플 보고서(/sample)가 같이 쓰는 근거 발화 규칙.
// 근거의 시각은 서버가 돌려준 전사 구간 값만 쓴다. 여기서 시각을 새로 만들지 않는다(AGENTS.md 2절).
import type { BehaviorScene, ReportItem, TranscriptEvidence } from '../interview/sessionApi.ts'

/** 녹화 시작 기준 ms → "1:01". */
export function clock(ms: number) {
  const seconds = Math.floor(Math.max(0, ms) / 1000)
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}

/** 문장 첫 음절이 잘리지 않도록 발화 시작 0.5초 전부터 재생한다(전사 시각은 수백 ms 어긋날 수 있다). */
export const REPLAY_LEAD_MS = 500

export function replayStartSeconds(startMs: number) {
  return Math.max(0, startMs - REPLAY_LEAD_MS) / 1000
}

export function transcriptEvidenceOf(item: Pick<ReportItem, 'evidence'>): TranscriptEvidence[] {
  return (item.evidence ?? []).filter((source): source is TranscriptEvidence => source.source_type === 'TRANSCRIPT')
    .slice().sort((a, b) => a.start_ms - b.start_ms)
}

export function behaviorSceneOf(item: Pick<ReportItem, 'evidence'>): BehaviorScene | undefined {
  return (item.evidence ?? []).find((source): source is BehaviorScene => source.source_type === 'BEHAVIOR')
}

/** 카드 근거로 인용된 전사 구간 id. 답변 전문에서 밑줄로 보인다. */
export function citedSpanIds(cards: readonly Pick<ReportItem, 'evidence'>[]) {
  return new Set(cards.flatMap(card => transcriptEvidenceOf(card).map(source => source.span_id)))
}
