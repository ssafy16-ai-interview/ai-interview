"""Gemini 자유 전사를 faster-whisper 구간에 맞춰 넣는다(AI-01 12차, DECISIONS 12-22).

왜 이렇게: Gemini 는 믿을 만한 시각을 주지 않는다. 말한 시간·말 속도·군말·긴 침묵과 "관련 발화 1:01"
근거는 시각이 있는 전사 구간으로 계산하므로, 시각·구간 수는 whisper 것을 그대로 두고 각 구간의 글만 바꾼다.
처음에는 whisper 구간 글을 Gemini 에 보여 주고 고치게 했는데, 운영 VM 측정에서 Gemini 가 받은 글을 거의
그대로 돌려줬다(CER 17.78% → 17.71%, 19.69% → 19.69%). 그래서 whisper 글은 보내지 않는다.

- 답변 음성 전체(WAV)만 보내 자유 전사(글만)를 받는다. 이것이 단독 측정 CER 8.7%/6.3% 였던 방식이다.
- 맞추기(코드, 결정적): 공백·문장부호를 뺀 whisper 글자(글자마다 구간 번호)와 Gemini 글자를
  difflib.SequenceMatcher 로 맞춘다. equal·replace 는 위치대로(replace 는 비례로), insert 는 바로 앞 Gemini 글자의
  구간(맨 앞이면 첫 구간)에 붙인다. 구간 번호는 줄지 않게 하고, Gemini 원문을 각 구간 첫 글자 위치에서 자른다
  (공백·문장부호는 앞 글자 쪽에 남는다). 자를 곳이 어절 한가운데면 가까운 어절 끝으로 옮긴다 [임시].
- 검사: 응답이 비었거나, 글자 수가 whisper 의 0.5~2배 [임시] 밖이거나, 글자 유사도 ratio 가 0.5 [임시] 미만이면
  (환각·빠뜨림) 응답 전체를 버린다.
- 실패(HTTP 오류·시간 초과·검사 실패)는 언제나 whisper 글 그대로(fallback). 보고서를 막지 않게 전체 제한 시간을 둔다.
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
from difflib import SequenceMatcher
from time import perf_counter
from typing import Callable, Sequence

import numpy as np

from app.stt.chunker import Segment

log = logging.getLogger("uvicorn.error").getChild("stt_fix")

GMS_GEMINI = "https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta/models/"
# GEMINI_API_KEY(Google AI Studio 키)를 주면 GMS 를 거치지 않고 여기로 보낸다(12-23 GMS 크레딧 소진). 헤더는 같다
GOOGLE_GEMINI = "https://generativelanguage.googleapis.com/v1beta/models/"
DEFAULT_MODEL = "gemini-2.5-flash"
DEFAULT_TIMEOUT_S = 20.0  # [임시] 운영 VM 6분 음성 5.7~6.9초. 보고서가 오래 막히지 않게
SAMPLE_RATE = 16000
MIN_RATIO = 0.5  # [임시] whisper·Gemini 글자 유사도가 이보다 낮으면 환각·빠뜨림으로 보고 버린다
MIN_LENGTH, MAX_LENGTH = 0.5, 2.0  # [임시] Gemini 글자 수 / whisper 글자 수

PROMPT = ("다음은 한국어 면접 답변 음성이다. 들리는 말을 그대로 한국어로 받아 적어라. "
          "요약·설명·시각·화자 표시 없이 전사문만 출력한다. "
          "'음', '어', '아' 같은 군말은 들린 그대로 한 단어로 띄어 적고, 들리지 않은 군말은 만들지 않는다.")

_CHAR = re.compile(r"\w", re.UNICODE)
_FENCE = re.compile(r"^\s*```(?:\w+)?\s*|\s*```\s*$")

# (url, body bytes, headers, timeout_s) → 응답 JSON. 테스트는 가짜를 넣는다
Post = Callable[[str, bytes, dict, float], dict]


class FixRejected(ValueError):
    """응답 전체를 쓰지 않는 이유(로그용 짧은 코드)."""


@dataclass(frozen=True)
class FixOutcome:
    segments: list[Segment]
    model_version: str
    outcome: str  # applied / fallback_<이유> / skipped_empty
    accepted: int = 0  # Gemini 글을 받은 구간 수
    rejected: int = 0  # Gemini 글자가 하나도 오지 않아 whisper 글을 둔 구간 수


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


def build_body(wav: bytes) -> dict:
    """음성만 보낸다. whisper 글을 보여 주면 Gemini 가 그 글을 그대로 따라 한다(12차 측정)."""
    return {
        "contents": [{"parts": [
            {"text": PROMPT},
            {"inline_data": {"mime_type": "audio/wav", "data": base64.b64encode(wav).decode("ascii")}},
        ]}],
        "generationConfig": {"temperature": 0},
    }


def reply_text(response: dict) -> str:
    try:
        parts = response["candidates"][0]["content"]["parts"]
    except (KeyError, IndexError, TypeError) as e:
        raise FixRejected("no_candidate") from e
    text = "".join(p.get("text", "") for p in parts if isinstance(p, dict) and not p.get("thought"))
    text = _FENCE.sub("", text).strip()
    if not _CHAR.search(text):
        raise FixRejected("empty_reply")
    return text


def align(segments: Sequence[Segment], text: str) -> tuple[list[Segment], int, int]:
    """Gemini 전사 → whisper 구간별 글. (구간, Gemini 글을 받은 수, whisper 글을 둔 수). 검사 실패면 FixRejected."""
    w = [(c, i) for i, s in enumerate(segments) for c in s.text if _CHAR.match(c)]
    g = [(c, pos) for pos, c in enumerate(text) if _CHAR.match(c)]
    if not g:
        raise FixRejected("empty_reply")
    if not w:
        raise FixRejected("no_whisper_chars")
    if not MIN_LENGTH * len(w) <= len(g) <= MAX_LENGTH * len(w):
        raise FixRejected("length_mismatch")
    matcher = SequenceMatcher(None, [c for c, _ in w], [c for c, _ in g], autojunk=False)
    if matcher.ratio() < MIN_RATIO:
        raise FixRejected("low_similarity")

    owner = [0] * len(g)  # Gemini 글자마다 구간 번호
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        for k in range(j2 - j1):
            if tag == "equal":
                owner[j1 + k] = w[i1 + k][1]
            elif tag == "replace":
                owner[j1 + k] = w[i1 + k * (i2 - i1) // (j2 - j1)][1]
            elif tag == "insert":  # whisper 에 없던 글자: 바로 앞 Gemini 글자의 구간, 맨 앞이면 첫 구간
                owner[j1 + k] = owner[j1 + k - 1] if j1 + k > 0 else 0
    for j in range(1, len(owner)):  # 구간 번호는 줄지 않는다(뒤 구간 말이 앞 구간으로 가지 않게)
        owner[j] = max(owner[j], owner[j - 1])

    starts: dict[int, int] = {}  # 구간 번호 → 그 구간 첫 Gemini 글자의 원문 위치
    for (_, pos), seg in zip(g, owner):
        starts.setdefault(seg, pos)
    bounds: list[tuple[int, int]] = []  # (구간 번호, 자를 위치). 줄지 않는다
    for n, seg in enumerate(sorted(starts)):
        cut = 0 if n == 0 else _snap_to_word(text, starts[seg])
        bounds.append((seg, max(cut, bounds[-1][1]) if bounds else cut))
    pieces = {}
    for n, (seg, cut) in enumerate(bounds):
        piece = text[cut:bounds[n + 1][1] if n + 1 < len(bounds) else len(text)].strip()
        if _CHAR.search(piece):
            pieces[seg] = piece
    out, accepted, kept = [], 0, 0
    for i, s in enumerate(segments):
        if i in pieces:
            out.append(Segment(s.start_ms, s.end_ms, pieces[i]))
            accepted += 1
        else:
            # [임시] Gemini 글자가 하나도 오지 않은 구간(Gemini 가 빠뜨렸거나 whisper 환각)은 whisper 글을 둔다.
            # 구간을 지우면 말한 시간 지표가 바뀌므로 지우지 않는다
            out.append(s)
            kept += 1
    return out, accepted, kept


def _snap_to_word(text: str, cut: int) -> int:
    """자를 곳이 어절 한가운데면 가까운 어절 끝(같으면 뒤쪽)으로 옮긴다.
    글자 맞추기는 같은 글자열이 두 군데 있으면 어느 쪽에 붙일지 애매해서(예: 「…입니다 / 감사합니다」에서 Gemini 가
    「감사합니다」를 빠뜨리면 「니다」가 뒤 구간으로 간다) 한 어절이 두 구간으로 쪼개질 수 있다."""
    if cut <= 0 or cut >= len(text) or not (_CHAR.match(text[cut - 1]) and _CHAR.match(text[cut])):
        return cut
    left = cut
    while left > 0 and _CHAR.match(text[left - 1]):
        left -= 1
    right = cut
    while right < len(text) and _CHAR.match(text[right]):
        right += 1
    return right if right - cut <= cut - left else left


class GeminiFix:
    """Gemini(GMS 경유 또는 Google 직접) 자유 전사를 whisper 구간에 맞춘다. apply 는 예외를 내지 않고 언제나 쓸 수 있는 전사를 돌려준다."""

    _pool = ThreadPoolExecutor(max_workers=4, thread_name_prefix="stt-fix")

    def __init__(self, key: str, model: str = DEFAULT_MODEL, timeout_s: float = DEFAULT_TIMEOUT_S,
                 post: Post = _post, base_url: str = GMS_GEMINI):
        if not key:
            raise ValueError("Gemini 키가 없다")
        self._key = key
        self.base_url = base_url
        self.model = model
        self.timeout_s = timeout_s
        self._post = post

    @property
    def tag(self) -> str:
        return f"{self.model}-align"

    def request(self, audio: np.ndarray, segments: Sequence[Segment]) -> tuple[list[Segment], int, int]:
        body = json.dumps(build_body(wav_bytes(audio))).encode("utf-8")
        headers = {"x-goog-api-key": self._key, "Content-Type": "application/json"}
        response = self._post(f"{self.base_url}{self.model}:generateContent", body, headers, self.timeout_s)
        return align(segments, reply_text(response))

    def apply(self, audio: np.ndarray, segments: Sequence[Segment], model_version: str,
              stream: str = "-") -> FixOutcome:
        segments = list(segments)
        if not segments or not len(audio):
            return FixOutcome(segments, model_version, "skipped_empty")
        started = perf_counter()
        future = self._pool.submit(self.request, audio, segments)
        try:
            fixed, accepted, kept = future.result(timeout=self.timeout_s)
            result = FixOutcome(fixed, f"{model_version}+{self.tag}", "applied", accepted, kept)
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
