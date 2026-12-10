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

기존 MP4 분석은 저장 확정 후 `POST /api/v1/rounds/{id}/vision-ticket?media_id={id}`로 별도 입장권을 받는다. `/ws/video` 첫 `auth` 메시지 이후 vision이 서명된 `media_id`·리비전으로 내부 API에서 원본을 읽는다. 브라우저는 영상 본문을 다시 보내지 않으며, 서버는 `ready` 이후 `done` 또는 `error`를 반환한다.
