# ERD · DDL

기준: `main` `9f85544`(2026-12-21)의 Flyway 마이그레이션 V1~V10. DDL은 이 마이그레이션 파일들 자체다. 노션 09 「데이터베이스 설계서·ERD」는 V1~V5 기준이라 V6 이후(이메일·소셜 로그인 표, 지표 정의 데이터, 면접 가이드 씨앗)가 없다.

## 요약

| 항목 | 값 |
| --- | --- |
| 테이블 | **40개** |
| 컬럼 | **400개** (일반 394 + 유일성 보조용 생성 컬럼 6) |
| 외래 키 제약 | **70개** |
| 트리거 | 17개 (V3, 보고서·근거·지표·채팅 무결성 검사) |
| 초기 데이터 | 지표 정의 13행(V7 비언어 10, V10 말하기 3), 면접 가이드 문서 6개·청크 19개(V8, 팀 자체 작성) |

DB는 MySQL 8.4다. 식별자는 Java가 만든 UUID 문자열(`CHAR(36)`)이고 시각은 UTC `DATETIME(6)`이다.

### 센 방법

마이그레이션을 V1부터 순서대로 다시 적용한 결과를 셌다. 마지막 상태만 센다.

1. 표를 만들고 바꾸는 문장은 V1·V2·V4·V5·V6·V9에만 있다. V3은 트리거 17개, V7·V8·V10은 `INSERT`만 있다(파일별 `CREATE TABLE`·`ALTER TABLE`·`DROP TABLE` 개수로 확인).
2. 테이블: `CREATE TABLE` 42개(V1 31, V2 7, V5 2, V6 1, V9 1) − V5의 `DROP TABLE` 2개(`spring_session`, `spring_session_attributes`, JWT 전환으로 제거) = 40개.
3. 컬럼: `CREATE TABLE` 본문의 컬럼 줄 403개 − 지운 두 표의 10개 + `ALTER TABLE … ADD COLUMN` 7개(V1 생성 컬럼 5, V4 `auto_retry_count` 2) = 400개. 생성 컬럼 6개는 V1의 5개와 `chat_messages.pending_guard`다.
4. 외래 키: `FOREIGN KEY` 71개 − 지운 `spring_session_attributes`의 1개 = 70개.
5. 확인: 위 수작업 계산과, 문장을 하나씩 다시 적용하는 별도 스크립트(저장소에 넣지 않음)의 테이블별 컬럼 수가 40개 표 모두 같았다. 같은 방법으로 V5까지 세면 38개 표·393컬럼, V4까지는 38개 표·390컬럼이다. `docs/spec/README.md`가 적은 "V5 기준 393컬럼"과 노션 산출물 페이지의 "V1~V4 38테이블·390컬럼"과 같다.

컬럼 줄은 아래 명령으로 다시 셀 수 있다(저장소 루트, Git Bash).

```bash
cd backend/api/src/main/resources/db/migration
# CREATE TABLE 본문의 컬럼 줄(제약 줄 제외): 403
awk '/^CREATE TABLE/{t=1;next} t&&/^\)/{t=0} t{l=$0;sub(/^[ \t]+/,"",l); if(l~/^(CONSTRAINT|PRIMARY|UNIQUE|KEY|INDEX|CHECK|FOREIGN|REFERENCES|\(|\))/)next; if(l~/^[a-z_]+ /)n++} END{print n}' \
  V1__core_schema.sql V2__rag_chat_schema.sql V5__jwt_auth.sql V6__email_credentials.sql V9__social_identities.sql
grep -ci "add column" V1__core_schema.sql V4__consistency_patch.sql   # 5, 2
```

## DDL (적용 순서)

경로: [`backend/api/src/main/resources/db/migration/`](../../backend/api/src/main/resources/db/migration/). 한 번 `main`에 들어간 파일은 고치지 않고 다음 번호로 더한다(AGENTS.md 3절).

