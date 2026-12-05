# vision

Python · FastAPI · MediaPipe · OpenCV · FFmpeg. vision-api(실시간 프레임·음성 수신, STT 연결)와 vision-worker(추론·미디어 확정)를 같은 코드에서 별도 컨테이너로 실행한다. **담당: 진영.** 구조: `docs/STRUCTURE.md` 5절.

- 출력은 노션 10의 `ObservationBatch` 형식(`contracts/`). MySQL에 직접 쓰지 않는다.
- 관측 못 한 구간은 0이나 "행동 없음"으로 내보내지 않는다(POL-20). 손-얼굴 근접과 접촉 확정을 구분한다(POL-21).
- 모델 파일(`models/`), 개인 영상, 출력 영상은 Git에 넣지 않는다.
- 측정·시험 코드는 `experiments/`에서 검증한 뒤 `app/`으로 옮긴다.

## app/ (서비스 코드)

| 위치 | 내용 |
| --- | --- |
| `app/detectors/rules.py` | AI-02 행동 판정 규칙 `nonverbal-v1` (숫자는 [임시]). 실험 쪽 `experiments/scripts/behavior_rules.py`는 이 모듈의 별칭이다 |
| `app/detectors/frame.py` | 프레임 하나의 랜드마크 → 판정용 값 한 줄 |
| `app/pipelines/nonverbal.py` | 프레임 값 목록 → 본인 기준값·행동 구간·요약. `observe()`가 events·quality 를 만든다 |
| `app/schemas/observation.py` | 행동 구간 → ObservationBatch `events`·`quality` (contracts PR #4 초안 형식) |
| `app/stt/chunker.py` | AI-01 녹화 중 조각 STT: 겹쳐 자른 조각을 전사하고 겹침 가운데로 나눠 문장 중복을 없앤다. 전사 엔진은 함수로 받는다 |

테스트: `vision/.venv/Scripts/python -m unittest discover -s vision/tests` (vision 폴더에서 `-s tests`).

