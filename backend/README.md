# backend

Gradle 멀티모듈: `api`(공개 REST·SSE, 인증·소유권·결과 게시), `ai-worker`(Spring AI 평가·꼬리질문·RAG), `common`(공유 메시지 DTO). 구조: `docs/STRUCTURE.md` 4절.

| 모듈 | 담당 |
| --- | --- |
| `api/` | 승규 |
| `ai-worker/` | 진영 |
| `common/`, `api/src/main/resources/db/migration/` | 같이 (상대 확인 후 병합, `AGENTS.md` 3절) |

- 프로젝트 생성과 버전 고정(Java 21, Spring Boot 4.1.x, Spring AI 2.0.x, MyBatis Starter 4.0.x)은 ENV-01에서 실제 빌드·기동으로 확인한 뒤 한다(`docs/research/versions.md`).
- 마이그레이션: 노션 09-1의 V1~V5 SQL을 `api/src/main/resources/db/migration/`으로 옮긴다. 한 번 `main`에 들어간 파일은 고치지 않는다.