| 순서 | 파일 | 내용 | 마지막 변경 |
| --- | --- | --- | --- |
| V1 | [V1__core_schema.sql](../../backend/api/src/main/resources/db/migration/V1__core_schema.sql) | 31개 표(사용자·세션·라운드·미디어·전사·관측·보고서·지표·작업·삭제, V5에서 지운 Spring Session 2개 포함), 외래 키, 인덱스, 생성 컬럼 5개 | `f60f438` 12-04 |
| V2 | [V2__rag_chat_schema.sql](../../backend/api/src/main/resources/db/migration/V2__rag_chat_schema.sql) | 면접 가이드(RAG) 4개 표와 AI 코치 대화 3개 표 | `f60f438` 12-04 |
| V3 | [V3__integrity_guards.sql](../../backend/api/src/main/resources/db/migration/V3__integrity_guards.sql) | 트리거 17개: 게시된 보고서·지표 수정 금지, 근거가 같은 라운드·전사·검증된 행동인지, 비율 계산 일치 등 | `f60f438` 12-04 |
| V4 | [V4__consistency_patch.sql](../../backend/api/src/main/resources/db/migration/V4__consistency_patch.sql) | 자동 재시도 횟수 컬럼 2개, 비교 기준 ID 컬럼 설명 정리 | `f60f438` 12-04 |
| V5 | [V5__jwt_auth.sql](../../backend/api/src/main/resources/db/migration/V5__jwt_auth.sql) | JWT 로그인 묶음·갱신 토큰 표 추가, Spring Session 표 2개 제거 | `f60f438` 12-04 |
| V6 | [V6__email_credentials.sql](../../backend/api/src/main/resources/db/migration/V6__email_credentials.sql) | 이메일 로그인 자격 표, `users.provider`에 `EMAIL` 허용 | `148d19e` 12-06 |
| V7 | [V7__nonverbal_metrics.sql](../../backend/api/src/main/resources/db/migration/V7__nonverbal_metrics.sql) | 비언어 지표 정의 10행(`nonverbal-v1`, 모두 `UNVALIDATED`) | `f4a15a2` 12-08 |
| V8 | [V8__report_chat_seed_knowledge.sql](../../backend/api/src/main/resources/db/migration/V8__report_chat_seed_knowledge.sql) | 면접 가이드 씨앗 문서 6개·청크 19개 게시(팀 자체 작성) | `4f736e0` 12-10 |
| V9 | [V9__social_identities.sql](../../backend/api/src/main/resources/db/migration/V9__social_identities.sql) | 소셜 로그인 연결 표(Google·네이버·카카오), `users.provider`에 `SOCIAL` 허용 | `06a18d1` 12-11 |
| V10 | [V10__speech_metrics.sql](../../backend/api/src/main/resources/db/migration/V10__speech_metrics.sql) | 말하기 지표 정의 3행(`speech-v1`, 모두 `UNVALIDATED`) | `4f58737` 12-14 |

## 읽는 법

- 아래 그림은 GitHub의 Mermaid `erDiagram`이다. 한 그림에 40개 표를 모두 넣으면 읽기 어려워 업무 영역 7개로 나눴다. 다른 영역의 표는 이름만 있는 상자로 나온다.
- 관계선 이름은 외래 키 컬럼이다. 여러 컬럼 외래 키(예: `rounds`의 `session_id, user_id` → `sessions`)는 다른 사용자의 세션에 라운드가 붙지 않게 막는 제약이다.
- 부모 쪽 `||`는 외래 키가 `NOT NULL`, `|o`는 `NULL` 허용이다. 자식 쪽 `o|`는 외래 키가 기본 키나 유일 키라서 1:1인 경우다.
- `PK`·`FK`·`UK`만 표시했다. `UK`는 `CREATE TABLE` 안의 단일 컬럼 유일 제약이다. 별도 `CREATE UNIQUE INDEX`(예: `rounds.parent_round_id`), `CHECK` 제약, 트리거는 DDL 파일에서 본다.
- `"generated"` 컬럼은 상태별 유일성(예: 사용자당 진행 중 라운드 1개, 세션당 ROOT 라운드 1개)을 위한 MySQL 생성 컬럼이다.
- 타입은 MySQL 타입 이름만 적고 길이는 뺐다(`char`는 대부분 `CHAR(36)` UUID).

