# 유스케이스

기준: `main` `9f85544`(2026-12-21)의 프론트 라우트(`frontend/src/router.ts`)·화면(`frontend/src/views/`, `frontend/src/components/`)과 API 컨트롤러(`backend/api/.../*Controller.java`, `ReportChat.java`, `SocialAuth.java`, `VisionTickets.java`). 노션 03 「유스케이스·사용자 시나리오」는 설계 당시 문서다. 그중 UC-07은 Spring Session 로그인으로 적혀 있지만 지금은 JWT다(`docs/spec/README.md`).

「구현」은 운영 빌드에서 화면과 API가 모두 있다는 뜻이다. 화면이 있는지, API 경로가 있는지는 코드로 확인했다. 운영에서 사람이 끝까지 써 본 검증 여부는 [REQUIREMENTS](../REQUIREMENTS.md)의 각 작업 줄을 따른다.

## 액터

| 액터 | 설명 |
| --- | --- |
| 방문자 | 로그인하지 않은 사람. 소개·샘플 보고서·가입·로그인만 쓴다 |
| 지원자 | 로그인한 사용자. 면접 연습·보고서·코치·기록·계정 |
| 소셜 로그인 제공자 | Google·네이버·카카오 OAuth(외부 시스템) |
| Vision 서비스 | 녹화 영상·음성을 받아 비언어 관측과 전사를 만들어 API 내부 경로(`/internal/v1`)로 보낸다(내부 시스템) |
| AI Worker | RabbitMQ로 받은 답변 평가, 지표 저장·비교, 코치 답변 생성을 한다. 외부 LLM(운영 Claude Haiku 4.5)과 임베딩을 부른다(내부 시스템) |

## 유스케이스 다이어그램

점선 테두리는 미구현이다. 시스템 액터(Vision, AI Worker)는 사용자 유스케이스 뒤에서 자동으로 돈다.

```mermaid
flowchart LR
    V(["방문자"])
    U(["지원자"])
    SP(["소셜 로그인 제공자"])
    VS(["Vision 서비스"])
    AW(["AI Worker"])

    subgraph SYS["면뽀"]
        direction TB
        UC01["UC-01 소개·샘플 보고서 보기"]
        UC02["UC-02 이메일 회원가입"]
        UC03["UC-03 이메일 로그인·로그아웃"]
        UC04["UC-04 소셜 로그인"]
        UC05["UC-05 비밀번호 재설정 메일"]
        UC06["UC-06 처리 동의·철회"]
        UC07["UC-07 계정 정보·비밀번호 변경"]
        UC08["UC-08 회원 탈퇴"]
        UC09["UC-09 면접 사전정보·질문 제안"]
        UC10["UC-10 면접 설정·시작"]
        UC11["UC-11 웹캠 답변 녹화"]
        UC12["UC-12 MP4 파일로 답변 제출"]
        UC13["UC-13 촬영 전 질문 취소"]
        UC14["UC-14 분석 상태 확인"]
        UC15["UC-15 답변 내용 평가"]
        UC16["UC-16 언어 피드백 보기"]
        UC17["UC-17 비언어 피드백·장면 재생"]
        UC18["UC-18 꼬리질문 답변"]
        UC19["UC-19 같은 질문 다시 답하기"]
        UC20["UC-20 면접 마치기"]
        UC21["UC-21 AI 코치에게 묻기"]
        UC22["UC-22 면접 기록 조회·필터"]
        UC23["UC-23 기록 제목·메모"]
        UC24["UC-24 기록 삭제"]
        UC25["UC-25 같은 질문 이전 답변과 비교"]
        UC26["UC-26 전사 수정 후 재평가"]
        UC27["UC-27 감지 결과에 맞음·틀림 표시"]
        UC28["UC-28 면접 가이드 자료 관리"]
    end

    V --- UC01
    V --- UC02
    V --- UC03
    V --- UC04
    V --- UC05
    UC04 --- SP
    U --- UC06
    U --- UC07
    U --- UC08
    U --- UC09
    U --- UC10
    U --- UC11
    U --- UC12
    U --- UC13
    U --- UC14
    U --- UC16
    U --- UC17
    U --- UC18
    U --- UC19
    U --- UC20
    U --- UC21
    U --- UC22
    U --- UC23
    U --- UC24
    U --- UC25
    U --- UC26
    U --- UC27
    UC11 --- VS
    UC12 --- VS
    UC15 --- AW
    UC21 --- AW
    UC25 --- AW
    UC11 -. "include" .-> UC15
    UC12 -. "include" .-> UC15
    UC18 -. "extend" .-> UC11
    UC19 -. "extend" .-> UC11

    classDef todo stroke-dasharray: 5 5
    class UC05,UC26,UC27,UC28 todo
```

