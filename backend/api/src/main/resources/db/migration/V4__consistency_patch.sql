-- Forward migration: preserve already-applied V1/V2/V3 checksums.
ALTER TABLE chat_messages
 ADD COLUMN auto_retry_count SMALLINT NOT NULL DEFAULT 0 COMMENT '현재 자동 재시도 주기 0~2',
 ADD CONSTRAINT ck_h2_auto_retry CHECK(auto_retry_count BETWEEN 0 AND 2);
ALTER TABLE knowledge_index_jobs
 ADD COLUMN auto_retry_count SMALLINT NOT NULL DEFAULT 0 COMMENT '현재 자동 재시도 주기 0~2',
 ADD CONSTRAINT ck_g4_auto_retry CHECK(auto_retry_count BETWEEN 0 AND 2);
ALTER TABLE feedback_baselines MODIFY COLUMN id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID';
ALTER TABLE session_baselines MODIFY COLUMN baseline_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID';
ALTER TABLE feedback_comparisons MODIFY COLUMN baseline_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID';
ALTER TABLE consent_records MODIFY COLUMN purpose VARCHAR(40) NOT NULL COMMENT 'RECORDING_STORAGE / EXTERNAL_STT / EXTERNAL_LLM / CHAT_AI';