## 전체 관계 (외래 키 70개)

```mermaid
erDiagram
    users ||--o{ consent_records : "user_id"
    users ||--o{ sessions : "user_id"
    users ||--o{ rounds : "user_id"
    questions |o--o{ rounds : "question_id"
    followup_candidates |o--o| rounds : "candidate_id"
    sessions ||--o{ rounds : "session_id, user_id"
    rounds |o--o{ rounds : "session_id, parent_round_id"
    rounds |o--o{ rounds : "session_id, retry_of_round_id"
    rounds ||--o{ realtime_tickets : "round_id"
    rounds ||--o{ media_assets : "round_id"
    media_assets |o--o{ media_assets : "round_id, source_media_id"
    media_assets ||--o{ upload_chunks : "media_id"
    rounds ||--o{ transcript_revisions : "round_id"
    transcript_revisions |o--o{ transcript_revisions : "round_id, source_revision_id"
    transcript_revisions ||--o{ transcript_spans : "transcript_revision_id"
    rounds ||--o{ observation_batches : "round_id"
    rounds ||--o{ observation_quality : "round_id"
    metric_definitions ||--o{ observation_quality : "metric_id"
    rounds ||--o{ behavior_events : "round_id"
    metric_definitions ||--o{ behavior_events : "metric_id"
    rounds ||--o{ reports : "round_id"
    transcript_revisions |o--o{ reports : "round_id, transcript_revision_id"
    reports ||--o{ feedback_items : "report_id"
    metric_definitions |o--o{ feedback_items : "metric_id"
    feedback_items ||--o{ evidence : "feedback_item_id"
    media_assets ||--o{ evidence : "media_id"
    transcript_spans |o--o{ evidence : "transcript_span_id"
    behavior_events |o--o{ evidence : "behavior_event_id"
    reports ||--o{ followup_candidates : "report_id"
    followup_candidates ||--o{ followup_sources : "candidate_id"
    transcript_spans ||--o{ followup_sources : "transcript_span_id"
    users ||--o{ feedback_baselines : "user_id"
    metric_definitions ||--o{ feedback_baselines : "metric_id"
    feedback_items |o--o{ feedback_baselines : "source_feedback_id"
    rounds |o--o{ feedback_baselines : "baseline_round_id"
    reports |o--o{ feedback_baselines : "baseline_report_id"
    sessions ||--o{ session_baselines : "session_id"
    feedback_baselines ||--o{ session_baselines : "baseline_id"
    feedback_baselines ||--o{ feedback_comparisons : "baseline_id"
    reports ||--o{ feedback_comparisons : "report_id"
    metric_definitions ||--o{ feedback_comparisons : "metric_id"
    report_metrics ||--o{ feedback_comparisons : "report_id, metric_id"
    reports ||--o{ report_metrics : "report_id"
    metric_definitions ||--o{ report_metrics : "metric_id"
    observation_quality |o--o{ report_metrics : "observation_quality_id"
    rounds ||--o{ analysis_jobs : "round_id"
    analysis_jobs |o--o{ outbox_events : "job_id"
    analysis_jobs |o--o{ processed_events : "job_id"
    rounds |o--o{ processed_events : "round_id"
    users ||--o{ idempotency_keys : "user_id"
    users |o--o{ deletion_jobs : "user_id"
    sessions |o--o{ deletion_jobs : "session_id"
    deletion_jobs ||--o{ deletion_tombstones : "deletion_job_id"
    knowledge_versions |o--o{ knowledge_documents : "id, active_version_id"
    knowledge_documents ||--o{ knowledge_versions : "document_id"
    knowledge_versions ||--o{ knowledge_chunks : "version_id"
    knowledge_versions ||--o| knowledge_index_jobs : "version_id"
    users ||--o{ chat_conversations : "user_id"
    reports |o--o{ chat_conversations : "context_report_id"
    chat_conversations ||--o{ chat_messages : "conversation_id"
    chat_messages |o--o{ chat_messages : "conversation_id, reply_to_message_id"
    chat_messages ||--o{ chat_citations : "message_id"
    knowledge_chunks |o--o{ chat_citations : "chunk_id"
    reports |o--o{ chat_citations : "report_id"
    feedback_items |o--o{ chat_citations : "feedback_item_id"
    users ||--o{ auth_token_families : "user_id"
    auth_token_families ||--o{ auth_refresh_tokens : "family_id"
    auth_refresh_tokens |o--o{ auth_refresh_tokens : "family_id, replaced_by_id"
    users ||--o| auth_email_credentials : "user_id"
    users ||--o{ auth_social_identities : "user_id"
```