## 유스케이스 → 화면 → API

API 경로의 앞부분 `/api/v1`은 뺐다. `Idempotency-Key` 헤더를 받는 요청(세션 생성, 라운드 추가, 세션 삭제, 계정 삭제, 코치 대화·질문)은 같은 키로 다시 보내도 한 번만 처리된다.

| UC | 액터 | 화면(라우트 · 뷰) | API | 상태 |
| --- | --- | --- | --- | --- |
| UC-01 소개·샘플 보고서 보기 | 방문자 | `/` `LoginView`, `/sample` `SampleReportView` | 없음. 샘플은 합성 데이터(`features/sample/sampleReport.ts`)만 쓴다 | 구현 |
| UC-02 이메일 회원가입 | 방문자 | `/signup` `SignupView` | `GET /auth/csrf`, `POST /auth/signup` | 구현 |
| UC-03 이메일 로그인·로그아웃 | 방문자·지원자 | `/` `LoginView` | `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`, `GET /me` | 구현 |
| UC-04 소셜 로그인 | 방문자, 소셜 제공자 | `/` (`SocialButtons`), `/auth/complete` `SocialAuthCompleteView` | `GET /auth/providers`, `GET /auth/{provider}/login`, `GET /auth/{provider}/callback` | 구현. 수정본의 운영 실계정 검증은 후속(REQUIREMENTS AUTH-01) |
| UC-05 비밀번호 재설정 메일 | 방문자 | `/password/reset` `PasswordResetView` | 없음 | **미구현.** 운영 빌드는 "재설정 메일 기능은 준비 중" 안내와 다른 방법(소셜 로그인, 로그인 후 마이페이지 변경)만 보여 준다. 예시 흐름은 개발 미리보기(`import.meta.env.DEV`)에서만 보이고 메일을 보내지 않는다 |
| UC-06 처리 동의·철회 | 지원자 | `/account` `AccountView`, `/privacy` `PrivacyView` | `GET /consents/current`, `POST /consents` | 구현 |
| UC-07 계정 정보·비밀번호 변경 | 지원자 | `/account` `AccountView` | `PATCH /me` | 구현 |
| UC-08 회원 탈퇴 | 지원자 | `/account` `AccountView` | `DELETE /me`(삭제 작업 접수), `GET /deletion-jobs/{id}` | 구현 |
| UC-09 면접 사전정보·질문 제안 | 지원자 | `/practice/preparation` `InterviewPreparationView` | 없음. 공고·이력서 PDF·이미지는 브라우저에서 읽는다(`preparationImport.ts`의 pdf.js, `preparationOcr.ts`의 tesseract.js). 서버에는 고른 직무·질문만 UC-10에서 보낸다 | 구현 |
| UC-10 면접 설정·시작 | 지원자 | `/practice/setup` `InterviewSetupView` | `POST /sessions`, `GET /sessions/{id}` | 구현 |
| UC-11 웹캠 답변 녹화 | 지원자, Vision | `/practice/room` `InterviewRoomView` | `POST /rounds/{id}/start`, `POST /rounds/{id}/vision-ticket`, WebSocket `/ws/video`(Vision), `POST /rounds/{id}/end-capture`, `POST /rounds/{id}/uploads`, `GET /uploads/{id}`, `PUT /uploads/{id}/chunks/{sequence}`, `POST /uploads/{id}/complete`. Vision → `POST /internal/v1/rounds/{id}/observations`, `POST /internal/v1/rounds/{id}/transcripts` | 구현 |
| UC-12 MP4 파일로 답변 제출 | 지원자, Vision | `/practice/setup` `InterviewSetupView`(파일 선택) | UC-11의 시작·종료·업로드 API, 미디어 ID를 담은 `POST /rounds/{id}/vision-ticket`, WebSocket `/ws/video`. Vision → `GET /internal/v1/rounds/{id}/originals/{media}`, 관측·전사 전송 | 구현 |
| UC-13 촬영 전 질문 취소 | 지원자 | `/practice/setup` `InterviewSetupView` | `POST /rounds/{id}/cancel` | 구현 |
| UC-14 분석 상태 확인 | 지원자 | `/history/:sessionId/:roundNumber` `RoundReportView` → `ServerRoundReport` | `GET /rounds/{id}/status` | 구현 |
| UC-15 답변 내용 평가 | AI Worker | 없음(자동) | HTTP 없음. API가 outbox → RabbitMQ `interview.evaluate`로 작업을 보내고, 결과를 `analysis.results`로 받는다 | 구현 |
| UC-16 언어 피드백 보기 | 지원자 | `/history/:sessionId/:roundNumber` `ServerRoundReport` | `GET /rounds/{id}/report`, `GET /rounds/{id}/transcript`, `GET /media/{id}/playback` | 구현 |
| UC-17 비언어 피드백·장면 재생 | 지원자 | 같은 화면 `?feedback=nonverbal` | `GET /rounds/{id}/report`, `GET /media/{id}/playback` | 구현 |
| UC-18 꼬리질문 답변 | 지원자 | 보고서 화면 → `/practice/setup?session=…&round=…` → `/practice/room` | `GET /rounds/{id}/followup-status`, `POST /sessions/{id}/rounds`(`kind=FOLLOWUP`) | 구현. 면접 한 번에 최대 2회 |
| UC-19 같은 질문 다시 답하기 | 지원자 | UC-18과 같은 경로 | `POST /sessions/{id}/rounds`(`kind=RETRY`) | 구현. 최대 3회 |
| UC-20 면접 마치기 | 지원자 | 보고서 화면 → `/history/:sessionId` | `POST /sessions/{id}/complete` | 구현 |
| UC-21 AI 코치에게 묻기 | 지원자, AI Worker | 보고서 화면 `ReportChat` | `GET /chat/conversations`, `POST /chat/conversations`, `GET`·`POST /chat/conversations/{id}/messages`, `GET /chat/messages/{id}`, `GET /chat/messages/{id}/citations` | 구현. `CHAT_AI` 동의가 있어야 질문을 저장한다 |
| UC-22 면접 기록 조회·필터 | 지원자 | `/home` `HomeView`, `/history` · `/history/:sessionId` `InterviewHistoryView` → `ServerInterviewHistory` | `GET /sessions?…`(기간·상태 필터, 커서), `GET /sessions/{id}` | 구현 |
| UC-23 기록 제목·메모 | 지원자 | `/history/:sessionId` | `PATCH /sessions/{id}/notes` | 구현 |
| UC-24 기록 삭제 | 지원자 | `/history` | `DELETE /sessions/{id}`, `GET /deletion-jobs/{id}` | 구현. 원본 영상도 지운다 |
| UC-25 같은 질문 이전 답변과 비교 | 지원자, AI Worker | 보고서 화면(말하기 지표·비언어 탭) | `GET /rounds/{id}/transcript`(`previous_answer_comparison`), `GET /rounds/{id}/report`(`metric_comparisons`) | 구현. 수치는 나란히 보이지만 지표 기준이 검증 전이라 좋아짐·나빠짐 판정은 하지 않는다(`PENDING_CRITERIA`) |
| UC-26 전사 수정 후 재평가(기획서 F15) | 지원자 | 없음 | 없음 | **미구현.** DB에 `transcript_revisions.source='USER_CORRECTED'` 값만 있다 |
| UC-27 감지 결과에 맞음·틀림 표시 | 지원자 | 없음 | 없음 | **미구현.** DB에 `behavior_events.user_label` 컬럼만 있다 |
| UC-28 면접 가이드 자료 관리 | 팀(운영자) | 없음 | 없음 | **미구현.** 관리 화면·API는 없다. 자료 6개는 마이그레이션 V8로 게시했고, ai-worker가 10분마다 Qdrant에 없는 청크만 올린다(`QdrantKnowledge.sync`) |

