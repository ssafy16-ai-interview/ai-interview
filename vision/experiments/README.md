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

## AI-02 행동 후보·교차 검수

- 결과 정리는 `docs/research/ai-02-behavior.md`에 있다. 재현 명령도 거기에 있다.
- `behavior_rules.py`: C-1 판정 규칙(테스트 있음).
- `ai02_candidates.py`: `hand_near_face` 후보 구간과 구간별 프레임을 뽑는다.
- `ai02_features.py`: C-3·P1 행동(고개 돌림·숙임·젓기, 몸 흔들림, 시선, 머리·안경 만지기, 미소)의 프레임별 값, 본인 기준값, 행동별 후보 구간을 뽑는다. 출력은 `<out>/<영상>/<행동>/candidates.json`이라 `ai02_judge.py`에 그대로 넣는다.
- `ai02_judge.py`: GPT·Gemini로 판정한다. 키는 환경 변수 `GMS_KEY`에서 읽는다.
- `ai02_review.py`: 사람이 검수할 `review.csv`를 만든다.
- `disfa_eval.py`: 공개 데이터 DISFA(전문가 표정 라벨)로 미소·찌푸림 문턱값을 맞추고 다른 사람으로 평가한다. 프레임은 외부 API로 보내지 않는다.
- `mpii_gaze_eval.py`: 공개 데이터 MPIIFaceGaze(노트북 웹캠 시선 각도)로 시선 지표 → 각도 계수를 맞추고 평가한다.
- 프레임·판정·검수표는 전부 저장소 밖에 둔다. 얼굴이 나오는 프레임을 외부 API로 보내기 전에 촬영자 동의를 받는다.

각 실험에 적을 것: 목적, 입력 영상 조건(길이·해상도·fps, 영상 자체는 Git 제외), 하드웨어, 재현 명령, 결과 파일 위치.

## PERF-01 동시 부하 (운영 VM)

- `perf01_stt_load.py`: STT 만 N개 동시로 잰다(12-21).
- `perf02_stream_load.py`: 브라우저와 같은 `/ws/video` 메시지(640px JPEG 10fps + 16kHz PCM 1초)를 N명 동시로 보내
  「답변 끝 → `{type:done}`」 대기, 끊긴 연결, 호스트 CPU 를 잰다(12-23).
- `perf02_prep_wav.py`: FLEURS(float32 WAV)를 이어 붙여 16-bit 입력 음성을 만든다.
- `perf02_run_vm.sh`: VM 에서 운영과 같은 이미지로 일회용 컨테이너(`--network none`, 측정용 입장권 비밀값)를 띄워 위 도구를 돌린다.
  진행 중 라운드가 있으면 멈춘다. `APP_DIR` 로 PR 의 `vision/app` 을 덮어 배포 전 코드를 잴 수 있다. 사용법은 파일 머리말.
- `perf03_e2e_load.py`: 면접 전체 흐름(가입 → 세션 → 녹화 시작 → `/ws/video` → 종료 → 녹화본 업로드 → 상태 확인)을 화면과 같은 API 순서로 N명 동시로 돌려 「답변 끝 → 보고서 READY」를 잰다(12-23 3차).
- `perf03_run_vm.sh`: VM 에 운영 이미지로 따로 떨어진 전체 스택(project `loadtest`, 공개 포트·운영 DB·GCS 없음)을 띄워 위 도구를 단계별로 돌리고 지운다. 사용법·운영과 다른 점은 파일 머리말.
- 결과: `docs/research/perf-01-load.md`.
