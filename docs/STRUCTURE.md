# STRUCTURE

## 지금 구조 (2026-12-04)

```
ai-interview/
├── AGENTS.md              작업 규칙 본문 (모든 AI 도구 공통, Codex 자동 인식)
├── CLAUDE.md              Claude Code용, AGENTS.md 를 불러옴
├── TEAM.md                팀 안내
├── README.md              프로젝트 소개
├── .env.example           환경 변수 이름 (값 없음)
├── .claude/
│   ├── settings.json      세션 시작 시 scripts/session_start.sh 실행
│   └── skills/            handoff(인수인계), review(읽기 전용 점검)
├── .github/pull_request_template.md
├── docs/                  WORKLOG, HANDOFF, REQUIREMENTS, DECISIONS, STRUCTURE, spec/, research/
└── scripts/               session_start.sh, check.sh, env_check.sh
```

## 목표 구조 (노션 08 아키텍처 기준, ENV-01에서 만든다)

```
ai-interview/
├── frontend/              Vue 3 · TypeScript · Vite · Vue Router · Pinia
│   └── src/{views,features/{interview,report,chat},shared,stores,api}
├── backend/               Gradle 멀티모듈 (Java 21, Spring Boot, MyBatis, Spring AI)
│   ├── api/               공개 REST·SSE, 인증, 소유권, 상태 전이, 결과 커밋
│   ├── ai-worker/         Spring AI 평가·꼬리질문·RAG 챗봇·지식 색인 (공개 Controller 없음)
│   └── common/            MyBatis Mapper, Outbox, Rabbit, S3 client
│       └── src/main/resources/db/migration/  V1~V5 SQL (노션 09-1에서 옮김)
├── vision/                Python FastAPI · MediaPipe · OpenCV · FFmpeg (범위 조정 시 변경)
└── infra/
    └── docker-compose.yml MySQL 8.4 · RabbitMQ · Qdrant (로컬 개발용)
```

목표 구조는 아직 만들지 않았다. 만들면 위 「지금 구조」를 고친다.

## 환경 변수

이름은 `.env.example`에 있다(노션 08의 10절 기준). 값은 `.env`에만 두고 커밋하지 않는다.
