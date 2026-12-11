# AI 면접 도우미 프로젝트 폴더 구조

> Vue 3 · TypeScript · Java 21 · Spring Boot · MyBatis · Spring AI · MySQL · Qdrant · RabbitMQ · Python FastAPI
>
> 초기 구현을 위한 권장 구조다. 실제 구현·배포 완료를 의미하지 않는다.

## 1. 구성 원칙

- 하나의 Git 저장소에서 프론트, 백엔드, 영상 분석, 배포 설정을 관리한다.
- 실행 서비스는 독립적으로 빌드·배포한다. 폴더 구분과 Compute Engine VM 배치는 별개다.
- 기능별 코드를 모으고 실제 재사용이 필요한 코드만 공통으로 분리한다.
- 기존 Git 설정과 작업을 보존한다. 필요한 폴더를 구현 순서에 따라 추가한다.

## 2. 최상위 구조

```text
ai-interview/
├── README.md                         # 프로젝트 소개·실행 방법
├── AGENTS.md                         # 개발 에이전트 작업 규칙 (모든 AI 도구 공통)
├── CLAUDE.md                         # Claude Code용, AGENTS.md를 불러옴
├── TEAM.md                           # 팀 안내·역할·일하는 방식
├── .gitignore
├── .gitattributes                    # 줄바꿈·WORKLOG 병합 방식
├── .env.example                      # 비밀값 없는 환경 변수 예시
├── .claude/                          # Claude Code 설정·절차(handoff, review)
├── .github/
│   ├── pull_request_template.md
│   └── workflows/                    # CI: 폴더별 경로 필터 (ENV-01)
├── scripts/                          # session_start.sh, check.sh, env_check.sh
├── frontend/                         # Vue 웹 애플리케이션
├── backend/                          # Spring API + Spring AI Worker
├── vision/                           # Python 영상 분석
├── contracts/                        # 서비스 간 통신 규격
├── infra/                            # Docker·Nginx·배포 설정
├── docs/                             # 구현 문서
└── tests/                            # 서비스 간 통합·E2E 테스트
```

## 3. 프론트엔드: frontend

```text
frontend/
├── package.json
├── vite.config.js                   # 로컬 /api HTTP 및 /ws/video WebSocket 프록시
├── tsconfig.json
├── .env.example
├── public/
└── src/
    ├── main.ts
    ├── App.vue
    ├── router/
    │   ├── index.ts                  # URL과 화면 연결
    │   └── guards.ts                 # 로그인·접근 조건
    ├── layouts/
    │   ├── PublicLayout.vue          # 로그인 전 레이아웃
    │   └── AppLayout.vue             # 로그인 후 공통 레이아웃
    ├── views/
    │   ├── LandingView.vue           # S01 비로그인 메인·로그인
    │   ├── SignupView.vue            # S02 회원가입
    │   ├── DashboardView.vue         # S03 로그인 후 메인
    │   ├── InterviewSetupView.vue    # S04 면접 연습 설정
    │   ├── InterviewRoomView.vue     # S05 면접 진행
    │   ├── RoundReportView.vue       # S06 질문별 분석 결과
    │   ├── SessionCompleteView.vue   # S07 면접 세션 종료
    │   ├── MyPageView.vue            # S08 마이페이지
    │   ├── SessionListView.vue       # S09 내 면접 연습 리스트
    │   └── SessionReportView.vue     # S10 면접 세션 분석
    ├── features/
    │   ├── auth/                     # 일반 로그인·OAuth·토큰 갱신
    │   ├── interview/                # 질문 선택·면접·꼬리질문
    │   ├── recording/                # 카메라·마이크·녹화·업로드
    │   ├── report/                   # 보고서·증빙 영상·개선 비교
    │   ├── chatbot/                  # AI 챗봇·RAG 출처
    │   └── account/                  # 회원 정보·소셜 계정 연결
    ├── components/
    │   ├── ui/                       # 버튼·입력·카드·탭
    │   ├── layout/                   # 헤더·사이드바
    │   └── modal/                    # BaseModal·공통 모달 표시 관리
    ├── lib/
    │   ├── http.ts                   # 공통 HTTP 요청·인증 갱신
    │   └── sse.ts                    # 분석·채팅 이벤트 수신
    ├── assets/
    └── styles/                       # 색상·폰트·간격 등 디자인 토큰
```

### 기능 폴더 예시

