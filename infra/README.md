# infra

로컬과 Google Compute Engine 단일 VM용 Docker Compose, Caddy 게이트웨이, Spring 실행 이미지를 관리한다. **같이 쓰는 곳**(`AGENTS.md` 3절). [Compute Engine 배포 절차](../docs/deploy-gce.md) · [구조](../docs/STRUCTURE.md)

- 첫 파일은 ENV-01의 `compose/compose.local.yml`(MySQL 8.4 · RabbitMQ · Qdrant).
- 비밀 값은 `.env`에만 둔다.
