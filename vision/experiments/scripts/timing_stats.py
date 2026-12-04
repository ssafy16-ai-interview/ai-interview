"""AI-01 측정값 집계. MediaPipe 없이 테스트할 수 있게 분리했다."""

from __future__ import annotations

import math
from dataclasses import dataclass, field


def percentile(values: list[float], p: float) -> float:
    """최근접 순위(nearest-rank) 백분위. 빈 목록이면 0이 아니라 NaN을 돌려준다(측정 없음 ≠ 0)."""
    if not 0 <= p <= 100:
        raise ValueError(f"p는 0~100 사이여야 한다: {p}")
    if not values:
        return math.nan
    ordered = sorted(values)
    rank = max(1, math.ceil(p / 100 * len(ordered)))
    return ordered[rank - 1]


@dataclass
class StageTimes:
    """단계 하나(디코딩, 얼굴 추론 등)의 프레임별 소요 시간(초)."""

    samples: list[float] = field(default_factory=list)

    def add(self, seconds: float) -> None:
        self.samples.append(seconds)

    def summary(self) -> dict:
        return {
            "total_s": round(sum(self.samples), 3),
            "p50_ms": round(percentile(self.samples, 50) * 1000, 2) if self.samples else None,
            "p95_ms": round(percentile(self.samples, 95) * 1000, 2) if self.samples else None,
            "max_ms": round(max(self.samples) * 1000, 2) if self.samples else None,
            "count": len(self.samples),
        }


def project_seconds(wall_s: float, video_s: float, target_video_s: float = 300.0) -> float | None:
    """측정한 처리 시간을 target_video_s 길이 영상으로 비례 환산한다. 추정값이다."""
    if video_s <= 0:
        return None
    return round(wall_s / video_s * target_video_s, 1)
