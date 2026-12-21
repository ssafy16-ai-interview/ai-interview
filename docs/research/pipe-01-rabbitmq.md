# PIPE-01 RabbitMQ 언어 평가 전송

## 메시지 경로

| 방향 | Direct exchange | 라우팅 키·큐 | 실패 큐 |
| --- | --- | --- | --- |
| API → Worker | `interview.jobs` | `interview.evaluate` | `interview.evaluate.dlq` |
| Worker → API | `interview.results` | `analysis.results` | `analysis.results.dlq` |

- API는 [AnalysisJob](../../contracts/events/analysis-job.schema.json)의 `LLM_EVALUATE` 작업을 JSON으로 발행한다. `payload_ref`에 전사 ID와 평가에 필요한 질문 정보를 담는다. 발행이 성공하려면 브로커 확인이 ACK이고 mandatory return이 없어야 한다. 전송마다 AMQP 확인 ID를 새로 발급하고 메시지의 `event_id`는 보존한다. 확인 대기 시간이 지나면 발행 성공 여부는 미확정이다.
- [AnalysisResult](../../contracts/events/analysis-result.schema.json)의 작업·라운드·입력 리비전·시도·lease와 성공/실패 정보를 읽는다. 성공 결과의 필수 필드 모양을 확인하고 피드백 본문은 JSON으로 핸들러에 넘긴다. 결과와 현재 작업을 대조하는 검증 및 피드백 저장·중복 제거는 저장 핸들러에서 맡는다. 파싱 오류와 내용이 틀린 결과(검증 실패, 같은 `event_id`의 다른 본문, DB 제약 위반)는 바로 실패 큐로 보낸다. DB 잠금 충돌·연결 끊김·트랜잭션 시작 실패(`TransientDataAccessException`, `RecoverableDataAccessException`, `DataAccessResourceFailureException`, `CannotCreateTransactionException`)는 리스너 안에서 1초·3초 뒤 두 번 더 처리하고, 그래도 실패하면 실패 큐로 보낸다. 이때 작업은 `RUNNING`이라 기한(5분) 만료가 라운드를 `FAILED`로 닫는다. `FAILED` 결과를 받으면 작업과 언어 단계를 `FAILED`로, `ANALYZING` 라운드를 `FAILED`로 바꾼다(기한 초과·발행 실패와 같음). 비언어 관측이 끝나면 비언어만의 `READY` 판이 게시된다. `FAILED` 결과의 재시도 가능 여부는 핸들러에 전달하며 자동 재시도는 후속이다.
- API의 `StoredAnalysisResultHandler`로 실제 결과를 소비하려면 Spring 속성 `analysis.rabbit.results-listener-enabled=true`를 설정한다. 핸들러는 트랜잭션에서 이벤트·작업·언어 부분 보고서를 반영하고 커밋 후 리스너가 ACK한다. RabbitMQ 구성을 실제 Worker에서 선언할 때 같은 큐 속성을 써야 한다.

## 검증 재현

