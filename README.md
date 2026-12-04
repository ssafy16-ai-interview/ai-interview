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

뼈대 단계. 기능 코드는 아직 없다. 진행 상태는 `docs/REQUIREMENTS.md`, 작업 규칙은 `AGENTS.md`, 팀 안내는 `TEAM.md`.
