"""vision-api: 녹화 중 프레임·음성을 WebSocket 으로 받아 바로 추론·전사하고, 녹화가 끝나면 결과를 api 로 보낸다.

실행: vision 폴더에서 `uvicorn app.main:app --host 0.0.0.0 --port 8000`
메시지 형식: contracts/realtime/video-frame.schema.json

브라우저 → vision:
1. {"type": "auth", "ticket": "..."}   연결 후 5초 안. 입장권은 api 가 발급(app/service/ticket.py)
2. {"type": "frame", ...} 다음에 JPEG 바이너리, {"type": "audio", ...} 다음에 PCM 바이너리 — 섞여서 반복
3. {"type": "end"}                      녹화 종료
vision → 브라우저: {"type": "ready"}, 잘못된 메시지마다 {"type": "error", "code"},
마지막에 {"type": "done", "batches": n, "transcript_spans": k(음성을 받았을 때만)}.
api 가 관찰이나 전사를 받지 않으면(전송 실패·2xx 아닌 응답) done 대신 {"type": "error", "code": "SEND_FAILED"} 뒤 1011 로 닫는다.
vision → api: 관찰 배치(/observations) 다음에 전사(/transcripts). STT 는 녹화 중 20초 조각(DECISIONS 12-07).
전사 보정: STT_GEMINI_FIX 가 켜져 있고 입장권 external_stt 가 true(계정 EXTERNAL_STT 동의)일 때만, 답변이 끝난 뒤
한 번 Gemini 로 구간 글자를 고친다(app/stt/gemini_fix.py, DECISIONS 12-22). 실패·시간 초과면 whisper 글 그대로.
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
import threading
import tempfile
from collections import deque
from dataclasses import dataclass
from pathlib import Path
from time import perf_counter
from typing import Callable

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

from app.service import ticket
from app.service.api_client import post_batches, post_transcript
from app.service.audio import MODEL_VERSION, AudioStream, transcript_payload
from app.service.session import Analyze, Frame, FrameError, StreamSession
from app.stt.chunker import TranscribeFn
from app.stt.gemini_fix import DEFAULT_MODEL, DEFAULT_TIMEOUT_S, GOOGLE_GEMINI, GeminiFix

log = logging.getLogger("vision")
mp4_log = logging.getLogger("uvicorn.error").getChild("mp4")
live_log = logging.getLogger("uvicorn.error").getChild("live")

POLICY_VIOLATION = 1008
TRY_AGAIN_LATER = 1013
MAX_FRAME_ERRORS = 50  # 잘못된 메시지가 이만큼 오면 끊는다(고장 난 클라이언트가 계속 보내는 것 방지)
# 분석을 기다리는 프레임 수 [임시]. 넘치면 가장 오래 기다린 것을 버린다. 받기를 멈추면 pong 을 못 읽어
# 연결이 끊겼다(12-23 운영 VM 4명 동시, docs/research/perf-01-load.md · PR #108)
PENDING_FRAMES = 2


@dataclass(frozen=True)
class Settings:
    ticket_secret: bytes
    api_base_url: str | None
    internal_token: str | None
    model_dir: Path
    auth_timeout_s: float = 5.0
    stt_model_dir: Path | None = None
    stt_cpu_threads: int = 4
    stt_workers: int = 2
    # 외부 전사 보정. 기본 꺼짐. 키가 없으면 켜도 쓰지 않는다
    stt_gemini_fix: bool = False
    gms_key: str | None = None
    # 있으면 GMS 대신 Google Gemini API 로 직접 보낸다
    gemini_api_key: str | None = None
    stt_gemini_model: str = DEFAULT_MODEL
    stt_gemini_timeout_s: float = DEFAULT_TIMEOUT_S
    # 동시에 받는 실시간 촬영 수 [임시]. 12-23 운영 VM(e2-standard-4) 실측: 3명 유지, 4명부터 연결 끊김
    max_live_streams: int = 3

    @staticmethod
    def from_env() -> "Settings":
        stt_dir = os.environ.get("STT_MODEL_DIR")
        return Settings(
            ticket_secret=os.environ.get("VISION_TICKET_SECRET", "").encode("utf-8"),
            api_base_url=os.environ.get("API_BASE_URL") or None,
            internal_token=os.environ.get("INTERNAL_API_TOKEN") or None,
            model_dir=Path(os.environ.get("VISION_MODEL_DIR", Path(__file__).resolve().parents[1] / "models")),
            stt_model_dir=Path(stt_dir) if stt_dir else None,
            stt_cpu_threads=int(os.environ.get("STT_CPU_THREADS", "4")),
            stt_workers=int(os.environ.get("STT_WORKERS", "2")),
            stt_gemini_fix=os.environ.get("STT_GEMINI_FIX", "false").strip().lower() in ("1", "true", "yes", "on"),
            gms_key=os.environ.get("GMS_KEY", "").strip() or None,
            gemini_api_key=os.environ.get("GEMINI_API_KEY", "").strip() or None,
            stt_gemini_model=os.environ.get("STT_GEMINI_MODEL", "").strip() or DEFAULT_MODEL,
            stt_gemini_timeout_s=float(os.environ.get("STT_GEMINI_TIMEOUT_S", "") or DEFAULT_TIMEOUT_S),
            max_live_streams=_positive_int(os.environ.get("MAX_LIVE_STREAMS", "") or "3", "MAX_LIVE_STREAMS"),
        )


def default_stt_fix(settings: Settings) -> GeminiFix | None:
    if not settings.stt_gemini_fix:
        return None
    if settings.gemini_api_key:
        log.info("전사 보정: Google Gemini API 직접(GEMINI_API_KEY)")
        return GeminiFix(settings.gemini_api_key, settings.stt_gemini_model, settings.stt_gemini_timeout_s,
                         base_url=GOOGLE_GEMINI)
    if not settings.gms_key:
        log.warning("STT_GEMINI_FIX 가 켜졌지만 GEMINI_API_KEY·GMS_KEY 가 없어 전사 보정을 쓰지 않는다")
        return None
    log.info("전사 보정: SSAFY GMS 경유(GMS_KEY)")
    return GeminiFix(settings.gms_key, settings.stt_gemini_model, settings.stt_gemini_timeout_s)


def _default_analyzer(settings: Settings) -> Callable[[], Analyze]:
    def make():
        from app.service.analyzer import MediaPipeAnalyzer
        return MediaPipeAnalyzer(settings.model_dir)
    return make


def _default_stt(settings: Settings) -> Callable[[], TranscribeFn]:
    """Whisper 모델은 무거워(약 0.5GB) 처음 쓸 때 한 번만 올리고 모든 스트림이 나눠 쓴다."""
    lock = threading.Lock()
    engine: list[TranscribeFn] = []

    def get() -> TranscribeFn:
        with lock:
            if not engine:
                from app.service.audio import WhisperEngine
                engine.append(WhisperEngine(settings.stt_model_dir, settings.stt_cpu_threads, settings.stt_workers))
            return engine[0]
    return get


def _api_or_skip(settings: Settings, what: str, send: Callable[..., object]) -> Callable[[str, object], object]:
    def call(round_id: str, body) -> object:
        if not settings.api_base_url:
            log.warning("API_BASE_URL 이 없어 보내지 않았다: %s round=%s", what, round_id)
            return None
        return send(settings.api_base_url, settings.internal_token, round_id, body)
    return call


def create_app(settings: Settings | None = None, analyzer_factory: Callable[[], Analyze] | None = None,
               sender: Callable[[str, list[dict]], object] | None = None,
               stt_factory: Callable[[], TranscribeFn] | None = None,
               transcript_sender: Callable[[str, dict], object] | None = None,
               stt_fix: GeminiFix | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    stt_fix = stt_fix if stt_fix is not None else default_stt_fix(settings)
    log.info("전사 보정 enabled=%s", stt_fix is not None)

    def fix_for(claims: dict) -> GeminiFix | None:
        """기능이 켜져 있고, 입장권 발급 때 계정이 외부 전사 처리에 동의했을 때만."""
        return stt_fix if claims.get("external_stt") is True else None
    analyzer_factory = analyzer_factory or _default_analyzer(settings)
    sender = sender or _api_or_skip(settings, "관찰 배치", post_batches)
    stt_factory = stt_factory or _default_stt(settings)
    transcript_sender = transcript_sender or _api_or_skip(settings, "전사", post_transcript)
    app = FastAPI(title="vision-api", docs_url=None, redoc_url=None)
    probe: dict[str, bool] = {}
    file_slots = asyncio.Semaphore(1)
    live = {"streams": 0}  # 진행 중인 실시간 촬영 수. 이벤트 루프 하나에서만 바꾼다

    async def analyze_original(ws: WebSocket, claims: dict):
        from app.service.progressive import ProgressiveMp4
        from app.service.recorded import InvalidRecording, check_original, observe_file, save_original, transcribe_file

        async def reply(message: dict, code: int):
            try:
                await ws.send_json(message)
                await _close(ws, code)
            except (WebSocketDisconnect, RuntimeError):
                # A browser may leave after the file has been submitted.
                return

        if not settings.api_base_url or not settings.internal_token:
            await reply({"type": "error", "code": "ANALYZER_UNAVAILABLE"}, 1011)
            return
        if file_slots.locked():
            await reply({"type": "error", "code": "ANALYZER_BUSY"}, 1013)
            return

        # The language evaluation waits for the transcript, so the transcript is on the report's
        # critical path. On the 4 vCPU (2-core hyper-threaded) VM, running the transcription model
        # beside video observation roughly doubled its time and a lower video priority saved only
        # about 3 s. Video therefore runs while the transcriber only waits for upload bytes and
        # pauses during the model step (docs/research/media-02-mp4.md, 2026-12-15).
        video_may_run = threading.Event()
        video_may_run.set()

        def observe(path):
            started = perf_counter()
            mp4_log.info("video started round=%s", claims["round_id"])
            analyzer = analyzer_factory()
            try:
                batches = observe_file(path, claims, analyzer, video_may_run)
                mp4_log.info("video observed round=%s seconds=%.3f", claims["round_id"], perf_counter() - started)
                return batches
            finally:
                if close := getattr(analyzer, "close", None):
                    close()

        async with file_slots:
            staged = None
            confirmed = None
            disconnect = None
            try:
                await ws.send_json({"type": "ready"})
                with tempfile.TemporaryDirectory(prefix="interview-mp4-") as directory:
                    started = perf_counter()
                    if "upload_bytes" in claims:
                        staged = ProgressiveMp4(settings.api_base_url, settings.internal_token, claims)
                        recording = staged.reader

                        async def cancel_on_disconnect():
                            while (await ws.receive())["type"] != "websocket.disconnect":
                                pass
                            staged.cancel()

                        def confirm():
                            staged.confirm()
                            mp4_log.info("upload verified round=%s seconds=%.3f",
                                         claims["round_id"], perf_counter() - started)

                        disconnect = asyncio.create_task(cancel_on_disconnect())
                        confirmed = asyncio.create_task(run_in_threadpool(confirm))
                    else:
                        recording = Path(directory) / "original.mp4"
                        await run_in_threadpool(save_original, settings.api_base_url, settings.internal_token,
                                                claims, recording)
                    await run_in_threadpool(check_original, recording)
                    mp4_log.info("original loaded round=%s progressive=%s seconds=%.3f", claims["round_id"],
                                 staged is not None, perf_counter() - started)

                    async def language():
                        started = perf_counter()
                        transcribe = await run_in_threadpool(stt_factory)
                        fix = fix_for(claims)
                        payload = await run_in_threadpool(transcribe_file, recording, claims, transcribe,
                                                          video_may_run, **({"fix": fix} if fix else {}))
                        if confirmed is not None:
                            await confirmed
                        status = await run_in_threadpool(transcript_sender, claims["round_id"], payload)
                        if isinstance(status, int) and not 200 <= status < 300:
                            raise RuntimeError("Transcript rejected")
                        mp4_log.info("transcript sent round=%s seconds=%.3f", claims["round_id"],
                                     perf_counter() - started)
                        return len(payload["spans"])

                    batches, span_count = await asyncio.gather(run_in_threadpool(observe, recording), language(),
                                                               return_exceptions=True)
                    for outcome in (batches, span_count):
                        if isinstance(outcome, BaseException):
                            raise outcome
                    statuses = await run_in_threadpool(sender, claims["round_id"], batches)
                    if isinstance(statuses, list) and any(not 200 <= status < 300 for status in statuses):
                        raise RuntimeError("Observations rejected")
                result, close_code = {"type": "done", "batches": len(batches), "transcript_spans": span_count}, 1000
            except WebSocketDisconnect:
                return
            except (InvalidRecording, ValueError):
                result, close_code = {"type": "error", "code": "INVALID_MP4"}, 1008
            except Exception as error:  # details may contain storage configuration
                log.warning("MP4 analysis failed round=%s error=%s", claims["round_id"], type(error).__name__)
                result, close_code = {"type": "error", "code": "FILE_ANALYSIS_FAILED"}, 1011
            finally:
                if staged is not None:
                    staged.cancel()
                    if disconnect is not None:
                        disconnect.cancel()
                    await asyncio.gather(*(task for task in (confirmed, disconnect) if task is not None),
                                         return_exceptions=True)
        await reply(result, close_code)

    def probe_once(key: str, make: Callable[[], object]) -> bool:
        """한 번 만들어 본다. 모델 파일이 있어도 시스템 라이브러리가 없으면 여기서 실패한다."""
        if key not in probe:
            try:
                made = make()
                if key == "analyzer" and getattr(made, "close", None):
                    made.close()  # 추론기는 스트림마다 새로 만든다. STT 엔진은 공유라 닫지 않는다
                probe[key] = True
            except Exception:  # noqa: BLE001 - 원인은 로그로 남기고 health 로 알린다
                log.exception("%s 를 만들 수 없다", key)
                probe[key] = False
        return probe[key]

    @app.get("/health")
    def health():
        from app.service.analyzer import models_present
        models = models_present(settings.model_dir)
        analyzer = models and probe_once("analyzer", analyzer_factory)
        stt = probe_once("stt", stt_factory)
        ready = bool(settings.ticket_secret) and analyzer and stt
        return JSONResponse({"status": "ok" if ready else "not_ready", "models": models, "analyzer": analyzer,
                             "stt": stt, "ticket_secret": bool(settings.ticket_secret)},
                            status_code=200 if ready else 503)

    @app.websocket("/ws/video")
    async def video(ws: WebSocket):
        await ws.accept()
        try:
            first = await asyncio.wait_for(ws.receive_json(), settings.auth_timeout_s)
            if not isinstance(first, dict) or first.get("type") != "auth":
                raise ticket.TicketError("첫 메시지가 auth 가 아니다")
            claims = ticket.verify(str(first.get("ticket", "")), settings.ticket_secret)
        except (asyncio.TimeoutError, ticket.TicketError, ValueError, WebSocketDisconnect) as e:
            log.info("입장 거절: %s", type(e).__name__)
            await _close(ws, POLICY_VIOLATION)
            return

        if "media_id" in claims:
            await analyze_original(ws, claims)
            return

        if live["streams"] >= settings.max_live_streams:
            live_log.info("SERVER_BUSY round=%s limit=%d", claims["round_id"], settings.max_live_streams)
            try:
                await ws.send_json({"type": "error", "code": "SERVER_BUSY"})
            except (WebSocketDisconnect, RuntimeError):
                return
            await _close(ws, TRY_AGAIN_LATER)
            return
        live["streams"] += 1
        try:
            await live_stream(ws, claims)
        finally:
            live["streams"] -= 1

    async def live_stream(ws: WebSocket, claims: dict):
        try:
            analyzer = await run_in_threadpool(analyzer_factory)
        except Exception:  # noqa: BLE001 - 서버 쪽 문제. 클라이언트가 원인을 알 수 있게 코드를 보낸다
            log.exception("추론기를 만들 수 없다")
            await ws.send_json({"type": "error", "code": "ANALYZER_UNAVAILABLE"})
            await _close(ws, 1011)
            return
        session = StreamSession(str(claims["round_id"]), str(claims["stream_id"]),
                                claims["input_revision"], analyzer)
        stt = _SttWorker(session.stream_id, stt_factory, fix_for(claims))
        connected = True
        errors = 0
        expect: str | None = None  # 다음 바이너리가 frame 인지 audio 인지(바로 앞 헤더)
        await ws.send_json({"type": "ready"})
        frames = _FrameWorker(session)
        try:
            while True:
                msg = await ws.receive()
                if msg["type"] == "websocket.disconnect":
                    connected = False
                    break
                try:
                    if msg.get("text") is not None:
                        kind = _message_type(msg["text"])
                        if kind == "end":
                            break
                        expect = None
                        if kind == "audio":
                            await stt.accept_header(json.loads(msg["text"]))
                        else:
                            session.accept_header(msg["text"])  # frame 이 아니면 BAD_HEADER
                        expect = kind
                    elif msg.get("bytes") is not None:
                        kind, expect = expect, None
                        if kind == "audio":
                            stt.accept_pcm(msg["bytes"])
                        else:
                            frames.put(session.take_jpeg(msg["bytes"]))  # 분석을 기다리지 않는다
                except FrameError as e:
                    errors += 1
                    await ws.send_json({"type": "error", "code": e.code})
                frames.raise_if_failed()
                for code in frames.new_errors():  # 분석에서 난 BAD_JPEG
                    errors += 1
                    await ws.send_json({"type": "error", "code": code})
                if errors >= MAX_FRAME_ERRORS:
                    break
                for code in stt.new_errors():
                    await ws.send_json({"type": "error", "code": code})
        except WebSocketDisconnect:
            connected = False
        finally:
            try:
                await frames.finish()  # 남은 프레임까지 분석한 뒤에 추론기를 닫는다
            finally:
                close = getattr(analyzer, "close", None)
                if close:
                    close()
        # 녹화가 끊겨도 받은 만큼은 판정·전사해서 보낸다(관측 구간은 quality 에 남는다)
        batches, transcript = await asyncio.gather(run_in_threadpool(session.finish),
                                                   stt.finish(session.input_revision))
        if connected:
            # 마지막 메시지 뒤에 난 프레임·전사 오류도 done 전에 알린다
            for code in frames.new_errors() + stt.new_errors():
                await ws.send_json({"type": "error", "code": code})
        # api 가 4xx 로 거절해도 done 을 보내지 않는다(MP4 경로와 같다). 관찰이 거절되면 전사도 보내지 않는다
        sent = False
        try:
            statuses = await run_in_threadpool(sender, session.round_id, batches)
            if _rejected(statuses):
                log.warning("관찰 배치 거절 round=%s statuses=%s", session.round_id, statuses)
            elif transcript is not None and _rejected(
                    status := await run_in_threadpool(transcript_sender, session.round_id, transcript)):
                log.warning("전사 거절 round=%s status=%s", session.round_id, status)
            else:
                sent = True
        except Exception:  # noqa: BLE001 - 전송 실패는 기록하고 클라이언트에 알린다
            log.exception("결과 전송 실패 round=%s", session.round_id)
        if not sent:
            if connected:
                await ws.send_json({"type": "error", "code": "SEND_FAILED"})
                await _close(ws, 1011)
            return
        if connected:
            done = {"type": "done", "batches": len(batches)}
            if transcript is not None:
                done["transcript_spans"] = len(transcript["spans"])
            await ws.send_json(done)
            await _close(ws, 1000)

    return app


class _FrameWorker:
    """스트림 하나의 프레임 분석: 받기와 떼어 놓고 작업자 하나가 받은 순서대로 분석한다.

    분석이 10fps 를 못 따라가면 기다리는 프레임을 PENDING_FRAMES 장까지만 두고 가장 오래된 것을 버린다
    (session.skipped). 버린 프레임은 행이 없어 관측하지 못한 시간으로 남는다(session.finish 의 FRAME_DROPPED).
    """

    def __init__(self, session: StreamSession, capacity: int = PENDING_FRAMES):
        self.session = session
        self._pending: deque[Frame] = deque()
        self._capacity = capacity
        self._wake = asyncio.Event()
        self._closing = False
        self._errors: list[str] = []
        self._task = asyncio.create_task(self._run())

    def put(self, frame: Frame) -> None:
        if len(self._pending) >= self._capacity:
            self._pending.popleft()
            self.session.skipped += 1
        self._pending.append(frame)
        self._wake.set()

    def new_errors(self) -> list[str]:
        out, self._errors = self._errors, []
        return out

    def raise_if_failed(self) -> None:
        """분석기가 FrameError 가 아닌 예외로 죽었으면 받기도 멈춘다(전에 받기 루프에서 나던 것과 같다)."""
        if self._task.done() and not self._task.cancelled() and self._task.exception() is not None:
            raise self._task.exception()

    async def finish(self) -> None:
        """남은 프레임을 모두 분석하고 끝낸다. 분석기가 예외로 죽었으면 그 예외를 다시 낸다."""
        self._closing = True
        self._wake.set()
        await self._task

    async def _run(self) -> None:
        while True:
            if not self._pending:
                if self._closing:
                    return
                self._wake.clear()
                await self._wake.wait()
                continue
            frame = self._pending.popleft()
            try:
                await run_in_threadpool(self.session.analyze_frame, frame)
            except FrameError as e:
                self._errors.append(e.code)


class _SttWorker:
    """스트림 하나의 음성: 검사는 바로, 전사는 작업자 하나가 받은 순서대로(받기를 막지 않는다)."""

    def __init__(self, stream_id: str, factory: Callable[[], TranscribeFn], fix: GeminiFix | None = None):
        self.stream_id = stream_id
        self.factory = factory
        self.fix = fix
        self.audio: AudioStream | None = None
        # 전사기를 못 만들었거나 전사 중 오류 → 전사는 보내지 않는다(일부가 빠진 전사로 평가하면 왜곡된다)
        self.failed = False
        self._queue: asyncio.Queue = asyncio.Queue()
        self._task: asyncio.Task | None = None
        self._errors: list[str] = []
        self._reported_long = False

    async def accept_header(self, header: dict) -> None:
        if self.audio is None and not self.failed:
            try:
                transcribe = await run_in_threadpool(self.factory)
            except Exception:  # noqa: BLE001 - 영상 분석은 계속한다
                log.exception("STT 를 만들 수 없다")
                self._fail()
                return
            self.audio = AudioStream(self.stream_id, transcribe, keep_audio=self.fix is not None)
            self._task = asyncio.create_task(self._run())
        if self.audio is not None:
            self.audio.accept_header(header)

    def accept_pcm(self, data: bytes) -> None:
        if self.audio is None:
            if self.failed:
                return  # 이미 STT_UNAVAILABLE 을 알렸다
            raise FrameError("NO_HEADER", "헤더 없이 음성이 왔다")
        samples = self.audio.accept_pcm(data)
        if self.audio.truncated and not self._reported_long:
            self._reported_long = True
            self._errors.append("AUDIO_TOO_LONG")
        if len(samples) and not self.failed:
            self._queue.put_nowait(samples)

    def new_errors(self) -> list[str]:
        out, self._errors = self._errors, []
        return out

    async def finish(self, input_revision: int) -> dict | None:
        if self._task is not None:
            self._queue.put_nowait(None)
            await self._task
        if self.audio is None or self.failed:
            if not self.failed:
                log.warning("음성을 받지 못해 전사를 보내지 않는다 stream=%s", self.stream_id)
            return None
        try:
            segments = await run_in_threadpool(self.audio.finish)
        except Exception:  # noqa: BLE001 - 영상 결과는 그대로 보낸다
            log.exception("마지막 조각 전사 실패 stream=%s", self.stream_id)
            return None
        model_version = MODEL_VERSION
        if self.fix is not None:
            # apply 는 예외를 내지 않고 제한 시간 안에 끝난다(실패면 whisper 글 그대로)
            fixed = await run_in_threadpool(self.fix.apply, self.audio.audio(), segments, model_version,
                                            self.stream_id)
            segments, model_version = fixed.segments, fixed.model_version
        return transcript_payload(segments, self.stream_id, input_revision, model_version=model_version,
                                  received_ms=self.audio.received_ms)

    async def _run(self) -> None:
        while (samples := await self._queue.get()) is not None:
            if self.failed:
                continue
            try:
                await run_in_threadpool(self.audio.feed, samples)
            except Exception:  # noqa: BLE001 - 남은 음성은 버리고 영상은 계속
                log.exception("조각 전사 실패 stream=%s", self.stream_id)
                self._fail()

    def _fail(self) -> None:
        self.failed = True
        self._errors.append("STT_UNAVAILABLE")


def _positive_int(value: str, name: str) -> int:
    number = int(value)
    if number < 1:
        raise ValueError(f"{name} 는 1 이상이어야 한다")
    return number


def _rejected(status: object) -> bool:
    """api 가 받지 않았는지(2xx 가 아닌 HTTP 상태). 상태가 아닌 값(보내지 않음·테스트 가짜)은 거절로 보지 않는다."""
    if isinstance(status, list):
        return any(_rejected(s) for s in status)
    return isinstance(status, int) and not 200 <= status < 300


def _message_type(text: str) -> str | None:
    try:
        return json.loads(text).get("type")
    except (ValueError, AttributeError):
        return None


async def _close(ws: WebSocket, code: int) -> None:
    try:
        await ws.close(code=code)
    except RuntimeError:
        pass  # 이미 닫힌 연결


app = create_app()
