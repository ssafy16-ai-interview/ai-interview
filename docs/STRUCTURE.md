# 면뽀 폴더 구조와 실행 서비스

2026-12-23 구현 코드 896c62e와 운영 조회를 기준으로 정리했고, 문서 이력은 c6c5c2b(#106)까지 반영했다. 구현·검증 상태는 [REQUIREMENTS](REQUIREMENTS.md), 운영 확인 시점과 설정 파일은 [배포 문서](deploy-gce.md#현재-운영-확인-2026-12-23)를 따른다.

12-23 제출물 배치 보완: [제출물 목록](제출물/README.md)의 `발표자료/`에 발표 PPTX 16슬라이드, `발표증빙자료/`에 PDF 6종, `DB스키마/`에 SQL·DB 설명 3종, `최종보고서/`에 전체 보고서를 둔다. 최상단 README는 화면 위주의 소개이며 쓰는 이미지는 `docs/assets/readme/`에 있다. SQL의 LF와 PDF 바이너리는 해당 폴더의 `.gitattributes`로 유지한다.

## 1. 구성 원칙

- 한 저장소에서 Vue, Spring API, AI Worker, Vision, 서비스 간 계약, 배포 설정을 관리한다.
- API·Worker·Vision·gateway는 각각 빌드할 수 있다. 현재 운영은 서울 리전 VM 한 대의 Compose 컨테이너 7개다.
- 사용자 요청과 소유권 검사는 API가 처리한다. Vision은 내부 API로 전사·관측을 전달하고, Worker는 DB 작업·보고서·자료를 읽고 RabbitMQ로 평가 결과를 보낸다.

## 2. 최상위 구조

```text
ai-interview/
├── README.md
├── AGENTS.md
├── TEAM.md
├── .env.example
├── frontend/                  # Vue SPA
├── backend/                   # Gradle Wrapper, API·Worker·공용 모듈
├── vision/                    # FastAPI·MediaPipe·STT
├── contracts/                 # 내부 API·이벤트·실시간 규격
├── infra/                     # Compose·Dockerfile·Caddy
├── scripts/                   # 세션 시작·환경·업로드 전 검사
├── .github/workflows/env01.yml # backend·frontend·vision CI
├── docs/                      # 설계 변경·진행·연구·제출 문서
│   └── 제출물/
│       ├── 발표자료/            # 사용자 제공 발표 PPTX, 16슬라이드
│       ├── 발표증빙자료/        # PDF 6종, 총 52쪽
│       ├── DB스키마/            # Schema.sql·SeedData.sql·DB_README.md
│       └── 최종보고서/          # 최종 보고서 전문
└── tests/README.md            # 서비스 경계 테스트의 배치 안내
```

## 3. 프론트엔드

```text
frontend/
├── package.json
├── vite.config.js
├── src/
│   ├── main.ts                # Vue·Pinia·Router 진입
│   ├── App.vue                # 공통 헤더·메뉴·본문
│   ├── router.ts              # 화면·접근 제어·제목
│   ├── styles.css
│   ├── notices.ts             # 정적 공지 목록
│   ├── views/                 # 로그인·홈·준비·촬영·보고서·기록·계정
│   ├── components/            # 공통 UI·서버 기록·보고서·코치
│   ├── features/              # 인증·면접·보고서·샘플 기능
│   └── assets/                # 서체 등 정적 자산
└── test/                      # Node 테스트
```

- Node 24.12 이상인 24.x를 사용한다. Windows에서는 npm.cmd로 실행한다.
- 일반 계정은 이메일·OAuth API, JWT/refresh, 서버 세션·영상·보고서에 연결된다. 개발 서버의 실험용 계정은 브라우저 미리보기다.
- 공고·자기소개서는 브라우저 추출 또는 동의 후 서버 AI 읽기·질문 생성으로 처리한다. AI 호출 실패 시 브라우저 OCR·규칙 추출을 사용한다.
- 주요 경로는 /, /signup, /home, /practice/preparation, /practice/setup, /practice/room, /history, /account다. /sample·/privacy·/notices는 공개 경로다.
- 원본 녹화는 GCS 업로드 경로, 분석용 JPEG·PCM은 /ws/video 경로로 전달한다. 장치 점검·얼굴 안내·음량 감지 일부는 브라우저에서 실행한다.
- 실제 보고서·코치의 처리 상태는 폴링으로 표시한다. 경로별 화면·API 대응은 [유스케이스](deliverables/usecase.md)에 있다.

## 4. 백엔드

```text
backend/
├── gradlew
├── gradlew.bat
├── build.gradle
├── settings.gradle
├── common/src/main/java/com/interviewcoach/common/
├── api/
│   └── src/
│       ├── main/java/com/interviewcoach/api/
│       │   ├── auth/          # 이메일·OAuth·JWT·동의
│       │   ├── session/       # 생성·질문·기록·완료·삭제
│       │   ├── media/         # 업로드·GCS·재생·보관 정리
│       │   ├── vision/        # 입장권·내부 전사·관측·비언어 보고서
│       │   ├── analysis/      # outbox·RabbitMQ·결과 저장
│       │   ├── report/        # 본인 보고서·전사·상태
│       │   ├── chat/          # 대화·질문·인용 API
│       │   └── preparation/   # 공고 AI 요청·동의·한도
│       ├── main/resources/db/migration/ # Flyway V1~V10
│       └── test/
└── ai-worker/
    └── src/
        ├── main/java/com/interviewcoach/worker/
        │   ├── messaging/    # 평가 작업 수신·결과 발행
        │   ├── feedback/     # 언어 평가·근거 검사·후보 생성
        │   ├── preparation/  # 공고 읽기·질문 생성·검토
        │   ├── rag/          # 청크·색인·검색·근거
        │   ├── chat/         # 보고서 코치·Qdrant 동기화
        │   └── compare/      # 이전 답변 지표 비교
        ├── main/resources/   # 설정·프롬프트·팀 가이드
        └── test/
```

- Java 21, Spring Boot 4.1.3, MyBatis, Spring AI 2.0.2를 빌드 설정에서 사용한다.
- API의 Controller·Service·Mapper와 일부 기능의 JdbcTemplate이 MySQL에 접근한다. Worker도 작업·보고서·비교·코치 데이터를 DB에서 읽고 쓴다.
- Flyway V1~V10의 결과는 40테이블·400컬럼·외래 키 70개다. DDL과 적용 순서는 [ERD](deliverables/erd.md)에 있다.
- 이메일 가입·조회·수정·탈퇴, JWT/refresh 회전·로그아웃, 소유권·CSRF·Origin 검사를 구현했다. Google·카카오 공개 진입을 제공하며 네이버 공개 버튼은 숨겨져 있다. V9 소셜 식별자와 서버 OAuth 경로는 존재한다.
- 소셜 계정 추가 연결·해제와 비밀번호 재설정 메일은 후속이다. 현재 API 목록은 [유스케이스 표](deliverables/usecase.md)를 확인한다.

## 5. Vision

```text
vision/
├── Dockerfile
├── requirements.txt
├── requirements-dev.txt
├── app/
│   ├── main.py               # FastAPI·WebSocket·실시간/MP4 연결
│   ├── detectors/            # MediaPipe·행동 규칙
│   ├── pipelines/            # 비언어 관측 조립
│   ├── schemas/              # 관측·품질 형식
│   ├── service/              # 입장권·프레임·음성·MP4·내부 API
│   └── stt/                  # 조각 전사·선택 Gemini 보정
├── tests/
└── experiments/              # 측정·라벨링·회귀 검증
```

- 현재 운영은 vision 컨테이너 한 개에서 실시간·저장 MP4 분석을 처리한다. 실시간 촬영은 `MAX_LIVE_STREAMS`(기본 3 [임시])개까지 동시에 받고 넘으면 SERVER_BUSY로 거절한다. 저장 MP4 분석은 한 번에 1개다.
- 비언어 규칙은 nonverbal-v2다. 실제 시선·행동 정확도는 연구 기록의 검증 범위를 따른다.
- 외부 전사 동의와 STT_GEMINI_FIX가 충족된 답변은 종료 뒤 GMS Gemini로 음성을 보내 전사 글자를 보정한다. 시각·구간 수는 whisper 값을 유지한다. 오류는 whisper 결과로 돌아간다.
- Python은 사용자 서비스 데이터의 소유권을 독자적으로 처리하지 않고 API가 서명한 입장권과 내부 경로를 사용한다.

## 6. 공통 규격·배포·문서

| 위치 | 내용 |
| --- | --- |
| contracts/openapi/ | 서비스 간 내부 API |
| contracts/events/·realtime/ | 분석 작업·결과, 프레임·음성 규격 |
| infra/compose/compose.local.yml | 로컬 MySQL·RabbitMQ·Qdrant와 서비스 정의 |
| infra/compose/compose.gce.yml | 운영 덮어쓰기·자원 제한·AI 서비스 설정 |
| infra/gce/spring.Dockerfile | API·Worker 이미지 |
| infra/gce/gateway.Dockerfile·Caddyfile | Vue 빌드·HTTPS·API/WebSocket 프록시 |
| docs/WORKLOG.md·HANDOFF.md·REQUIREMENTS.md | 작업 기록·인수·상태 |
| docs/DECISIONS.md·spec/CHANGES.md | 결정·설계 변경 |
| docs/deliverables/ | WBS·간트·유스케이스·ERD·클래스·알고리즘·검증·제출 목록 |
| docs/research/ | 조건·날짜·출처를 붙인 측정 기록 |

운영 전용 Compose 덮어쓰기와 .env는 저장소 밖 관리 대상이다. 환경 변수 이름은 .env.example과 각 서비스 설정을 따른다.

## 7. 현재 Compute Engine 배치

서울 asia-northeast3-a의 intemyu-web 한 대에서 gateway·api·vision·ai-worker·mysql·rabbitmq·qdrant를 실행한다. 원본 영상은 GCS에 저장한다. 공개 HTTPS는 Caddy가 처리하고 /internal 경로는 외부 프록시 대상에서 제외한다. [운영 조회와 실제 Compose 파일 조합](deploy-gce.md#현재-운영-확인-2026-12-23)

Vision·DB·앱 VM 분리는 부하 측정 후 검토할 확장안이다. 같은 VM의 컨테이너는 호스트 장애·자원 부족의 영향을 공유한다. 운영 20명 동시 전체 부하와 5분 전체 경로는 미검증이다.

## 8. 로컬 실행과 검증

- PowerShell·JDK 21·Node 24.x·Docker Desktop Linux 컨테이너를 사용한다. [README](../README.md#로컬에서-실행하기)
- 로컬 Compose는 MySQL·RabbitMQ·Qdrant를 실행한다. API·Vite는 별도 PowerShell에서 실행하고 backend의 Gradle Wrapper·npm.cmd를 사용한다.
- API가 Flyway V1~V10을 적용한다. 기본 API health는 http://127.0.0.1:8080/actuator/health, 프론트는 http://127.0.0.1:5173/다.
- mock-interview와 VITE_MOCK_INTERVIEW=true는 합성 전사·피드백을 사용한다. 이메일 계정의 DB 저장과 개발 미리보기를 구분한다. [로컬 Mock 절차](research/mock-interview.md)
- 코드 검사와 실제 실행 증거, 외부 서비스·실제 장비에서 미검증인 범위를 REQUIREMENTS에 함께 남긴다.

## 9. 설계·제출 참고

- [설계 원본 목록](spec/README.md), [설계 변경](spec/CHANGES.md)
- [WBS](deliverables/wbs.md), [간트차트](deliverables/gantt.md), [최종 산출물](deliverables/README.md)
- [운영 배포와 확인 기록](deploy-gce.md)
