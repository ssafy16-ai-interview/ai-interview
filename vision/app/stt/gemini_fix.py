"""faster-whisper 전사 구간의 글자만 Gemini 로 고친다(AI-01 12차, DECISIONS 12-22).

왜 구간 글자만: Gemini 는 믿을 만한 시각을 주지 않는다. 말한 시간·말 속도·군말·긴 침묵과 "관련 발화 1:01"
근거는 시각이 있는 전사 구간으로 계산하므로, 시각·구간 수는 whisper 것을 그대로 두고 각 구간의 글만 바꾼다.

- 답변 음성 전체(WAV)와 whisper 구간 목록(번호·시작~끝 초·글)을 보내 같은 번호의 고친 글을 JSON 배열로 받는다.
- 검사: JSON 배열, 개수·번호·순서가 같음. 구간마다 글자 수(공백·문장부호 제외)가 원래의 0.5배-3 ~ 2배+5 [임시]
  밖이거나 비었으면 그 구간은 whisper 글을 쓴다. 절반 넘게 거절되면 응답 전체를 버린다 [임시].
- 실패(키 없음·HTTP 오류·시간 초과·형식 오류)는 언제나 whisper 글 그대로(fallback). 보고서를 막지 않게 전체 제한 시간을 둔다.
- 로그에는 개수·시간·결과만 남긴다. 음성·전사 글·키는 남기지 않는다(NFR-09).
- 외부 전송은 계정의 EXTERNAL_STT 동의(입장권 external_stt)와 STT_GEMINI_FIX 가 모두 켜졌을 때만 한다(app/main.py).
"""

from __future__ import annotations

import base64
import io
import json
import logging
import re
import urllib.error
import urllib.request
import wave
from concurrent.futures import ThreadPoolExecutor, TimeoutError as FutureTimeout
from dataclasses import dataclass
from time import perf_counter
from typing import Callable, Sequence

import numpy as np

from app.stt.chunker import Segment

log = logging.getLogger("uvicorn.error").getChild("stt_fix")

GMS_GEMINI = "https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta/models/"
DEFAULT_MODEL = "gemini-2.5-flash"
DEFAULT_TIMEOUT_S = 20.0  # [임시] 5분 답변도 보고서가 오래 막히지 않게. 실측 뒤 조정
SAMPLE_RATE = 16000
MAX_REJECTED_SHARE = 0.5  # [임시]

PROMPT = """너는 한국어 면접 답변 전사를 고치는 도구다.
첨부한 음성은 답변 전체이고, 아래 목록은 다른 음성 인식기가 만든 구간별 전사다. 형식: 번호 [시작초-끝초] 글
음성을 듣고 각 구간의 글을 그 시간에 실제로 들린 말로 고쳐라.

규칙:
- 구간을 합치거나 나누거나 빼거나 더하지 않는다. 받은 번호를 같은 순서로 모두 돌려준다.
- 들린 말만 적는다. 요약, 다듬기, 문법 교정, 말투 바꾸기를 하지 않는다.
- '음', '어', '아' 같은 군말은 들린 그대로 한 단어로 띄어 남긴다. 들리지 않은 군말은 만들지 않는다.
- 구간 경계에 걸친 말은 그 시간에 더 많이 걸친 구간에 둔다.
- 그 구간에서 말을 알아듣기 어려우면 원래 글을 그대로 둔다.

출력은 JSON 배열 하나만: [{"id": 번호, "text": "고친 글"}, ...]

구간:
"""

_CHARS = re.compile(r"[\w]", re.UNICODE)
_FENCE = re.compile(r"^\s*```(?:json)?\s*|\s*```\s*$")

# (url, body bytes, headers, timeout_s) → 응답 JSON. 테스트는 가짜를 넣는다
Post = Callable[[str, bytes, dict, float], dict]


class FixRejected(ValueError):
    """응답 전체를 쓰지 않는 이유(로그용 짧은 코드)."""


@dataclass(frozen=True)
class FixOutcome:
    segments: list[Segment]
    model_version: str
    outcome: str  # applied / fallback_<이유>
    accepted: int = 0
    rejected: int = 0


def _post(url: str, body: bytes, headers: dict, timeout_s: float) -> dict:
    req = urllib.request.Request(url, data=body, headers=headers, method="POST")
    with urllib.request.urlopen(req, timeout=timeout_s) as r:  # noqa: S310 - 고정한 GMS 주소만 부른다
        return json.loads(r.read())


def wav_bytes(audio: np.ndarray, rate: int = SAMPLE_RATE) -> bytes:
    """float32 [-1, 1] mono → 16비트 PCM WAV."""
    pcm = (np.clip(np.asarray(audio, dtype=np.float32), -1.0, 1.0) * 32767.0).round().astype("<i2")
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm.tobytes())
    return buf.getvalue()


def segment_list(segments: Sequence[Segment]) -> str:
    return "\n".join(f"{i} [{s.start_ms / 1000:.1f}-{s.end_ms / 1000:.1f}] {s.text.strip()}"
                     for i, s in enumerate(segments))


