"""AI-02: 후보 구간 프레임을 GPT·Gemini(SSAFY GMS 경유)에 보내 행동 여부를 따로 묻는다.

정답 시간표를 만드는 오프라인 검수 도구다. 서비스 경로(LLM은 텍스트만 받음)와 무관하다.
- 모델에는 구간 종류(candidate/negative 등)와 규칙 판정을 알려 주지 않는다(눈가림). 순서도 섞는다.
- 키는 환경 변수 GMS_KEY 에서만 읽고 출력하지 않는다.
- 결과는 candidates.json 옆 judgments.json 에 쓴다. 이미 있는 판정은 건너뛴다(재실행 가능).

사용 예:
    GMS_KEY=... vision/.venv/Scripts/python vision/experiments/scripts/ai02_judge.py <out>/p01_scripted
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import random
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

GMS = "https://gms.ssafy.io/gmsapi/"

PROMPT = """You are labeling webcam frames from a mock job interview for a research dataset.
The frames are evenly spaced samples from one short time segment of a single person.

Question: during this segment, is the person's hand ON or AT their face?
Count it (answer "yes") when a hand is resting on, touching, or held against the chin, cheek, jaw, mouth,
nose, eyes or forehead (e.g. chin resting on hand, covering the mouth, rubbing the face) in most frames.
Answer "no" when hands are away from the face, when a hand only passes by briefly, when hands are raised
for gesturing beside (not on) the face, or when a hand is close to the CAMERA and only overlaps the face
in the image without touching it.
Answer "unsure" if the frames do not let you decide.

Reply with JSON only:
{"label": "yes" | "no" | "unsure",
 "region": "chin_cheek" | "mouth" | "eyes_forehead" | "none",
 "camera_occlusion": true | false,
 "reason": "<one short sentence>"}"""

_HEADER = """You are labeling webcam frames from a mock job interview for a research dataset.
The frames are evenly spaced samples from one short time segment of a single person.

"""
_FOOTER = """
Answer "unsure" if the frames do not let you decide.

Reply with JSON only:
{"label": "yes" | "no" | "unsure", "reason": "<one short sentence>"}"""

# 행동별 질문 (docs/spec/evaluation-criteria.md C-3). candidates.json 의 behavior 로 고른다.
PROMPTS = {
    "hand_near_face": PROMPT,
    "head_turn": _HEADER + """Question: during most of this segment, is the person's head clearly turned to the left or right
(about 25 degrees or more) away from facing the camera? Small natural movements do not count.""" + _FOOTER,
    "head_down": _HEADER + """Question: during most of this segment, is the person's head clearly tilted DOWN by about
20 degrees or more compared with facing the camera straight, e.g. looking down at notes or the desk?""" + _FOOTER,
    "gaze_away": _HEADER + """Question: during most of this segment, are the person's EYES looking away from the camera
(to the side, up, or down) while the head stays roughly facing the camera? Looking at the camera counts as "no".""" + _FOOTER,
    "hair_touch": _HEADER + """Question: during this segment, does the person touch their hair or the top/side of their head with
a hand (e.g. running fingers through hair, scratching the head)? Touching the face below the hairline is "no".""" + _FOOTER,
    "glasses_touch": _HEADER + """Question: during this segment, does the person touch or adjust their glasses (bridge of the nose or
the frame next to the eyes) with a finger? A hand merely passing near the face is "no".""" + _FOOTER,
    # 4장 정지 프레임으로는 움직임 판정이 약하다. 프레임 사이 위치·방향 차이를 묻는다
    "head_shake": _HEADER + """Question: across these frames, does the person's head turn back and forth left and right repeatedly
(the head faces clearly different left/right directions in different frames)? A steady head is "no".""" + _FOOTER,
    "body_sway": _HEADER + """Question: across these frames, does the person's upper body/head shift sideways back and forth
