"""vision-api: 녹화 중 프레임을 WebSocket 으로 받아 바로 추론하고, 녹화가 끝나면 관찰 배치를 api 로 보낸다.

실행: vision 폴더에서 `uvicorn app.main:app --host 0.0.0.0 --port 8000`

메시지 순서(브라우저 → vision):
1. {"type": "auth", "ticket": "..."}   연결 후 5초 안. 입장권은 api 가 발급([제안] app/service/ticket.py)
2. {"type": "frame", ...헤더} 다음에 JPEG 바이너리 — 반복 (PREDEV 「프레임 전송」)
3. {"type": "end"}                      녹화 종료
vision → 브라우저: {"type": "ready"}, 잘못된 프레임마다 {"type": "error", "code"}, 마지막에 {"type": "done", "batches": n}

음성(STT)은 방식이 정해진 뒤 붙인다(docs/research/perf-01-load.md).
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

from app.service import ticket
from app.service.api_client import post_batches
from app.service.session import Analyze, FrameError, StreamSession

log = logging.getLogger("vision")

POLICY_VIOLATION = 1008
MAX_FRAME_ERRORS = 50  # 잘못된 프레임이 이만큼 오면 끊는다(고장 난 클라이언트가 계속 보내는 것 방지)


@dataclass(frozen=True)
class Settings:
    ticket_secret: bytes
    api_base_url: str | None
    internal_token: str | None
    model_dir: Path
    auth_timeout_s: float = 5.0

    @staticmethod
    def from_env() -> "Settings":
        return Settings(
            ticket_secret=os.environ.get("VISION_TICKET_SECRET", "").encode("utf-8"),
            api_base_url=os.environ.get("API_BASE_URL") or None,
            internal_token=os.environ.get("INTERNAL_API_TOKEN") or None,
            model_dir=Path(os.environ.get("VISION_MODEL_DIR", Path(__file__).resolve().parents[1] / "models")),
        )


def _default_analyzer(settings: Settings) -> Callable[[], Analyze]:
    def make():
        from app.service.analyzer import MediaPipeAnalyzer
        return MediaPipeAnalyzer(settings.model_dir)
    return make


def _default_sender(settings: Settings) -> Callable[[str, list[dict]], None]:
    def send(round_id: str, batches: list[dict]) -> None:
        if not settings.api_base_url:
            log.warning("API_BASE_URL 이 없어 관찰 배치 %d개를 보내지 않았다 round=%s", len(batches), round_id)
            return
        post_batches(settings.api_base_url, settings.internal_token, round_id, batches)
    return send


def create_app(settings: Settings | None = None, analyzer_factory: Callable[[], Analyze] | None = None,
               sender: Callable[[str, list[dict]], None] | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    analyzer_factory = analyzer_factory or _default_analyzer(settings)
    sender = sender or _default_sender(settings)
    app = FastAPI(title="vision-api", docs_url=None, redoc_url=None)
    probe: dict[str, bool] = {}

    def analyzer_ok() -> bool:
        """추론기를 한 번 만들어 본다. 모델 파일이 있어도 시스템 라이브러리가 없으면 여기서 실패한다."""
        if "ok" not in probe:
            try:
                a = analyzer_factory()
                close = getattr(a, "close", None)
                if close:
                    close()
                probe["ok"] = True
            except Exception:  # noqa: BLE001 - 원인은 로그로 남기고 health 로 알린다
                log.exception("추론기를 만들 수 없다")
                probe["ok"] = False
        return probe["ok"]

    @app.get("/health")
    def health():
        from app.service.analyzer import models_present
        models = models_present(settings.model_dir)
        analyzer = models and analyzer_ok()
        ready = bool(settings.ticket_secret) and analyzer
        return JSONResponse({"status": "ok" if ready else "not_ready", "models": models,
                             "analyzer": analyzer, "ticket_secret": bool(settings.ticket_secret)},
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

        try:
            analyzer = await run_in_threadpool(analyzer_factory)
        except Exception:  # noqa: BLE001 - 서버 쪽 문제. 클라이언트가 원인을 알 수 있게 코드를 보낸다
            log.exception("추론기를 만들 수 없다")
            await ws.send_json({"type": "error", "code": "ANALYZER_UNAVAILABLE"})
            await _close(ws, 1011)
            return
        session = StreamSession(str(claims["round_id"]), str(claims["stream_id"]),
                                claims["input_revision"], analyzer)
        connected = True
        errors = 0
        await ws.send_json({"type": "ready"})
        try:
            while True:
                msg = await ws.receive()
                if msg["type"] == "websocket.disconnect":
                    connected = False
                    break
                try:
                    if msg.get("text") is not None:
                        if _is_end(msg["text"]):
                            break
                        session.accept_header(msg["text"])
                    elif msg.get("bytes") is not None:
                        await run_in_threadpool(session.accept_jpeg, msg["bytes"])
                except FrameError as e:
                    errors += 1
                    await ws.send_json({"type": "error", "code": e.code})
                    if errors >= MAX_FRAME_ERRORS:
                        break
        except WebSocketDisconnect:
            connected = False
        finally:
            close = getattr(analyzer, "close", None)
            if close:
                close()
        # 녹화가 끊겨도 받은 만큼은 판정해서 보낸다(관측 구간은 quality 에 남는다)
        batches = await run_in_threadpool(session.finish)
        try:
            await run_in_threadpool(sender, session.round_id, batches)
        except Exception:  # noqa: BLE001 - 전송 실패는 기록하고 클라이언트에 알린다
            log.exception("관찰 배치 전송 실패 round=%s", session.round_id)
            if connected:
                await ws.send_json({"type": "error", "code": "SEND_FAILED"})
                await _close(ws, 1011)
            return
        if connected:
            await ws.send_json({"type": "done", "batches": len(batches)})
            await _close(ws, 1000)

    return app


def _is_end(text: str) -> bool:
    try:
        return json.loads(text).get("type") == "end"
    except (ValueError, AttributeError):
        return False


async def _close(ws: WebSocket, code: int) -> None:
    try:
        await ws.close(code=code)
    except RuntimeError:
        pass  # 이미 닫힌 연결


app = create_app()