```text
features/auth/
├── api.ts                            # 로그인·로그아웃·갱신 요청
├── store.ts                          # Pinia 인증 상태
├── types.ts                          # 요청·응답 타입
├── components/
│   ├── LoginForm.vue
│   └── SocialLoginButtons.vue
└── modals/
    ├── SocialSignupModal.vue
    └── AccountConflictModal.vue
```

- `views`는 화면 조합, `features`는 기능별 API·상태·컴포넌트를 담당한다.
- 피그마에서는 모달을 모아 보여주지만 코드에서는 담당 기능 폴더에 배치한다.
- 모달 외형·포커스·키보드 접근은 공통 `BaseModal`에서 처리한다.
- OAuth 완료 처리는 보조 라우트로 두며 주요 디자인 화면 10개와 구분한다.
- 챗봇은 분석 결과 화면의 패널, RAG 출처는 모달로 제공한다.
- 과거 기록 조회에서는 종료된 면접의 꼬리질문 시작 기능을 제공하지 않는다.
- Access Token은 메모리, Refresh Token은 서버가 발급한 HttpOnly 쿠키로 관리한다.
- 프론트 환경 변수에는 AI API 키·OAuth 비밀키·DB 비밀번호를 넣지 않는다.

## 4. 백엔드: backend

`api`, `ai-worker`는 독립 실행 애플리케이션이다. `common`은 공유 라이브러리다.

```text
backend/
├── settings.gradle
├── build.gradle
├── gradlew
├── gradlew.bat
├── gradle/
├── common/
│   └── src/main/java/com/interviewcoach/common/
│       ├── messaging/                # 공유 메시지 DTO·이벤트 규격
│       ├── speech/                   # API와 AI Worker가 공유하는 말하기 지표 계산
│       └── types/                    # 필요한 공통 타입
├── api/
│   ├── build.gradle
│   ├── Dockerfile
│   └── src/
│       ├── main/
│       │   ├── java/com/interviewcoach/api/
│       │   │   ├── ApiApplication.java
│       │   │   ├── auth/
│       │   │   ├── user/
│       │   │   ├── question/
│       │   │   ├── interview/
│       │   │   ├── media/
│       │   │   ├── analysis/         # RabbitMQ 언어 평가 작업 발행·결과 수신
│       │   │   ├── report/
│       │   │   ├── comparison/
│       │   │   ├── chat/
│       │   │   ├── knowledge/
│       │   │   └── infrastructure/
│       │   │       ├── security/
│       │   │       ├── messaging/
│       │   │       ├── storage/
│       │   │       └── web/
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── application-local.yml
│       │       ├── application-prod.yml
│       │       ├── mapper/           # 기능별 MyBatis XML
│       │       └── db/migration/     # Flyway SQL 단일 관리 위치
│       └── test/
└── ai-worker/
    ├── build.gradle
    ├── Dockerfile
    └── src/
        ├── main/
        │   ├── java/com/interviewcoach/worker/
        │   │   ├── AiWorkerApplication.java
        │   │   ├── consumer/         # RabbitMQ 작업 수신
        │   │   ├── language/         # 답변 내용 분석
        │   │   ├── followup/         # 꼬리질문 생성·선정
        │   │   ├── chatbot/          # 챗봇 답변 생성
        │   │   ├── rag/              # 검색·문맥 구성·출처 검증
        │   │   ├── indexing/         # 문서 분할·임베딩·색인
        │   │   ├── provider/         # 외부 AI 제공자 연동
        │   │   ├── validation/       # LLM 출력 검증: 스키마·근거 span ID·시간·인용 대조
        │   │   └── messaging/        # 결과 이벤트 발행
        │   └── resources/
        │       ├── application.yml
        │       ├── prompts/          # 버전 관리하는 AI 프롬프트 (예: language/experience-v1.st)
        │       └── rubrics/          # 평가 기준표 (예: experience-v1.yaml, docs/spec/evaluation-criteria.md)
        └── test/
            └── resources/eval/       # 합성 답변 샘플·사람 채점 정답 (실제 개인 답변 금지)
```

`com.interviewcoach`는 예시 기본 패키지명이다.

### 기능 내부 예시

```text
interview/
├── controller/
│   └── InterviewController.java
├── service/
│   └── InterviewService.java
├── domain/
│   ├── InterviewSession.java
│   └── InterviewRound.java
├── mapper/
│   └── InterviewMapper.java
└── dto/
    ├── request/
    └── response/
```

Mapper XML은 `api/src/main/resources/mapper/interview/`에 둔다.