RabbitMQ 4.1.6의 빈 `pipe01-test-*` vhost를 만들고 테스트용 접속 계정에 그 vhost 권한을 부여한다. `PIPE_TEST_RABBITMQ_VHOST`, `RABBITMQ_HOST`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD`를 터미널에 설정하고 저장소 루트에서 실행한다. 테스트에서 작업 큐 바인딩을 제거했다 복원하므로 전용 vhost가 필요하다.

```bash
bash backend/gradlew -p backend :api:test --tests '*AnalysisBrokerIntegrationTest' --tests '*StoredAnalysisResultTest'
```

테스트는 합성 전사를 사용한다. `AnalysisBrokerIntegrationTest`는 AMQP 왕복·발행 실패·잘못된 결과의 실패 큐 전달을, `StoredAnalysisResultTest`는 결과 저장·중복·이전 lease·확정 전사 소유권 및 HTTP 조회를 검사한다. 자동 재시도는 후속이다.

## 실제 Worker

`backend/ai-worker`의 `EvaluateJobListener`가 `interview.evaluate`를 소비한다. `WORKER_EVALUATE_ENABLED=true`일 때만 켜지며 MySQL과 Chat 모델 설정이 필요하다.

1. `analysis_jobs`를 `QUEUED → RUNNING`으로 claim하고 `attempt`·`lease_token`을 1 올린다. 이미 가져간 작업이나 기한이 지난 작업은 결과 없이 ACK한다.
2. `payload_ref.transcript_revision_id`가 같은 라운드의 `FINAL` 전사일 때만 발화를 읽는다. 없으면 `TRANSCRIPT_NOT_FOUND` 실패 결과를 보낸다.
3. LLM 평가 결과를 DB의 `attempt`·`lease_token`과 함께 `interview.results`로 발행한다. 발행에 실패하면 재큐잉하지 않고 실패 큐로 보낸다.

같은 큐를 api의 Mock worker와 나눠 받지 않도록, 실제 Worker와 함께 띄울 때는 api에 `analysis.mock-worker.enabled=false`를 준다. GCE Compose는 Worker에 MySQL·GMS 설정을 넘긴다(`OPENAI_API_KEY`는 `.env`).

2026-12-08 로컬 E2E(합성 영상·합성 전사, `mock-interview` 프로필): HTTP 업로드 → api 작업 발행 → Worker claim·`gpt-4.1-mini` 평가 → api 저장까지 왕복했다. 보고서는 약 30초 뒤 `PARTIAL`(언어 항목 5개, 비언어 대기)로 조회됐고 작업은 `SUCCEEDED`, 시도 1회였다. 단위 검사는 `:ai-worker:test --tests '*EvaluateJobListenerTest'`.

## vision 연결 (실제 촬영 → 보고서)

1. **입장권**: 촬영 중(`RECORDING`) 라운드에서 `POST /api/v1/rounds/{id}/vision-ticket`. api가 `VISION_TICKET_SECRET`으로 서명한 입장권과 `stream_id`를 준다(유효 10분). 브라우저는 `/ws/video`에 연결해 첫 메시지로 `{"type":"auth","ticket"}`를 보낸다.
2. **관찰 배치**: vision이 녹화 종료 후 `POST /internal/v1/rounds/{id}/observations`. `behavior_events`(후보 `CANDIDATE`)·`observation_quality`·`observation_batches`에 저장한다. 품질이 실린 마지막 배치를 받으면 `stage_status.nonverbal=OBSERVED`.
3. **조각 STT 전사**: vision이 `POST /internal/v1/rounds/{id}/transcripts`. `FINAL` 전사로 저장하고, 원본 영상 저장이 끝났으면 `LLM_EVALUATE` 작업을 outbox에 넣는다(영상이 늦으면 영상 저장 때 넣는다). 말이 없으면 언어 평가를 `SKIPPED`로 둔다.
4. **보고서 조립**: 언어 부분 보고서(`PARTIAL`)와 `OBSERVED`가 모두 되면 2초 안에 `READY` 판을 새로 게시한다. 말이 없어 언어 평가를 건너뛰었거나(`SKIPPED`) 언어 평가가 실패한(`FAILED`, 기한 초과로 라운드가 `FAILED`인 경우 포함) 라운드는 비언어 카드만으로 `READY` 판을 게시하고 제한에 `LANGUAGE_SKIPPED_NO_SPEECH` 또는 `LANGUAGE_UNAVAILABLE`을 넣는다. 확정 전사가 하나도 없으면 READY 조건(ck_d1_13) 때문에 게시하지 않는다. 언어 카드·꼬리질문 후보를 옮기고 `NonverbalCards`(C-3, 기준 [임시])로 비언어 카드를 붙인다.

- `/internal`은 별도 보안 체인에서 받고 `INTERNAL_API_TOKEN`을 상수 시간으로 비교한다. 토큰이 비어 있거나 32자 미만이면 모두 401이다. Caddy는 `/internal`을 밖으로 넘기지 않는다.
- 행동 이벤트는 아직 검증 전(`CANDIDATE`)이라 보고서 증빙(`evidence`)에 연결하지 않고, 보고서 제한에 `NONVERBAL_CRITERIA_UNVALIDATED`를 넣는다.

2026-12-08 로컬 E2E. 영상은 공개 데이터 vcd2 60초를 5fps로 보냈고, 전사는 합성 문장이다.
- 흐름: 입장권 → vision WS 300프레임 → 관찰 배치 1개·행동 1건·품질 9개 → 전사 201(재전송 `duplicate=true`, 토큰 없음 401, 낡은 입력 409) → worker 평가 → `READY`(언어 3·비언어 2) → 꼬리질문 `eligible=true`.
- Mock 프로필(로컬 영상 저장)과 기본 프로필(GCE와 같은 설정, 영상 저장 완료 상태만 SQL로 만듦) 둘 다 확인했다.
- 기본 프로필 실행에서는 GMS 응답이 약 110초 걸려 2분 목표에 근접했다. 작업 발행은 1초 안에 됐다.

## 구현 근거

2026-12-07 확인. 저장소 고정 버전은 Spring Boot 4.1.3, Spring AMQP 4.1.3이다.

- 확인과 mandatory return의 순서 및 확인 객체 API. [Spring AMQP 레퍼런스](https://docs.spring.io/spring-amqp/reference/amqp/template.html), [4.1.3 CorrelationData 소스](https://github.com/spring-projects/spring-amqp/blob/v4.1.3/spring-rabbit/src/main/java/org/springframework/amqp/rabbit/connection/CorrelationData.java)
- 브로커 발행 속성과 재큐잉하지 않는 거부 방식. [Spring Boot 설정](https://docs.spring.io/spring-boot/appendix/application-properties/index.html), [Spring AMQP 예외 처리](https://docs.spring.io/spring-amqp/reference/amqp/exception-handling.html)