(the face is at clearly different horizontal positions in different frames)? A steady position is "no".""" + _FOOTER,
    "smile": _HEADER + """Question: during most of this segment, is the person smiling (corners of the mouth clearly raised,
a visible smile)? A neutral or serious mouth is "no".""" + _FOOTER,
}


def post(url: str, body: dict, headers: dict, retries: int = 3) -> dict:
    data = json.dumps(body).encode()
    for attempt in range(retries):
        req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json", **headers})
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            msg = e.read()[:300].decode("utf-8", "replace")
            if e.code in (429, 500, 502, 503) and attempt < retries - 1:
                time.sleep(3 * (attempt + 1))
                continue
            raise RuntimeError(f"HTTP {e.code}: {msg}") from None  # URL(키 포함 가능)은 출력하지 않는다
        except urllib.error.URLError as e:
            if attempt < retries - 1:
                time.sleep(3)
                continue
            raise RuntimeError(f"연결 실패: {e.reason}") from None
    raise RuntimeError("재시도 초과")


def parse_answer(text: str) -> dict:
    text = text.strip()
    if text.startswith("```"):
        text = text.strip("`").split("\n", 1)[-1]
    start, end = text.find("{"), text.rfind("}")
    ans = json.loads(text[start:end + 1])
    if ans.get("label") not in ("yes", "no", "unsure"):
        raise ValueError(f"label 값이 이상함: {ans.get('label')}")
    return ans


def ask_gpt(model: str, key: str, images: list[bytes], prompt: str = PROMPT) -> dict:
    content = [{"type": "text", "text": prompt}] + [
        {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + base64.b64encode(b).decode()}}
        for b in images]
    body = {"model": model, "messages": [{"role": "user", "content": content}],
            "response_format": {"type": "json_object"}}
    r = post(GMS + "api.openai.com/v1/chat/completions", body, {"Authorization": "Bearer " + key})
    return parse_answer(r["choices"][0]["message"]["content"])


def ask_gemini(model: str, key: str, images: list[bytes], prompt: str = PROMPT) -> dict:
    parts = [{"text": prompt}] + [
        {"inline_data": {"mime_type": "image/jpeg", "data": base64.b64encode(b).decode()}} for b in images]
    body = {"contents": [{"parts": parts}], "generationConfig": {"responseMimeType": "application/json"}}
    url = GMS + f"generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={key}"
    r = post(url, body, {})
    return parse_answer("".join(p.get("text", "") for p in r["candidates"][0]["content"]["parts"]))


def main() -> int:
    ap = argparse.ArgumentParser(description="AI-02 후보 구간을 두 모델에 따로 판정받는다")
    ap.add_argument("segment_dir", type=Path, help="ai02_candidates.py 출력 폴더(candidates.json 있는 곳)")
    ap.add_argument("--gpt-model", default="gpt-4.1")
    ap.add_argument("--gemini-model", default="gemini-2.5-pro")
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args()
    key = os.environ.get("GMS_KEY", "").strip()
    if not key:
        sys.exit("환경 변수 GMS_KEY 가 없다")

    cand = json.loads((args.segment_dir / "candidates.json").read_text(encoding="utf-8"))
    out_path = args.segment_dir / "judgments.json"
    done = json.loads(out_path.read_text(encoding="utf-8")) if out_path.exists() else {}
    behavior = cand.get("behavior", "hand_near_face")
    if behavior not in PROMPTS:
        sys.exit(f"질문이 없는 행동: {behavior}")
    prompt = PROMPTS[behavior]
    judges = {f"gpt:{args.gpt_model}": lambda imgs: ask_gpt(args.gpt_model, key, imgs, prompt),
              f"gemini:{args.gemini_model}": lambda imgs: ask_gemini(args.gemini_model, key, imgs, prompt)}

    items = cand["items"][:]
    random.Random(args.seed).shuffle(items)
    for it in items:
        images = [(args.segment_dir / f).read_bytes() for f in it["frames"]]
        for name, ask in judges.items():
            if name in done.get(it["id"], {}):
                continue
            try:
                ans = ask(images)
            except (RuntimeError, ValueError, KeyError, json.JSONDecodeError) as e:
                ans = {"error": str(e)[:300]}
            done.setdefault(it["id"], {})[name] = ans
            out_path.write_text(json.dumps(done, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"{it['id']}  {name:24s} {ans.get('label', 'ERROR')}  {ans.get('reason', ans.get('error', ''))[:80]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