## 개발 미리보기 흐름의 라우트

`/practice/processing`, `/practice/result`, `/practice/result/nonverbal`, `/practice/complete`, `/practice/followup`, `/practice/retry`는 주로 백엔드 없이 화면을 보는 개발 미리보기(`npm run dev`, 「실험용 계정으로 시작」, 브라우저 안 예시 데이터) 흐름에서 쓴다. 위 UC 표에는 넣지 않았다. 서버 계정으로 녹화하면 `InterviewRoomView`가 업로드 뒤 `/history/:sessionId/:roundNumber`로 보내고, 꼬리질문·다시 답하기는 `ServerRoundReport`가 `/practice/setup`으로 보낸다(코드 확인). `/progress`는 `/history`로 넘긴다.

## 서버 내부 API (사용자 화면 없음)

| 호출자 | API | 하는 일 |
| --- | --- | --- |
| Vision | `GET /internal/v1/rounds/{roundId}/originals/{media}` | 업로드 중이거나 저장된 원본 MP4 조각 읽기 |
| Vision | `POST /internal/v1/rounds/{roundId}/observations` | 비언어 관측 배치 저장(행동 이벤트는 `CANDIDATE`로) |
| Vision | `POST /internal/v1/rounds/{roundId}/transcripts` | 전사를 `FINAL` 판으로 저장하고, 원본이 있으면 평가 작업 생성 |

내부 경로는 `INTERNAL_API_TOKEN` 공유 토큰을 `InternalController`가 확인하고, Caddy가 밖으로 넘기지 않는다(README 「구조」). 규격은 [`contracts/openapi/internal.yaml`](../../contracts/openapi/internal.yaml)이다.
