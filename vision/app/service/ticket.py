"""스트림 입장권 [제안]: api 가 발급하고 vision 이 확인한다.

브라우저 WebSocket 은 헤더를 못 붙이고, 주소에 토큰을 넣으면 접근 로그에 남는다.
그래서 연결 직후 첫 메시지로 입장권을 받는다. 형식은 base64url(JSON 내용) + "." + base64url(HMAC-SHA256).
비밀값은 api 와 vision 만 안다(VISION_TICKET_SECRET). 형식은 승규 확인 후 확정한다.

선택 값 external_stt(bool): 발급 때 계정의 외부 전사 처리(EXTERNAL_STT) 동의가 지금 정책 버전으로 켜져 있으면 true.
true 일 때만 답변 음성을 외부 AI 로 보내 전사 글을 고친다(app/stt/gemini_fix.py). 없거나 false 면 보내지 않는다.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
import uuid

from app.service.progressive import MAX_FILE_BYTES

REQUIRED = ("round_id", "stream_id", "input_revision", "exp")


class TicketError(ValueError):
    pass


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _unb64(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def sign(claims: dict, secret: bytes) -> str:
    """api 쪽 발급 예시이자 테스트용."""
    body = _b64(json.dumps(claims, separators=(",", ":"), sort_keys=True).encode("utf-8"))
    mac = hmac.new(secret, body.encode("ascii"), hashlib.sha256).digest()
    return body + "." + _b64(mac)


def verify(ticket: str, secret: bytes, now: float | None = None) -> dict:
    if not secret:
        raise TicketError("비밀값이 설정되지 않았다")  # 설정 누락이 '인증 없음'이 되지 않게
    try:
        body, mac = ticket.split(".")
        expected = hmac.new(secret, body.encode("ascii"), hashlib.sha256).digest()
        if not hmac.compare_digest(expected, _unb64(mac)):
            raise TicketError("서명이 맞지 않다")
        claims = json.loads(_unb64(body))
    except TicketError:
        raise
    except (ValueError, UnicodeError) as e:
        raise TicketError("형식이 잘못됐다") from e
    if not isinstance(claims, dict) or any(k not in claims for k in REQUIRED):
        raise TicketError("필수 값이 없다")
    if not isinstance(claims["exp"], int) or claims["exp"] < (time.time() if now is None else now):
        raise TicketError("만료됐다")
    if not isinstance(claims["input_revision"], int) or claims["input_revision"] < 1:
        raise TicketError("input_revision 이 잘못됐다")
    ids = ("round_id", "stream_id", "media_id") if "media_id" in claims else ("round_id", "stream_id")
    for k in ids:
        try:
            uuid.UUID(str(claims[k]))
        except ValueError as e:
            raise TicketError(f"{k} 가 uuid 가 아니다") from e
    if "external_stt" in claims and type(claims["external_stt"]) is not bool:
        raise TicketError("external_stt 는 true/false")
    if "upload_bytes" in claims or "chunk_bytes" in claims:
        size, chunk_size = claims.get("upload_bytes"), claims.get("chunk_bytes")
        if ("media_id" not in claims or type(size) is not int or not 1 <= size <= MAX_FILE_BYTES
                or type(chunk_size) is not int or not 2 * 1024**2 <= chunk_size <= 8 * 1024**2
                or size > 100 * chunk_size):
            raise TicketError("업로드 크기가 올바르지 않다")
    return claims