| 영역 | 책임 |
| --- | --- |
| controller | HTTP 요청 검증·응답 변환 |
| service | 업무 규칙·트랜잭션·상태 전이 |
| domain | 업무 객체·상태·도메인 규칙 |
| mapper | MyBatis DB 접근 인터페이스 |
| dto | 외부 요청·응답 데이터 |
| infrastructure | 보안·메시징·저장소 등 기술 연동 |

### 실행 모듈 책임

| 모듈 | 책임 | 의존 관계 |
| --- | --- | --- |
| api | 인증·소유권·업무 처리·MySQL 저장·최종 상태 관리 | common 참조 |
| ai-worker | Spring AI·RAG·언어 분석·꼬리질문·챗봇 | common 참조 |
| common | 공유 메시지 DTO와 최소 공통 타입 | 실행 모듈 참조 금지 |

- api와 ai-worker는 서로의 실행 모듈을 직접 의존하지 않는다.
- ai-worker는 결과 이벤트를 반환하고 api가 검증 후 업무 DB에 반영한다.
- 재시도·DLQ·중복 메시지 방지·결과 버전 검증을 적용한다.
- common에 업무 서비스·Mapper·전체 도메인을 몰아넣지 않는다.
- Flyway SQL은 한 위치에서 관리하고 배포 시 실행 주체를 명확히 한다.
- 적용된 마이그레이션은 수정하지 않고 후속 버전을 추가한다.
- Spring Boot·Spring AI·MyBatis 의존성은 실제 빌드·실행 검증 후 버전을 고정한다.

### 인증 확장

- 일반 이메일 회원가입·로그인과 Google·네이버·카카오 로그인을 지원한다.
- 사용자 본체, 일반 로그인 자격 증명, 소셜 연결 정보를 구분한다.
- 기존 노션 SQL의 Google 전용 제약은 후속 마이그레이션으로 확장한다.
- V6는 Google 기존 행을 보존하고 `EMAIL` 사용자와 `auth_email_credentials` 테이블을 추가한다. Spring Security PBKDF2로 비밀번호를 해시하고 기존 V5 토큰 테이블을 사용한다.
- V9는 기존 Google 식별자를 `auth_social_identities`로 옮겨 같은 사용자 ID를 사용한다. 새 소셜 사용자는 `users`와 소셜 연결 행을 함께 만들며 이메일로 기존 사용자와 병합하지 않는다.
- OAuth 클라이언트 설정은 API에 전달한다. 운영 도메인과 제공사별 콜백은 [소셜 로그인 설정](research/auth-01-social.md)을 따른다.
- Vue 개발 서버는 `/api`를 `AUTH_API_PROXY_TARGET`(기본 `127.0.0.1:8080`)으로 프록시한다. JWT 발급에는 `JWT_SIGNING_KEY`가 필요하고, `AUTH_COOKIE_SECURE`는 로컬 HTTP 테스트에서만 `false`로 둔다.
- 이메일이 같다는 이유로 계정을 자동 병합하지 않는다.
- 마지막 로그인 수단은 연결 해제할 수 없다.
- Refresh Token 해시 저장·회전·재사용 탐지·family 폐기 정책을 구현한다.
- 쿠키 기반 인증 엔드포인트는 CSRF·Origin 검증을 적용한다.

## 5. 영상 분석: vision

```text
vision/
├── pyproject.toml
├── Dockerfile
├── .env.example
├── app/
│   ├── api/
│   │   ├── main.py                  # FastAPI 실행
│   │   └── routes/                  # 상태 확인·실시간 입력
│   ├── worker/
│   │   ├── main.py                  # RabbitMQ 작업 소비
│   │   └── handlers/                # 작업 종류별 처리
│   ├── pipelines/                   # 분석 단계 연결
│   ├── calibration/                 # 촬영 초반 본인 기준값(고개 각도 등) 측정
│   ├── detectors/                   # 손·얼굴·자세 등 후보 검출
│   ├── quality/                     # 유효 관측 구간·유효 FPS·가림 (ObservationBatch.quality)
│   ├── verification/                # 접촉 등 후보 행동 추가 검증
│   ├── media/                       # 디코딩·음성 추출·증빙 생성
│   ├── providers/                   # 외부 영상 AI·STT 연동 (실시간 STT 어댑터 포함)
│   ├── schemas/                     # 입출력 데이터 형식
│   ├── messaging/                   # 작업 수신·결과 발행
│   ├── storage/                     # 객체 저장소 접근
│   └── config.py
├── models/                          # MediaPipe 모델 파일(.task). Git 제외, 내려받기 스크립트로 준비
├── tests/
└── experiments/
    ├── scripts/                     # 분석·소요 시간·토큰·비용 실험
    └── README.md                    # 실험 조건·재현 방법
```