def build_body(wav: bytes, segments: Sequence[Segment]) -> dict:
    return {
        "contents": [{"parts": [
            {"text": PROMPT + segment_list(segments)},
            {"inline_data": {"mime_type": "audio/wav", "data": base64.b64encode(wav).decode("ascii")}},
        ]}],
        "generationConfig": {"temperature": 0, "responseMimeType": "application/json"},
    }


def reply_text(response: dict) -> str:
    try:
        parts = response["candidates"][0]["content"]["parts"]
    except (KeyError, IndexError, TypeError) as e:
        raise FixRejected("no_candidate") from e
    text = "".join(p.get("text", "") for p in parts if isinstance(p, dict) and not p.get("thought"))
    if not text.strip():
        raise FixRejected("empty_reply")
    return text


def _chars(text: str) -> int:
    return len(_CHARS.findall(text))


def plausible(original: str, fixed: str) -> bool:
    """고친 글이 원래 글과 길이가 크게 다르면(환각·다른 구간 글 끌어옴·빠뜨림) 받지 않는다 [임시]."""
    n, m = _chars(original), _chars(fixed)
    return m > 0 and n * 0.5 - 3 <= m <= n * 2 + 5


def merge(segments: Sequence[Segment], text: str) -> tuple[list[Segment], int, int]:
    """응답 글 → (고친 구간, 받은 수, 거절한 수). 형식이 어긋나면 FixRejected."""
    try:
        items = json.loads(_FENCE.sub("", text))
    except ValueError as e:
        raise FixRejected("bad_json") from e
    if not isinstance(items, list):
        raise FixRejected("not_array")
    if len(items) != len(segments):
        raise FixRejected("count_mismatch")
    out, accepted, rejected = [], 0, 0
    for i, (seg, item) in enumerate(zip(segments, items)):
        if not isinstance(item, dict) or type(item.get("id")) is not int or item["id"] != i:
            raise FixRejected("id_mismatch")
        fixed = item.get("text")
        fixed = fixed.strip() if isinstance(fixed, str) else ""
        if fixed and plausible(seg.text, fixed):
            out.append(Segment(seg.start_ms, seg.end_ms, fixed))
            accepted += 1
        else:
            out.append(seg)
            rejected += 1
    if rejected > len(segments) * MAX_REJECTED_SHARE:
        raise FixRejected("too_many_rejected")
    return out, accepted, rejected


class GeminiFix:
    """GMS 경유 Gemini 로 whisper 구간 글을 고친다. apply 는 예외를 내지 않고 언제나 쓸 수 있는 전사를 돌려준다."""

    _pool = ThreadPoolExecutor(max_workers=4, thread_name_prefix="stt-fix")

    def __init__(self, key: str, model: str = DEFAULT_MODEL, timeout_s: float = DEFAULT_TIMEOUT_S,
                 post: Post = _post):
        if not key:
            raise ValueError("GMS 키가 없다")
        self._key = key
        self.model = model
        self.timeout_s = timeout_s
        self._post = post

    @property
    def tag(self) -> str:
        return f"{self.model}-fix"

    def request(self, audio: np.ndarray, segments: Sequence[Segment]) -> tuple[list[Segment], int, int]:
        body = json.dumps(build_body(wav_bytes(audio), segments), ensure_ascii=False).encode("utf-8")
        headers = {"x-goog-api-key": self._key, "Content-Type": "application/json"}
        response = self._post(f"{GMS_GEMINI}{self.model}:generateContent", body, headers, self.timeout_s)
        return merge(segments, reply_text(response))

    def apply(self, audio: np.ndarray, segments: Sequence[Segment], model_version: str,
              stream: str = "-") -> FixOutcome:
        segments = list(segments)
        if not segments or not len(audio):
            return FixOutcome(segments, model_version, "skipped_empty")
        started = perf_counter()
        future = self._pool.submit(self.request, audio, segments)
        try:
            fixed, accepted, rejected = future.result(timeout=self.timeout_s)
            result = FixOutcome(fixed, f"{model_version}+{self.tag}", "applied", accepted, rejected)
        except FutureTimeout:
            future.cancel()
            result = FixOutcome(segments, model_version, "fallback_timeout")
        except FixRejected as e:
            result = FixOutcome(segments, model_version, f"fallback_{e}")
        except urllib.error.HTTPError as e:
            result = FixOutcome(segments, model_version, f"fallback_http_{e.code}")
        except Exception as e:  # noqa: BLE001 - 어떤 실패든 whisper 글로 보고서를 만든다
            result = FixOutcome(segments, model_version, f"fallback_{type(e).__name__}")
        # 글·음성·키는 남기지 않는다. 개수·시간·결과만
        log.info("stt fix stream=%s model=%s segments=%d accepted=%d rejected=%d audio_s=%.1f seconds=%.2f outcome=%s",
                 stream, self.model, len(segments), result.accepted, result.rejected,
                 len(audio) / SAMPLE_RATE, perf_counter() - started, result.outcome)
        return result
