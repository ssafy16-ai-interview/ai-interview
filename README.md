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
| 데이터 | MySQL 8.4 · Qdrant |
| 배포 | Google Compute Engine · Docker Compose · Caddy |
| 비동기 작업 | RabbitMQ |

## 상태

ENV-01 실행 뼈대와 V1~V5에 이어 AUTH-01 이메일 자격 증명 V6 및 Vue 이메일 가입·로그인 API를 구성한다. 진행 상태는 `docs/REQUIREMENTS.md`, 작업 규칙은 `AGENTS.md`, 팀 안내는 `TEAM.md`.

[Google Compute Engine 배포 안내](docs/deploy-gce.md)에서 서울 리전 VM 생성과 실행 명령을 확인한다. 답변 원본의 외부 저장은 보류 중이다.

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
    if ($_ -match '^(MYSQL_URL|MYSQL_USER|MYSQL_PASSWORD|RABBITMQ_HOST|RABBITMQ_USER|RABBITMQ_PASSWORD|JWT_SIGNING_KEY|AUTH_COOKIE_SECURE)=(.+)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
# 루프백 HTTP 개발용으로 JWT 키가 없다면 현재 터미널에서 생성한다.
if (-not $env:JWT_SIGNING_KEY) {
    $env:JWT_SIGNING_KEY = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).TrimEnd('=').Replace('+','-').Replace('/','_')
}
$env:AUTH_COOKIE_SECURE = 'false'
$env:SERVER_ADDRESS = '127.0.0.1'
docker compose --env-file .env -f infra/compose/compose.local.yml up -d --wait
Invoke-WebRequest http://127.0.0.1:6333/readyz
.\backend\gradlew.bat -p backend build
.\backend\gradlew.bat -p backend :api:bootRun
```

API 기동 후 다른 터미널에서 `Invoke-RestMethod http://127.0.0.1:8080/actuator/health`로 확인한다. Flyway는 새 DB에 V1~V6을 순서대로 적용한다. Worker는 같은 환경 변수를 불러온 터미널에서 `.\backend\gradlew.bat -p backend :ai-worker:bootRun`으로 실행한다. 배포 환경에서는 HTTPS와 Secure 쿠키를 사용하고, 같은 출처로 `/api`를 라우팅한다. HTTPS가 프록시에서 종료되면 신뢰하는 프록시의 출처 정보로 Spring을 구성한다.

```powershell
Set-Location frontend
npm ci
npm run typecheck
npm test
npm run build
npm run dev
```

브라우저에서 `http://127.0.0.1:5173/`을 열고 **회원가입**과 이메일 로그인을 사용한다. Vue는 `/api`를 기본 `http://127.0.0.1:8080`으로 프록시하며, 별도 주소는 개발 서버를 시작하는 터미널의 `AUTH_API_PROXY_TARGET`으로 지정한다. 가입한 계정은 MySQL에 저장된다. **실험용 계정으로 시작**과 `test@test.com` / `testtest1`은 Vite 개발 모드의 별도 미리보기다.

로그인 후 **면접 연습 시작**을 누른다. 사전정보를 입력하거나 건너뛰고, 질문과 답변 시간(30~300초)을 고른다. 촬영 동의 후 **카메라 켜기**와 **마이크 켜기**로 두 장치를 각각 확인한다. 실계정에서 **면접 시작**을 누르면 서버가 면접 세션과 첫 질문을 MySQL에 함께 저장한 뒤 촬영 화면이 열린다. 이미 첫 질문이 저장된 진행 중 면접은 이어가거나 취소할 수 있다. 실험용 계정과 영상·음성 녹화는 계속 브라우저 미리보기로 동작한다.

**답변 종료** 또는 5분 만료 후 업로드·분석 상태를 시연하고, 언어 피드백을 먼저 연다. 설정의 **분석 미리보기 시나리오**에서 업로드·분석 실패와 재시도, 비언어 결과 없음, 영상 근거 만료를 확인할 수 있다. 정상 예시에서 비언어 결과는 답변 종료 6초 뒤 표시된다. 꼬리질문은 최대 두 번, 같은 질문에 다시 답하기는 별도로 세 번 제공한다.

**면접 마무리**를 누르면 완료한 답변과 예시 피드백, 직무를 한 세션으로 저장한다. 종료 화면에서 제목·메모를 작성하고 **내 면접 기록 → 상세 보기**에서 수정한다. 상세의 **면접 분석**에서 같은 기본 질문의 이전 기록과 비교할 수 있고, 목록 오른쪽의 **삭제** 버튼으로 기록 삭제를 요청할 수 있다. 마이페이지의 **계정 정보 수정** 모달에서 이름과 비밀번호를 변경한다. 로그인 페이지의 비밀번호 재설정, 소셜 계정 연결, 로그인 만료, 동의 철회와 계정 삭제도 미리 볼 수 있다.

데이터 서비스 종료는 저장소 루트에서 `docker compose --env-file .env -f infra/compose/compose.local.yml down`을 실행한다. 볼륨에는 개발 데이터가 유지된다.

### 버전과 모델 확인

| 영역 | 고정 버전 |
| --- | --- |
| 빌드 | Java 21, Gradle 9.1.0 |
| Java | Spring Boot 4.1.3, Spring AI 2.0.2, MyBatis Starter 4.0.0 |
| 프론트 | Vue 3.5.47, Vite 8.4.1, Router 4.6.5, Pinia 3.0.4, TypeScript 5.9.3 |
| 데이터 서비스 | MySQL 8.4.7, RabbitMQ 4.1.6, Qdrant 1.15.5 |

기본 Worker 기동에는 AI 키가 필요 없다. 실제 모델 연결을 확인하려면 현재 셸에 `OPENAI_API_KEY`와 `CHAT_MODEL`을 등록하고 `$env:RUN_OPENAI_SMOKE = 'true'`를 설정한 다음 `.\backend\gradlew.bat -p backend :ai-worker:test --tests '*OpenAiSmokeTest' --rerun-tasks`를 실행한다. 테스트는 합성 문장으로 모델을 한 번 호출한다.
