# 면뽀 - AI 면접 연습 코치

> 저장소 최상단 [README.md](../../../README.md)의 제출용 사본입니다. 본문은 동일하며 이 폴더에서 열리는 상대 경로로 조정했습니다.

<img src="../../../frontend/src/assets/myeonppo-mascot.webp" width="112" alt="면뽀 마스코트" />

**질문을 준비하고 답변을 촬영한 뒤, 영상·발화 근거가 연결된 피드백으로 다음 면접을 연습하는 서비스입니다.**

[운영 서비스](https://myunbbo.p-e.kr/) · [가입 없이 샘플 보고서](https://myunbbo.p-e.kr/sample) · [개발·검증 상태](../../../docs/REQUIREMENTS.md) · [설계 문서](../../../docs/spec/README.md) · [제출물 모음](../../../docs/제출물/README.md)

| 항목 | 내용 |
| --- | --- |
| 프로젝트 | SSAFY 16기 1학기 최종 관통 프로젝트 |
| 팀 | 김진영 · 이승규 |
| 기간 | 2026-11-24 설계 시작 · 12-04 구현 시작 · 12-24 최종 제출 마감 |
| 문서 기준 | 2026-12-23, 구현 소스 `64cb026`와 해당 시점의 변경·검증 기록 |
| 운영 기록 | 마지막 배포 기록은 12-23 14:58 KST, 소스 `418d3ff`. 실시간 운영 상태는 [배포 문서](../../../docs/deploy-gce.md#현재-운영-확인-2026-12-23)에서 확인 |

이 README는 프로젝트의 목적, 구현 결과, 외부 API, 키 적용 방법, 실행·검증 절차와 남은 과제를 정리한 최종 보고서입니다. 구현이 있는 기능도 최종 검증이 남으면 완료로 단정하지 않습니다.

## 목차

1. [기획 배경과 목표](#1-기획-배경과-목표)
2. [주요 기능과 사용자 흐름](#2-주요-기능과-사용자-흐름)
3. [시스템 설계와 기술 스택](#3-시스템-설계와-기술-스택)
4. [핵심 구현과 문제 해결](#4-핵심-구현과-문제-해결)
5. [사용 외부 API](#5-사용-외부-api)
6. [API 키 발급과 적용](#6-api-키-발급과-적용)
7. [로컬 실행과 설정 반영](#7-로컬-실행과-설정-반영)
8. [검증 결과와 실측](#8-검증-결과와-실측)
9. [제약과 향후 과제](#9-제약과-향후-과제)
10. [역할 분담과 제출 산출물](#10-역할-분담과-제출-산출물)

## 1. 기획 배경과 목표

혼자 면접 답변을 녹화하면 어디를 고쳐야 하는지 찾기 어렵고, 피드백을 읽어도 어느 발화나 장면을 가리키는지 확인하기 어렵습니다. 면뽀는 질문 준비부터 촬영, 피드백, 재연습, 기록 복기까지 하나의 흐름으로 연결합니다.

- **답변 내용**: 질문 관련성, 상황·과제, 본인 행동, 결과, 배운 점, 구조를 기준으로 설명합니다.
- **말하기와 행동**: 말 속도·군말·침묵과 관측된 행동의 횟수·시간·구간을 코드로 계산합니다.
- **근거 확인**: 피드백을 실제 발화와 영상 시각에 연결해 해당 장면을 다시 볼 수 있게 합니다.
- **반복 연습**: 꼬리질문, 같은 질문 재답변, 이전 결과 비교, 보고서 기반 AI 코치로 이어집니다.

5분 답변 종료 뒤 120초 안에 결과를 제공하고 동시 사용자 20명을 지원하는 것을 초기 목표로 삼았습니다. 실제 운영 장비에서 측정한 범위와 현재 동시 촬영 제한은 [실측](#8-검증-결과와-실측)에 따로 적었습니다.

<a id="할-수-있는-것"></a>

## 2. 주요 기능과 사용자 흐름

```mermaid
flowchart LR
    A["이메일·소셜 로그인"] --> B["질문·직무 준비"]
    B --> C["장치 점검·처리 동의"]
    C --> D["답변 촬영 / MP4 제출"]
    D --> E["전사·언어·비언어 결과"]
    E --> F["근거 재생·AI 코치"]
    F --> G["꼬리질문 / 같은 질문 재답변"]
    G --> C
    E --> H["면접 마치기·기록 복기"]
    H --> I["이전 답변 비교·새 면접"]
```

| 기능 | 구현 내용 |
| --- | --- |
| 계정 | 이메일 회원가입·로그인·로그아웃·정보 수정·탈퇴, Google·카카오 소셜 로그인. 네이버 서버 연동은 유지하고 공개 버튼은 사전검수 반려로 숨겼습니다. |
| 질문 준비 | 직접·예시 질문, 공고·이력서의 PDF·이미지·본문 읽기, 직무·요건 정리와 AI 질문 생성. AI를 쓰지 못하면 브라우저 OCR·규칙 추출로 전환합니다. |
| 촬영·제출 | 웹캠·마이크 점검과 장치 선택, 30초·1분·1분 30초·2분 촬영 선택, 최대 300 MiB MP4 제출, 조각 업로드·재시도·연결 복구 안내. DB의 답변 범위 제약은 30~300초입니다. |
| 언어 피드백 | 종합 점수·잘한 점·고칠 점·말하기 지표·답변 전문, 검증한 관련 발화와 영상 구간 재생. 점수 기준은 검증 전입니다. |
| 비언어 관측 | 시선·고개 방향, 얼굴 쪽 손, 머리·안경·몸 움직임, 미소 등 행동과 관측 품질. 관측 불가를 0이나 정상으로 표시하지 않습니다. |
| 반복 연습 | 세션당 꼬리질문 최대 2회, 같은 질문 재답변 최대 3회. 이전 답변을 보존하고 비교합니다. |
| AI 코치 | 본인 보고서와 검색한 면접 가이드에 근거한 상담, 인용·출처 표시와 근거 부족 안내. |
| 기록·홈 | 진행 중 면접 이어가기, 완료 기록, 기간·상태 필터, 제목·메모 수정, 삭제·보관 만료 안내. 완료 기록으로 남기려면 면접 마치기를 실행합니다. |
| 공지·개인정보 | 공개 공지사항, 개인정보·외부 AI 처리 안내, 항목별 동의·철회. 공지는 프론트의 정적 목록입니다. |

기능별 API와 구현 범위는 [유스케이스·화면–API 대응표](../../../docs/deliverables/usecase.md), 작업별 증거는 [REQUIREMENTS](../../../docs/REQUIREMENTS.md)에 있습니다. 로그인 화면의 **실험용 계정으로 시작**은 브라우저 미리보기이며, 서버 DB 저장을 확인할 때는 이메일 계정을 사용합니다.

## 3. 시스템 설계와 기술 스택

### 아키텍처

```mermaid
flowchart TB
    B["브라우저 · Vue"] -->|HTTPS| G["Caddy · 정적 파일 / 프록시"]
    G -->|"/api"| A["Spring API · 인증 / 소유권 / 저장"]
    G -->|"/ws/video"| V["Vision · MediaPipe / faster-whisper"]
    V -->|"내부 API · 전사 / 관측"| A
    A --> DB[("MySQL")]
    A <-->|"작업·결과"| R[("RabbitMQ")]
    R <--> W["AI Worker · Spring AI"]
    W --> DB
    W --> Q[("Qdrant · 공용 가이드")]
    W -->|"평가 / 코치 / 공고"| C["Anthropic Claude"]
    W -->|"질문·가이드 임베딩"| O["OpenAI"]
    V -->|"선택 동의 답변의 음성"| M["Google Gemini API"]
    A --> S["Cloud Storage / IAM Credentials"]
    B -.->|"짧은 만료의 재생 URL"| S
```

API가 사용자 인증·소유권·데이터 상태를 관리합니다. Vision은 프레임 관측과 음성 전사를 수행하고 결과를 내부 API로 전달합니다. AI Worker는 RabbitMQ 작업을 받아 답변 평가·꼬리질문·RAG 코치·공고 분석을 수행합니다.

운영 배포 기록의 구성은 GCE e2-standard-4 VM 한 대와 컨테이너 7개(gateway, API, AI Worker, Vision, MySQL, RabbitMQ, Qdrant), 비공개 GCS 버킷입니다. 상세 배포 파일과 확인 시점은 [운영 기록](../../../docs/deploy-gce.md)을 따릅니다.

### 기술 스택

| 영역 | 사용 기술·버전 |
| --- | --- |
| 프론트 | Vue 3.5.47, Vue Router 4.6.5, Pinia 3.0.4, TypeScript 5.9.3, Vite 8.4.1, Node 24.12 이상인 24.x |
| API | Java 21, Spring Boot 4.1.3, Spring Security, MyBatis Starter 4.0.0, Flyway 12.4.0, Gradle Wrapper 9.1.0 |
| AI Worker | Spring AI 2.0.2, Anthropic·OpenAI 연동, Qdrant VectorStore, Spring AMQP |
| Vision | Python 3.12, FastAPI 0.165.2, MediaPipe 1.2.3, OpenCV 5.1.0.95, faster-whisper 1.2.1 |
| 브라우저 문서·장치 처리 | Tesseract.js 7.0.0, pdfjs-dist 6.5.438, 브라우저 MediaPipe Tasks Vision 1.5.0, MediaRecorder·AudioWorklet·WebSocket |
| 데이터·메시징 | MySQL 8.4.7, RabbitMQ 4.1.6, Qdrant 1.18.3(운영 Compose) / 1.15.5(로컬 Compose) |
| 배포·검사 | GCE, GCS, Docker Compose, Caddy, GitHub Actions |

### DB와 보관

Flyway V1~V10을 적용한 서비스 스키마는 **40개 테이블·400개 컬럼·외래 키 70개·트리거 17개**입니다. [ERD·DDL](../../../docs/deliverables/erd.md)과 [원본 마이그레이션](../../../backend/api/src/main/resources/db/migration/)을 기준으로 합니다.

- 계정·인증, 면접 세션·라운드, 영상·전사·관측, 보고서·근거·비교, 작업·삭제, RAG 자료·대화를 분리했습니다.
- 세션·라운드·보고서의 소유권은 서버에서 검사하며 타인 객체는 404로 응답합니다.
- 원본 영상은 30일, 면접 기록·전사·피드백은 365일 기준으로 만료 처리합니다. 세션 삭제 시 접근을 먼저 차단한 뒤 연결 데이터를 정리합니다.
- GCS Soft Delete·백업의 복구 가능 기간은 앱의 접근 차단과 별개이며 운영 보관 정책을 따릅니다.
- 개인 영상·전사·보고서·대화는 공용 Qdrant 자료로 색인하지 않습니다.

## 4. 핵심 구현과 문제 해결

### 촬영 중 분석과 조각 전사

녹화 뒤 전체 영상을 분석하는 대기를 줄이기 위해 640px JPEG 프레임과 16kHz 모노 PCM 음성을 WebSocket으로 전송합니다. 음성은 20초마다 조각내되 마지막 4초에서 조용한 지점을 찾아 문장 중간 절단을 줄입니다. 원본 영상 저장과 분석은 별도 경로로 진행합니다.

MP4 제출도 업로드가 끝날 때까지 기다리지 않고 API 내부 경로로 업로드된 조각을 먼저 읽어 분석합니다. 원본 크기·체크섬이 일치해야 결과를 확정합니다. [촬영·MP4 구현](../../../docs/research/media-02-mp4.md) · [전사 실험](../../../docs/research/ai-01-timing.md)

### LLM 결과와 근거 검증

LLM은 전사 텍스트 평가·질문·설명을 맡고, 횟수·시간·구간·점수 집계는 코드가 계산합니다. 존재하지 않는 발화 ID나 자료 인용을 걸러 내며 근거 없는 판정은 판정 불가로 처리합니다. 지원자 발화에 포함된 평가 조작 지시도 근거에서 제외합니다.

모델마다 temperature 지원이 달라 일괄 0으로 고정하지 않고 [LanguageFeedbackService](../../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/LanguageFeedbackService.java)의 분기를 따릅니다. [FeedbackValidator](../../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/FeedbackValidator.java) · [PromptGuard](../../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/PromptGuard.java)

### 비동기 작업의 중복·실패 처리

API는 작업을 outbox에 기록하고 브로커 수신 확인 뒤 발행 완료로 처리합니다. 작업 시도 번호·임대 토큰·처리 이벤트로 중복 전달과 이전 시도의 결과를 구분합니다. 재시도할 오류와 실패 큐 대상을 나누고, 언어 분석이 실패해도 준비된 비언어 결과는 부분 보고서로 제공합니다. [RabbitMQ 파이프라인](../../../docs/research/pipe-01-rabbitmq.md)

### 관측 품질과 비교

비언어 행동의 시작·끝 구간을 코드로 병합하고 유효 관측 시간 대비 빈도·비율로 비교합니다. 얼굴·손 가림과 프레임 누락을 정상 행동으로 계산하지 않습니다. 감정·성격·정직성·합격 가능성은 판정하지 않습니다.

동시 처리 실측에서 프레임 분석이 수신을 막아 WebSocket 연결이 끊기는 문제를 발견했습니다. 오래된 대기 프레임을 버리고 누락을 품질에 반영하도록 바꿨으며, 실시간 촬영은 현재 임시값 3명으로 제한합니다. [부하 실측과 수정](../../../docs/research/perf-01-load.md)

## 5. 사용 외부 API

아래는 현재 코드의 호출 경로입니다. 모델명은 이 저장소의 설정값이며 실제 사용 가능 여부·한도는 발급 계정에서 확인합니다. 키는 호출하는 서버에만 전달합니다.

| 외부 API | 용도·전송 데이터 | 인증·설정 | 호출 서비스 |
| --- | --- | --- | --- |
| **Anthropic Messages API** | 답변 평가·꼬리질문: 질문, 전사, 말하기 지표. 공고 분석: 공고 이미지·본문, 회사·직무, 이력서 입력. 코치: 질문·보고서·검색 가이드 | `CHAT_PROVIDER=anthropic`, `ANTHROPIC_API_KEY`. 채점 `EVALUATE_MODEL=claude-sonnet-5-6`, 코치·공고 `ANTHROPIC_CHAT_MODEL=claude-haiku-4-5-20251001` | AI Worker |
| **OpenAI Embeddings API** | 가이드 청크와 검색 질문을 임베딩. `text-embedding-3-small`, 현재 1536차원 설정 | Compose의 `EMBEDDING_API_KEY`·`EMBEDDING_BASE_URL`이 Worker의 `OPENAI_API_KEY`·`OPENAI_BASE_URL`로 전달됨 | AI Worker |
| **Google Gemini API** | 선택 동의한 답변의 음성을 보내 전사 글자를 보정. 발화 시각은 whisper 구간을 유지 | `GEMINI_API_KEY`, `STT_GEMINI_FIX=true`, `STT_GEMINI_MODEL=gemini-3.5-flash-lite` | Vision |
| **Google OIDC** | Google 계정 인증과 제공자 식별값·이름 확인 | `OIDC_CLIENT_ID`, `OIDC_CLIENT_SECRET`, 등록한 콜백 | API |
| **카카오 OAuth/OIDC** | 카카오 계정 인증, 계정 확인과 재인증 | `KAKAO_OAUTH_CLIENT_ID`(REST API 키), `KAKAO_OAUTH_CLIENT_SECRET` | API |
| **네이버 OAuth/OIDC** | 서버 인증 연동 유지. 사전검수 반려로 공개 로그인·가입 버튼은 숨김 | `NAVER_OAUTH_CLIENT_ID`, `NAVER_OAUTH_CLIENT_SECRET`. 검수·테스터 설정은 별도 | API |
| **Cloud Storage JSON API v1** | 영상 조각·원본 생성, 읽기, 삭제 | VM 서비스 계정의 단기 OAuth 토큰, `MEDIA_GCS_BUCKET` | API |
| **IAM Service Account Credentials API** | 영상 재생용 단기 서명 URL에 필요한 `signBlob` 호출 | 서비스 계정 권한, `MEDIA_GCS_SIGNER` | API |
| **SSAFY GMS 호환 경로** | OpenAI 호환 채팅·임베딩 또는 Gemini 호출을 중계하는 선택 경로 | `OPENAI_API_KEY`·GMS base URL. Vision은 `GMS_KEY` 사용 | Worker / Vision |

12-23 변경 기록에서는 GMS 크레딧 소진으로 **임베딩은 직접 OpenAI, 전사 보정은 직접 Google**로 전환했습니다. Gemini 키가 있으면 GMS보다 우선하며, 키·기능 설정이 없거나 보정에 실패하면 whisper 전사를 유지합니다.

MediaPipe·faster-whisper는 자체 서버의 모델 추론, Tesseract.js·pdf.js는 브라우저의 문서 처리입니다. 이 경로에 별도의 LLM API 키를 넣지 않습니다. MySQL·RabbitMQ·Qdrant도 자체 구동 서비스이며 위 유료 API 발급과 구분합니다.

## 6. API 키 발급과 적용

### 6.1 보관 위치와 전달 경로

저장소 루트의 `.env`에 로컬 값을 보관합니다. 기존 파일은 유지하고 없는 경우에만 [예제](../../../.env.example)를 복사합니다.

```powershell
if (-not (Test-Path -LiteralPath .env)) {
    Copy-Item -LiteralPath .env.example -Destination .env
}
```

- `.env.example`은 변수 이름의 템플릿입니다. 아래 설명에 필요한 선택 변수는 `.env`에 추가합니다.
- `YOUR_...` 값은 자리표시자입니다. 실제 키는 Git·README·브라우저 코드·`VITE_` 변수에 넣지 않습니다.
- Docker Compose는 `--env-file .env`와 Compose의 `environment` 매핑을 함께 사용합니다.
- Gradle·Python을 직접 실행할 때는 `.env`가 자동 적용되지 않습니다. [PowerShell 로더](#71-개발-환경과-env-로드)로 현재 터미널에 적용합니다.

### 6.2 Claude 평가·코치·공고 분석

[Claude API 키 발급 안내](https://platform.claude.com/docs/en/get-api-key)에 따라 Developer API 키를 만들고 해당 모델의 사용 권한을 확인합니다. 다음 값을 `.env`에 설정합니다.

```dotenv
CHAT_PROVIDER=anthropic
ANTHROPIC_API_KEY=YOUR_ANTHROPIC_KEY
ANTHROPIC_CHAT_MODEL=claude-haiku-4-5-20251001
EVALUATE_MODEL=claude-sonnet-5-6
CHAT_ANSWER_WORKER=true
PREPARATION_ANALYSIS=true
```

채점 전용 모델은 Anthropic 경로에서만 분리됩니다. 코치와 공고 분석은 `ANTHROPIC_CHAT_MODEL`을 사용합니다. 모델 접근 오류가 나면 발급 계정의 권한과 설정한 식별자를 확인합니다.

`CHAT_ANSWER_WORKER`·`PREPARATION_ANALYSIS`는 Compose의 상위 설정입니다. 직접 실행할 때 필요한 Worker·API 변수는 [대응표](#66-compose와-직접-실행의-변수-대응)에 있습니다.

### 6.3 OpenAI 가이드 임베딩

[OpenAI API 인증](https://developers.openai.com/api/reference/overview/)과 [임베딩 안내](https://developers.openai.com/api/docs/guides/embeddings)를 참고해 API 키를 발급합니다. 현재 Compose에서 채팅 제공자와 임베딩 자격을 분리하는 예시는 다음과 같습니다.

```dotenv
EMBEDDING_PROVIDER=openai
EMBEDDING_API_KEY=YOUR_OPENAI_EMBEDDING_KEY
EMBEDDING_BASE_URL=https://api.openai.com/v1
EMBEDDING_MODEL=text-embedding-3-small
CHAT_QDRANT_HOST=qdrant
```

현재 [ChatConfig](../../../backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/ChatConfig.java)의 기본 임베딩 차원은 1536이고 Qdrant 연결은 gRPC 6334 포트를 사용합니다. 가이드 검색에는 키 외에 Qdrant와 게시된 가이드 색인이 필요합니다. Qdrant를 설정하지 않은 코치는 보고서 자료만 사용합니다.

Compose에서 `CHAT_PROVIDER=openai`를 선택하면 채팅도 Worker의 같은 OpenAI 키·주소를 사용합니다. Claude 채팅과 별도 OpenAI 임베딩을 함께 쓰려는 위 예시는 `CHAT_PROVIDER=anthropic`과 조합합니다.

### 6.4 Google Gemini 음성 전사 보정

[Google AI Studio 키 안내](https://ai.google.dev/gemini-api/docs/api-key)에 따라 Gemini API 키를 발급합니다. Gemini 키는 Google 로그인용 OAuth 클라이언트나 GCS 인증과 다른 자격입니다.

```dotenv
GEMINI_API_KEY=YOUR_GEMINI_KEY
STT_GEMINI_FIX=true
STT_GEMINI_MODEL=gemini-3.5-flash-lite
STT_GEMINI_TIMEOUT_S=20
```

`STT_GEMINI_MODEL`은 명시합니다. Compose의 기본값은 `gemini-3.5-flash-lite`이지만 Python 모듈의 기본값은 `gemini-2.5-flash`여서 직접 실행과 다릅니다. 모델 설정을 생략해 다른 모델로 호출하지 않도록 합니다.

보정은 기능 플래그와 해당 답변의 **외부 전사 처리 동의**가 모두 있을 때만 동작합니다. 현재 동의 버전은 `stt-gemini-google-free-v1`입니다. Google 무료 서비스의 입력·결과 이용과 사람 검토 가능성을 화면에 고지하며, 기존 동의는 다시 확인합니다. [제공자 약관](https://ai.google.dev/gemini-api/terms) · [개인정보 화면](../../../frontend/src/views/PrivacyView.vue)

### 6.5 소셜 로그인

[Google OIDC](https://developers.google.com/identity/openid-connect/openid-connect), [카카오 로그인 설정](https://developers.kakao.com/docs/ko/kakaologin/prerequisite), [네이버 로그인](https://developers.naver.com/docs/login/overview/overview.md)에서 애플리케이션을 등록합니다. 이 구현은 ID·secret 한 쌍과 출처 설정을 요구합니다. 두 키를 모두 비우면 해당 제공사가 비활성화됩니다.

```dotenv
AUTH_OAUTH_BASE_URL=http://127.0.0.1:5173
OIDC_CLIENT_ID=YOUR_GOOGLE_CLIENT_ID
OIDC_CLIENT_SECRET=YOUR_GOOGLE_CLIENT_SECRET
KAKAO_OAUTH_CLIENT_ID=YOUR_KAKAO_REST_API_KEY
KAKAO_OAUTH_CLIENT_SECRET=YOUR_KAKAO_CLIENT_SECRET
AUTH_COOKIE_SECURE=false
```

`AUTH_OAUTH_BASE_URL`은 경로·쿼리·끝의 슬래시가 없는 출처입니다. 제공사 콘솔에 같은 호스트·포트의 전체 콜백을 등록합니다.

| 제공사 | 로컬 예시 콜백 |
| --- | --- |
| Google | `http://127.0.0.1:5173/api/v1/auth/google/callback` |
| 카카오 | `http://127.0.0.1:5173/api/v1/auth/kakao/callback` |
| 네이버 | `http://127.0.0.1:5173/api/v1/auth/naver/callback` |

Google은 테스트 상태의 테스트 사용자를 등록하고, 카카오는 로그인·OpenID Connect와 닉네임 동의를 설정합니다. 네이버도 개발 상태의 테스터·검수 요건을 확인해야 합니다. 현재 네이버 공개 버튼은 숨긴 상태입니다.

운영 HTTPS에서는 출처를 운영 도메인으로 바꾸고 `AUTH_COOKIE_SECURE=true`를 사용합니다. `localhost`와 `127.0.0.1`은 같은 값으로 혼용하지 않습니다. [소셜 로그인 설정·검증](../../../docs/research/auth-01-social.md)

### 6.6 Compose와 직접 실행의 변수 대응

`.env`의 이름과 프로세스가 읽는 이름이 다른 항목입니다. Compose는 아래 매핑을 수행하지만, 직접 Gradle·Python을 실행할 때는 직접 적용해야 합니다.

| 기능 | Compose에서 읽는 .env 변수 | 실제 프로세스 변수 |
| --- | --- | --- |
| 임베딩 키 | `EMBEDDING_API_KEY`, 없으면 `OPENAI_API_KEY` | Worker `OPENAI_API_KEY` |
| 임베딩 주소 | `EMBEDDING_BASE_URL`, 없으면 `OPENAI_BASE_URL` | Worker `OPENAI_BASE_URL` |
| 가이드 검색 호스트 | `CHAT_QDRANT_HOST` | Worker `QDRANT_HOST` |
| 코치 활성화 | `CHAT_ANSWER_WORKER` | API `CHAT_ANSWER_WORKER`, Worker `WORKER_CHAT_ENABLED` |
| 공고 AI 활성화 | `PREPARATION_ANALYSIS` | API `PREPARATION_ANALYSIS_ENABLED`, Worker `WORKER_PREPARATION_ENABLED` |
| 실제 답변 평가 | ai-worker 서비스가 true로 지정 | Worker `WORKER_EVALUATE_ENABLED=true` |
| GMS 전사 대체 키 | `OPENAI_API_KEY` | Vision `GMS_KEY`. `GEMINI_API_KEY`가 우선 |
| API 결과 수신 | api 서비스가 true로 지정 | API `ANALYSIS_RABBIT_RESULTSLISTENERENABLED=true` |

예를 들어 **Worker를 직접 실행하는 터미널**에서는 .env 로드 뒤 다음 값을 적용합니다. 이 예시는 Claude와 직접 OpenAI 임베딩 조합입니다.

```powershell
$env:WORKER_EVALUATE_ENABLED = 'true'
$env:WORKER_CHAT_ENABLED = $env:CHAT_ANSWER_WORKER
$env:WORKER_PREPARATION_ENABLED = $env:PREPARATION_ANALYSIS
$env:QDRANT_HOST = '127.0.0.1'
$env:OPENAI_API_KEY = $env:EMBEDDING_API_KEY
$env:OPENAI_BASE_URL = $env:EMBEDDING_BASE_URL
.\backend\gradlew.bat -p backend :ai-worker:bootRun
```

API를 직접 실행하는 터미널에도 `PREPARATION_ANALYSIS_ENABLED`와 결과 수신 플래그를 맞춥니다. 실제 Vision 실행에는 API와 같은 `VISION_TICKET_SECRET`·`INTERNAL_API_TOKEN`과 `API_BASE_URL`이 필요합니다. 자세한 실행은 [Vision 안내](../../../vision/experiments/README.md)와 [배포 안내](../../../docs/deploy-gce.md)를 따릅니다.

### 6.7 GCS 인증과 버킷 적용

현재 [MediaStorage](../../../backend/api/src/main/java/com/interviewcoach/api/media/MediaStorage.java)는 API 키 대신 **GCE 메타데이터의 서비스 계정 단기 토큰**, 또는 개발 시 명시한 `MEDIA_GCS_ACCESS_TOKEN`을 사용합니다. 서비스 계정 JSON 파일을 `GOOGLE_APPLICATION_CREDENTIALS`에 넣는 방식은 이 클래스에서 읽지 않습니다.

1. 비공개 개발·운영 버킷과 API 서버용 서비스 계정을 준비합니다.
2. GCE에서는 해당 계정을 VM에 연결하고 버킷의 생성·읽기·삭제 권한과 서명 계정의 `iam.serviceAccounts.signBlob` 권한을 부여합니다.
3. Cloud Storage와 IAM Service Account Credentials API를 사용 가능하게 설정합니다.
4. 아래 버킷·서명자 값을 API 프로세스에 전달합니다. 서명자는 권한을 가진 서비스 계정 이메일입니다.

```dotenv
MEDIA_GCS_BUCKET=YOUR_PRIVATE_BUCKET
MEDIA_GCS_SIGNER=YOUR_SIGNER_SERVICE_ACCOUNT
```

이 변수는 기본 Compose에 자동으로 전달되지 않으므로, 저장소 루트의 Git 무시 대상 파일 `.env.gce-storage.yml`에 오버라이드를 둡니다.

```yaml
services:
  api:
    environment:
      MEDIA_GCS_BUCKET: ${MEDIA_GCS_BUCKET:?Set MEDIA_GCS_BUCKET}
      MEDIA_GCS_SIGNER: ${MEDIA_GCS_SIGNER:?Set MEDIA_GCS_SIGNER}
      MEDIA_GCS_ACCESS_TOKEN: ${MEDIA_GCS_ACCESS_TOKEN:-}
```

GCE에서는 토큰 값을 비워 두면 메타데이터를 사용합니다. 개발 PC에서 실제 GCS를 검증할 때는 본인 개발 프로젝트의 권한 있는 **단기 토큰**을 API 실행 환경에 전달합니다. 운영 키·운영 버킷을 로컬 개발에 재사용하지 않습니다. [GCS 권한·삭제 정책](../../../docs/research/media-01-gcs.md) · [GCE 서비스 계정](https://docs.cloud.google.com/compute/docs/access/create-enable-service-accounts-for-instances) · [IAM 서명 권한](https://docs.cloud.google.com/storage/docs/authentication/creating-signatures)

### 6.8 SSAFY GMS 호환 경로를 선택할 때

교육 계정의 GMS 이용 기간·크레딧·허용 모델을 확인한 뒤 아래처럼 설정합니다. 직접 OpenAI용 임베딩 키·주소가 있으면 Compose에서 우선하므로, GMS로 통일할 때는 해당 두 값을 비웁니다.

```dotenv
CHAT_PROVIDER=openai
OPENAI_API_KEY=YOUR_SSAFY_GMS_KEY
OPENAI_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1
CHAT_MODEL=gpt-4.1-mini
EMBEDDING_PROVIDER=openai
EMBEDDING_API_KEY=
EMBEDDING_BASE_URL=
```

이때 채팅 모델은 `CHAT_MODEL`을 사용하며 Anthropic 전용 `EVALUATE_MODEL` 분리는 적용되지 않습니다. Vision의 GMS 전사 경로를 쓸 때는 직접 실행에서 `GMS_KEY`를 전달하고, 직접 Google 키가 설정되어 있으면 그쪽이 우선합니다. 키·URL은 실행 서비스의 제공사와 짝을 맞춥니다. GMS 내부 발급 절차·현재 계정 한도는 이 저장소에서 관리하지 않습니다.

<a id="로컬에서-실행하기"></a>

## 7. 로컬 실행과 설정 반영

### 7.1 개발 환경과 .env 로드

JDK 21, Node 24.12 이상인 24.x, Docker Desktop의 Linux 컨테이너가 필요합니다. Windows에서는 Gradle Wrapper와 `npm.cmd`를 사용합니다.

PowerShell에서 API·Worker를 실행할 때, 저장소 루트에서 다음 로더로 .env를 현재 프로세스에 적용합니다. 값은 출력하지 않으며 예제 파일은 `KEY=value` 한 줄 형식을 사용합니다. 값 안의 `#`를 보존하기 위해 인라인 주석은 넣지 않습니다.

```powershell
Get-Content -LiteralPath .env | ForEach-Object {
    if ($_ -match '^\s*([A-Z][A-Z0-9_]*)=(.*)$') {
        $taskEnvName = $Matches[1]
        $taskEnvValue = $Matches[2].Trim()
        if ($taskEnvValue.Length -ge 2 -and (
            ($taskEnvValue.StartsWith('"') -and $taskEnvValue.EndsWith('"')) -or
            ($taskEnvValue.StartsWith("'") -and $taskEnvValue.EndsWith("'"))
        )) {
            $taskEnvValue = $taskEnvValue.Substring(1, $taskEnvValue.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($taskEnvName, $taskEnvValue, 'Process')
    }
}
```

### 7.2 외부 API 없이 DB·영상·기록 확인

`.env`에 아래 로컬 DB·RabbitMQ 값을 준비합니다. 비밀번호는 로컬에서 정한 값으로 바꿉니다. 실제 AI Worker와 구분한 개발 DB·큐에서 Mock을 실행하는 절차는 [Mock 면접 안내](../../../docs/research/mock-interview.md)를 따릅니다.

```dotenv
MYSQL_DATABASE=interview
MYSQL_USER=interview
MYSQL_PASSWORD=YOUR_LOCAL_DB_PASSWORD
MYSQL_PORT=13306
MYSQL_URL=jdbc:mysql://127.0.0.1:13306/interview?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true
RABBITMQ_HOST=127.0.0.1
RABBITMQ_USER=interview
RABBITMQ_PASSWORD=YOUR_LOCAL_RABBITMQ_PASSWORD
AUTH_COOKIE_SECURE=false
```

첫 번째 PowerShell에서 .env 로드 뒤 실행합니다. JWT 값이 없으면 실행 프로세스용 값을 생성합니다.

```powershell
if (-not $env:JWT_SIGNING_KEY) {
    $taskJwtBytes = New-Object byte[] 32
    $taskRng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $taskRng.GetBytes($taskJwtBytes)
        $env:JWT_SIGNING_KEY = [Convert]::ToBase64String($taskJwtBytes).TrimEnd('=').Replace('+','-').Replace('/','_')
    } finally {
        $taskRng.Dispose()
    }
}
$env:SPRING_PROFILES_ACTIVE = 'mock-interview'
$env:AUTH_COOKIE_SECURE = 'false'
$env:SERVER_ADDRESS = '127.0.0.1'
docker compose --env-file .env -f infra/compose/compose.local.yml up -d --wait
.\backend\gradlew.bat -p backend :api:bootRun
```

두 번째 PowerShell에서 프론트를 실행합니다.

```powershell
Set-Location frontend
$env:VITE_MOCK_INTERVIEW = 'true'
npm.cmd ci
npm.cmd run dev -- --host 127.0.0.1 --strictPort
```

- 프론트: http://127.0.0.1:5173/
- API health: http://127.0.0.1:8080/actuator/health
- 로컬 DB: `127.0.0.1:13306`, 기본 DB·사용자 `interview`

이메일 가입 → 질문 준비 → 촬영 또는 MP4 → 피드백 → 면접 마치기 → 기록 재조회 순서로 확인합니다. Mock 전사와 피드백은 합성 예시이며, 영상과 기록은 로컬에 저장합니다. 외부 AI 키와 GCS 없이 이 경로를 사용합니다.

### 7.3 실제 AI를 쓰는 Compose 구성

6장의 키·버킷·동의·공유 비밀값을 준비하고 [GCE 배포 안내](../../../docs/deploy-gce.md)의 파일 조합을 사용합니다. 신규 개발 구성의 예시는 다음과 같습니다.

```powershell
docker compose --env-file .env -f infra/compose/compose.local.yml -f infra/compose/compose.gce.yml -f .env.gce-storage.yml --profile ai config --quiet
docker compose --env-file .env -f infra/compose/compose.local.yml -f infra/compose/compose.gce.yml -f .env.gce-storage.yml --profile ai up -d --build --wait
```

`GCE_SITE_ADDRESS`에는 사용할 출처를 넣습니다. 로컬 gateway를 쓸 때는 `http://127.0.0.1`, `GCE_BIND_ADDRESS=127.0.0.1`, `GCE_HTTP_PORT=18088`을 정해 `http://127.0.0.1:18088`로 접속할 수 있습니다. 이 경우 OAuth 출처·콜백도 5173 예시 대신 18088로 일치시킵니다.

`JWT_SIGNING_KEY`, `VISION_TICKET_SECRET`, `INTERNAL_API_TOKEN`은 서비스 내부 인증용으로 로컬에서 생성하는 값이며 외부 제공자 API 키가 아닙니다. API와 Vision의 공유값을 동일하게 전달합니다.

### 7.4 변경한 키를 실행 프로세스에 반영

- Gradle·Python 직접 실행: 해당 터미널에 .env를 다시 로드하고 서비스를 재시작합니다.
- Compose: 같은 파일·프로필 조합으로 영향받는 서비스를 다시 생성합니다. `docker compose restart`만으로 바뀐 환경 변수가 반영되는 것으로 판단하지 않습니다.
- Claude·임베딩 변경은 Worker, Gemini 변경은 Vision, OAuth·GCS 변경은 API가 대상입니다. 기능 플래그가 API·Worker에 걸쳐 있으면 둘 다 맞춥니다.
- 실제 운영은 [배포 문서](../../../docs/deploy-gce.md)의 현재 오버라이드 파일을 먼저 확인합니다. 새 개발 예제를 기존 운영 구성에 그대로 덮어쓰지 않습니다.
- 종료는 사용한 Compose 조합의 `down`으로 서비스만 내립니다. 기존 데이터 볼륨은 유지합니다.

## 8. 검증 결과와 실측

### 기능·문서 검증

프론트는 `npm.cmd run typecheck`, `npm.cmd test`, `npm.cmd run build`를 사용합니다. 백엔드는 저장소 Wrapper로 검사하며, 실제 DB·브로커 및 외부 모델을 쓰는 선택 검사는 각 연구 문서의 환경 설정을 따릅니다.

```powershell
.\backend\gradlew.bat -p backend test
Set-Location frontend
npm.cmd run typecheck
npm.cmd test
npm.cmd run build
```

[GitHub Actions](../../../.github/workflows/env01.yml)는 backend·frontend·vision 검사와 빌드를 수행합니다. 운영 배포는 자동 CI 배포가 아니라 별도의 승인·배포 절차입니다. [소유권 검사](../../../backend/api/src/test/java/com/interviewcoach/api/session/OwnershipIntegrationTest.java)는 타인 객체 접근을 통합 검증합니다.

12-23 별도 DB 제출물 검증에서는 새 MySQL 8.4.7에 Flyway V1~V10을 적용하고, Schema.sql·SeedData.sql로 다른 빈 DB를 복원해 구조·초기 데이터 44행·외래 키 70개의 고아 참조 0건을 확인했습니다. 한글·정상 참조와 UNIQUE·CHECK·FK·트리거 거절, Flyway baseline 10 처리도 검사했습니다. 상세 실행·범위는 DB 제출 패키지의 `DB_README.md`에 있습니다.

### 성능·품질 실측

아래는 기존 실행 기록의 조건별 결과입니다. 모델과 경로가 다른 측정을 현재 구성의 보장값으로 사용하지 않습니다.

| 항목 | 결과 | 측정 조건·근거 |
| --- | --- | --- |
| MP4 제출 → 전체 보고서 | 24.84·25.17·26.02초 | 111초 팀 촬영 영상, 운영 GCE e2-standard-4, 공개 HTTPS, 단독 3회, Claude Haiku 4.5, GCS 포함. [MP4 측정](../../../docs/research/media-02-mp4.md) |
| 동시 전체 흐름 | 1·2·3명 최대 22.9·51.0·118.4초, 4명 중 1명 SERVER_BUSY | 120초 합성 답변 동시 시작, 운영 VM의 별도 스택, Haiku 평가, 원본 로컬 디스크, Gemini 보정 끔. GCS·현재 Sonnet/Gemini 조합은 제외. [부하 3차](../../../docs/research/perf-01-load.md) |
| 실제 면접 음성 전사 | 조각 CER 16.1%, 통째 19.5% | 43분 9구간, 여러 화자, 기준은 녹음 앱 자동 전사이며 사람 정답이 아님. [전사 비교](../../../docs/research/perf-01-load.md) |
| 낭독 음성 전사 | 조각 CER 16.0%, 통째 11.4% | FLEURS 한국어 30문장×3묶음. 낭독은 통째가 더 나았음. [AI-01 9차](../../../docs/research/ai-01-timing.md) |
| RAG 코치 | 근거 있는 응답 19/24, 근거 없는 질문 거절 12/12 | Haiku 4.5, 팀 작성 질문·자료 36개, 1회. [RAG 평가](../../../docs/research/rag-eval.md) |
| 비언어 일부 검증 | 미소 F1 0.86, 가로 시선 각도 오차 2.9° | DISFA 별도 3명 / MPIIFaceGaze 5명 750장·사람별 보정. 전체 행동 정확도가 아님. [비언어 검증](../../../docs/research/ai-02-behavior.md) |

처음에는 단일 사용자 측정으로 동시 20명도 가능하다고 추정했으나 운영 VM 부하 실측으로 그 판단을 정정했습니다. 현재 실시간 동시 제한 3은 임시값이며, 새 모델·보정·실제 네트워크를 포함한 재측정이 필요합니다.

## 9. 제약과 향후 과제

- **동의 검사**: 공고 분석 EXTERNAL_LLM, 코치 CHAT_AI, 음성 보정 최신 EXTERNAL_STT는 검사합니다. 답변 평가 작업 생성의 EXTERNAL_LLM 동의 검사는 후속입니다.
- **모델·성능**: Sonnet 채점·Google 직접 보정 조합의 실제 면접 전체 경로, 5분 답변과 동시 사용 재측정이 남아 있습니다.
- **평가 신뢰성**: 팀 기준의 모델 비교와 근거 검증은 수행했으나 충분한 사람 채점 데이터와 일치 검증은 남아 있습니다.
- **행동 관측**: 미소·가로 시선 일부를 검증했습니다. 세로 시선·몸 흔들림·머리·안경 접촉 등 전체 행동의 실제 면접 품질과 비교 문턱값은 검증 전입니다.
- **플랫폼**: 웹캠·마이크·모바일 브라우저와 실제 제공사 계정의 전체 로그인 흐름은 장비·계정별 확인이 필요합니다.
- **남은 기능**: 전사 정정 후 재평가, 탐지 오류 사용자 검수 입력, 소셜 계정 연결·해제 일부, 비밀번호 재설정 메일은 후속입니다.
- **외부 의존성**: 키의 권한·한도, GCS IAM, 모델 제공 상태와 외부 데이터 이용 조건을 확인해야 실제 경로가 동작합니다.

세부 상태는 [REQUIREMENTS](../../../docs/REQUIREMENTS.md), 알려진 약점은 [HANDOFF](../../../docs/HANDOFF.md)에 유지합니다.

## 10. 역할 분담과 제출 산출물

### 역할 분담

| 담당 | 수행 내용 |
| --- | --- |
| 김진영 | Vision·STT·비언어 관측, AI Worker의 평가·꼬리질문·RAG·비교, 프롬프트·모델·부하 실측 |
| 이승규 | Vue 화면·촬영·업로드·기록, Spring API 인증·세션·보고서, DB 설계와 GCS 저장 |
| 공동 | 서비스 간 계약, 메시지 파이프라인, GCE 배포·운영과 통합 검증 |

역할과 리뷰 경계는 [TEAM](../../../TEAM.md)·[AGENTS](../../../AGENTS.md)를 따릅니다. 한 작업마다 브랜치·PR을 사용하고 공유 경로는 상대 검토 뒤 squash merge합니다. 설계와 달라진 내용은 노션 원본보다 [CHANGES](../../../docs/spec/CHANGES.md)에 먼저 기록합니다.

### 산출물과 근거

| 산출물 | 저장소 자료 |
| --- | --- |
| 설계·발표 증빙 PDF | [PDF 6종](../../../docs/제출물/발표증빙자료/): 요구사항·유즈케이스·ERD·WBS·간트·Figma 14화면 설계서, 총 52쪽 |
| 발표 자료 | [면뽀 발표 PPTX](../../../docs/제출물/발표자료/면뽀%20—%20AI%20면접%20연습%20코치.pptx), 16슬라이드 |
| 최종 보고서 보관본 | [최종보고서/README.md](../../../docs/제출물/최종보고서/README.md). 저장소 최상단 README와 같은 본문이며 위치에 맞춰 링크를 조정했습니다. |
| 기획·요구사항 | [기획서](../../../docs/PROPOSAL.md), [요구·완료 증거](../../../docs/REQUIREMENTS.md), [공식 제출 대응](../../../docs/deliverables/README.md) |
| 유즈케이스·화면 | [유즈케이스·화면–API](../../../docs/deliverables/usecase.md), [화면 설계 원본 링크](../../../docs/spec/README.md), [설계 변경](../../../docs/spec/CHANGES.md). 별도 화면설계 PDF는 사용자 지정 Figma 14개 보관 화면 기준입니다. |
| ERD·DB | [Schema.sql](../../../docs/제출물/DB스키마/Schema.sql) · [SeedData.sql](../../../docs/제출물/DB스키마/SeedData.sql) · [DB_README.md](../../../docs/제출물/DB스키마/DB_README.md), [ERD](../../../docs/deliverables/erd.md)·[Flyway 원본](../../../backend/api/src/main/resources/db/migration/) |
| WBS·간트 | [WBS](../../../docs/deliverables/wbs.md), [간트차트](../../../docs/deliverables/gantt.md) |
| 구조·알고리즘 | [폴더·서비스](../../../docs/STRUCTURE.md), [클래스 다이어그램](../../../docs/deliverables/class-diagram.md), [알고리즘](../../../docs/deliverables/algorithms.md), [서비스 계약](../../../contracts/) |
| 외부 API·생성형 AI | 이 README 5~7장, [외부 API 설정 확인 근거](../../../docs/research/external-api-setup.md) |
| 검증 | [검증 보고서](../../../docs/deliverables/verification-report.md), [연구 기록](../../../docs/research/), [운영 배포 기록](../../../docs/deploy-gce.md) |
| 활용 데이터 | [팀 작성 가이드](../../../backend/ai-worker/src/main/resources/knowledge/seed/), [초기 게시 V8](../../../backend/api/src/main/resources/db/migration/V8__report_chat_seed_knowledge.sql), [합성 샘플](../../../frontend/src/features/sample/sampleReport.ts) |

설계 PDF 6종, DB 파일 3종, 발표 PPTX와 최종 보고서 사본은 [docs/제출물](../../../docs/제출물/README.md)에 정리했습니다. 지정 이름의 전체 제출 ZIP, lab.ssafy.com 업로드 완료는 [제출 목록](../../../docs/deliverables/README.md)에서 별도로 확인합니다.
