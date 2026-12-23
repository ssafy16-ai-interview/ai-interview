"""PERF-01 2차: 실시간 촬영 경로(/ws/video) 전체를 N명 동시로 돌려 녹화가 끝난 뒤 기다리는 시간을 잰다.

1차(perf01_stt_load.py)는 STT 만 쟀다. 이 스크립트는 브라우저와 같은 메시지를 운영 vision 앱에 보낸다.
- 프레임: 640x480 JPEG(품질 65) 10fps. 음성: 16kHz PCM 1초씩. 브라우저(visionCapture.ts, visionEncoder.ts)와 같다.
- 서버: 같은 이미지·코드의 vision 앱을 따로 띄워(uvicorn, API_BASE_URL 없음 → api 전송은 건너뜀) 쓴다.
  입장권은 측정용 비밀값으로 만든다(운영 비밀값을 쓰지 않는다).
- 사용자가 기다리는 시간 = 예정된 녹화 끝 시각 → 서버 {type:done} 시각.
  서버가 밀리면 보내기(send)도 늦어지는데, 브라우저에서는 그만큼 웹소켓에 쌓이므로 같은 대기다.

사용 예(컨테이너 안):
    python perf02_stream_load.py --url ws://127.0.0.1:8100/ws/video --secret <측정용> \
        --face face.jpg --wav speech.wav --seconds 120 --streams 1 2 3 4 --out /out/perf02.json
"""

from __future__ import annotations

import argparse
import asyncio
import json
import statistics
import time
import uuid
import wave
from pathlib import Path

import cv2
import numpy as np
import websockets

from app.service.ticket import sign

FPS = 10
JPEG_QUALITY = 65


