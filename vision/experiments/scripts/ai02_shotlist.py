"""AI-02 대본 촬영용 초 단위 큐 시트와 정답 CSV 초안을 만든다.

촬영자는 큐 시트(Markdown)를 옆 화면이나 종이로 보며 스톱워치에 맞춰 동작한다.
정답 CSV 초안은 계획 시각이 채워진 label_eval.py 입력 형식이다. 촬영 뒤 사람이 0.5배속으로 보며
start_s·end_s 를 실제 시작·끝(C-2 기준)으로 고치고, 하지 못한 동작 줄은 지운다.
헷갈리는 동작(행동 아님)은 정답 CSV 에 넣지 않는다. 그 구간의 감지는 오탐으로 잡힌다.

사용 예(출력은 저장소 밖):
    vision/.venv/Scripts/python vision/experiments/scripts/ai02_shotlist.py --person p1 --out <data>/ai02_script
    → p1_A_hands.md, p1_A_hands.csv, p1_B_head.md ... (영상 파일 이름을 p1_A_hands.mp4 처럼 맞춘다)
"""

from __future__ import annotations

import argparse
import csv
from dataclasses import dataclass
from pathlib import Path

BASELINE_S = 3.0      # 렌즈를 보고 가만히 있는 시간(본인 기준값)
SLOT_S = 9.0          # 동작 하나 + 평소처럼 말하기
ACTION_S = 3.0        # 계획한 동작 길이. 실제 길이는 촬영 뒤 고친다
REPEATS = 5           # 행동마다 횟수(7차 촬영 안내)
DECOY_REPEATS = 2     # 헷갈리는 동작 횟수
MAX_S = 300.0         # 녹화 최대 5분(vision MAX_AUDIO_MS)
LABEL_FIELDS = ("video", "type", "start_s", "end_s", "region", "ambiguous", "note")


@dataclass(frozen=True)
class Move:
    type: str | None  # None 이면 행동 아님(헷갈리는 동작)
    cue: str
    region: str = ""


TAKES: dict[str, tuple[list[Move], list[Move]]] = {
    "A_hands": ([Move("hand_near_face", "턱 괴기", "chin"), Move("hand_near_face", "입 가리기", "mouth"),
                 Move("hair_touch", "머리 넘기기·만지기", "hair"), Move("glasses_touch", "안경 고쳐 쓰기", "glasses")],
                [Move(None, "얼굴 근처 손짓"), Move(None, "코 만지기"), Move(None, "눈 비비기"),
                 Move(None, "카메라를 손으로 잠깐 가리기")]),
    "B_head": ([Move("head_turn", "고개 옆으로 돌리기"), Move("head_down", "고개 숙여 메모 보기"),
                Move("gaze_away", "고개는 두고 눈만 옆 보기"), Move("head_shake", "고개 좌우로 젓기")],
               [Move(None, "고개 끄덕이기"), Move(None, "카메라 아래 모니터 보기")]),
    "C_body_face": ([Move("body_sway", "몸 좌우로 흔들기"), Move("smile", "자연스럽게 미소 짓기")],
                    [Move(None, "자세 한 번 고쳐 앉기"), Move(None, "말하며 자연스럽게 움직이기"),
                     Move(None, "굳은 미소(억지로 입꼬리만)")]),
}


def timeline(take: str) -> list[tuple[float, Move]]:
    """행동을 돌아가며 REPEATS 번, 한 바퀴마다 헷갈리는 동작을 하나씩 끼운다. 반환: (시작 초, 동작)."""
    moves, decoys = TAKES[take]
    order: list[Move] = []
    decoy_queue = [d for _ in range(DECOY_REPEATS) for d in decoys]
    for round_no in range(REPEATS):
        order.extend(moves)
        # 헷갈리는 동작을 바퀴마다 고르게 나눠 넣는다
        share = len(decoy_queue) // (REPEATS - round_no) if round_no < REPEATS - 1 else len(decoy_queue)
        order.extend(decoy_queue[:share])
        decoy_queue = decoy_queue[share:]
    out = [(BASELINE_S + i * SLOT_S, move) for i, move in enumerate(order)]
    if out and out[-1][0] + SLOT_S > MAX_S:
        raise ValueError(f"{take}: 대본이 {MAX_S:.0f}초를 넘는다")
    return out


def cue_sheet(video: str, take: str) -> str:
    lines = [f"# {video} 촬영 큐 시트", "",
             f"- 파일 이름: `{video}.mp4`. 녹화를 시작하고 스톱워치를 0초에 맞춘다.",
             f"- 0~{BASELINE_S:.0f}초: 렌즈를 보고 가만히 있는다.",
             f"- 각 줄의 시각에 동작을 약 {ACTION_S:.0f}초 하고, 다음 줄까지 평소처럼 답변을 말한다.",
             "- **행동 아님**은 헷갈리기 쉬운 동작이다. 일부러 한다.", "",
             "| 시각(초) | 할 동작 | 구분 |", "|---:|---|---|"]
    for start, move in timeline(take):
        lines.append(f"| {start:.0f} | {move.cue} | {'행동 아님' if move.type is None else move.type} |")
    end = timeline(take)[-1][0] + SLOT_S
    lines += ["", f"- {end:.0f}초에 녹화를 끝낸다."]
    return "\n".join(lines) + "\n"


def draft_labels(video: str, take: str) -> list[dict]:
    return [{"video": video, "type": move.type, "start_s": f"{start:.1f}", "end_s": f"{start + ACTION_S:.1f}",
             "region": move.region, "ambiguous": "0", "note": f"계획 시각: {move.cue}. 촬영 뒤 실제 시각으로 고칠 것"}
            for start, move in timeline(take) if move.type is not None]


def main() -> int:
    parser = argparse.ArgumentParser(description="AI-02 대본 촬영 큐 시트와 정답 CSV 초안")
    parser.add_argument("--person", required=True, help="촬영자 표시(이름 대신 p1, p2 처럼)")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--suffix", default="", help="조명·카메라 위치를 바꿔 다시 찍을 때 붙일 표시(예: light2)")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    for take in TAKES:
        video = "_".join(part for part in (args.person, take, args.suffix) if part)
        (args.out / f"{video}.md").write_text(cue_sheet(video, take), encoding="utf-8")
        with (args.out / f"{video}.csv").open("w", encoding="utf-8-sig", newline="") as f:
            writer = csv.DictWriter(f, fieldnames=LABEL_FIELDS)
            writer.writeheader()
            writer.writerows(draft_labels(video, take))
        print(f"{video}: {len(timeline(take))}개 동작, {timeline(take)[-1][0] + SLOT_S:.0f}초")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