## 영역별 상세 (전체 컬럼)

### 계정·인증·동의 (6개 테이블, 33개 컬럼)

```mermaid
erDiagram
    users {
        char id PK
        varchar provider
        varchar provider_subject
        varchar display_name
        varchar status
        datetime created_at
        datetime deleted_at
    }
    consent_records {
        char id PK
        char user_id FK
        varchar purpose
        varchar policy_version
        boolean accepted
        datetime recorded_at
    }
    auth_token_families {
        char id PK
        char user_id FK
        datetime created_at
        datetime expires_at
        datetime revoked_at
    }
    auth_refresh_tokens {
        char id PK
        char family_id FK
        binary token_hash UK
        datetime issued_at
        datetime expires_at
        datetime consumed_at
        datetime revoked_at
        char replaced_by_id FK
    }
    auth_email_credentials {
        char user_id PK, FK
        varchar email UK
        varchar password_hash
        datetime created_at
    }
    auth_social_identities {
        varchar provider PK
        varchar provider_subject PK
        char user_id FK
    }
    users ||--o{ consent_records : "user_id"
    users ||--o{ auth_token_families : "user_id"
    auth_token_families ||--o{ auth_refresh_tokens : "family_id"
    auth_refresh_tokens |o--o{ auth_refresh_tokens : "family_id, replaced_by_id"
    users ||--o| auth_email_credentials : "user_id"
    users ||--o{ auth_social_identities : "user_id"
```

### 면접 세션·라운드 (4개 테이블, 51개 컬럼)

```mermaid
erDiagram
    questions {
        char id PK
        text text
        varchar category
        varchar job_role
        json rubric
        integer version
        boolean active
        datetime created_at
    }
    sessions {
        char id PK
        char user_id FK
        varchar status
        varchar job_role
        integer answer_limit_sec
        smallint followup_limit
        smallint retry_limit
        json settings_snapshot
        varchar policy_version
        datetime created_at
        datetime ended_at
        datetime expires_at
        datetime deleted_at
    }
    rounds {
        char id PK
        char session_id FK
        char user_id FK
        char question_id FK
        char parent_round_id FK
        char retry_of_round_id FK
        char candidate_id FK
        integer sequence_no
        varchar kind
        varchar status
        text question_snapshot
        varchar question_category
        json rubric_snapshot
        json capture_config
        integer input_revision
        json stage_status
        datetime started_at
        datetime ended_at
        integer duration_ms
        datetime created_at
        tinyint uq_rounds_active_user_guard "generated"
        tinyint uq_rounds_root_guard "generated"
    }
    realtime_tickets {
        varchar channel
        char id PK
        char round_id FK
        char token_hash UK
        integer input_revision
        datetime expires_at
        datetime consumed_at
        datetime created_at
    }
    users ||--o{ sessions : "user_id"
    users ||--o{ rounds : "user_id"
    questions |o--o{ rounds : "question_id"
    followup_candidates |o--o| rounds : "candidate_id"
    sessions ||--o{ rounds : "session_id, user_id"
    rounds |o--o{ rounds : "session_id, parent_round_id"
    rounds |o--o{ rounds : "session_id, retry_of_round_id"
    rounds ||--o{ realtime_tickets : "round_id"
```

