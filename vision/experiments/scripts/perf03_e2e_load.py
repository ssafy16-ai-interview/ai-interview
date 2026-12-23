"""PERF-01 3차: 면접 한 번의 전체 흐름을 N명 동시로 돌려 「답변 끝 → 보고서 READY」 시간을 잰다.

2차(perf02_stream_load.py)는 vision 앱만 따로 띄워 영상·전사까지 쟀다. 이 스크립트는 브라우저가 부르는 순서 그대로
gateway(Caddy) → api → vision → api → RabbitMQ → ai-worker(LLM) 를 지나 보고서가 READY 가 될 때까지 잰다.

브라우저와 같게 한 것(frontend/src 기준):
- 가입·로그인: GET /auth/csrf → POST /auth/signup·/auth/login (CSRF 헤더 + 쿠키 + Origin). emailApi.ts
- 외부 전사 처리(EXTERNAL_STT) 동의: GET /consents/current → POST /consents. sttConsent.ts (운영 STT_GEMINI_FIX=true 와 맞춤)
- POST /sessions (Idempotency-Key) → POST /rounds/{id}/start {video:{mime_type}} → POST /rounds/{id}/vision-ticket.
  InterviewSetupView.vue·InterviewRoomView.vue beginCapture
- /ws/video: auth → ready → 640x480 JPEG(품질 65) 10fps + 16kHz PCM 1초. visionCapture.ts (perf02 와 같은 메시지)
- 답변 끝: POST /rounds/{id}/end-capture → {type:end}. InterviewRoomView.vue complete
- 업로드: POST /rounds/{id}/uploads → GET /uploads/{media} → PUT 조각(X-Content-SHA256) 차례로 → POST complete. videoUpload.ts
- 보고서: GET /rounds/{id}/status 0.5초마다(업로드 뒤 화면은 media 쿼리가 있어 0.5초) → READY 면 GET /rounds/{id}/report.
  ServerRoundReport.vue

바꾼 것: 녹화 파일은 브라우저 MediaRecorder 대신 PyAV 로 미리 만든 webm(1280x720 VP8 + Opus, --make-webm) 이다.
한 사람의 대기 = 예정된 녹화 끝 시각 → status READY 를 처음 본 시각.

사용 예(loadtest 네트워크 안의 컨테이너에서):
    python perf03_e2e_load.py --make-webm /data/answer.webm --face /data/face.jpg --wav /data/speech.wav --seconds 120
    python perf03_e2e_load.py --base http://gateway --face /data/face.jpg --wav /data/speech.wav \
        --webm /data/answer.webm --seconds 120 --users 1 2 3 4 --out /out/perf03.json
"""

from __future__ import annotations

import argparse
import asyncio
import hashlib
import http.cookiejar
import json
import statistics
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

import websockets

from perf02_stream_load import FPS, cpu_ticks, make_frames, read_pcm

QUESTION = "팀 프로젝트에서 갈등이나 어려움을 해결했던 경험을 말씀해 주세요."
MIME = "video/webm"
STORAGE_CONSENT = "video-storage-gcs-v1"
POLL_S = 0.5


class Http:
    """사용자 한 명의 브라우저: 쿠키 저장소 + 같은 출처 Origin. 요청은 스레드에서 돌린다(urllib 은 동기)."""

    def __init__(self, base: str):
        self.base = base.rstrip("/")
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.token = ""

    def _call(self, method: str, path: str, body=None, headers=None, timeout=90):
        data = None
        h = {"Origin": self.base, **(headers or {})}
        if self.token:
            h["Authorization"] = f"Bearer {self.token}"
        if isinstance(body, (bytes, bytearray)):
            data = bytes(body)
        elif body is not None:
            data = json.dumps(body).encode()
            h.setdefault("Content-Type", "application/json")
        req = urllib.request.Request(f"{self.base}/api/v1{path}", data, h, method=method)
        try:
            with self.opener.open(req, timeout=timeout) as r:
                raw = r.read()
                return r.status, (json.loads(raw) if raw else None)
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                return e.code, json.loads(raw)
            except ValueError:
                return e.code, {"raw": raw[:200].decode(errors="replace")}

    async def call(self, method: str, path: str, body=None, headers=None, ok=(200, 201), timeout=90):
        status, payload = await asyncio.to_thread(self._call, method, path, body, headers, timeout)
        if status not in ok:
            err = (payload or {}).get("error", payload) if isinstance(payload, dict) else payload
            raise StageError(f"{method} {path.split('?')[0]} -> {status} {json.dumps(err, ensure_ascii=False)[:160]}")
        return (payload or {}).get("data")


class StageError(Exception):
    pass


