# backend

Gradle 멀티모듈(Java 21, Spring Boot 4.1.3, Gradle 9.1.0 Wrapper): `api`(공개 REST, 인증·소유권·업로드·보고서 게시, vision `/internal` 수신), `ai-worker`(Spring AI 2.0.2 언어 평가·꼬리질문·RAG 면접 코치·이전 결과 비교), `common`(말하기 지표 계산식 등 두 모듈이 같이 쓰는 코드). 화면은 상태를 폴링으로 받는다(SSE는 쓰지 않는다). 구조: `docs/STRUCTURE.md` 4절.

| 모듈 | 담당 |
| --- | --- |
| `api/` | 승규 |
| `ai-worker/` | 진영 |
| `common/`, `api/src/main/resources/db/migration/` | 같이 (상대 확인 후 병합, `AGENTS.md` 3절) |

- 버전은 `build.gradle`과 모듈별 `gradle.lockfile`로 고정한다. 확인 근거는 `docs/research/env-01-versions.md`.
- 마이그레이션: Flyway `V1`~`V10`이 `api/src/main/resources/db/migration/`에 있고 api가 기동할 때 적용한다. 한 번 `main`에 들어간 파일은 고치지 않고 다음 번호로 새로 만든다.
- 빌드·테스트: 저장소 루트에서 `bash backend/gradlew -p backend build`. MySQL·RabbitMQ·Qdrant가 필요하므로 먼저 `infra/compose/compose.local.yml`을 띄운다(CI와 같은 순서, `.github/workflows/env01.yml`).
- api와 worker 사이 메시지는 RabbitMQ `interview.jobs`·`interview.results`와 실패 큐다. 경로와 재시도 규칙은 `docs/research/pipe-01-rabbitmq.md`.