### 미디어·전사·비언어 관측 (7개 테이블, 71개 컬럼)

```mermaid
erDiagram
    media_assets {
        char id PK
        char round_id FK
        varchar kind
        varchar mime_type
        varchar object_key UK
        varchar status
        bigint size_bytes
        integer duration_ms
        char checksum
        integer expected_chunks
        char manifest_hash
        datetime expires_at
        datetime created_at
        datetime deleted_at
        char source_media_id FK
        integer source_start_ms
        integer source_end_ms
        tinyint uq_media_original_guard "generated"
    }
    upload_chunks {
        char media_id PK, FK
        integer sequence PK
        varchar object_key UK
        char checksum
        integer byte_count
        datetime received_at
        datetime expires_at
    }
    transcript_revisions {
        char id PK
        char round_id FK
        char source_revision_id FK
        integer revision_no
        varchar status
        varchar source
        varchar model_version
        datetime created_at
        datetime finalized_at
    }
    transcript_spans {
        char id PK
        char transcript_revision_id FK
        integer sequence
        integer start_ms
        integer end_ms
        text text
        decimal confidence
    }
    observation_batches {
        char id PK
        char round_id FK
        char stream_id
        integer batch_sequence
        integer observation_revision
        char payload_hash
        varchar object_key UK
        datetime received_at
        datetime expires_at
    }
    observation_quality {
        char id PK
        char round_id FK
        char metric_id FK
        integer observation_revision
        integer valid_duration_ms
        json valid_intervals
        decimal effective_fps
        decimal coverage_ratio
        json quality_flags
    }
    behavior_events {
        char id PK
        char round_id FK
        char metric_id FK
        varchar event_key
        integer observation_revision
        integer start_ms
        integer end_ms
        varchar verification
        json measurements
        varchar model_version
        varchar user_label
        datetime created_at
    }
    rounds ||--o{ media_assets : "round_id"
    media_assets |o--o{ media_assets : "round_id, source_media_id"
    media_assets ||--o{ upload_chunks : "media_id"
    rounds ||--o{ transcript_revisions : "round_id"
    transcript_revisions |o--o{ transcript_revisions : "round_id, source_revision_id"
    transcript_revisions ||--o{ transcript_spans : "transcript_revision_id"
    rounds ||--o{ observation_batches : "round_id"
    rounds ||--o{ observation_quality : "round_id"
    metric_definitions ||--o{ observation_quality : "metric_id"
    rounds ||--o{ behavior_events : "round_id"
    metric_definitions ||--o{ behavior_events : "metric_id"
```

### 보고서·근거·꼬리질문 (5개 테이블, 39개 컬럼)

```mermaid
erDiagram
    reports {
        char id PK
        char round_id FK
        char transcript_revision_id FK
        integer version
        integer input_revision
        varchar status
        text summary
        json strengths
        json limitations
        json input_snapshot
        varchar model_version
        varchar prompt_version
        varchar rubric_version
        datetime created_at
        integer observation_revision
    }
    feedback_items {
        char id PK
        char report_id FK
        char metric_id FK
        varchar category
        text observation
        text explanation
        text suggestion
        smallint priority
    }
    evidence {
        char id PK
        char feedback_item_id FK
        char media_id FK
        char transcript_span_id FK
        char behavior_event_id FK
        varchar source_type
        integer start_ms
        integer end_ms
    }
    followup_candidates {
        char id PK
        char report_id FK
        text text
        text rationale
        varchar status
        datetime created_at
    }
    followup_sources {
        char candidate_id PK, FK
        char transcript_span_id PK, FK
    }
    rounds ||--o{ reports : "round_id"
    transcript_revisions |o--o{ reports : "round_id, transcript_revision_id"
    reports ||--o{ feedback_items : "report_id"
    metric_definitions |o--o{ feedback_items : "metric_id"
    feedback_items ||--o{ evidence : "feedback_item_id"
    media_assets ||--o{ evidence : "media_id"
    transcript_spans |o--o{ evidence : "transcript_span_id"
    behavior_events |o--o{ evidence : "behavior_event_id"
    reports ||--o{ followup_candidates : "report_id"
    followup_candidates ||--o{ followup_sources : "candidate_id"
    transcript_spans ||--o{ followup_sources : "transcript_span_id"
```

