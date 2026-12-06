"""녹화 중 STT 를 조각 단위로 돌리는 틀(AI-01).

통째로 5분을 녹화 뒤에 전사하면 faster-whisper small 로 약 1분이 걸린다(ai-01-timing.md 6차).
녹화 중에 chunk_s 초씩 겹쳐 잘라 전사하면, 녹화가 끝난 뒤에는 마지막 조각 하나만 남는다.

기본은 45초 조각 + 조용한 곳 자르기(silence_search_s=6): 조각 끝 6초 안에서 가장 조용한 곳을 잘라 겹침 없이 잇는다.
FLEURS 6분 측정(9차)에서 CER 11.6%로 같은 설정의 통째 전사(17.0%)보다 낮았고, 녹화 뒤 남는 시간은 약 8초였다.
20초 조각은 22.2%(남는 시간 3.6초), 40초는 17.6% 로 조각 길이에 따라 흔들린다.
겹침 방식(overlap_s>0, silence_search_s=0)도 남겨 둔다.
한계: 자른 곳에 걸친 문장(조용한 곳이 없을 때)은 양쪽 조각에서 한 번씩 나올 수 있다.

겹침 처리: 조각 k 는 [시작, 시작+chunk_s) 를 전사하지만, 결과는 자기 "담당 구간"에 중심이 있는
문장만 남긴다. 담당 구간은 앞뒤 겹침의 가운데에서 나뉘므로 같은 문장이 두 번 나오지 않는다.
전사 엔진은 함수로 받는다(faster-whisper·GMS whisper-1 어느 쪽이든). 시각은 모두 녹화 시작 기준 ms.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Sequence

import numpy as np


@dataclass(frozen=True)
class Segment:
    start_ms: int
    end_ms: int
    text: str


# 오디오(float32, 16kHz mono) → 조각 안 상대 시각(초) 문장 목록
TranscribeFn = Callable[[np.ndarray], Sequence[tuple[float, float, str]]]


class ChunkedTranscriber:
    def __init__(self, transcribe: TranscribeFn, rate: int = 16000, chunk_s: float = 45.0,
                 overlap_s: float = 0.0, silence_search_s: float = 6.0):
        """silence_search_s > 0 이면 조각 끝 그 초 안에서 가장 조용한 곳을 잘라 겹침 없이 잇는다."""
        if not 0 <= overlap_s < chunk_s / 2:
            raise ValueError("overlap_s 는 0 이상, chunk_s 의 절반 미만이어야 한다")
        if not 0 <= silence_search_s < chunk_s / 2:
            raise ValueError("silence_search_s 는 0 이상, chunk_s 의 절반 미만이어야 한다")
        self.search = int(silence_search_s * rate)
        self.transcribe = transcribe
        self.rate = rate
        self.chunk = int(chunk_s * rate)
        self.step = int((chunk_s - overlap_s) * rate)
        self.half = int(overlap_s * rate / 2)
        self.buffer = np.zeros(0, dtype=np.float32)
        self.offset = 0  # buffer[0] 의 녹화 시작 기준 표본 번호
        self.owned_from = 0  # 아직 결과를 내지 않은 첫 표본(앞 조각과 나눈 경계)
        self.chunks_run = 0

    def feed(self, audio: np.ndarray) -> list[Segment]:
        """새 오디오를 받고, 꽉 찬 조각을 전사해 확정된 문장을 돌려준다."""
        self.buffer = np.concatenate([self.buffer, np.asarray(audio, dtype=np.float32)])
        out: list[Segment] = []
        while len(self.buffer) >= self.chunk:
            if self.search > 0:
                # 조용한 곳에서 자르면 문장이 잘리지 않는다. 겹침 없이 이어 붙인다
                cut = quietest_cut(self.buffer[:self.chunk], self.chunk - self.search, self.rate)
                out += self._run(self.buffer[:cut], owned_to=self.offset + cut)
                self.buffer = self.buffer[cut:]
                self.offset += cut
                continue
            # 이 조각의 담당 끝 = 다음 조각과의 겹침 가운데
            out += self._run(self.buffer[:self.chunk], owned_to=self.offset + self.chunk - self.half)
            self.buffer = self.buffer[self.step:]
            self.offset += self.step
        return out

    def finish(self) -> list[Segment]:
        """녹화가 끝나면 남은 오디오를 마지막 조각으로 전사한다."""
        if len(self.buffer) == 0 or self.offset + len(self.buffer) <= self.owned_from:
            return []
        out = self._run(self.buffer, owned_to=None)
        self.buffer = np.zeros(0, dtype=np.float32)
        return out

    def _run(self, audio: np.ndarray, owned_to: int | None) -> list[Segment]:
        self.chunks_run += 1
        lo, hi = self.owned_from, owned_to
        out = []
        for start_s, end_s, text in self.transcribe(audio):
            text = text.strip()
            if not text:
                continue
            start = self.offset + int(start_s * self.rate)
            end = self.offset + int(end_s * self.rate)
            mid = (start + end) // 2
            if mid < lo or (hi is not None and mid >= hi):
                continue
            out.append(Segment(self._ms(start), self._ms(end), text))
        if hi is not None:
            self.owned_from = hi
        return out

    def _ms(self, sample: int) -> int:
        return int(round(sample * 1000 / self.rate))


def quietest_cut(audio: np.ndarray, start: int, rate: int, window_s: float = 0.05) -> int:
    """audio[start:] 를 window 단위로 나눠 에너지가 가장 낮은 창의 가운데 표본 번호를 돌려준다."""
    win = max(1, int(window_s * rate))
    tail = audio[start:]
    n = len(tail) // win
    if n == 0:
        return len(audio)
    energy = (tail[:n * win].reshape(n, win).astype(np.float64) ** 2).mean(axis=1)
    return start + int(np.argmin(energy)) * win + win // 2
