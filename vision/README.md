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
| `app/main.py` | vision-api(FastAPI). `GET /health`, `WS /ws/video`: 입장권 확인 → 프레임마다 실시간 추론 + 음성 20초 조각 전사 → 녹화 종료 시 관찰 배치·전사를 api 로 전송 |
| `app/service/session.py` | 프레임 헤더·JPEG 검사, 행 모으기, ObservationBatch 나누기(10초·100개) |
| `app/service/analyzer.py` | MediaPipe 실시간 추론(얼굴 매 프레임, 손 5fps) |
| `app/service/audio.py` | 음성 헤더·PCM 검사, 빈틈 무음 채움·겹침 버림·5분 상한, 조각 STT, 전사 → SttTranscriptRequest. Whisper small int8 한 벌을 모든 스트림이 공유 |
| `app/service/ticket.py` | 스트림 입장권 HMAC 확인 **[제안, 승규 확인 필요]** |
| `app/service/api_client.py` | 관찰 배치·전사 전송(5xx 재시도, REVISION_CONFLICT 면 중단). 서비스 인증 Bearer |
| `app/stt/chunker.py` | AI-01 녹화 중 조각 STT: 겹쳐 자른 조각을 전사하고 겹침 가운데로 나눠 문장 중복을 없앤다. 전사 엔진은 함수로 받는다 |

테스트: `vision/.venv/Scripts/python -m unittest discover -s vision/tests` (vision 폴더에서 `-s tests`).

## vision-api 실행과 배포

```powershell
# 로컬 실행(vision 폴더). 모델이 없으면 먼저 experiments/scripts/download_models.py
$env:VISION_TICKET_SECRET="개발용-비밀값"; .venv\Scripts\python -m uvicorn app.main:app --port 8000
# 이미지(모델은 빌드 때 받고 sha256 확인)
docker build -t vision-api .
docker run -p 8000:8000 -e VISION_TICKET_SECRET=... -e API_BASE_URL=http://api:8080 -e INTERNAL_API_TOKEN=... vision-api
```

| 환경 변수 | 뜻 |
| --- | --- |
| `VISION_TICKET_SECRET` | api 와 같이 쓰는 입장권 서명 비밀값. 없으면 모든 연결을 거절하고 `/health` 가 503 |
| `API_BASE_URL` | 관찰 배치를 보낼 api 주소. 없으면 보내지 않고 경고 로그만 남긴다(개발용) |
| `INTERNAL_API_TOKEN` | api 내부 API 서비스 인증 토큰 [제안] |
| `VISION_MODEL_DIR` | 모델 폴더(이미지 안 기본 `/srv/vision/models`) |
| `STT_MODEL_DIR` | Whisper 모델 폴더. 있으면 그 안 파일만 쓴다(이미지 안 `/srv/vision/models/whisper`). 없으면 HF 캐시에서 찾고 없으면 받는다 |
| `STT_CPU_THREADS` | 전사 하나가 쓰는 스레드(기본 4) |
| `STT_WORKERS` | 동시에 돌 수 있는 전사 수(기본 2). 동시 사용자가 많으면 코어 수 ÷ 스레드로 맞춘다 |

메시지 형식은 `contracts/realtime/video-frame.schema.json`, 순서는 `app/main.py` 맨 위 설명을 본다. 음성을 보내지 않으면 전사도 보내지 않는다. 전사기가 실패하면 `STT_UNAVAILABLE` 을 알리고 영상 분석은 계속한다(일부만 있는 전사는 보내지 않는다).
