# ENV-01 버전 근거

2026-12-04 공식 근거 확인.

| 후보 | 근거 |
| --- | --- |
| Java 21, Gradle 9.1.0, Spring Boot 4.1.3 | [Spring Boot 4.1 시스템 요구사항](https://docs.spring.io/spring-boot/4.1/system-requirements.html), [Gradle 9.1 릴리스](https://docs.gradle.org/9.1.0/release-notes.html) |
| Spring AI 2.0.2 | [Spring AI 2.0 시작 가이드](https://docs.spring.io/spring-ai/reference/getting-started.html), Boot 4.0·4.1 지원 |
| MyBatis Starter 4.0.0 | [MyBatis 호환표](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/), Boot 4.0 이상 지원 |
| Vue 3, Vite, TypeScript, Router, Pinia | [Vue Quick Start](https://vuejs.org/guide/quick-start.html), 정확한 해결 버전은 npm lockfile |
| MySQL 8.4.7 및 V1~V5 | [노션 09-1](https://www.notion.so/423a8b65befa8151a9faea55e60465e6)의 원본 SQL 기준 |

Node 24.19.0/npm 11.17.0에서 프론트 타입 검사, 라우터 테스트 1건, Vite 빌드를 확인했다.

- 새 MySQL 8.4.7 개발 DB에 Flyway V1~V5를 적용했다. `ApiApplicationTest.healthAndFlywayMigrationsAreAvailable`이 마이그레이션 이력 5개와 실제 HTTP health 200/UP을 검사했다.
- `AiWorkerApplicationTest.contextStartsWithoutACredentialOrChatProvider`로 키 없는 Worker 컨텍스트를 확인했다. 사용하지 않는 OpenAI 음성·이미지·검수 구성은 자동 초기화에서 제외했다.
- Docker Desktop 29.7.2 및 Compose 5.4.0에서 MySQL·RabbitMQ health와 Qdrant `/readyz` HTTP 200을 확인했다. 실행 이미지의 다이제스트를 Compose에 고정했다.
- 이관한 V1~V5는 줄바꿈과 파일 끝 개행을 정규화한 뒤 노션 코드 블록과 대조했다.
- 미확인: 실제 OpenAI 모델 호출은 키와 모델이 설정되지 않아 스킵했다. V1~V4에서의 Flyway 업그레이드는 이번 로컬 검증 범위에 포함되지 않았다. GitHub Actions 실행은 PR에서 확인한다.
