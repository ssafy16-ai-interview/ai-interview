# vision/experiments

AI-01·AI-02 측정과 시험 코드. 결과 정리는 `docs/research/`(예: `ai-01-timing.md`)에 남긴다.

## AI-01 시간 측정 (Windows Git Bash, 저장소 루트에서)

```bash
python -m venv vision/.venv
vision/.venv/Scripts/python -m pip install -r vision/experiments/requirements-ai01.txt   # mediapipe==1.2.3
vision/.venv/Scripts/python vision/experiments/scripts/download_models.py               # vision/models/ (Git 제외)
PYTHONIOENCODING=utf-8 vision/.venv/Scripts/python vision/experiments/scripts/ai01_timing.py <영상 경로> --fps 10
vision/.venv/Scripts/python -m unittest discover -s vision/experiments/tests             # 집계 함수 테스트
```

손 추론 조건 옵션은 다음과 같다. 매 실행 결과 JSON의 `timeline`에 프레임별 검출 여부가 남는다.
- `--hand-every N`: 손을 N 프레임마다 추론한다.
- `--hand-roi face`: 얼굴 주변만 잘라서 추론한다.
- `--tag 이름`: 결과 파일 이름에 붙일 표시다.

결과 JSON은 `vision/experiments/results/`(Git 제외)에 생긴다. 정리한 값만 `docs/research/ai-01-timing.md`에 옮긴다.

각 실험에 적을 것: 목적, 입력 영상 조건(길이·해상도·fps, 영상 자체는 Git 제외), 하드웨어, 재현 명령, 결과 파일 위치.