### 지표·이전 답변 비교 (5개 테이블, 46개 컬럼)

```mermaid
erDiagram
    metric_definitions {
        char id PK
        varchar metric_key
        varchar definition_version
        varchar label
        varchar unit
        varchar direction
        integer min_valid_duration_ms
        json thresholds
        varchar validation_status
        datetime created_at
    }
    report_metrics {
        char report_id PK, FK
        char metric_id PK, FK
        char observation_quality_id FK
        decimal value
        decimal numerator
        decimal denominator
        integer valid_duration_ms
        varchar measurement_status
        json reason_codes
        json details
        datetime created_at
    }
    feedback_baselines {
        char id PK
        char user_id FK
        char metric_id FK
        char source_feedback_id FK
        char baseline_round_id FK
        decimal baseline_value
        json baseline_context
        varchar status
        datetime created_at
        datetime updated_at
        char baseline_report_id FK
        tinyint uq_goals_active_metric_guard "generated"
    }
    session_baselines {
        char session_id PK, FK
        char baseline_id PK, FK
        json baseline_snapshot
    }
    feedback_comparisons {
        char id PK
        char baseline_id FK
        char report_id FK
        char metric_id FK
        decimal value
        integer valid_duration_ms
        boolean comparable
        varchar result
        json reason_codes
        datetime created_at
    }
    reports ||--o{ report_metrics : "report_id"
    metric_definitions ||--o{ report_metrics : "metric_id"
    observation_quality |o--o{ report_metrics : "observation_quality_id"
    users ||--o{ feedback_baselines : "user_id"
    metric_definitions ||--o{ feedback_baselines : "metric_id"
    feedback_items |o--o{ feedback_baselines : "source_feedback_id"
    rounds |o--o{ feedback_baselines : "baseline_round_id"
    reports |o--o{ feedback_baselines : "baseline_report_id"
    sessions ||--o{ session_baselines : "session_id"
    feedback_baselines ||--o{ session_baselines : "baseline_id"
    feedback_baselines ||--o{ feedback_comparisons : "baseline_id"
    reports ||--o{ feedback_comparisons : "report_id"
    metric_definitions ||--o{ feedback_comparisons : "metric_id"
    report_metrics ||--o{ feedback_comparisons : "report_id, metric_id"
```

### 분석 작업·메시지·멱등·삭제 (6개 테이블, 75개 컬럼)

```mermaid
erDiagram
    analysis_jobs {
        char id PK
        char round_id FK
        varchar stage
        integer input_revision
        varchar status
        integer attempt
        smallint auto_retry_count
        bigint lease_token
        varchar lease_owner
        datetime lease_expires_at
        datetime heartbeat_at
        datetime next_attempt_at
        datetime deadline_at
        json payload_ref
        json result_ref
        varchar error_code
        boolean retryable
        datetime created_at
        datetime started_at
        datetime finished_at
    }
    outbox_events {
        char id PK
        char job_id FK
        varchar aggregate_type
        char aggregate_id
        varchar event_type
        varchar routing_key
        integer schema_version
        json payload
        varchar status
        integer publish_attempts
        datetime locked_until
        datetime available_at
        datetime created_at
        datetime published_at
        bigint lease_token
    }
    processed_events {
        char event_id PK
        char job_id FK
        char round_id FK
        varchar consumer_name
        char payload_hash
        integer received_attempt
        bigint received_lease_token
        varchar outcome
        datetime processed_at
        datetime expires_at
    }
    idempotency_keys {
        char user_id PK, FK
        varchar request_scope PK
        varchar idempotency_key PK
        char request_hash
        varchar status
        smallint response_status
        json response_body
        datetime locked_until
        datetime created_at
        datetime expires_at
    }
    deletion_jobs {
        char id PK
        char user_id FK
        char session_id FK
        varchar target_type
        char target_id
        varchar status
        json progress
        integer attempt
        datetime next_attempt_at
        datetime requested_at
        datetime finished_at
        datetime expires_at
        tinyint uq_deletion_active_guard "generated"
    }
    deletion_tombstones {
        char id PK
        char deletion_job_id FK
        varchar target_type
        char target_id
        text object_prefix
        datetime created_at
        datetime purge_after
    }
    rounds ||--o{ analysis_jobs : "round_id"
    analysis_jobs |o--o{ outbox_events : "job_id"
    analysis_jobs |o--o{ processed_events : "job_id"
    rounds |o--o{ processed_events : "round_id"
    users ||--o{ idempotency_keys : "user_id"
    users |o--o{ deletion_jobs : "user_id"
    sessions |o--o{ deletion_jobs : "session_id"
    deletion_jobs ||--o{ deletion_tombstones : "deletion_job_id"
```