- vision-api와 vision-worker는 코드를 공유하되 별도 컨테이너로 실행한다.
- Python 서비스는 업무 MySQL을 직접 수정하지 않는다.
- 원본 영상과 분석 이벤트는 공통 미디어 시간축으로 연결한다.
- 손·얼굴의 화면상 근접 후보와 접촉 검증 결과를 구분한다.
- 처리 실패·관찰 불가를 행동 미발생이나 개선 완료로 저장하지 않는다.
- API와 Worker 간 메모리 공유를 가정하지 않고 메시지·저장소로 데이터를 전달한다.
- 실험 코드는 experiments에서 검증한 뒤 detectors·verification·providers로 옮긴다.
- 개인 영상·출력 영상·비밀키·대용량 모델 가중치는 Git에서 제외한다.

## 6. 공통 규격·배포·문서

```text
contracts/
├── openapi/
│   ├── public.yaml                   # /api/v1 공개 API (노션 10)
│   └── internal.yaml                 # /internal/** vision → api (ObservationBatch 등)
├── events/                           # RabbitMQ 메시지 JSON Schema
│   ├── analysis-job.schema.json      # interview.jobs: AnalysisJob
│   └── analysis-result.schema.json   # interview.results: 단계별 결과
└── realtime/
    └── video-frame.schema.json       # WebSocket 프레임 header (노션 10)

infra/
├── compose/
│   ├── compose.local.yml             # 로컬 개발
│   └── compose.gce.yml               # Compute Engine 단일 VM 설정
└── gce/
    ├── spring.Dockerfile             # Spring API·AI Worker 이미지
    ├── gateway.Dockerfile            # Vue 빌드·Caddy 이미지
    └── Caddyfile                     # Vue 정적 파일, /api 및 TLS

docs/
├── STRUCTURE.md                     # 이 문서 (승규 담당)
├── PREDEV.md                        # 개발 착수 전 점검표
├── REQUIREMENTS.md                  # 작업 22개 진행 상태
├── DECISIONS.md                     # 설계에 없는 결정·오류 기록
├── HANDOFF.md                       # 현재 상태·다음 할 일
├── WORKLOG.md                       # 커밋 기록
├── deploy-gce.md                     # Compute Engine 배포 방법
├── spec/
│   ├── README.md                    # 노션·피그마 출처와 읽는 순서
│   ├── CHANGES.md                   # 노션 설계와 달라진 점 (불일치 해결)
│   └── evaluation-criteria.md       # 평가 기준 (AI-02·AI-03)
└── research/                        # 버전 확인·성능 측정 근거 (ai-01-timing.md 등)

tests/
├── e2e/                             # 브라우저 사용자 흐름
└── integration/                     # 서비스 간 연동
```

- Java·Python 메시지 구현이 contracts의 규격을 따르는지 검증한다.
- 메시지에는 규격 버전·이벤트 ID·작업 ID·관련 라운드 ID·분석 버전 등을 정의한다.
- 영상 바이너리 대신 객체 저장소 키와 필요한 메타데이터를 전달한다.
- OpenAPI와 실제 구현의 일치 여부를 관리한다.
- 서비스 내부 테스트는 각 서비스에, 서비스 경계를 넘는 테스트는 루트 tests에 둔다.
- 아키텍처·화면–API–DB 추적표는 노션 08·11을 원본으로 두고 저장소에 복사하지 않는다(`docs/spec/README.md`). 성능 측정은 `docs/research/`에 둔다.
- 비밀키 없는 환경 변수 예시와 Windows PowerShell 실행 방법을 문서화한다.

## 7. Compute Engine 배치

초기 배포는 서울 리전 VM 한 대에서 Caddy, Spring API, MySQL, RabbitMQ, Qdrant를 실행한다. Vue는 gateway가 정적 파일로 제공한다. ai-worker는 Compose의 `ai` 프로필로 실행할 수 있다. `GCE_SITE_ADDRESS`로 Caddy 주소를 설정하고, `GCE_BIND_ADDRESS`, `GCE_HTTP_PORT`, `GCE_HTTPS_PORT`로 호스트 리스너를 지정한다. [배포 절차](deploy-gce.md)

동시 처리 부하를 측정한 뒤 다음 배치로 분리한다.

