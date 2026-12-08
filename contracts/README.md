# contracts

서비스 간 통신 규격. 원본은 노션 10 「서버 내부 계약」·「메시지 계약」이다. **같이 쓰는 곳**: 바꾸기 전에 상대에게 알리고 PR은 상대 확인 후 병합한다(`AGENTS.md` 3절). 구조: `docs/STRUCTURE.md` 6절.

| 파일 (예정) | 내용 | 만드는 쪽 → 받는 쪽 |
| --- | --- | --- |
| `events/analysis-job.schema.json` | `AnalysisJob` (exchange `interview.jobs`) | api → ai-worker, vision |
| `events/analysis-result.schema.json` | 단계별 결과 (exchange `interview.results`) | ai-worker, vision → api |
| `openapi/internal.yaml` | `ObservationBatch` 등 `/internal/**` | vision → api |
| `openapi/public.yaml` | `/api/v1` 공개 API | api ↔ frontend |
| `realtime/video-frame.schema.json` | WebSocket `/ws/video` 메시지(auth·frame·audio·end)와 입장권 형식 | frontend → vision |

모든 메시지에 `schema_version`을 둔다. 영상 바이너리는 넣지 않고 S3 키·DB 참조를 보낸다.
