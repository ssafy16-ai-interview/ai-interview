"""AI-01: 녹화 중 조각 STT(app/stt/chunker.py)의 정확도와 녹화 뒤 남는 시간을 잰다.

- 이어 붙인 FLEURS 오디오를 1초씩 흘려 넣고, 조각이 찰 때마다 실제로 전사해 시간을 잰다.
- 조각이 준비되는 시각(녹화 기준)과 전사 비용으로 한 줄 대기열을 계산한다(ai01_stream.queue_backlog).
  처리 시간이 도착 시각과 무관하다고 보면 실제로 6분을 기다리지 않아도 같은 결과다.
- 정답 전사와 CER 을 비교해 통째 전사(6차, small CER 17%)와 차이를 본다.

--gemini-fix-model 을 주면 조각 전사가 끝난 뒤 서비스와 같은 Gemini 자유 전사 → 구간 맞추기(app/stt/gemini_fix.py)도
한 번 돌려 CER·걸린 시간을 같이 적는다(12차, 키는 GMS_KEY). 지금 녹화 경로와 같은 조건은
--silence-search-s 4 --overlap-s 0 이다.

사용 예:
    python ai01_stt_chunked.py --wavs <fleurs>/dev --transcript <fleurs>/dev.tsv --limit 30 \
        --model small --chunk-s 20 --overlap-s 2 --out <저장소 밖>/stt_chunked.json
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))  # vision/

from ai01_stream import queue_backlog  # noqa: E402
from ai01_stt import cer, concat_wavs, load_transcript, load_whisper, read_wav  # noqa: E402
from app.stt.chunker import ChunkedTranscriber  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser(description="조각 STT 정확도·잔여 시간")
    ap.add_argument("--wavs", type=Path, required=True)
    ap.add_argument("--transcript", type=Path, required=True)
    ap.add_argument("--limit", type=int, default=30)
    ap.add_argument("--offset", type=int, default=0, help="앞에서 건너뛸 문장 수(다른 표본으로 재확인)")
    ap.add_argument("--model", default="small")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--chunk-s", type=float, default=20.0)
    ap.add_argument("--overlap-s", type=float, default=2.0)
    ap.add_argument("--silence-search-s", type=float, default=0.0, help=">0 이면 조용한 곳에서 겹침 없이 자른다")
    ap.add_argument("--prompt-prev", action="store_true", help="앞 조각 마지막 문장을 initial_prompt 로 넘긴다")
    ap.add_argument("--gemini-fix-model", help="예: gemini-2.5-flash. 주면 조각 전사 뒤 Gemini 전사를 구간에 맞춘 결과도 잰다")
    ap.add_argument("--gemini-fix-timeout", type=float, default=120.0)
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()

    refs = load_transcript(args.transcript)
    wavs = sorted(p for p in args.wavs.glob("*.wav") if p.name in refs)[args.offset: args.offset + args.limit]
    if not wavs:
        sys.exit("정답이 있는 wav 가 없다")
    audio_path = args.out.with_suffix(".wav")
    duration = concat_wavs(wavs, audio_path)
    ref = " ".join(refs[p.name] for p in wavs)
    audio, rate = read_wav(audio_path)

    model = load_whisper(args.model, args.threads)
    costs: list[float] = []
    prev = {"text": None}

    def engine(chunk):
        t0 = time.perf_counter()
        segs, _ = model.transcribe(chunk, language="ko", beam_size=1, vad_filter=True,
                                   condition_on_previous_text=False,
                                   initial_prompt=prev["text"] if args.prompt_prev else None)
        out = [(s.start, s.end, s.text) for s in segs]  # 제너레이터라 여기서 실제 추론이 돈다
        if out:
            prev["text"] = out[-1][2].strip()
        costs.append(time.perf_counter() - t0)
        return out

    t = ChunkedTranscriber(engine, rate=rate, chunk_s=args.chunk_s, overlap_s=args.overlap_s,
                           silence_search_s=args.silence_search_s)
    arrivals: list[float] = []
    segments = []
    for i in range(0, len(audio), rate):  # 1초씩 도착
        before = t.chunks_run
        segments += t.feed(audio[i:i + rate])
        arrivals += [min(i + rate, len(audio)) / rate] * (t.chunks_run - before)
    before = t.chunks_run
    segments += t.finish()
    arrivals += [duration] * (t.chunks_run - before)

    hyp = " ".join(s.text for s in segments)
    report = {
        "engine": f"faster-whisper {args.model} int8", "audio_s": round(duration, 1),
        "chunk_s": args.chunk_s, "overlap_s": args.overlap_s, "silence_search_s": args.silence_search_s, "prompt_prev": args.prompt_prev, "chunks": t.chunks_run,
        "transcribe_total_s": round(sum(costs), 1),
        "realtime_factor": round(sum(costs) / duration, 3),
        "chunk_cost_max_s": round(max(costs), 2) if costs else None,
        "cer": round(cer(ref, hyp), 4), "segments": len(segments),
        **queue_backlog(arrivals, costs),
    }
    if args.gemini_fix_model:
        from app.stt.gemini_fix import GeminiFix

        key = os.environ.get("GMS_KEY", "").strip()
        if not key:
            sys.exit("환경 변수 GMS_KEY 가 없다")
        t0 = time.perf_counter()
        fixed = GeminiFix(key, args.gemini_fix_model, args.gemini_fix_timeout).apply(audio, segments, args.model)
        report["fix"] = {"model": args.gemini_fix_model, "outcome": fixed.outcome, "fix_s": round(time.perf_counter() - t0, 1),
                         "accepted": fixed.accepted, "rejected": fixed.rejected,
                         "cer": round(cer(ref, " ".join(s.text for s in fixed.segments)), 4)}
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
