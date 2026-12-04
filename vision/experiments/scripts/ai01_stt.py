"""AI-01: STT 단계 시간과 한국어 정확도(CER)를 잰다.

- 입력: 공개 데이터 FLEURS 한국어(위키 문장을 여러 사람이 낭독, CC BY 4.0)의 문장 wav 와 tsv.
  문장들을 이어 붙여 약 5분짜리 오디오 1개를 만든다(답변 5분 가정).
- 로컬: faster-whisper(CPU int8) 모델 크기별로 처리 시간·실시간 배수·CER.
- 원격(선택, --gms-model): SSAFY GMS 경유 OpenAI 전사 API 1회. 키는 환경 변수 GMS_KEY 에서만 읽는다.
- CER = 글자 편집 거리 / 정답 글자 수. 공백·문장부호는 빼고 센다.

사용 예:
    python ai01_stt.py --wavs <fleurs ko dev 폴더> --transcript <dev.tsv> --limit 30 \
        --models tiny base small --out <저장소 밖 json>
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
import wave
from functools import partial
from pathlib import Path

GMS = "https://gms.ssafy.io/gmsapi/"


def normalize(text: str) -> str:
    """CER 비교용: 공백·문장부호를 지우고 글자만 남긴다."""
    return re.sub(r"[\s\W_]+", "", text)


def edit_distance(a: str, b: str) -> int:
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def cer(ref: str, hyp: str) -> float:
    r, h = normalize(ref), normalize(hyp)
    return edit_distance(r, h) / len(r) if r else 0.0


def load_transcript(path: Path) -> dict[str, str]:
    """FLEURS tsv("문장 id<TAB>파일<TAB>원문<TAB>...") → {파일 이름: 원문}.

    FLEURS 는 같은 문장을 여러 사람이 읽으므로 문장 id 마다 첫 파일 하나만 쓴다(문장 중복 방지).
    """
    out, seen = {}, set()
    for line in path.read_text(encoding="utf-8").splitlines():
        cols = line.split("	")
        if len(cols) >= 3 and cols[0] not in seen:
            seen.add(cols[0])
            out[cols[1]] = cols[2]
    return out


def read_wav(path: Path):
    """PCM 16bit 또는 32bit float wav 를 float32 배열로 읽는다. 반환: (배열, 샘플레이트).

    표준 wave 모듈은 float wav(FLEURS)를 못 읽고, PyAV 는 faster-whisper 와 버전이 안 맞아서 직접 읽는다.
    """
    import struct

    import numpy as np

    data = path.read_bytes()
    if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        sys.exit(f"wav 가 아님: {path.name}")
    pos, fmt, rate, channels, pcm = 12, None, 0, 1, None
    while pos + 8 <= len(data):
        cid, size = data[pos:pos + 4], struct.unpack("<I", data[pos + 4:pos + 8])[0]
        body = data[pos + 8:pos + 8 + size]
        if cid == b"fmt ":
            fmt, channels, rate = struct.unpack("<HHI", body[:8])
            bits = struct.unpack("<H", body[14:16])[0]
            fmt = (fmt, bits)
        elif cid == b"data":
            pcm = body
        pos += 8 + size + (size & 1)
    if pcm is None or fmt not in ((1, 16), (3, 32), (0xFFFE, 16), (0xFFFE, 32)):
        sys.exit(f"지원하지 않는 wav 형식 {fmt}: {path.name}")
    if fmt[1] == 16:
        audio = np.frombuffer(pcm, dtype="<i2").astype(np.float32) / 32768.0
    else:
        audio = np.frombuffer(pcm, dtype="<f4").astype(np.float32)
    if channels > 1:
        audio = audio.reshape(-1, channels).mean(axis=1)
    return audio, rate


def concat_wavs(paths: list[Path], dst: Path, rate: int = 16000) -> float:
    """16kHz mono wav 들을 이어 붙여 16bit PCM wav 로 저장한다. 반환: 길이(초)."""
    import numpy as np

    parts = []
    for p in paths:
        audio, r = read_wav(p)
        if r != rate:
            sys.exit(f"샘플레이트가 {rate}Hz 가 아님({r}): {p.name}")
        parts.append(audio)
    audio = np.concatenate(parts)
    pcm = (np.clip(audio, -1.0, 1.0) * 32767).astype("<i2")
    with wave.open(str(dst), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(rate)
        out.writeframes(pcm.tobytes())
    return len(audio) / rate


def run_local(audio: Path, model_size: str, threads: int) -> dict:
    from faster_whisper import WhisperModel

    t0 = time.perf_counter()
    model = WhisperModel(model_size, device="cpu", compute_type="int8", cpu_threads=threads)
    load_s = time.perf_counter() - t0
    t0 = time.perf_counter()
    segments, _ = model.transcribe(read_wav(audio)[0], language="ko", beam_size=1, vad_filter=True,
                                    condition_on_previous_text=False)  # 긴 오디오에서 같은 말 반복 방지
    text = " ".join(s.text.strip() for s in segments)  # 제너레이터라 여기서 실제 추론이 돈다
    return {"engine": f"faster-whisper {model_size} int8", "load_s": round(load_s, 1),
            "transcribe_s": round(time.perf_counter() - t0, 1), "text": text}


def run_gms(audio: Path, model: str, key: str) -> dict:
    boundary = uuid.uuid4().hex
    parts = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="model"\r\n\r\n{model}\r\n'.encode(),
        f'--{boundary}\r\nContent-Disposition: form-data; name="language"\r\n\r\nko\r\n'.encode(),
        (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{audio.name}"\r\n'
         "Content-Type: audio/wav\r\n\r\n").encode() + audio.read_bytes() + b"\r\n",
        f"--{boundary}--\r\n".encode(),
    ]
    req = urllib.request.Request(GMS + "api.openai.com/v1/audio/transcriptions", data=b"".join(parts),
                                 headers={"Authorization": "Bearer " + key,
                                          "Content-Type": f"multipart/form-data; boundary={boundary}"})
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=600) as r:
            body = json.loads(r.read())
    except urllib.error.HTTPError as e:  # 응답 본문에 원인이 있다(키는 들어 있지 않다)
        sys.exit(f"GMS 전사 실패 {e.code}: {e.read()[:500].decode('utf-8', 'replace')}")
    return {"engine": f"GMS {model}", "load_s": 0.0, "transcribe_s": round(time.perf_counter() - t0, 1),
            "text": body.get("text", "")}


def main() -> int:
    ap = argparse.ArgumentParser(description="STT 시간·CER 측정")
    ap.add_argument("--wavs", type=Path, required=True)
    ap.add_argument("--transcript", type=Path, required=True)
    ap.add_argument("--limit", type=int, default=30)
    ap.add_argument("--models", nargs="*", default=["tiny", "base", "small"])
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--gms-model", help="예: gpt-4o-mini-transcribe. 주면 GMS 로 1회 호출")
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()

    refs = load_transcript(args.transcript)
    wavs = sorted(p for p in args.wavs.glob("*.wav") if p.name in refs)[: args.limit]
    if not wavs:
        sys.exit("transcript 와 맞는 wav 가 없다")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    audio = args.out.with_suffix(".wav")
    dur = concat_wavs(wavs, audio)
    ref = " ".join(refs[p.name] for p in wavs)
    results = []
    jobs = [partial(run_local, audio, m, args.threads) for m in args.models]
    if args.gms_model:
        key = os.environ.get("GMS_KEY", "").strip()
        if not key:
            sys.exit("환경 변수 GMS_KEY 가 없다")
        jobs.append(partial(run_gms, audio, args.gms_model, key))
    for job in jobs:
        r = job()
        r.update({"audio_s": round(dur, 1), "realtime_factor": round(r["transcribe_s"] / dur, 3),
                  "cer": round(cer(ref, r["text"]), 4)})
        print({k: v for k, v in r.items() if k != "text"})
        results.append(r)
    args.out.write_text(json.dumps({"sentences": len(wavs), "audio_s": round(dur, 1), "results": results},
                                   ensure_ascii=False, indent=1), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