async def sign_in(http: Http, label: str) -> None:
    email = f"load-{label}-{uuid.uuid4().hex[:8]}@loadtest.test"
    password = "Load-" + uuid.uuid4().hex[:16]
    for path, body in (("signup", {"display_name": f"부하{label}", "email": email, "password": password,
                                   "terms_accepted": True, "privacy_accepted": True}),
                       ("login", {"email": email, "password": password})):
        csrf = await http.call("GET", "/auth/csrf")
        data = await http.call("POST", f"/auth/{path}", body, {csrf["header_name"]: csrf["token"]})
    http.token = data["access_token"]
    current = await http.call("GET", "/consents/current")
    stt = next(i for i in current["items"] if i["purpose"] == "EXTERNAL_STT")
    await http.call("POST", "/consents", {"purpose": "EXTERNAL_STT", "policy_version": stt["policy_version"],
                                          "accepted": True})


async def prepare_round(http: Http, seconds: int) -> str:
    created = await http.call("POST", "/sessions", {
        "question": {"source": "CUSTOM", "text": QUESTION, "category": "EXPERIENCE"}, "answer_limit_sec": max(30, seconds),
    }, {"Idempotency-Key": str(uuid.uuid4())})
    return created["root_round"]["id"]


async def upload(http: Http, round_id: str, video: bytes, duration_ms: int, before_complete=None) -> str:
    begin = await http.call("POST", f"/rounds/{round_id}/uploads",
                            {"kind": "ORIGINAL_VIDEO", "mime_type": MIME, "consent_version": STORAGE_CONSENT})
    path = f"/uploads/{begin['media_id']}"
    size = begin["max_chunk_bytes"]
    count = -(-len(video) // size)
    if not count or count > begin["max_chunks"]:
        raise StageError("영상 크기가 업로드 제한을 벗어남")
    received = set((await http.call("GET", path))["received_sequences"])
    manifest = []
    for seq in range(count):  # 화면은 parallelChunks=1
        chunk = video[seq * size:(seq + 1) * size]
        sha = hashlib.sha256(chunk).hexdigest()
        if seq not in received:
            await http.call("PUT", f"{path}/chunks/{seq}", chunk,
                            {"Content-Type": "application/octet-stream", "X-Content-SHA256": sha})
        manifest.append({"sequence": seq, "sha256": sha})
    if before_complete is not None:
        await before_complete()
    await http.call("POST", f"{path}/complete", {"expected_chunks": count, "duration_ms": duration_ms,
                                                  "manifest": manifest}, timeout=180)
    return begin["media_id"]


async def one_user(args, label: str, frames, pcm: bytes, video: bytes, start_at: float) -> dict:
    http = Http(args.base)
    r: dict = {"user": label, "stage": "signin", "ws_errors": []}
    t_end = None
    try:
        await sign_in(http, label)
        r["stage"] = "session"
        round_id = await prepare_round(http, args.seconds)
        r["round_id"] = round_id
        # 모두 준비된 뒤 같은 순간에 「녹화 시작」을 누른다
        await asyncio.sleep(max(0.0, start_at - time.monotonic()))
        r["stage"] = "start"
        await http.call("POST", f"/rounds/{round_id}/start", {"video": {"mime_type": MIME}})
        ticket = await http.call("POST", f"/rounds/{round_id}/vision-ticket")
        r["stage"] = "ws_connect"
        ws_url = args.base.replace("http", "ws", 1) + ticket["ws_path"]
        async with websockets.connect(ws_url, max_size=None, open_timeout=60) as ws:
            await ws.send(json.dumps({"type": "auth", "ticket": ticket["ticket"]}))
            first = json.loads(await asyncio.wait_for(ws.recv(), 120))
            if first.get("type") != "ready":
                r["refused"] = first.get("code") or first
                r["stage"] = "ws_refused"
                return r
            stream_id = ticket["stream_id"]

            async def reader():
                try:
                    async for raw in ws:
                        if isinstance(raw, str):
                            m = json.loads(raw)
                            if m.get("type") == "done":
                                return time.monotonic()
                            r["ws_errors"].append(m)
                except websockets.ConnectionClosed as e:
                    r["ws_errors"].append({"closed": str(e)[:120]})
                return None

            read_task = asyncio.create_task(reader())
            r["stage"] = "recording"
            t0 = time.monotonic()
            audio_seq = 0
            for tick in range(args.seconds * FPS):
                due = t0 + tick / FPS
                now = time.monotonic()
                if due > now:
                    await asyncio.sleep(due - now)
                if read_task.done():
                    raise StageError(f"녹화 중 연결 끊김 {r['ws_errors'][-1:]}")
                w, h, jpg = frames[tick % len(frames)]
                await ws.send(json.dumps({"type": "frame", "stream_id": stream_id, "sequence": tick,
                                          "capture_ms": tick * 100, "width": w, "height": h,
                                          "rotation_deg": 0, "byte_count": len(jpg)}))
                await ws.send(jpg)
                if tick % FPS == FPS - 1:
                    sec = tick // FPS
                    chunk = pcm[(sec * 32000) % len(pcm):][:32000]
                    chunk += pcm[: 32000 - len(chunk)]
                    await ws.send(json.dumps({"type": "audio", "stream_id": stream_id, "sequence": audio_seq,
                                              "capture_ms": sec * 1000, "sample_rate": 16000, "channels": 1,
                                              "byte_count": len(chunk)}))
                    await ws.send(chunk)
                    audio_seq += 1
            t_end = t0 + args.seconds  # 예정된 녹화 끝 = 사용자가 기다리기 시작한 시각
            r["send_late_s"] = round(time.monotonic() - t_end, 2)
            r["stage"] = "end_capture"
            await http.call("POST", f"/rounds/{round_id}/end-capture")
            r["end_capture_s"] = round(time.monotonic() - t_end, 1)
            await ws.send(json.dumps({"type": "end"}))
            r["stage"] = "upload"
            async def wait_vision():
                # mock-interview 프로필(로컬 저장)은 원본이 전사보다 먼저 저장되면 합성 전사로 평가를 걸어 버린다
                # (MockInterviewAnalysis). 그래서 조각은 바로 올리고 complete 만 vision done 뒤에 부른다.
                # 운영은 늦게 끝난 쪽(전사)이 평가를 걸므로 이 순서와 complete 1회 왕복만큼만 다르다.
                r["chunks_done_s"] = round(time.monotonic() - t_end, 1)
                try:
                    done_at = await asyncio.wait_for(asyncio.shield(read_task), args.report_timeout)
                except asyncio.TimeoutError:
                    done_at = None
                if done_at:
                    r["vision_done_s"] = round(done_at - t_end, 1)

            await upload(http, round_id, video, args.seconds * 1000,
                         wait_vision if args.complete_after_vision else None)
            r["upload_done_s"] = round(time.monotonic() - t_end, 1)
            # 화면은 업로드 뒤 보고서 화면으로 가서 상태를 묻는다. 웹소켓은 done 까지(최대 120초) 열어 둔다
            r["stage"] = "report"
            last = None
            deadline = time.monotonic() + args.report_timeout
            while time.monotonic() < deadline:
                last = await http.call("GET", f"/rounds/{round_id}/status")
                if read_task.done() and "vision_done_s" not in r and read_task.result():
                    r["vision_done_s"] = round(read_task.result() - t_end, 1)
                if last["status"] in ("READY", "FAILED", "CANCELLED"):
                    break
                await asyncio.sleep(POLL_S)
            r["final_status"] = last and last["status"]
            r["stages"] = last and last["stages"]
            if last and last["status"] == "READY":
                r["ready_s"] = round(time.monotonic() - t_end, 1)
                report = await http.call("GET", f"/rounds/{round_id}/report")
                r["report_status"] = report.get("status")
                r["report_items"] = len(report.get("items") or [])
                r["report_model"] = (report.get("versions") or {}).get("model")
                r["has_rubric"] = bool(report.get("rubric_verdicts"))
                r["stage"] = "done"
            else:
                r["stage"] = f"report_{last and last['status']}"
            if not read_task.done():
                read_task.cancel()
    except (StageError, OSError, asyncio.TimeoutError, websockets.WebSocketException) as e:
        r["error"] = f"{type(e).__name__}: {str(e)[:200]}"
        if t_end:
            r["failed_at_s"] = round(time.monotonic() - t_end, 1)
    return r


def mem_available_mib() -> int | None:
    try:
        for line in Path("/proc/meminfo").read_text().splitlines():
            if line.startswith("MemAvailable:"):
                return int(line.split()[1]) // 1024
    except OSError:
        return None
    return None


async def run_level(args, frames, pcm, video, n: int) -> dict:
    busy0, total0 = cpu_ticks()
    mem_min = [mem_available_mib()]
    stop = asyncio.Event()

    async def sample_mem():
        while not stop.is_set():
            v = mem_available_mib()
            if v is not None:
                mem_min[0] = min(mem_min[0] or v, v)
            await asyncio.sleep(2)

    sampler = asyncio.create_task(sample_mem())
    start_at = time.monotonic() + 20.0  # 가입·세션 만들기를 끝낼 시간
    results = await asyncio.gather(*(one_user(args, f"{n}-{i}", frames, pcm, video, start_at) for i in range(n)))
    stop.set()
    await sampler
    busy1, total1 = cpu_ticks()
    ready = [x["ready_s"] for x in results if "ready_s" in x]
    return {
        "users": n, "seconds": args.seconds,
        "host_cpu_avg_pct": round(100 * (busy1 - busy0) / (total1 - total0), 1) if total1 > total0 else None,
        "host_mem_available_min_mib": mem_min[0],
        "ready": len(ready), "refused": sum(1 for x in results if x.get("refused")),
        "failed": sum(1 for x in results if "ready_s" not in x and not x.get("refused")),
        "ready_p50_s": round(statistics.median(ready), 1) if ready else None,
        "ready_max_s": max(ready) if ready else None,
        "within_120s": sum(1 for v in ready if v <= 120),
        "per_user": results,
    }


def make_webm(path: Path, face: Path, wav: Path, seconds: int, bitrate: int) -> None:
    """브라우저 녹화 대신 쓸 webm. 1280x720 30fps VP8(Chrome MediaRecorder 기본 2.5 Mbps [추정]) + Opus."""
    import av
    import cv2
    import numpy as np

    img = cv2.imread(str(face))
    h, w = img.shape[:2]
    img = cv2.resize(img, (int(w * 600 / h), 600))
    pcm = read_pcm(wav)
    out = av.open(str(path), "w", format="webm")
    vs = out.add_stream("libvpx", rate=30, options={"deadline": "realtime", "cpu-used": "8"})
    vs.width, vs.height, vs.pix_fmt, vs.bit_rate = 1280, 720, "yuv420p", bitrate
    aus = out.add_stream("libopus", rate=48000)
    aus.layout = "mono"
    resampler = av.AudioResampler(format="s16", layout="mono", rate=48000)
    rng = np.random.default_rng(0)
    for i in range(seconds * 30):
        canvas = np.full((720, 1280, 3), 190, np.uint8)
        x0 = (1280 - img.shape[1]) // 2 + int(30 * np.sin(i / 45))
        canvas[60:660, x0:x0 + img.shape[1]] = img[:, : 1280 - x0]
        # 카메라 잡음처럼 조금 흔들어 인코더가 실제 촬영과 비슷한 크기를 쓰게 한다
        canvas = cv2.add(canvas, rng.integers(0, 12, canvas.shape, dtype=np.uint8))
        frame = av.VideoFrame.from_ndarray(canvas, format="bgr24")
        for p in vs.encode(frame):
            out.mux(p)
    samples = np.frombuffer(pcm[: seconds * 32000], dtype=np.int16).reshape(1, -1)
    af = av.AudioFrame.from_ndarray(samples, format="s16", layout="mono")
    af.sample_rate = 16000
    for rf in resampler.resample(af):
        for p in aus.encode(rf):
            out.mux(p)
    for s in (vs, aus):
        for p in s.encode():
            out.mux(p)
    out.close()


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://gateway", help="같은 출처 주소(화면 주소). Origin 도 이 값")
    ap.add_argument("--face", type=Path, required=True)
    ap.add_argument("--wav", type=Path, required=True)
    ap.add_argument("--webm", type=Path)
    ap.add_argument("--make-webm", type=Path)
    ap.add_argument("--bitrate", type=int, default=2_500_000)
    ap.add_argument("--seconds", type=int, default=120)
    ap.add_argument("--users", type=int, nargs="+", default=[1, 2, 3, 4])
    ap.add_argument("--report-timeout", type=int, default=600, help="업로드 뒤 보고서를 기다리는 상한(초)")
    ap.add_argument("--complete-after-vision", action="store_true",
                    help="업로드 complete 를 vision done 뒤에 부른다(api mock-interview 프로필로 잴 때 필요, 위 설명)")
    ap.add_argument("--stop-on-fail", action="store_true", help="한 명이라도 120초를 넘기거나 실패하면 다음 단계를 안 돈다")
    ap.add_argument("--out", type=Path)
    args = ap.parse_args()
    if args.make_webm:
        make_webm(args.make_webm, args.face, args.wav, args.seconds, args.bitrate)
        print(json.dumps({"webm": str(args.make_webm), "bytes": args.make_webm.stat().st_size}))
        return
    frames = make_frames(args.face)
    pcm = read_pcm(args.wav)
    video = args.webm.read_bytes()
    report = {"webm_bytes": len(video), "levels": []}
    for n in args.users:
        level = asyncio.run(run_level(args, frames, pcm, video, n))
        print(json.dumps({k: level[k] for k in ("users", "ready", "refused", "failed", "ready_p50_s", "ready_max_s",
                                                "within_120s", "host_cpu_avg_pct", "host_mem_available_min_mib")}),
              flush=True)
        report["levels"].append(level)
        if args.out:
            args.out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
        admitted = n - level["refused"]
        if args.stop_on_fail and (level["failed"] or level["within_120s"] < admitted):
            raise SystemExit(2)  # 실행기(perf03_run_vm.sh)가 다음 단계를 돌지 않는다


if __name__ == "__main__":
    main()
