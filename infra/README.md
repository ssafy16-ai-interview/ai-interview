# infra

Docker Compose(로컬·APP·VISION·DATA EC2), Nginx gateway, RabbitMQ 설정, 배포·백업 스크립트. **같이 쓰는 곳**(`AGENTS.md` 3절). 구조: `docs/STRUCTURE.md` 6·7절.

- 첫 파일은 ENV-01의 `compose/compose.local.yml`(MySQL 8.4 · RabbitMQ · Qdrant).
- 비밀 값은 `.env`에만 둔다.