def make_frames(face: Path, count: int = 40) -> list[tuple[int, int, bytes]]:
    """얼굴 사진을 640x480 안에서 조금씩 움직여 JPEG 여러 장을 미리 만든다(같은 장만 보내면 디코드 캐시 효과가 생길 수 있어서)."""
    img = cv2.imread(str(face))
    if img is None:
        raise SystemExit(f"사진을 못 읽었다: {face}")
    h, w = img.shape[:2]
    scale = 360 / h
    img = cv2.resize(img, (int(w * scale), 360))
    out = []
    for i in range(count):
        canvas = np.full((480, 640, 3), 200, np.uint8)
        dx = int(20 * np.sin(i / count * 2 * np.pi))
        dy = int(8 * np.cos(i / count * 2 * np.pi))
        x0 = max(0, min(640 - img.shape[1], (640 - img.shape[1]) // 2 + dx))
        y0 = 60 + dy
        canvas[y0:y0 + img.shape[0], x0:x0 + img.shape[1]] = img[:, : min(img.shape[1], 640 - x0)]
        ok, buf = cv2.imencode(".jpg", canvas, [cv2.IMWRITE_JPEG_QUALITY, JPEG_QUALITY])
        out.append((640, 480, buf.tobytes()))
    return out


def read_pcm(path: Path) -> bytes:
    with wave.open(str(path), "rb") as f:
        if f.getframerate() != 16000 or f.getnchannels() != 1 or f.getsampwidth() != 2:
            raise SystemExit("16kHz mono 16-bit WAV 가 필요하다")
        return f.readframes(f.getnframes())


async def one_stream(url: str, secret: bytes, frames, pcm: bytes, seconds: int, start_at: float) -> dict:
    stream_id = str(uuid.uuid4())
    claims = {"round_id": str(uuid.uuid4()), "stream_id": stream_id, "input_revision": 1,
              "exp": int(time.time()) + 3600}
    result: dict = {"errors": []}
    async with websockets.connect(url, max_size=None, ping_interval=None, open_timeout=60) as ws:
        await ws.send(json.dumps({"type": "auth", "ticket": sign(claims, secret)}))
        msg = json.loads(await asyncio.wait_for(ws.recv(), 120))
        if msg.get("type") != "ready":
            return {"errors": [msg]}

        async def reader():
            try:
                async for raw in ws:
                    if isinstance(raw, str):
                        m = json.loads(raw)
                        if m.get("type") == "done":
                            return m
                        result["errors"].append(m)
            except websockets.ConnectionClosed as e:
                # 서버가 끊은 시각과 이유를 남긴다(부하에서 연결이 끊기는지 보려고)
                result["errors"].append({"closed": str(e)[:120], "at_s": round(time.monotonic() - start_at, 1)})
            return None

        read_task = asyncio.create_task(reader())
        await asyncio.sleep(max(0.0, start_at - time.monotonic()))
        t0 = time.monotonic()
        frame_seq = audio_seq = 0
        max_late = 0.0
        total_ticks = seconds * FPS
        for tick in range(total_ticks):
            due = t0 + tick / FPS
            now = time.monotonic()
            if due > now:
                await asyncio.sleep(due - now)
            else:
                max_late = max(max_late, now - due)
            w, h, jpg = frames[tick % len(frames)]
            if read_task.done():
                break
            await ws.send(json.dumps({"type": "frame", "stream_id": stream_id, "sequence": frame_seq,
                                      "capture_ms": tick * 100, "width": w, "height": h, "rotation_deg": 0,
                                      "byte_count": len(jpg)}))
            await ws.send(jpg)
            frame_seq += 1
            if tick % FPS == FPS - 1:  # 1초마다 음성 1초
                sec = tick // FPS
                chunk = pcm[(sec * 32000) % len(pcm):][:32000]
                if len(chunk) < 32000:
                    chunk = chunk + pcm[: 32000 - len(chunk)]
                await ws.send(json.dumps({"type": "audio", "stream_id": stream_id, "sequence": audio_seq,
                                          "capture_ms": sec * 1000, "sample_rate": 16000, "channels": 1,
                                          "byte_count": len(chunk)}))
                await ws.send(chunk)
                audio_seq += 1
        scheduled_end = t0 + seconds
        await ws.send(json.dumps({"type": "end"}))
        end_sent = time.monotonic()
        try:
            done = await asyncio.wait_for(read_task, 1800)
        except websockets.ConnectionClosed:
            done = None
        finished = time.monotonic()
    result.update({
        "send_late_max_s": round(max_late, 2),
        "end_sent_late_s": round(end_sent - scheduled_end, 2),
        "wait_after_answer_s": round(finished - scheduled_end, 2),
        "done": done,
    })
    return result


def cpu_ticks() -> tuple[int, int]:
    """호스트 전체 CPU(/proc/stat 첫 줄). 컨테이너 안에서도 호스트 값이다. (바쁨, 전체)"""
    try:
        parts = [int(x) for x in Path("/proc/stat").read_text().split("\n", 1)[0].split()[1:]]
    except OSError:
        return 0, 0
    idle = parts[3] + (parts[4] if len(parts) > 4 else 0)
    return sum(parts) - idle, sum(parts)


async def run_level(args, frames, pcm: bytes, n: int) -> dict:
    busy0, total0 = cpu_ticks()
    start_at = time.monotonic() + 3.0
    results = await asyncio.gather(*(one_stream(args.url, args.secret.encode(), frames, pcm, args.seconds,
                                                start_at + i * args.stagger) for i in range(n)),
                                   return_exceptions=True)
    waits, errors = [], []
    for r in results:
        if isinstance(r, BaseException):
            errors.append(repr(r)[:200])
            continue
        if r.get("errors"):
            errors.extend(json.dumps(e)[:200] for e in r["errors"])
        if "wait_after_answer_s" in r:
            waits.append(r["wait_after_answer_s"])
    busy1, total1 = cpu_ticks()
    cpu = round(100 * (busy1 - busy0) / (total1 - total0), 1) if total1 > total0 else None
    return {"streams": n, "seconds": args.seconds, "stagger_s": args.stagger, "host_cpu_avg_pct": cpu,
            "wait_p50_s": round(statistics.median(waits), 1) if waits else None,
            "wait_max_s": max(waits) if waits else None,
            "per_stream": [r if not isinstance(r, BaseException) else repr(r)[:200] for r in results],
            "errors": errors}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", required=True)
    ap.add_argument("--secret", required=True)
    ap.add_argument("--face", type=Path, required=True)
    ap.add_argument("--wav", type=Path, required=True)
    ap.add_argument("--seconds", type=int, default=120)
    ap.add_argument("--streams", type=int, nargs="+", default=[1, 2, 3, 4])
    ap.add_argument("--stagger", type=float, default=0.0, help="스트림 사이 시작 간격(초). 0 = 같은 순간(가장 나쁜 경우)")
    ap.add_argument("--warmup", type=int, default=15, help="첫 측정 전 모델을 불러 두는 1명 짧은 실행(초)")
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()
    frames = make_frames(args.face)
    pcm = read_pcm(args.wav)
    report = {"frame_bytes_avg": int(sum(len(f[2]) for f in frames) / len(frames)), "levels": []}
    if args.warmup:
        warm = argparse.Namespace(**{**vars(args), "seconds": args.warmup, "stagger": 0.0})
        report["warmup"] = asyncio.run(run_level(warm, frames, pcm, 1))["wait_max_s"]
    for n in args.streams:
        level = asyncio.run(run_level(args, frames, pcm, n))
        print(json.dumps({k: level[k] for k in ("streams", "wait_p50_s", "wait_max_s", "host_cpu_avg_pct")} |
                         {"errors": len(level["errors"])}), flush=True)
        report["levels"].append(level)
        args.out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
