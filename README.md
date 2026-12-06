# AI 면접 도우미

SSAFY 16기 1학기 최종 관통 프로젝트 · 김진영, 이승규 · 제출 마감 2026-12-24

웹캠·휴대폰 카메라로 면접 답변을 녹화하면 영상·발화 근거가 연결된 AI 피드백을 주고, 서비스가 고른 꼬리질문을 최대 2회 이어 간다. 다음 세션에서는 이전 피드백 대비 변화를 한 줄로 알려 주고, RAG 면접 코치가 검수된 자료와 본인 보고서를 근거로 상담한다.

## 기술 구성 (노션 08 기준)

| 영역 | 스택 |
| --- | --- |
| 프론트 | Vue 3 · TypeScript · Vite · Vue Router · Pinia |
| 메인 서버 | Java 21 · Spring Boot · Spring Security · MyBatis |
| AI 처리 | Spring AI (ChatClient · EmbeddingModel · VectorStore) |
| 영상 처리 | MediaPipe · FFmpeg |
| 데이터 | MySQL 8.4 · Qdrant · S3 |
| 비동기 작업 | RabbitMQ |

## 상태

ENV-01에서 Vue 진입점, Spring API와 AI Worker, 로컬 데이터 서비스, Flyway V1~V5를 구성한다. 진행 상태는 `docs/REQUIREMENTS.md`, 작업 규칙은 `AGENTS.md`, 팀 안내는 `TEAM.md`.

## 로컬 실행 (Windows PowerShell)

JDK 21, Node 24.12 이상(24.x), Docker Desktop을 준비한다. Gradle은 저장소 Wrapper를 사용한다. 기존 `.env`가 없으면 `.env.example`을 복사한다.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

`.env`에 아래 값을 채운다. 두 비밀번호는 로컬에서 각각 생성해 사용한다.

| 변수 | 로컬 값 |
| --- | --- |
| MYSQL_DATABASE | `interview` |
| MYSQL_USER | `interview` |
| MYSQL_PASSWORD | 개발 DB 비밀번호 |
| MYSQL_PORT | `13306` |
| MYSQL_URL | `jdbc:mysql://127.0.0.1:13306/interview?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` |
| RABBITMQ_HOST | `127.0.0.1` |
| RABBITMQ_USER | `interview` |
| RABBITMQ_PASSWORD | 개발 RabbitMQ 비밀번호 |

다음 명령을 저장소 루트에서 실행한다. 로컬 API에 필요한 변수만 현재 PowerShell 세션으로 가져온다. `.env`의 값은 따옴표 없이 한 줄씩 입력한다.

```powershell
Get-Content .env | ForEach-Object {
    if ($_ -match '^(MYSQL_URL|MYSQL_USER|MYSQL_PASSWORD|RABBITMQ_HOST|RABBITMQ_USER|RABBITMQ_PASSWORD)=(.+)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
docker compose --env-file .env -f infra/compose/compose.local.yml up -d --wait
Invoke-WebRequest http://127.0.0.1:6333/readyz
.\backend\gradlew.bat -p backend build
.\backend\gradlew.bat -p backend :api:bootRun
```

API 기동 후 다른 터미널에서 `Invoke-RestMethod http://127.0.0.1:8080/actuator/health`로 확인한다. API 기동 시 Flyway가 새 개발 DB에 V1~V5를 순서대로 적용한다. Worker는 같은 환경 변수를 불러온 터미널에서 `.\backend\gradlew.bat -p backend :ai-worker:bootRun`으로 실행한다.

```powershell
Set-Location frontend
npm ci
npm run typecheck
npm test
npm run build
npm run dev
```

브라우저에서 `http://localhost:5173/`을 열고 **실험용 계정으로 시작**을 누르거나 `test@test.com` / `testtest1`로 로그인한다. 실험용 계정은 Vite 개발 모드에서 동작하며 같은 탭에서 새로고침해도 로그인이 유지된다. 직접 가입한 미리보기 계정은 새로고침 시 사라진다.

로그인 후 **면접 연습 시작**을 누른다. 지원 직무와 선택 항목인 공고 본문·자기소개서를 입력하면 **핵심 내용 확인**에서 원문 문장을 골라 보여준다. 자기소개서는 UTF-8 `.txt`로도 불러올 수 있다. **질문·카메라 설정으로** 또는 **사전정보 없이 연습**을 눌러 예시 질문을 고르거나 직접 입력한다. **카메라 켜기**를 누르고 브라우저에서 권한을 허용한 뒤 **면접 시작**을 누른다. 답변 종료, 5분 만료 또는 화면 이탈 시 카메라를 해제한다. 이 미리보기에서는 마이크를 켜거나 영상을 녹화·저장·전송하지 않는다.

**답변 종료** 또는 5분 만료 시 예시 답변 전문이 있는 **언어 피드백**을 먼저 연다. **비언어 피드백**은 별도 화면에서 준비 상태를 보여주며, 답변 종료 6초 뒤 예시를 표시한다. 첫 번째 예시 질문에서는 꼬리질문을 최대 두 번 이어갈 수 있고, 두 번째 예시 질문에서는 꼬리질문 없이 마무리할 수 있다. **면접 마무리**를 누르면 기본 질문과 완료한 꼬리질문의 예시 답변·피드백과 입력한 지원 직무를 세션 한 건으로 저장한다. 종료 화면에서 제목·메모를 선택으로 저장하고, **내 면접 기록 → 상세 보기**에서 수정할 수 있다. 각 질문의 **확인** 버튼으로 피드백을 연다. 공고·자소서는 미리보기 화면에서만 사용한다.

데이터 서비스 종료는 저장소 루트에서 `docker compose --env-file .env -f infra/compose/compose.local.yml down`을 실행한다. 볼륨에는 개발 데이터가 유지된다.

### 버전과 모델 확인

| 영역 | 고정 버전 |
| --- | --- |
| 빌드 | Java 21, Gradle 9.1.0 |
| Java | Spring Boot 4.1.3, Spring AI 2.0.2, MyBatis Starter 4.0.0 |
| 프론트 | Vue 3.5.47, Vite 8.4.1, Router 4.6.5, Pinia 3.0.4, TypeScript 5.9.3 |
| 데이터 서비스 | MySQL 8.4.7, RabbitMQ 4.1.6, Qdrant 1.15.5 |

기본 Worker 기동에는 AI 키가 필요 없다. 실제 모델 연결을 확인하려면 현재 셸에 `OPENAI_API_KEY`와 `CHAT_MODEL`을 등록하고 `$env:RUN_OPENAI_SMOKE = 'true'`를 설정한 다음 `.\backend\gradlew.bat -p backend :ai-worker:test --tests '*OpenAiSmokeTest' --rerun-tasks`를 실행한다. 테스트는 합성 문장으로 모델을 한 번 호출한다.