### 면접 가이드(RAG)·AI 코치 대화 (7개 테이블, 85개 컬럼)

```mermaid
erDiagram
    knowledge_documents {
        char id PK, FK
        varchar title
        varchar source_url
        varchar source_type
        varchar rights_note
        varchar status
        char active_version_id FK
        datetime created_at
        datetime updated_at
    }
    knowledge_versions {
        char id PK
        char document_id FK
        int version_no
        varchar object_key
        char checksum
        varchar status
        varchar embedding_model
        int embedding_dimensions
        varchar chunker_version
        varchar collection_name
        int chunk_count
        int indexed_count
        datetime created_at
        datetime indexed_at
    }
    knowledge_chunks {
        char id PK
        char version_id FK
        int ordinal_no
        longtext content
        int token_count
        int page_no
        varchar section_title
        char checksum
        json metadata
        datetime created_at
    }
    knowledge_index_jobs {
        char id PK
        char version_id FK
        varchar status
        int attempt
        bigint lease_token
        varchar lease_owner
        datetime lease_expires_at
        datetime next_attempt_at
        varchar error_code
        datetime created_at
        datetime finished_at
        smallint auto_retry_count
    }
    chat_conversations {
        char id PK
        char user_id FK
        char context_report_id FK
        varchar title
        varchar status
        datetime created_at
        datetime updated_at
        datetime expires_at
        datetime deleted_at
    }
    chat_messages {
        char id PK
        char conversation_id FK
        int sequence_no
        varchar role
        char reply_to_message_id FK
        longtext content
        varchar status
        varchar response_mode
        varchar model_version
        varchar prompt_version
        json retrieval_snapshot
        int attempt
        bigint lease_token
        datetime lease_expires_at
        datetime next_attempt_at
        varchar error_code
        int input_tokens
        int output_tokens
        datetime created_at
        datetime finished_at
        tinyint pending_guard "generated"
        smallint auto_retry_count
    }
    chat_citations {
        char id PK
        char message_id FK
        int ordinal_no
        varchar source_type
        char chunk_id FK
        char report_id FK
        char feedback_item_id FK
        text excerpt
        datetime created_at
    }
    knowledge_versions |o--o{ knowledge_documents : "id, active_version_id"
    knowledge_documents ||--o{ knowledge_versions : "document_id"
    knowledge_versions ||--o{ knowledge_chunks : "version_id"
    knowledge_versions ||--o| knowledge_index_jobs : "version_id"
    users ||--o{ chat_conversations : "user_id"
    reports |o--o{ chat_conversations : "context_report_id"
    chat_conversations ||--o{ chat_messages : "conversation_id"
    chat_messages |o--o{ chat_messages : "conversation_id, reply_to_message_id"
    chat_messages ||--o{ chat_citations : "message_id"
    knowledge_chunks |o--o{ chat_citations : "chunk_id"
    reports |o--o{ chat_citations : "report_id"
    feedback_items |o--o{ chat_citations : "feedback_item_id"
```
