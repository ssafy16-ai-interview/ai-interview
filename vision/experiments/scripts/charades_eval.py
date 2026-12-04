"""AI-02: 공개 데이터 Charades(사람이 시작·끝 시각을 매긴 행동 라벨)로 "머리 만지기" 규칙을 잰다.

Charades 는 집에서 찍은 30초 안팎 영상 9,848개에 행동 157종의 구간을 단다(AI2, 비상업 연구용).
- 양성: c144 "Fixing their hair" 구간. 음성: c144 가 없는 영상.
- 서비스와 다른 점: 웹캠 정면이 아니라 방 안에서 멀리 찍은 영상이 많다. 그래서 얼굴이 잡힌
  구간만 "판정 가능"으로 보고, 얼굴 검출률을 함께 적는다.
- 전체 동영상 zip(16GB)을 받지 않고, HTTP Range 로 zip 목차를 읽어 필요한 영상만 꺼낸다.
- 영상·라벨·추출 결과는 저장소 밖에 둔다. 라이선스상 제3자 제공 금지라 외부 API 로 보내지 않는다.

사용 예:
    python charades_eval.py fetch --ann <Charades 폴더> --out <영상 폴더> --per-split 60
    python charades_eval.py extract --videos <영상 폴더> --out <특징 폴더>
    python charades_eval.py evaluate --ann <Charades 폴더> --features <특징 폴더>
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import random
import sys
import urllib.request
import zipfile
from pathlib import Path

import behavior_rules as br

VIDEO_ZIP = "https://ai2-public-datasets.s3-us-west-2.amazonaws.com/charades/Charades_v1_480.zip"
HAIR_CLASS = "c144"
FACE_MIN = 0.5  # 정답 구간 프레임의 50% 이상에서 얼굴이 잡혀야 판정 가능으로 본다
HAIR_MIN_S = 0.5  # ai02_features 의 hair_touch 구간 최소 길이와 같다


class HttpRangeFile(io.RawIOBase):
    """zipfile 이 읽을 수 있는 원격 파일. 읽는 범위만 HTTP Range 로 받는다."""

    def __init__(self, url: str, block: int = 1 << 20):
        self.url, self.block, self.pos = url, block, 0
        req = urllib.request.Request(url, method="HEAD")
        with urllib.request.urlopen(req, timeout=60) as r:
            self.size = int(r.headers["Content-Length"])
        self._cache: dict[int, bytes] = {}

    def seekable(self) -> bool:
        return True

    def readable(self) -> bool:
        return True

    def tell(self) -> int:
        return self.pos

    def seek(self, offset: int, whence: int = 0) -> int:
        self.pos = {0: offset, 1: self.pos + offset, 2: self.size + offset}[whence]
        return self.pos

    def _get(self, start: int, end: int) -> bytes:
        req = urllib.request.Request(self.url, headers={"Range": f"bytes={start}-{end - 1}"})
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.read()

    def read(self, n: int = -1) -> bytes:
        end = self.size if n is None or n < 0 else min(self.size, self.pos + n)
        if end <= self.pos:
            return b""
        if end - self.pos > self.block:  # 큰 읽기(영상 본문)는 한 번에 받는다
            data = self._get(self.pos, end)
        else:  # 목차처럼 작은 읽기가 이어지면 블록 단위로 모아 받는다
            parts, p = [], self.pos
            while p < end:
                b = p // self.block
                if b not in self._cache:
                    self._cache[b] = self._get(b * self.block, min(self.size, (b + 1) * self.block))
                chunk = self._cache[b]
                parts.append(chunk[p - b * self.block: min(end, (b + 1) * self.block) - b * self.block])
                p = (b + 1) * self.block
            data = b"".join(parts)
        self.pos += len(data)
        return data

    def readinto(self, buf) -> int:
        data = self.read(len(buf))
        buf[:len(data)] = data
        return len(data)


def load_split(ann: Path, split: str) -> list[dict]:
    with open(ann / f"Charades_v1_{split}.csv", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def intervals(row: dict, cls: str) -> list[tuple[float, float]]:
    """actions 칸 "c144 13.50 18.90;c004 ..." 에서 cls 구간만."""
    out = []
    for a in filter(None, row["actions"].split(";")):
        c, s, e = a.split()
        if c == cls:
            out.append((float(s), float(e)))
    return out


def select(ann: Path, per_split: int, seed: int) -> dict[str, list[str]]:
    """split 마다 양성(머리 고치기 있음)·음성(없음) 영상을 같은 수만큼 고른다."""
    rng = random.Random(seed)
    chosen = {}
    for split in ("train", "test"):
        rows = load_split(ann, split)
        pos = [r["id"] for r in rows if intervals(r, HAIR_CLASS)]
        neg = [r["id"] for r in rows if not intervals(r, HAIR_CLASS)]
        k = min(per_split, len(pos))
        chosen[split] = rng.sample(pos, k) + rng.sample(neg, k)
    return chosen


def fetch(args) -> None:
    chosen = select(args.ann, args.per_split, args.seed)
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "selection.json").write_text(json.dumps(chosen, indent=1), encoding="utf-8")
    zf = zipfile.ZipFile(HttpRangeFile(VIDEO_ZIP))
    names = {Path(n).stem: n for n in zf.namelist() if n.endswith(".mp4")}
    todo = [v for vs in chosen.values() for v in vs if not (args.out / f"{v}.mp4").exists()]
    for i, vid in enumerate(todo, 1):
        if vid not in names:
            print(f"zip 에 없음: {vid}")
            continue
        (args.out / f"{vid}.mp4").write_bytes(zf.read(names[vid]))
        if i % 20 == 0:
            print(f"{i}/{len(todo)}")
    print(f"받음: {len(todo)}개 → {args.out}")


def extract(args) -> None:
    from ai02_features import analyze  # mediapipe 를 쓰는 단계에서만 불러온다

    args.out.mkdir(parents=True, exist_ok=True)
    videos = sorted(args.videos.glob("*.mp4"))
    for i, v in enumerate(videos, 1):
        dst = args.out / f"{v.stem}.json"
        if dst.exists():
            continue
        rows = analyze(v, args.fps, args.long_side, args.hand_every)
        keep = ("t", "face", "near", "occlusion", "hair", "glasses")
        dst.write_text(json.dumps([{k: r.get(k) for k in keep} for r in rows]), encoding="utf-8")
        if i % 20 == 0:
            print(f"{i}/{len(videos)}")


def hair_segments(rows: list[dict], frame_s: float) -> list[br.Segment]:
    t = [r["t"] for r in rows]
    return br.to_segments(t, [bool(r.get("hair")) for r in rows], frame_s, min_s=HAIR_MIN_S)


def face_rate(rows: list[dict], s: float, e: float) -> float:
    inside = [r for r in rows if s <= r["t"] <= e]
    return sum(bool(r["face"]) for r in inside) / len(inside) if inside else 0.0


def overlaps(seg: br.Segment, s: float, e: float) -> bool:
    return seg.start_s < e and seg.end_s > s


def evaluate(args) -> dict:
    labels = {r["id"]: r for split in ("train", "test") for r in load_split(args.ann, split)}
    frame_s = 1.0 / args.fps
    gt_total = gt_evaluable = gt_hit = 0
    pos_fp = neg_fp = 0
    neg_face_s = 0.0
    neg_clips = pos_clips = 0
    for f in sorted(args.features.glob("*.json")):
        rows = json.loads(f.read_text(encoding="utf-8"))
        if not rows or f.stem not in labels:
            continue
        segs = hair_segments(rows, frame_s)
        gts = intervals(labels[f.stem], HAIR_CLASS)
        if gts:
            pos_clips += 1
            for s, e in gts:
                gt_total += 1
                if face_rate(rows, s, e) >= FACE_MIN:
                    gt_evaluable += 1
                    gt_hit += any(overlaps(g, s, e) for g in segs)
            pos_fp += sum(not any(overlaps(g, s, e) for s, e in gts) for g in segs)
        else:
            neg_clips += 1
            neg_fp += len(segs)
            neg_face_s += sum(frame_s for r in rows if r["face"])
    report = {
        "positive_clips": pos_clips, "hair_segments": gt_total,
        "evaluable_segments(face>=50%)": gt_evaluable,
        "recall_on_evaluable": round(gt_hit / gt_evaluable, 3) if gt_evaluable else None,
        "fired_outside_label_in_positive_clips": pos_fp,
        "negative_clips": neg_clips, "negative_face_visible_min": round(neg_face_s / 60, 2),
        "false_alarms_in_negative": neg_fp,
        "false_alarms_per_face_min": round(neg_fp / (neg_face_s / 60), 2) if neg_face_s else None,
    }
    print(json.dumps(report, ensure_ascii=False, indent=1))
    return report


def main() -> int:
    ap = argparse.ArgumentParser(description="Charades 로 머리 만지기 규칙 평가")
    sub = ap.add_subparsers(dest="cmd", required=True)
    f = sub.add_parser("fetch")
    f.add_argument("--ann", type=Path, required=True, help="Charades_v1_train.csv 가 있는 폴더")
    f.add_argument("--out", type=Path, required=True)
    f.add_argument("--per-split", type=int, default=60, help="split 마다 양성·음성 각각 N개")
    f.add_argument("--seed", type=int, default=0)
    x = sub.add_parser("extract")
    x.add_argument("--videos", type=Path, required=True)
    x.add_argument("--out", type=Path, required=True)
    x.add_argument("--fps", type=float, default=10.0)
    x.add_argument("--long-side", type=int, default=640)
    x.add_argument("--hand-every", type=int, default=2, help="손은 N 프레임마다(2 = 5fps)")
    v = sub.add_parser("evaluate")
    v.add_argument("--ann", type=Path, required=True)
    v.add_argument("--features", type=Path, required=True)
    v.add_argument("--fps", type=float, default=10.0)
    v.add_argument("--save", type=Path)
    args = ap.parse_args()
    if args.cmd == "fetch":
        fetch(args)
    elif args.cmd == "extract":
        extract(args)
    else:
        report = evaluate(args)
        if args.save:
            args.save.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