| 배포 위치 | 실행 컨테이너 | 관련 코드 |
| --- | --- | --- |
| APP VM | gateway(Vue 포함), api, ai-worker, rabbitmq | frontend, backend, infra |
| VISION VM | vision-api, vision-worker | vision, infra |
| DATA VM | mysql, qdrant | infra |
| 외부 서비스 | LLM·임베딩·STT API, 영상 객체 저장용 Google Cloud Storage | 각 서비스 연동 코드 |

- ai-worker는 외부 모델을 호출하는 애플리케이션이며 자체 LLM 호스팅 서버를 의미하지 않는다.
- 같은 VM의 컨테이너는 개별 배포·재시작할 수 있고 호스트 장애와 자원 부족의 영향은 공유한다.
- VM을 분리하면 VPC 내부 주소·DNS·방화벽으로 서비스 통신을 구성한다.
- MySQL·Qdrant·RabbitMQ의 외부 공개를 제한하고 데이터 볼륨·백업을 관리한다.

## 8. 초기 구현 순서와 검증

ENV-01 실행 뼈대는 루트 README의 로컬 명령을 따른다. `infra/compose/compose.local.yml`은 MySQL·RabbitMQ·Qdrant 포트를 루프백에 바인딩한다. MySQL 호스트 포트는 `MYSQL_PORT`(기본 13306)로 지정하고 `MYSQL_URL`도 같은 포트로 맞춘다. API가 Flyway V1~V5를 적용하며 공개 health 경로는 `/actuator/health`다. 초기 Vue 진입점에는 홈 라우트가 있고 Worker는 독립 프로세스로 실행한다. `.github/workflows/env01.yml`이 두 빌드를 점검한다.

1. 저장소·AGENTS.md·노션·최신 피그마 확인
2. 프로젝트 실행 뼈대와 로컬 인프라 구성
3. MySQL 마이그레이션과 인증 확장
4. 공통 UI·10개 화면 라우팅
5. 회원가입 → 로그인 → 메인 → 마이페이지 연결
6. 질문 설정·세션·장치 확인·녹화·업로드
7. 비동기 분석·진행 상태·증빙 보고서
8. 꼬리질문·세션 종료·기록 조회
9. 이전 피드백 개선 여부 비교
10. Spring AI 기반 RAG 챗봇
11. 통합 검증·성능 측정·배포

중점 검증 항목:

- 신규 DB 마이그레이션·업그레이드
- 인증 실패·토큰 갱신·로그아웃·소유권
- 소셜 연결 충돌·마지막 로그인 수단 보호
- 꼬리질문 최대 2회·동시 요청·중복 메시지
- 업로드·분석 상태 전이·실패·재시도
- 증빙 영상 시점과 주요 사용자 흐름
- 프론트·백엔드 빌드 및 실제 분석 소요 시간

꼬리질문 미리보기는 횟수를 차감하지 않는다. FOLLOWUP 라운드 생성 시 차감하고 취소해도 복원하지 않는다. 완료 답변 수와 사용 횟수를 구분한다.

사용자가 목표를 직접 설정하는 기능은 만들지 않는다. 이전 피드백과 이번 분석을 비교하여 개선 내용을 제공한다.

공용 RAG 인덱스에는 개인 영상·전사문·보고서·채팅을 넣지 않는다. 개인 보고서는 소유권 확인 후 필요한 범위만 챗봇 문맥에 전달한다.

5분 답변 종료 후 보고서 준비 2분은 성능 목표다. 업로드 잔여 시간·큐 대기·영상 처리·모델 호출·저장 시간을 나누어 실측한다. mock과 실제 제공자 연동 결과를 구분한다.

## 9. 참고 자료

- [노션 프로젝트 메인](https://www.notion.so/41ba8b65befa81f58815d9de02ffcba0)
- [시스템 아키텍처](https://www.notion.so/421a8b65befa811b8feefc882b886f99)
- [ERD](https://www.notion.so/421a8b65befa81949e51e86cbbb90518)
- [MySQL 스키마·SQL](https://www.notion.so/423a8b65befa8151a9faea55e60465e6)
- [API·실시간 이벤트](https://www.notion.so/421a8b65befa819cbb9fd42a1d503ced)
- [최신 피그마: 10개 화면 & 플로우](https://www.figma.com/design/u0aZRYbh4WoiqwpN0e5cCE?node-id=82-659)

화면은 최신 피그마의 10개 주요 화면을 기준으로 한다. 기존 노션의 14개 화면·Google 단일 계정 설계와 충돌하는 부분은 `docs/spec/CHANGES.md`(C-02·C-03)에 변경 근거를 남긴다.
