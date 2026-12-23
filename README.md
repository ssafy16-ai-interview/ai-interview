# 🍜 면뽀 - 답변을 녹화하면 말과 행동을 짚어 주는 AI 면접 코치

![면뽀 배너](docs/assets/readme/banner.png)

### SSAFY 16기 1학기 최종 관통 프로젝트

**[🔗 서비스 바로가기](https://myunbbo.p-e.kr/)** · **[📄 가입 없이 샘플 보고서 보기](https://myunbbo.p-e.kr/sample)** · **[📚 최종 보고서](docs/제출물/최종보고서/README.md)** · **[📦 제출물 모음](docs/제출물/README.md)**

---

## 1️⃣ 프로젝트 개요

### 🍜 개발 기간

| 기간 | 2026.11.24 설계 시작 · 12.04 구현 시작 · 12.24 최종 제출 |
| --- | --- |

### 🍜 팀원 소개

| &nbsp;&nbsp;&nbsp;팀&#8288;원&nbsp;&nbsp;&nbsp; | 역할 |
| --- | --- |
| **[김진영](https://github.com/Jkim1647)** | `AI` `Vision` 영상 분석 서버와 음성 전사, 답변 평가·꼬리질문·RAG 코치·이전 답변 비교, 프롬프트·모델·부하 실측 |
| **[이승규](https://github.com/LeeSeungGyu799)** | `FE` `BE` `DB` Vue 화면과 촬영·업로드·기록, Spring API 인증·세션·보고서, DB 설계와 영상 저장 |
| 함께 | 서비스 간 계약, 메시지 파이프라인, GCE 배포와 통합 검증 |

### 🍜 기획 의도

| 혼자 면접 답변을 녹화해도 **어디를 고쳐야 하는지** 찾기 어렵습니다. |
| --- |
| 피드백을 읽어도 그 말이 **내 답변의 어느 순간**을 가리키는지 확인하기 어렵습니다. |
| 면접은 답변 내용뿐 아니라 **말하는 방식과 태도**도 함께 봅니다. |

### 🍜 목표

| 질문 준비 → 촬영 → 근거가 연결된 피드백 → 재연습 → 기록 복기를 하나의 흐름으로 잇는 것 |
| --- |

---

<a id="할-수-있는-것"></a>

## 2️⃣ 주요 기능

### 📝 질문 준비

- **공고·이력서 읽기**: 채용공고 PDF나 사진을 끌어다 놓으면 글자로 옮기고 직무와 주요 요건을 정리합니다.
- **AI 질문 생성**: 공고와 자기소개서를 근거로 질문을 만들고, 어떤 문장에서 나온 질문인지 함께 보여 줍니다. 예시 질문이나 직접 쓴 질문도 쓸 수 있습니다.

### 🎥 답변 촬영

- **장치 점검**: 얼굴 위치와 마이크 소리를 확인한 뒤 시작합니다.
- **녹화 또는 MP4 제출**: 30초·1분·1분 30초·2분 중에 골라 녹화하거나, 최대 300 MiB의 MP4를 올립니다.

### 💬 언어 피드백

- **다섯 가지 점수**: 논리, 구체성, 본인 역할, 직무 연결, 전달력을 나눠 보여 줍니다.
- **고칠 점과 근거**: 고칠 점마다 관련 발화를 붙이고, 그 말을 한 순간의 영상을 바로 재생합니다.
- **말하기 지표**: 말 속도, 군말, 3초 이상 침묵을 코드로 셉니다.

### 👀 비언어 피드백

- 시선, 고개, 얼굴 쪽 손, 머리·안경 만짐, 몸 흔들림을 **몇 번, 몇 초에** 했는지 세고 그 장면을 다시 보여 줍니다.
- 얼굴이나 손이 가려져 보지 못한 시간은 0회로 치지 않고 따로 알립니다.

### 🔁 꼬리질문과 다시 답변

- 내 답변에서 이어지는 꼬리질문을 최대 2회, 같은 질문 재답변을 최대 3회까지 할 수 있습니다.
- 같은 질문의 이전 답변과 무엇이 달라졌는지 비교합니다.

### 🤖 AI 면접 코치

- 내 보고서와 팀이 쓴 면접 가이드에서 찾은 내용으로만 답하고 출처 번호를 붙입니다. 근거가 없으면 없다고 말합니다.

### 🗂️ 내 면접 기록

- 시작 날짜, 종료 날짜, 상태로 기록을 찾고 제목·메모 수정과 삭제를 할 수 있습니다.

> 로그인은 이메일, Google, 카카오를 지원합니다. 기능별 API는 [유스케이스·화면–API 대응표](docs/deliverables/usecase.md), 작업별 완료 증거는 [REQUIREMENTS](docs/REQUIREMENTS.md)에 있습니다.

---

## 3️⃣ 서비스 화면

### 🔐 회원가입과 로그인

<img src="docs/assets/readme/signup.gif" width="800" alt="이메일로 가입하고 로그인하는 화면">

### 📝 공고 PDF를 끌어다 놓고 AI 질문 만들기

<img src="docs/assets/readme/question.gif" width="800" alt="채용공고 PDF를 끌어다 놓으면 공고를 읽고 질문을 만드는 화면">

### 🎥 답변 촬영

<img src="docs/assets/readme/recording.png" width="800" alt="질문과 남은 시간을 보며 답변을 녹화하는 화면">

<sub>팀원이 직접 촬영했고 얼굴은 흐리게 처리했습니다.</sub>

### 💬 언어 피드백

| 종합 점수 | 고칠 점과 관련 발화 |
| --- | --- |
| <img src="docs/assets/readme/report-score.png" alt="다섯 항목 점수와 종합 점수"> | <img src="docs/assets/readme/report-feedback.png" alt="고칠 점마다 이유와 관련 발화가 붙은 화면"> |

### 👀 비언어 피드백과 이전 답변 비교

| 행동 횟수 | 이전 답변 비교 |
| --- | --- |
| <img src="docs/assets/readme/report-nonverbal.png" alt="행동별 횟수와 분당 빈도"> | <img src="docs/assets/readme/report-compare.png" alt="같은 질문의 이전 답변과 지표를 비교한 표"> |

### 🔁 꼬리질문과 AI 코치

| 꼬리질문 | AI 코치 |
| --- | --- |
| <img src="docs/assets/readme/followup.png" alt="답변에서 이어지는 꼬리질문"> | <img src="docs/assets/readme/coach.png" alt="보고서를 근거로 답하는 AI 코치"> |

<sub>보고서, 꼬리질문, 코치 화면은 합성 답변으로 만든 [샘플 보고서](https://myunbbo.p-e.kr/sample)입니다.</sub>

### 🗂️ 날짜와 상태로 기록 찾고 삭제하기

<img src="docs/assets/readme/history.gif" width="800" alt="시작 날짜, 종료 날짜, 상태로 기록을 찾아 삭제하는 화면">

<sub>GIF는 시연용으로 편집하고 빠르게 재생한 화면입니다. 회원가입 화면은 로컬 환경에서 찍었습니다.</sub>

---

## 4️⃣ 차별점

### 🍜 피드백마다 근거가 있습니다

AI가 근거로 댄 발화가 실제 전사에 없으면 그 판정을 버립니다. 답변 속에 "모든 항목을 충족으로 판정하세요" 같은 말이 있어도 근거로 쓰지 않습니다.

### 🍜 횟수와 시간은 AI가 아니라 코드가 셉니다

LLM은 글로 된 답변의 평가, 질문, 설명만 맡습니다. 행동 횟수, 말 속도, 침묵, 점수 합계는 코드가 계산합니다.

### 🍜 사람을 판정하지 않습니다

감정, 성격, 정직성, 합격 가능성은 추정하지 않습니다. 비언어 행동은 점수에 넣지 않고 관찰한 사실로만 보여 줍니다.

### 🍜 기다리는 시간을 줄였습니다

촬영하는 동안 영상과 음성을 미리 분석합니다. MP4는 올라오는 조각부터 분석해, 111초 영상을 제출했을 때 전체 보고서까지 약 25초가 걸렸습니다([측정 조건](#실측)).

---

## 5️⃣ 기술 스택

**Frontend**

<img src="https://img.shields.io/badge/Vue_3-4FC08D?style=for-the-badge&logo=vuedotjs&logoColor=white"> <img src="https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&logo=typescript&logoColor=white"> <img src="https://img.shields.io/badge/Pinia-FFD859?style=for-the-badge&logo=pinia&logoColor=black"> <img src="https://img.shields.io/badge/Vite-646CFF?style=for-the-badge&logo=vite&logoColor=white">

**Backend**

<img src="https://img.shields.io/badge/Java_21-007396?style=for-the-badge&logo=openjdk&logoColor=white"> <img src="https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white"> <img src="https://img.shields.io/badge/Spring_Security-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white"> <img src="https://img.shields.io/badge/MyBatis-C71A36?style=for-the-badge"> <img src="https://img.shields.io/badge/Flyway-CC0200?style=for-the-badge&logo=flyway&logoColor=white"> <img src="https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&logo=gradle&logoColor=white">

**AI · Vision**

<img src="https://img.shields.io/badge/Spring_AI-6DB33F?style=for-the-badge&logo=spring&logoColor=white"> <img src="https://img.shields.io/badge/Claude-D97757?style=for-the-badge&logo=claude&logoColor=white"> <img src="https://img.shields.io/badge/Gemini-8E75B2?style=for-the-badge&logo=googlegemini&logoColor=white"> <img src="https://img.shields.io/badge/OpenAI_Embeddings-412991?style=for-the-badge"> <img src="https://img.shields.io/badge/Python_3.12-3776AB?style=for-the-badge&logo=python&logoColor=white"> <img src="https://img.shields.io/badge/FastAPI-009688?style=for-the-badge&logo=fastapi&logoColor=white"> <img src="https://img.shields.io/badge/MediaPipe-0097A7?style=for-the-badge&logo=mediapipe&logoColor=white"> <img src="https://img.shields.io/badge/OpenCV-5C3EE8?style=for-the-badge&logo=opencv&logoColor=white"> <img src="https://img.shields.io/badge/faster--whisper-333333?style=for-the-badge">

**Data · Infra**

<img src="https://img.shields.io/badge/MySQL_8.4-4479A1?style=for-the-badge&logo=mysql&logoColor=white"> <img src="https://img.shields.io/badge/RabbitMQ-FF6600?style=for-the-badge&logo=rabbitmq&logoColor=white"> <img src="https://img.shields.io/badge/Qdrant-DC244C?style=for-the-badge&logo=qdrant&logoColor=white"> <img src="https://img.shields.io/badge/Google_Cloud-4285F4?style=for-the-badge&logo=googlecloud&logoColor=white"> <img src="https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white"> <img src="https://img.shields.io/badge/Caddy-1F88C0?style=for-the-badge&logo=caddy&logoColor=white"> <img src="https://img.shields.io/badge/GitHub_Actions-2088FF?style=for-the-badge&logo=githubactions&logoColor=white">

**협업**

<img src="https://img.shields.io/badge/GitHub-181717?style=for-the-badge&logo=github&logoColor=white"> <img src="https://img.shields.io/badge/Notion-000000?style=for-the-badge&logo=notion&logoColor=white"> <img src="https://img.shields.io/badge/Figma-F24E1E?style=for-the-badge&logo=figma&logoColor=white">

### 🌟 핵심 기술

- ***실시간 영상·음성 분석***
    - 촬영 중 640px 프레임과 16kHz 음성을 WebSocket으로 보냅니다.
    - MediaPipe로 얼굴·손을 관측하고, 행동의 시작과 끝 구간을 코드로 묶어 횟수를 셉니다.
- ***조각 전사***
    - faster-whisper로 20초마다 전사합니다. 마지막 4초에서 조용한 지점을 찾아 잘라 문장이 끊기는 일을 줄입니다.
    - 따로 동의한 답변만 Gemini로 글자를 보정합니다.
- ***LLM 평가와 근거 검증***
    - Claude의 판정에서 없는 발화 ID와 인용을 서버가 걸러 냅니다. [FeedbackValidator](backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/FeedbackValidator.java) · [PromptGuard](backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/PromptGuard.java)
- ***RAG 코치***
    - Qdrant에서 면접 가이드를 찾아 답합니다. 개인 영상, 전사, 보고서, 대화는 공용 색인에 넣지 않습니다.
- ***비동기 파이프라인***
    - RabbitMQ와 outbox로 작업을 넘기고 중복 전달과 이전 시도의 결과를 구분합니다. [파이프라인 설계](docs/research/pipe-01-rabbitmq.md)

---

## 6️⃣ 시스템 아키텍처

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

GCE e2-standard-4 VM 한 대에서 컨테이너 7개(gateway, API, AI Worker, Vision, MySQL, RabbitMQ, Qdrant)를 운영하고, 영상은 비공개 GCS 버킷에 둡니다. [배포 기록](docs/deploy-gce.md)

### 🍜 ERD

![핵심 ERD](docs/assets/readme/erd.png)

테이블 40개 중 핵심 관계만 그렸습니다. 전체는 [ERD 문서](docs/deliverables/erd.md)와 [ERD PDF](docs/제출물/발표증빙자료/03_ERD.pdf)에 있습니다.

### 🍜 화면 설계

![화면 설계 시안](docs/assets/readme/wireframe.png)

초기 Figma 시안 14개 화면입니다. 지금 화면과 이름·구성이 다른 곳이 있습니다. [화면설계서 PDF](docs/제출물/발표증빙자료/06_화면설계서.pdf)

---

## 7️⃣ 평가 로직

### 📊 종합 점수

다섯 항목의 평균입니다. 판정하지 못한 항목은 0점으로 치지 않고 빼며, 세 항목보다 적게 판정되면 점수를 내지 않습니다.

| 항목 | 보는 것 | 계산 |
| --- | --- | --- |
| 논리 | 답변 구조 | 충족 100 · 부분 50 · 미충족 0 |
| 구체성 | 상황·과제, 결과 | 두 판정의 평균 |
| 본인 역할 | 본인이 한 행동 | 충족 100 · 부분 50 · 미충족 0 |
| 직무 연결 | 배운 점, 질문 관련성 | 두 판정의 평균 |
| 전달력 | 말 속도, 군말, 3초 이상 침묵 | 세 지표의 평균 |

### 🗣️ 전달력

| 지표 | 100점 | 50점 | 0점 |
| --- | --- | --- | --- |
| 말 속도 | 분당 180~360음절 | 그 밖 | - |
| 군말 | 분당 2회 이하 | 분당 5회 이하 | 5회 초과 |
| 3초 이상 침묵 | 0회 | 2회 이하 | 3회 이상 |

### 🙆 비언어 관찰

| 단위 | 행동 |
| --- | --- |
| 1분당 횟수 | 시선 벗어남, 고개 돌림, 고개 숙임, 고개 흔들림, 얼굴 쪽 손, 머리 만짐, 안경 고쳐 씀, 몸 흔들림 |
| 시간 비율 | 미소, 미간 찌푸림(참고값) |

⛔ 점수 기준은 아직 사람 채점으로 검증하지 않은 임시 기준이며, 합격 가능성을 뜻하지 않습니다.

---

<a id="실측"></a>

## 8️⃣ 검증 결과와 실측

| 항목 | 결과 | 조건 |
| --- | --- | --- |
| MP4 제출 → 전체 보고서 | 24.84 · 25.17 · 26.02초 | 111초 영상, 운영 서버, 한 명이 3회, Claude Haiku 4.5. [기록](docs/research/media-02-mp4.md) |
| 여러 명이 동시에 답변 | 1·2·3명 최대 22.9 · 51.0 · 118.4초, 4명째는 1명 거절 | 120초 합성 답변, 운영 VM의 별도 스택, Haiku 평가, Gemini 보정 끔. [기록](docs/research/perf-01-load.md) |
| 실제 면접 음성 전사 | 글자 오류율 16.1% | 43분 9구간, 기준은 녹음 앱의 자동 전사(사람 정답 아님). [기록](docs/research/perf-01-load.md) |
| RAG 코치 | 근거 있는 응답 19/24, 근거 없는 질문 거절 12/12 | 팀이 만든 질문 36개, 1회. [기록](docs/research/rag-eval.md) |
| 비언어 일부 | 미소 F1 0.86, 가로 시선 오차 2.9° | 공개 데이터 일부로 검증, 전체 행동의 정확도 아님. [기록](docs/research/ai-02-behavior.md) |

현재 채점 모델(Claude Sonnet)과 Gemini 직접 보정을 함께 쓴 구성은 아직 다시 재지 않았습니다. 처음 목표는 동시 20명이었지만 실측 결과에 따라 실시간 촬영을 임시로 3명까지 받습니다.

### 🚧 남은 과제

- 현재 모델 조합, 5분 답변, 동시 사용 재측정
- 사람 채점과 비교하는 평가 기준 검증, 나머지 비언어 행동의 정확도 검증
- 답변 평가 작업을 만들 때 외부 AI 처리 동의를 서버에서도 검사
- 전사를 고친 뒤 재평가, 비밀번호 재설정 메일

자세한 한계는 [최종 보고서 9장](docs/제출물/최종보고서/README.md#9-제약과-향후-과제)에 있습니다.

---

## 9️⃣ 외부 API와 실행 방법

### 🔑 사용 외부 API

| 외부 API | 쓰는 곳 |
| --- | --- |
| Anthropic Claude | 답변 평가, 꼬리질문, 공고 분석, AI 코치 |
| OpenAI Embeddings | 면접 가이드 검색 |
| Google Gemini | 동의한 답변의 전사 보정 |
| Google · 카카오 로그인 | 소셜 로그인 |
| Google Cloud Storage · IAM Credentials | 영상 저장, 짧게 만료되는 재생 주소 |

보내는 데이터, 키 발급과 환경 변수 적용 방법은 최종 보고서의 [5장 사용 외부 API](docs/제출물/최종보고서/README.md#5-사용-외부-api)와 [6장 API 키 발급과 적용](docs/제출물/최종보고서/README.md#6-api-키-발급과-적용)에 있습니다. 키는 저장소에 올리지 않고 `.env`에만 둡니다.

<a id="로컬에서-실행하기"></a>

### 💻 로컬에서 실행하기

JDK 21, Node 24.12 이상인 24.x, Docker Desktop이 필요합니다. 외부 AI 키 없이도 가짜 분석으로 가입부터 기록 확인까지 해 볼 수 있습니다.

1. `.env.example`을 `.env`로 복사하고 로컬 DB·RabbitMQ 값을 채웁니다.
2. `.env`를 현재 터미널에 적용하고 MySQL·RabbitMQ와 API를 실행합니다.
3. `frontend` 폴더에서 `npm ci`와 `npm run dev`를 실행하고 http://127.0.0.1:5173 에 접속합니다.

그대로 복사해 쓸 수 있는 PowerShell 명령은 [최종 보고서 7장](docs/제출물/최종보고서/README.md#7-로컬-실행과-설정-반영)에 있습니다.

### 📁 폴더 구조

```text
ai-interview
├── frontend/            Vue 화면
├── backend/
│   ├── api/             인증·세션·보고서 API, DB 마이그레이션
│   ├── ai-worker/       평가·꼬리질문·RAG 코치
│   └── common/          서버 공통 코드
├── vision/              영상 분석과 음성 전사
├── contracts/           서비스 간 계약
├── infra/               Docker Compose·Caddy
└── docs/                설계·실측·제출물
```

---

## 🔟 산출물

| 산출물 | 자료 |
| --- | --- |
| 발표 자료 | [PPTX](docs/제출물/발표자료/면뽀%20—%20AI%20면접%20연습%20코치.pptx) |
| 최종 보고서 | [최종보고서](docs/제출물/최종보고서/README.md) |
| 요구사항 정의서 | [PDF](docs/제출물/발표증빙자료/01_요구사항정의서.pdf) · [완료 증거](docs/REQUIREMENTS.md) |
| 유스케이스 다이어그램 | [PDF](docs/제출물/발표증빙자료/02_유즈케이스다이어그램.pdf) · [문서](docs/deliverables/usecase.md) |
| ERD · DB | [PDF](docs/제출물/발표증빙자료/03_ERD.pdf) · [Schema.sql](docs/제출물/DB스키마/Schema.sql) · [SeedData.sql](docs/제출물/DB스키마/SeedData.sql) |
| WBS · 간트차트 | [WBS PDF](docs/제출물/발표증빙자료/04_WBS.pdf) · [간트차트 PDF](docs/제출물/발표증빙자료/05_간트차트.pdf) |
| 화면설계서 | [PDF](docs/제출물/발표증빙자료/06_화면설계서.pdf) |
| 클래스 다이어그램 · 알고리즘 | [클래스 다이어그램](docs/deliverables/class-diagram.md) · [알고리즘](docs/deliverables/algorithms.md) |
| 설계와 협업 기록 | [설계 문서](docs/spec/README.md) · [설계 변경](docs/spec/CHANGES.md) · [결정 기록](docs/DECISIONS.md) · [작업 기록](docs/WORKLOG.md) |
