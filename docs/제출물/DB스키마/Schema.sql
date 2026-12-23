-- Myunbbo database submission - Schema.sql
-- Source: 64cb0265656adaed30185c411a3cf689a25105ad / Flyway V1 through V10
-- MySQL 8.4.7 / UTF-8 / UTC / utf8mb4_0900_as_cs
-- Fresh, selected database only. This file contains schema definitions without application data.
-- 40 application tables / 400 columns / 70 foreign keys / 17 triggers.
-- Flyway history and fixed DEFINER accounts are excluded. See DB_README.md.

SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_cs;
SET time_zone = '+00:00';


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `analysis_jobs` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'job_id',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `stage` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'MEDIA_FINALIZE / VISION_VERIFY / LLM_EVALUATE 등',
  `input_revision` int NOT NULL DEFAULT '1' COMMENT '처리 입력 버전',
  `status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED / RUNNING / RETRY_WAIT / SUCCEEDED / FAILED / CANCELLED',
  `attempt` int NOT NULL DEFAULT '0' COMMENT '실제 실행 시도, 0 이상',
  `auto_retry_count` smallint NOT NULL DEFAULT '0' COMMENT '현재 자동 재시도 주기 0~2',
  `lease_token` bigint NOT NULL DEFAULT '0' COMMENT 'claim마다 증가하는 fencing token',
  `lease_owner` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '실행 Worker 식별',
  `lease_expires_at` datetime(6) DEFAULT NULL COMMENT '실행권 만료',
  `heartbeat_at` datetime(6) DEFAULT NULL COMMENT '최근 갱신',
  `next_attempt_at` datetime(6) DEFAULT NULL COMMENT '다음 재시도 시각',
  `deadline_at` datetime(6) NOT NULL COMMENT '작업 처리 상한',
  `payload_ref` json NOT NULL COMMENT '검증된 입력 manifest 참조',
  `result_ref` json DEFAULT NULL COMMENT '최종 선택 결과 참조',
  `error_code` varchar(60) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '최근 오류',
  `retryable` tinyint(1) NOT NULL DEFAULT '1' COMMENT '재시도 가능',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `started_at` datetime(6) DEFAULT NULL COMMENT '최근 실행 시각',
  `finished_at` datetime(6) DEFAULT NULL COMMENT '종료 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_f1_1` (`round_id`,`stage`,`input_revision`),
  KEY `ix_jobs_queue` (`next_attempt_at`,`created_at`),
  KEY `ix_jobs_lease` (`lease_expires_at`),
  CONSTRAINT `fk_f1_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f1_1` CHECK ((`stage` in (_utf8mb4'MEDIA_FINALIZE',_utf8mb4'STT_FINALIZE',_utf8mb4'VISION_VERIFY',_utf8mb4'LLM_EVALUATE',_utf8mb4'REPORT_ASSEMBLE'))),
  CONSTRAINT `ck_f1_10` CHECK ((json_type(`payload_ref`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_f1_11` CHECK ((json_type(`result_ref`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_f1_12` CHECK ((char_length(trim(`error_code`)) > 0)),
  CONSTRAINT `ck_f1_13` CHECK ((`auto_retry_count` <= 2)),
  CONSTRAINT `ck_f1_14` CHECK ((`deadline_at` > `created_at`)),
  CONSTRAINT `ck_f1_15` CHECK (((`status` <> _utf8mb4'RUNNING') or ((`lease_owner` is not null) and (`lease_expires_at` is not null) and (`heartbeat_at` is not null)))),
  CONSTRAINT `ck_f1_16` CHECK (((`status` <> _utf8mb4'RETRY_WAIT') or (`next_attempt_at` is not null))),
  CONSTRAINT `ck_f1_17` CHECK (((`status` not in (_utf8mb4'SUCCEEDED',_utf8mb4'FAILED',_utf8mb4'CANCELLED')) or (`finished_at` is not null))),
  CONSTRAINT `ck_f1_2` CHECK ((`status` in (_utf8mb4'QUEUED',_utf8mb4'RUNNING',_utf8mb4'RETRY_WAIT',_utf8mb4'SUCCEEDED',_utf8mb4'FAILED',_utf8mb4'CANCELLED'))),
  CONSTRAINT `ck_f1_3` CHECK ((char_length(trim(`stage`)) > 0)),
  CONSTRAINT `ck_f1_4` CHECK ((`input_revision` >= 1)),
  CONSTRAINT `ck_f1_5` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_f1_6` CHECK ((`attempt` >= 0)),
  CONSTRAINT `ck_f1_7` CHECK ((`auto_retry_count` >= 0)),
  CONSTRAINT `ck_f1_8` CHECK ((`lease_token` >= 0)),
  CONSTRAINT `ck_f1_9` CHECK ((char_length(trim(`lease_owner`)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='분석 작업·실행 lease';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `auth_email_credentials` (
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `email` varchar(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `password_hash` varchar(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uq_auth_email_credentials_email` (`email`),
  CONSTRAINT `fk_auth_email_credentials_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `auth_refresh_tokens` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Refresh row ID; not the secret token',
  `family_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Login family',
  `token_hash` binary(32) NOT NULL COMMENT 'SHA-256 digest of 32 random bytes encoded as base64url; never plaintext',
  `issued_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'UTC issue time',
  `expires_at` datetime(6) NOT NULL COMMENT 'Same absolute expiry as family; rotation does not extend',
  `consumed_at` datetime(6) DEFAULT NULL COMMENT 'Successful rotation time; retain until family expiry',
  `revoked_at` datetime(6) DEFAULT NULL COMMENT 'Optional individual revocation; family revocation takes priority',
  `replaced_by_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT 'Successor token row in same family',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_auth_refresh_hash` (`token_hash`),
  UNIQUE KEY `uq_auth_refresh_family_id` (`family_id`,`id`),
  UNIQUE KEY `uq_auth_refresh_successor` (`replaced_by_id`),
  KEY `ix_auth_refresh_successor_family` (`family_id`,`replaced_by_id`),
  KEY `ix_auth_refresh_expiry` (`expires_at`),
  CONSTRAINT `fk_auth_refresh_family` FOREIGN KEY (`family_id`) REFERENCES `auth_token_families` (`id`),
  CONSTRAINT `fk_auth_refresh_successor` FOREIGN KEY (`family_id`, `replaced_by_id`) REFERENCES `auth_refresh_tokens` (`family_id`, `id`),
  CONSTRAINT `ck_auth_refresh_consumed` CHECK (((`consumed_at` is null) or ((`consumed_at` >= `issued_at`) and (`consumed_at` < `expires_at`)))),
  CONSTRAINT `ck_auth_refresh_expiry` CHECK ((`expires_at` > `issued_at`)),
  CONSTRAINT `ck_auth_refresh_not_self` CHECK (((`replaced_by_id` is null) or (`replaced_by_id` <> `id`))),
  CONSTRAINT `ck_auth_refresh_revoked` CHECK (((`revoked_at` is null) or (`revoked_at` >= `issued_at`))),
  CONSTRAINT `ck_auth_refresh_rotation_pair` CHECK ((((`consumed_at` is null) and (`replaced_by_id` is null)) or ((`consumed_at` is not null) and (`replaced_by_id` is not null))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='Hashed refresh tokens with single-use rotation history';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `auth_social_identities` (
  `provider` varchar(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `provider_subject` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`provider`,`provider_subject`),
  UNIQUE KEY `uq_auth_social_user_provider` (`user_id`,`provider`),
  CONSTRAINT `fk_auth_social_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `ck_auth_social_provider` CHECK ((`provider` in (_utf8mb4'GOOGLE',_utf8mb4'NAVER',_utf8mb4'KAKAO')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `auth_token_families` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'JWT sid; one login device family',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Owner users.id',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'UTC login time',
  `expires_at` datetime(6) NOT NULL COMMENT 'Absolute family expiry; initial policy 7 days',
  `revoked_at` datetime(6) DEFAULT NULL COMMENT 'UTC logout/reuse/account deletion; NULL means not revoked',
  PRIMARY KEY (`id`),
  KEY `ix_auth_family_user` (`user_id`,`revoked_at`,`expires_at`),
  KEY `ix_auth_family_expiry` (`expires_at`),
  CONSTRAINT `fk_auth_family_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `ck_auth_family_expiry` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_auth_family_revoked` CHECK (((`revoked_at` is null) or (`revoked_at` >= `created_at`)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='JWT login families; immediate revocation state';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `behavior_events` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '행동 이벤트',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '행동 지표·정의 버전',
  `event_key` varchar(100) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '서버 생성 멱등키',
  `observation_revision` int NOT NULL DEFAULT '1' COMMENT '관찰 버전',
  `start_ms` int NOT NULL COMMENT '시작',
  `end_ms` int NOT NULL COMMENT '종료',
  `verification` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'CANDIDATE / VERIFIED / REJECTED / UNDETERMINED',
  `measurements` json NOT NULL COMMENT '관찰 수치',
  `model_version` varchar(100) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '탐지 모델',
  `user_label` varchar(20) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT 'CONFIRMED / INCORRECT / IGNORED',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c7_1` (`round_id`,`observation_revision`,`event_key`),
  KEY `ix_events_time` (`round_id`,`observation_revision`,`start_ms`),
  KEY `ix_c7_metric_id` (`metric_id`),
  CONSTRAINT `fk_c7_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_c7_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c7_1` CHECK ((`verification` in (_utf8mb4'CANDIDATE',_utf8mb4'VERIFIED',_utf8mb4'REJECTED',_utf8mb4'UNDETERMINED'))),
  CONSTRAINT `ck_c7_2` CHECK ((`user_label` in (_utf8mb4'CONFIRMED',_utf8mb4'INCORRECT',_utf8mb4'IGNORED'))),
  CONSTRAINT `ck_c7_3` CHECK ((char_length(trim(`event_key`)) > 0)),
  CONSTRAINT `ck_c7_4` CHECK ((`observation_revision` >= 1)),
  CONSTRAINT `ck_c7_5` CHECK ((char_length(trim(`verification`)) > 0)),
  CONSTRAINT `ck_c7_6` CHECK ((json_type(`measurements`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_c7_7` CHECK ((char_length(trim(`model_version`)) > 0)),
  CONSTRAINT `ck_c7_8` CHECK ((char_length(trim(`user_label`)) > 0)),
  CONSTRAINT `ck_c7_9` CHECK (((`start_ms` >= 0) and (`end_ms` > `start_ms`) and (`end_ms` <= 300000)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='검증된 행동·후보';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_citations` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `message_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `ordinal_no` int NOT NULL,
  `source_type` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `chunk_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `feedback_item_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `excerpt` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '검증한 짧은 근거; 모델 생성 URL은 저장하지 않음',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_h3_number` (`message_id`,`ordinal_no`),
  KEY `fk_h3_chunk` (`chunk_id`),
  KEY `fk_h3_report` (`report_id`),
  KEY `fk_h3_feedback` (`feedback_item_id`),
  CONSTRAINT `fk_h3_chunk` FOREIGN KEY (`chunk_id`) REFERENCES `knowledge_chunks` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_h3_feedback` FOREIGN KEY (`feedback_item_id`) REFERENCES `feedback_items` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_h3_message` FOREIGN KEY (`message_id`) REFERENCES `chat_messages` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_h3_report` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_h3_ordinal` CHECK ((`ordinal_no` >= 1)),
  CONSTRAINT `ck_h3_type` CHECK ((((`source_type` = _utf8mb4'KNOWLEDGE') and (`chunk_id` is not null) and (`report_id` is null) and (`feedback_item_id` is null)) or ((`source_type` = _utf8mb4'REPORT') and (`report_id` is not null) and (`chunk_id` is null) and (`feedback_item_id` is null)) or ((`source_type` = _utf8mb4'FEEDBACK') and (`feedback_item_id` is not null) and (`chunk_id` is null) and (`report_id` is null))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='H3 챗봇 답변의 검증된 출처';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_chat_citation` BEFORE INSERT ON `chat_citations` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0; DECLARE context_id CHAR(36);
 SELECT c.context_report_id INTO context_id FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id WHERE m.id=NEW.message_id AND m.role='ASSISTANT' AND c.status='ACTIVE';
 SELECT COUNT(*) INTO n FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id WHERE m.id=NEW.message_id AND m.role='ASSISTANT' AND c.status='ACTIVE';
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation requires assistant message'; END IF;
 IF NEW.source_type='REPORT' AND NOT(NEW.report_id <=> context_id) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation report outside context'; END IF;
 IF NEW.source_type='FEEDBACK' THEN
  SELECT COUNT(*) INTO n FROM feedback_items WHERE id=NEW.feedback_item_id AND report_id=context_id;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation feedback outside context'; END IF;
 END IF;
 IF NEW.source_type='KNOWLEDGE' THEN
  SELECT COUNT(*) INTO n FROM knowledge_chunks k JOIN knowledge_versions v ON v.id=k.version_id JOIN knowledge_documents d ON d.id=v.document_id AND d.active_version_id=v.id WHERE k.id=NEW.chunk_id AND v.status='READY' AND d.status='PUBLISHED';
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation knowledge not published'; END IF;
 END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_citation_immutable` BEFORE UPDATE ON `chat_citations` FOR EACH ROW BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation immutable';
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_conversations` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `context_report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '본인 보고서 문맥; 생성 후 고정',
  `title` varchar(200) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'ACTIVE',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 365 day)),
  `deleted_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_h1_owner` (`id`,`user_id`),
  KEY `fk_h1_report` (`context_report_id`),
  KEY `ix_h1_history` (`user_id`,`created_at`,`id`),
  CONSTRAINT `fk_h1_report` FOREIGN KEY (`context_report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_h1_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_h1_expiry` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_h1_status` CHECK ((`status` in (_utf8mb4'ACTIVE',_utf8mb4'DELETING',_utf8mb4'DELETED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='H1 사용자별 챗봇 대화';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_chat_owner_insert` BEFORE INSERT ON `chat_conversations` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 IF NEW.context_report_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM reports rp JOIN rounds r ON r.id=rp.round_id WHERE rp.id=NEW.context_report_id AND r.user_id=NEW.user_id;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='chat report ownership mismatch'; END IF;
 END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_chat_owner_update` BEFORE UPDATE ON `chat_conversations` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 IF NEW.context_report_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM reports rp JOIN rounds r ON r.id=rp.round_id WHERE rp.id=NEW.context_report_id AND r.user_id=NEW.user_id;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='chat report ownership mismatch'; END IF;
 END IF;
IF NOT(OLD.context_report_id <=> NEW.context_report_id) OR OLD.user_id<>NEW.user_id THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='conversation context immutable'; END IF;
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_messages` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `conversation_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `sequence_no` int NOT NULL,
  `role` varchar(12) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `reply_to_message_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `content` longtext COLLATE utf8mb4_0900_as_cs NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `response_mode` varchar(24) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT 'GROUNDED / REPORT_ONLY / NO_EVIDENCE',
  `model_version` varchar(120) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `prompt_version` varchar(40) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `retrieval_snapshot` json DEFAULT NULL COMMENT '실제로 조회·검증한 청크 ID와 검색 설정',
  `attempt` int NOT NULL DEFAULT '0',
  `lease_token` bigint NOT NULL DEFAULT '0',
  `lease_expires_at` datetime(6) DEFAULT NULL,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `error_code` varchar(80) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `input_tokens` int DEFAULT NULL,
  `output_tokens` int DEFAULT NULL,
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `finished_at` datetime(6) DEFAULT NULL,
  `pending_guard` tinyint GENERATED ALWAYS AS ((case when ((`role` = _utf8mb4'ASSISTANT') and (`status` in (_utf8mb4'QUEUED',_utf8mb4'GENERATING',_utf8mb4'RETRY_WAIT'))) then 1 else NULL end)) STORED,
  `auto_retry_count` smallint NOT NULL DEFAULT '0' COMMENT '현재 자동 재시도 주기 0~2',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_h2_sequence` (`conversation_id`,`sequence_no`),
  UNIQUE KEY `uq_h2_conv_id` (`conversation_id`,`id`),
  UNIQUE KEY `uq_h2_reply` (`reply_to_message_id`),
  UNIQUE KEY `uq_h2_pending` (`conversation_id`,`pending_guard`),
  KEY `fk_h2_reply` (`conversation_id`,`reply_to_message_id`),
  KEY `ix_h2_claim` (`status`,`next_attempt_at`,`created_at`),
  CONSTRAINT `fk_h2_conv` FOREIGN KEY (`conversation_id`) REFERENCES `chat_conversations` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_h2_reply` FOREIGN KEY (`conversation_id`, `reply_to_message_id`) REFERENCES `chat_messages` (`conversation_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_h2_auto_retry` CHECK ((`auto_retry_count` between 0 and 2)),
  CONSTRAINT `ck_h2_final` CHECK (((`status` <> _utf8mb4'COMPLETED') or ((`finished_at` is not null) and (char_length(trim(`content`)) > 0)))),
  CONSTRAINT `ck_h2_generating` CHECK (((`status` <> _utf8mb4'GENERATING') or (`lease_expires_at` is not null))),
  CONSTRAINT `ck_h2_kind` CHECK ((((`role` = _utf8mb4'USER') and (`status` = _utf8mb4'COMPLETED') and (`reply_to_message_id` is null) and (char_length(trim(`content`)) between 1 and 2000)) or ((`role` = _utf8mb4'ASSISTANT') and (`reply_to_message_id` is not null)))),
  CONSTRAINT `ck_h2_mode` CHECK (((`response_mode` is null) or (`response_mode` in (_utf8mb4'GROUNDED',_utf8mb4'REPORT_ONLY',_utf8mb4'NO_EVIDENCE')))),
  CONSTRAINT `ck_h2_role` CHECK ((`role` in (_utf8mb4'USER',_utf8mb4'ASSISTANT'))),
  CONSTRAINT `ck_h2_seq` CHECK (((`sequence_no` >= 1) and (`attempt` >= 0) and (`lease_token` >= 0))),
  CONSTRAINT `ck_h2_snapshot` CHECK (((`retrieval_snapshot` is null) or (json_type(`retrieval_snapshot`) = _utf8mb4'OBJECT'))),
  CONSTRAINT `ck_h2_status` CHECK ((`status` in (_utf8mb4'QUEUED',_utf8mb4'GENERATING',_utf8mb4'RETRY_WAIT',_utf8mb4'COMPLETED',_utf8mb4'FAILED',_utf8mb4'CANCELLED'))),
  CONSTRAINT `ck_h2_tokens` CHECK ((((`input_tokens` is null) or (`input_tokens` >= 0)) and ((`output_tokens` is null) or (`output_tokens` >= 0))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='H2 발화·답변·생성 작업';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `consent_records` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '동의 기록',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '사용자',
  `purpose` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'RECORDING_STORAGE / EXTERNAL_STT / EXTERNAL_LLM / CHAT_AI',
  `policy_version` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '동의 문서 버전',
  `accepted` tinyint(1) NOT NULL COMMENT '동의 또는 철회',
  `recorded_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '이력 시각',
  PRIMARY KEY (`id`),
  KEY `ix_consent_latest` (`user_id`,`purpose`,`recorded_at` DESC),
  KEY `ix_a2_user_id` (`user_id`),
  CONSTRAINT `fk_a2_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_a2_1` CHECK ((`purpose` in (_utf8mb4'RECORDING_STORAGE',_utf8mb4'EXTERNAL_STT',_utf8mb4'EXTERNAL_LLM',_utf8mb4'CHAT_AI'))),
  CONSTRAINT `ck_a2_2` CHECK ((char_length(trim(`purpose`)) > 0)),
  CONSTRAINT `ck_a2_3` CHECK ((char_length(trim(`policy_version`)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='처리 동의 이력';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `deletion_jobs` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '삭제 작업',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '요청 소유자',
  `session_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '세션 삭제일 때',
  `target_type` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'SESSION / USER',
  `target_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '대상 소멸 후에도 유지, FK 아님',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED',
  `progress` json NOT NULL COMMENT '객체·DB·스풀 정리 상태',
  `attempt` int NOT NULL DEFAULT '0' COMMENT '실행 횟수',
  `next_attempt_at` datetime(6) DEFAULT NULL COMMENT '재시도 시각',
  `requested_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '접수 시각',
  `finished_at` datetime(6) DEFAULT NULL COMMENT '완료 시각',
  `expires_at` datetime(6) DEFAULT NULL COMMENT '완료 후 운영 메타 만료',
  `uq_deletion_active_guard` tinyint GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'QUEUED',_utf8mb4'RUNNING',_utf8mb4'FAILED')) then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_deletion_active` (`target_type`,`target_id`,`uq_deletion_active_guard`),
  KEY `ix_delete_queue` (`next_attempt_at`,`requested_at`),
  KEY `ix_f5_user_id` (`user_id`),
  KEY `ix_f5_session_id` (`session_id`),
  KEY `ix_f5_expiry` (`expires_at`),
  CONSTRAINT `fk_f5_session_id` FOREIGN KEY (`session_id`) REFERENCES `sessions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_f5_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f5_1` CHECK ((`status` in (_utf8mb4'QUEUED',_utf8mb4'RUNNING',_utf8mb4'SUCCEEDED',_utf8mb4'FAILED'))),
  CONSTRAINT `ck_f5_2` CHECK ((`target_type` in (_utf8mb4'SESSION',_utf8mb4'USER',_utf8mb4'CHAT'))),
  CONSTRAINT `ck_f5_3` CHECK ((char_length(trim(`target_type`)) > 0)),
  CONSTRAINT `ck_f5_4` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_f5_5` CHECK ((json_type(`progress`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_f5_6` CHECK ((`attempt` >= 0)),
  CONSTRAINT `ck_f5_7` CHECK (((`status` <> _utf8mb4'SUCCEEDED') or ((`finished_at` is not null) and (`expires_at` is not null) and (`expires_at` > `finished_at`))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='비동기 삭제 진행';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `deletion_tombstones` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '삭제 방어 기록',
  `deletion_job_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '삭제 작업',
  `target_type` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'USER / SESSION / ROUND',
  `target_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '삭제 대상 ID, 의도적으로 FK 없음',
  `object_prefix` text COLLATE utf8mb4_0900_as_cs COMMENT '늦게 생긴 객체 정리 범위',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '접근 차단 시각',
  `purge_after` datetime(6) DEFAULT NULL COMMENT '완료·백업 만료 확인 후 정리 가능',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_f6_1` (`target_type`,`target_id`),
  KEY `ix_tombstones_purge` (`purge_after`),
  KEY `ix_f6_deletion_job_id` (`deletion_job_id`),
  CONSTRAINT `fk_f6_deletion_job_id` FOREIGN KEY (`deletion_job_id`) REFERENCES `deletion_jobs` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f6_1` CHECK ((`target_type` in (_utf8mb4'USER',_utf8mb4'SESSION',_utf8mb4'ROUND',_utf8mb4'CHAT'))),
  CONSTRAINT `ck_f6_2` CHECK ((char_length(trim(`target_type`)) > 0)),
  CONSTRAINT `ck_f6_3` CHECK ((char_length(trim(`object_prefix`)) > 0)),
  CONSTRAINT `ck_f6_4` CHECK (((`purge_after` is null) or (`purge_after` > `created_at`)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='삭제 방어·복구 반영';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `evidence` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '근거',
  `feedback_item_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '카드',
  `media_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '증빙 원본',
  `transcript_span_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '발화 근거',
  `behavior_event_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '행동 근거',
  `source_type` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'TRANSCRIPT / BEHAVIOR / ANSWER_RANGE',
  `start_ms` int NOT NULL COMMENT '시작',
  `end_ms` int NOT NULL COMMENT '종료',
  PRIMARY KEY (`id`),
  KEY `ix_d3_feedback_item_id` (`feedback_item_id`),
  KEY `ix_d3_media_id` (`media_id`),
  KEY `ix_d3_transcript_span_id` (`transcript_span_id`),
  KEY `ix_d3_behavior_event_id` (`behavior_event_id`),
  CONSTRAINT `fk_d3_behavior_event_id` FOREIGN KEY (`behavior_event_id`) REFERENCES `behavior_events` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d3_feedback_item_id` FOREIGN KEY (`feedback_item_id`) REFERENCES `feedback_items` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d3_media_id` FOREIGN KEY (`media_id`) REFERENCES `media_assets` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d3_transcript_span_id` FOREIGN KEY (`transcript_span_id`) REFERENCES `transcript_spans` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_d3_1` CHECK ((`source_type` in (_utf8mb4'TRANSCRIPT',_utf8mb4'BEHAVIOR',_utf8mb4'ANSWER_RANGE'))),
  CONSTRAINT `ck_d3_2` CHECK ((char_length(trim(`source_type`)) > 0)),
  CONSTRAINT `ck_d3_3` CHECK (((`start_ms` >= 0) and (`end_ms` > `start_ms`) and (`end_ms` <= 300000))),
  CONSTRAINT `ck_d3_4` CHECK ((((`source_type` = _utf8mb4'TRANSCRIPT') and (`transcript_span_id` is not null) and (`behavior_event_id` is null)) or ((`source_type` = _utf8mb4'BEHAVIOR') and (`behavior_event_id` is not null) and (`transcript_span_id` is null)) or ((`source_type` = _utf8mb4'ANSWER_RANGE') and (`transcript_span_id` is null) and (`behavior_event_id` is null))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='피드백의 영상·발화 근거';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_evidence_insert` BEFORE INSERT ON `evidence` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 DECLARE rr CHAR(36); DECLARE tv CHAR(36); DECLARE ov INT;
 SELECT rp.round_id,rp.transcript_revision_id,rp.observation_revision INTO rr,tv,ov FROM reports rp JOIN feedback_items f ON f.report_id=rp.id WHERE f.id=NEW.feedback_item_id;
 SELECT COUNT(*) INTO n FROM media_assets WHERE id=NEW.media_id AND round_id=rr AND kind='ORIGINAL_VIDEO' AND duration_ms>=NEW.end_ms;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='evidence media/clock mismatch'; END IF;
 IF NEW.source_type='TRANSCRIPT' THEN
  SELECT COUNT(*) INTO n FROM transcript_spans WHERE id=NEW.transcript_span_id AND transcript_revision_id=tv AND NEW.start_ms<end_ms AND NEW.end_ms>start_ms;
 ELSEIF NEW.source_type='BEHAVIOR' THEN
  SELECT COUNT(*) INTO n FROM behavior_events WHERE id=NEW.behavior_event_id AND round_id=rr AND observation_revision=ov AND verification='VERIFIED' AND NEW.start_ms<end_ms AND NEW.end_ms>start_ms;
 END IF;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='evidence source mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_evidence_update` BEFORE UPDATE ON `evidence` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 DECLARE rr CHAR(36); DECLARE tv CHAR(36); DECLARE ov INT;
 SELECT rp.round_id,rp.transcript_revision_id,rp.observation_revision INTO rr,tv,ov FROM reports rp JOIN feedback_items f ON f.report_id=rp.id WHERE f.id=NEW.feedback_item_id;
 SELECT COUNT(*) INTO n FROM media_assets WHERE id=NEW.media_id AND round_id=rr AND kind='ORIGINAL_VIDEO' AND duration_ms>=NEW.end_ms;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='evidence media/clock mismatch'; END IF;
 IF NEW.source_type='TRANSCRIPT' THEN
  SELECT COUNT(*) INTO n FROM transcript_spans WHERE id=NEW.transcript_span_id AND transcript_revision_id=tv AND NEW.start_ms<end_ms AND NEW.end_ms>start_ms;
 ELSEIF NEW.source_type='BEHAVIOR' THEN
  SELECT COUNT(*) INTO n FROM behavior_events WHERE id=NEW.behavior_event_id AND round_id=rr AND observation_revision=ov AND verification='VERIFIED' AND NEW.start_ms<end_ms AND NEW.end_ms>start_ms;
 END IF;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='evidence source mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `feedback_baselines` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '사용자',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '추적 지표 버전',
  `source_feedback_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '자동 비교 기준의 피드백 카드',
  `baseline_round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '기준 라운드',
  `baseline_value` decimal(18,6) DEFAULT NULL COMMENT '기준값',
  `baseline_context` json NOT NULL COMMENT '유효 시간·분석 조건·출처 보고서 버전',
  `status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / COMPLETED / ARCHIVED / BASELINE_MISSING',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '상태 변경 시각',
  `baseline_report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '기준값을 가져온 정확한 보고서',
  `uq_goals_active_metric_guard` tinyint GENERATED ALWAYS AS ((case when (`status` = _utf8mb4'ACTIVE') then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_goals_active_metric` (`user_id`,`metric_id`,`uq_goals_active_metric_guard`),
  KEY `ix_goals_status` (`user_id`,`status`),
  KEY `ix_e2_user_id` (`user_id`),
  KEY `ix_e2_metric_id` (`metric_id`),
  KEY `ix_e2_source_feedback_id` (`source_feedback_id`),
  KEY `ix_e2_baseline_round_id` (`baseline_round_id`),
  KEY `ix_e2_baseline_report_id` (`baseline_report_id`),
  CONSTRAINT `fk_e2_baseline_report_id` FOREIGN KEY (`baseline_report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e2_baseline_round_id` FOREIGN KEY (`baseline_round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e2_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e2_source_feedback_id` FOREIGN KEY (`source_feedback_id`) REFERENCES `feedback_items` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e2_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_e2_1` CHECK ((`status` in (_utf8mb4'ACTIVE',_utf8mb4'COMPLETED',_utf8mb4'ARCHIVED',_utf8mb4'BASELINE_MISSING'))),
  CONSTRAINT `ck_e2_2` CHECK ((json_type(`baseline_context`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_e2_3` CHECK ((char_length(trim(`status`)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='이전 피드백 자동 비교 기준';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `feedback_comparisons` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '비교 기록',
  `baseline_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID',
  `report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '평가 대상 보고서',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '실제 측정 정의 버전',
  `value` decimal(18,6) DEFAULT NULL COMMENT '분모 0·미측정은 NULL',
  `valid_duration_ms` int NOT NULL COMMENT '유효 시간',
  `comparable` tinyint(1) NOT NULL COMMENT '비교 가능한지',
  `result` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'IMPROVED / SIMILAR / NEEDS_PRACTICE / NOT_COMPARABLE / PENDING_CRITERIA',
  `reason_codes` json NOT NULL DEFAULT (json_array()) COMMENT '품질·촬영 범위·버전 차이',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_e4_1` (`baseline_id`,`report_id`),
  KEY `fk_e4_report_id_metric_id` (`report_id`,`metric_id`),
  KEY `ix_e4_report_id` (`report_id`),
  KEY `ix_e4_metric_id` (`metric_id`),
  CONSTRAINT `fk_e4_goal_id` FOREIGN KEY (`baseline_id`) REFERENCES `feedback_baselines` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e4_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e4_report_id` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e4_report_id_metric_id` FOREIGN KEY (`report_id`, `metric_id`) REFERENCES `report_metrics` (`report_id`, `metric_id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_e4_1` CHECK ((`result` in (_utf8mb4'IMPROVED',_utf8mb4'SIMILAR',_utf8mb4'NEEDS_PRACTICE',_utf8mb4'NOT_COMPARABLE',_utf8mb4'PENDING_CRITERIA'))),
  CONSTRAINT `ck_e4_2` CHECK ((`valid_duration_ms` >= 0)),
  CONSTRAINT `ck_e4_3` CHECK ((char_length(trim(`result`)) > 0)),
  CONSTRAINT `ck_e4_4` CHECK ((json_type(`reason_codes`) = _utf8mb4'ARRAY')),
  CONSTRAINT `ck_e4_5` CHECK ((((0 <> `comparable`) and (`value` is not null) and (`result` in (_utf8mb4'IMPROVED',_utf8mb4'SIMILAR',_utf8mb4'NEEDS_PRACTICE'))) or ((0 = `comparable`) and (`result` in (_utf8mb4'NOT_COMPARABLE',_utf8mb4'PENDING_CRITERIA')) and (json_length(`reason_codes`) > 0))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='이전 피드백 대비 라운드별 관측';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_comparison_insert` BEFORE INSERT ON `feedback_comparisons` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM feedback_baselines b JOIN report_metrics rm ON rm.report_id=NEW.report_id AND rm.metric_id=NEW.metric_id JOIN reports rp ON rp.id=rm.report_id JOIN rounds r ON r.id=rp.round_id JOIN metric_definitions m ON m.id=rm.metric_id
 WHERE b.id=NEW.baseline_id AND b.user_id=r.user_id AND b.metric_id=NEW.metric_id AND (NEW.value <=> rm.value) AND NEW.valid_duration_ms=rm.valid_duration_ms
 AND (NOT NEW.comparable OR (m.validation_status='VALIDATED' AND b.baseline_report_id IS NOT NULL AND rm.measurement_status='MEASURED'));
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='comparison source or criteria mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_comparison_update` BEFORE UPDATE ON `feedback_comparisons` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM feedback_baselines b JOIN report_metrics rm ON rm.report_id=NEW.report_id AND rm.metric_id=NEW.metric_id JOIN reports rp ON rp.id=rm.report_id JOIN rounds r ON r.id=rp.round_id JOIN metric_definitions m ON m.id=rm.metric_id
 WHERE b.id=NEW.baseline_id AND b.user_id=r.user_id AND b.metric_id=NEW.metric_id AND (NEW.value <=> rm.value) AND NEW.valid_duration_ms=rm.valid_duration_ms
 AND (NOT NEW.comparable OR (m.validation_status='VALIDATED' AND b.baseline_report_id IS NOT NULL AND rm.measurement_status='MEASURED'));
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='comparison source or criteria mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `feedback_items` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '카드',
  `report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '보고서',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '추적 가능한 지표일 때',
  `category` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'VERBAL / NONVERBAL / QUALITY',
  `observation` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '관찰 내용',
  `explanation` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '설명',
  `suggestion` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '다음 행동',
  `priority` smallint NOT NULL COMMENT '1 이상',
  PRIMARY KEY (`id`),
  KEY `ix_feedback_priority` (`report_id`,`priority`),
  KEY `ix_d2_report_id` (`report_id`),
  KEY `ix_d2_metric_id` (`metric_id`),
  CONSTRAINT `fk_d2_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d2_report_id` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_d2_1` CHECK ((`category` in (_utf8mb4'VERBAL',_utf8mb4'NONVERBAL',_utf8mb4'QUALITY'))),
  CONSTRAINT `ck_d2_2` CHECK ((char_length(trim(`category`)) > 0)),
  CONSTRAINT `ck_d2_3` CHECK ((char_length(trim(`observation`)) > 0)),
  CONSTRAINT `ck_d2_4` CHECK ((char_length(trim(`explanation`)) > 0)),
  CONSTRAINT `ck_d2_5` CHECK ((char_length(trim(`suggestion`)) > 0)),
  CONSTRAINT `ck_d2_6` CHECK ((`priority` >= 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='개별 피드백 카드';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `followup_candidates` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '후보',
  `report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '생성 보고서',
  `text` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '후보 질문',
  `rationale` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '질문 이유',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'AVAILABLE' COMMENT 'AVAILABLE / USED / STALE',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  PRIMARY KEY (`id`),
  KEY `ix_d4_report_id` (`report_id`),
  CONSTRAINT `fk_d4_report_id` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_d4_1` CHECK ((`status` in (_utf8mb4'AVAILABLE',_utf8mb4'USED',_utf8mb4'STALE'))),
  CONSTRAINT `ck_d4_2` CHECK ((char_length(trim(`text`)) > 0)),
  CONSTRAINT `ck_d4_3` CHECK ((char_length(trim(`rationale`)) > 0)),
  CONSTRAINT `ck_d4_4` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_d4_5` CHECK ((char_length(`text`) <= 2000))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='꼬리질문 후보';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `followup_sources` (
  `candidate_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '후보',
  `transcript_span_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '발화',
  PRIMARY KEY (`candidate_id`,`transcript_span_id`),
  KEY `ix_d5_transcript_span_id` (`transcript_span_id`),
  CONSTRAINT `fk_d5_candidate_id` FOREIGN KEY (`candidate_id`) REFERENCES `followup_candidates` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d5_transcript_span_id` FOREIGN KEY (`transcript_span_id`) REFERENCES `transcript_spans` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='후보와 발화 근거 연결';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_followup_source_insert` BEFORE INSERT ON `followup_sources` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM followup_candidates c JOIN reports r ON r.id=c.report_id JOIN transcript_spans t ON t.transcript_revision_id=r.transcript_revision_id WHERE c.id=NEW.candidate_id AND t.id=NEW.transcript_span_id;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='followup source revision mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_followup_source_update` BEFORE UPDATE ON `followup_sources` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM followup_candidates c JOIN reports r ON r.id=c.report_id JOIN transcript_spans t ON t.transcript_revision_id=r.transcript_revision_id WHERE c.id=NEW.candidate_id AND t.id=NEW.transcript_span_id;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='followup source revision mismatch'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `idempotency_keys` (
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '사용자',
  `request_scope` varchar(255) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '메서드+구체적 대상 경로',
  `idempotency_key` varchar(128) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'Idempotency-Key',
  `request_hash` char(64) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '정규화된 본문 해시',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'IN_PROGRESS' COMMENT 'IN_PROGRESS / COMPLETED',
  `response_status` smallint DEFAULT NULL COMMENT '완료 HTTP 상태',
  `response_body` json DEFAULT NULL COMMENT '민감 정보 없는 응답',
  `locked_until` datetime(6) DEFAULT NULL COMMENT '중단 요청 점유 만료',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '접수 시각',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 24 hour)) COMMENT '기본 24시간',
  PRIMARY KEY (`user_id`,`request_scope`,`idempotency_key`),
  KEY `ix_f4_expiry` (`expires_at`),
  CONSTRAINT `fk_f4_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f4_1` CHECK ((`status` in (_utf8mb4'IN_PROGRESS',_utf8mb4'COMPLETED'))),
  CONSTRAINT `ck_f4_2` CHECK ((char_length(trim(`request_scope`)) > 0)),
  CONSTRAINT `ck_f4_3` CHECK ((char_length(trim(`idempotency_key`)) > 0)),
  CONSTRAINT `ck_f4_4` CHECK (regexp_like(`request_hash`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_f4_5` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_f4_6` CHECK ((json_type(`response_body`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_f4_7` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_f4_8` CHECK ((((`status` = _utf8mb4'IN_PROGRESS') and (`locked_until` is not null) and (`response_status` is null)) or ((`status` = _utf8mb4'COMPLETED') and (`response_status` is not null) and (`response_status` between 200 and 599))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='사용자 요청 중복 방지';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_chunks` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Qdrant point ID와 동일',
  `version_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `ordinal_no` int NOT NULL,
  `content` longtext COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '인용 검증의 원문 기준',
  `token_count` int NOT NULL,
  `page_no` int DEFAULT NULL,
  `section_title` varchar(255) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `checksum` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `metadata` json NOT NULL COMMENT '직무·주제·언어 등 허용 메타데이터',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_g3_order` (`version_id`,`ordinal_no`),
  CONSTRAINT `fk_g3_version` FOREIGN KEY (`version_id`) REFERENCES `knowledge_versions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_g3_content` CHECK ((char_length(trim(`content`)) > 0)),
  CONSTRAINT `ck_g3_hash` CHECK (regexp_like(`checksum`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_g3_metadata` CHECK ((json_type(`metadata`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_g3_numbers` CHECK (((`ordinal_no` >= 0) and (`token_count` > 0) and ((`page_no` is null) or (`page_no` >= 1))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='G3 검색·인용 청크';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_documents` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `title` varchar(255) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '자료 제목',
  `source_url` varchar(2048) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '허용된 원문 URL',
  `source_type` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'PDF / MARKDOWN / HTML',
  `rights_note` varchar(500) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '색인·인용 허용 근거',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED / RETIRED',
  `active_version_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `fk_g1_active_version` (`id`,`active_version_id`),
  CONSTRAINT `fk_g1_active_version` FOREIGN KEY (`id`, `active_version_id`) REFERENCES `knowledge_versions` (`document_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_g1_rights` CHECK ((char_length(trim(`rights_note`)) > 0)),
  CONSTRAINT `ck_g1_source` CHECK ((`source_type` in (_utf8mb4'PDF',_utf8mb4'MARKDOWN',_utf8mb4'HTML'))),
  CONSTRAINT `ck_g1_status` CHECK ((`status` in (_utf8mb4'DRAFT',_utf8mb4'PUBLISHED',_utf8mb4'RETIRED'))),
  CONSTRAINT `ck_g1_title` CHECK ((char_length(trim(`title`)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='G1 RAG 지식 문서';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_index_jobs` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `version_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'QUEUED',
  `attempt` int NOT NULL DEFAULT '0',
  `lease_token` bigint NOT NULL DEFAULT '0',
  `lease_owner` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `lease_expires_at` datetime(6) DEFAULT NULL,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `error_code` varchar(80) COLLATE utf8mb4_0900_as_cs DEFAULT NULL,
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `finished_at` datetime(6) DEFAULT NULL,
  `auto_retry_count` smallint NOT NULL DEFAULT '0' COMMENT '현재 자동 재시도 주기 0~2',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_g4_version` (`version_id`),
  KEY `ix_g4_claim` (`status`,`next_attempt_at`,`created_at`),
  CONSTRAINT `fk_g4_version` FOREIGN KEY (`version_id`) REFERENCES `knowledge_versions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_g4_attempt` CHECK (((`attempt` >= 0) and (`lease_token` >= 0))),
  CONSTRAINT `ck_g4_auto_retry` CHECK ((`auto_retry_count` between 0 and 2)),
  CONSTRAINT `ck_g4_finished` CHECK (((`status` not in (_utf8mb4'SUCCEEDED',_utf8mb4'FAILED',_utf8mb4'CANCELLED')) or (`finished_at` is not null))),
  CONSTRAINT `ck_g4_lease` CHECK (((`status` <> _utf8mb4'RUNNING') or ((`lease_owner` is not null) and (`lease_expires_at` is not null)))),
  CONSTRAINT `ck_g4_status` CHECK ((`status` in (_utf8mb4'QUEUED',_utf8mb4'RUNNING',_utf8mb4'RETRY_WAIT',_utf8mb4'SUCCEEDED',_utf8mb4'FAILED',_utf8mb4'CANCELLED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='G4 RAG 색인 작업·재시도';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_versions` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `document_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `version_no` int NOT NULL,
  `object_key` varchar(1024) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'S3 원문',
  `checksum` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / INDEXING / READY / FAILED / RETIRED',
  `embedding_model` varchar(120) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `embedding_dimensions` int NOT NULL,
  `chunker_version` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL,
  `collection_name` varchar(120) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '임베딩 모델·차원별 Qdrant 컬렉션',
  `chunk_count` int NOT NULL DEFAULT '0',
  `indexed_count` int NOT NULL DEFAULT '0',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `indexed_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_g2_version` (`document_id`,`version_no`),
  UNIQUE KEY `uq_g2_doc_id` (`document_id`,`id`),
  CONSTRAINT `fk_g2_document` FOREIGN KEY (`document_id`) REFERENCES `knowledge_documents` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_g2_hash` CHECK (regexp_like(`checksum`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_g2_number` CHECK (((`version_no` >= 1) and (`embedding_dimensions` > 0) and (`chunk_count` >= 0) and (`indexed_count` >= 0) and (`indexed_count` <= `chunk_count`))),
  CONSTRAINT `ck_g2_ready` CHECK (((`status` <> _utf8mb4'READY') or ((`chunk_count` > 0) and (`indexed_count` = `chunk_count`) and (`indexed_at` is not null)))),
  CONSTRAINT `ck_g2_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'INDEXING',_utf8mb4'READY',_utf8mb4'FAILED',_utf8mb4'RETIRED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='G2 원문·임베딩 버전';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `media_assets` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '미디어 식별자',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `kind` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'ORIGINAL_VIDEO / AUDIO / THUMBNAIL / CLIP',
  `mime_type` varchar(100) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '미디어 타입',
  `object_key` varchar(1024) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '비공개 S3 객체 키',
  `status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'UPLOADING' COMMENT 'UPLOADING / FINALIZING / READY / FAILED / EXPIRED / DELETING / DELETED',
  `size_bytes` bigint NOT NULL DEFAULT '0' COMMENT '0 이상, 기본 0',
  `duration_ms` int DEFAULT NULL COMMENT '영상/음성 길이',
  `checksum` char(64) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '완성 객체 SHA-256',
  `expected_chunks` int DEFAULT NULL COMMENT '종료 manifest 조각 수',
  `manifest_hash` char(64) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '불변 종료 manifest 해시',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 30 day)) COMMENT '원본·증빙 30일',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `deleted_at` datetime(6) DEFAULT NULL COMMENT '객체 삭제 시각',
  `source_media_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '파생 영상·썸네일의 원본',
  `source_start_ms` int DEFAULT NULL COMMENT '원본 기준 파생 구간 시작 ms',
  `source_end_ms` int DEFAULT NULL COMMENT '원본 기준 파생 구간 끝 ms',
  `uq_media_original_guard` tinyint GENERATED ALWAYS AS ((case when ((`kind` = _utf8mb4'ORIGINAL_VIDEO') and (`status` in (_utf8mb4'UPLOADING',_utf8mb4'FINALIZING',_utf8mb4'READY'))) then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c1_2` (`round_id`,`id`),
  UNIQUE KEY `uq_c1_1` (`object_key`),
  UNIQUE KEY `uq_media_original` (`round_id`,`uq_media_original_guard`),
  KEY `fk_c1_round_id_source_media_id` (`round_id`,`source_media_id`),
  KEY `ix_c1_source_media_id` (`source_media_id`),
  KEY `ix_c1_expiry` (`expires_at`),
  CONSTRAINT `fk_c1_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_c1_round_id_source_media_id` FOREIGN KEY (`round_id`, `source_media_id`) REFERENCES `media_assets` (`round_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c1_1` CHECK ((`kind` in (_utf8mb4'ORIGINAL_VIDEO',_utf8mb4'AUDIO',_utf8mb4'THUMBNAIL',_utf8mb4'CLIP'))),
  CONSTRAINT `ck_c1_10` CHECK (regexp_like(`manifest_hash`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_c1_11` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_c1_12` CHECK ((`expected_chunks` > 0)),
  CONSTRAINT `ck_c1_13` CHECK (((`status` <> _utf8mb4'READY') or ((`object_key` is not null) and (`size_bytes` > 0) and (`checksum` is not null) and ((`kind` = _utf8mb4'THUMBNAIL') or (`duration_ms` is not null))))),
  CONSTRAINT `ck_c1_14` CHECK ((((`source_media_id` is null) and (`source_start_ms` is null) and (`source_end_ms` is null) and (`kind` not in (_utf8mb4'CLIP',_utf8mb4'THUMBNAIL'))) or ((`source_media_id` is not null) and (`source_media_id` <> `id`) and (`source_start_ms` is not null) and (`source_end_ms` is not null) and (`source_start_ms` >= 0) and (`source_end_ms` > `source_start_ms`) and (`source_end_ms` <= 300000) and (`kind` <> _utf8mb4'ORIGINAL_VIDEO')))),
  CONSTRAINT `ck_c1_2` CHECK ((`status` in (_utf8mb4'UPLOADING',_utf8mb4'FINALIZING',_utf8mb4'READY',_utf8mb4'FAILED',_utf8mb4'EXPIRED',_utf8mb4'DELETING',_utf8mb4'DELETED'))),
  CONSTRAINT `ck_c1_3` CHECK ((char_length(trim(`kind`)) > 0)),
  CONSTRAINT `ck_c1_4` CHECK ((char_length(trim(`mime_type`)) > 0)),
  CONSTRAINT `ck_c1_5` CHECK ((char_length(trim(`object_key`)) > 0)),
  CONSTRAINT `ck_c1_6` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_c1_7` CHECK ((`size_bytes` >= 0)),
  CONSTRAINT `ck_c1_8` CHECK ((`duration_ms` between 1 and 300000)),
  CONSTRAINT `ck_c1_9` CHECK (regexp_like(`checksum`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='원본·증빙·음성 메타';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `metric_definitions` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '지표 버전',
  `metric_key` varchar(60) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'HEAD_DIRECTION_CHANGE 등',
  `definition_version` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '정의 버전',
  `label` varchar(100) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '사용자 표시 이름',
  `unit` varchar(30) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'COUNT_PER_MIN / RATIO / RUBRIC',
  `direction` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'LOWER_BETTER / HIGHER_BETTER / DESCRIPTIVE',
  `min_valid_duration_ms` int DEFAULT NULL COMMENT '검증 전 NULL',
  `thresholds` json DEFAULT NULL COMMENT '판정 기준, 검증 전 NULL',
  `validation_status` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'UNVALIDATED / VALIDATED / RETIRED',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '등록 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_e1_1` (`metric_key`,`definition_version`),
  CONSTRAINT `ck_e1_1` CHECK ((`unit` in (_utf8mb4'COUNT_PER_MIN',_utf8mb4'RATIO',_utf8mb4'RUBRIC'))),
  CONSTRAINT `ck_e1_10` CHECK ((char_length(trim(`validation_status`)) > 0)),
  CONSTRAINT `ck_e1_11` CHECK ((`min_valid_duration_ms` >= 0)),
  CONSTRAINT `ck_e1_12` CHECK (((`validation_status` <> _utf8mb4'VALIDATED') or (`thresholds` is not null))),
  CONSTRAINT `ck_e1_2` CHECK ((`direction` in (_utf8mb4'LOWER_BETTER',_utf8mb4'HIGHER_BETTER',_utf8mb4'DESCRIPTIVE'))),
  CONSTRAINT `ck_e1_3` CHECK ((`validation_status` in (_utf8mb4'UNVALIDATED',_utf8mb4'VALIDATED',_utf8mb4'RETIRED'))),
  CONSTRAINT `ck_e1_4` CHECK ((char_length(trim(`metric_key`)) > 0)),
  CONSTRAINT `ck_e1_5` CHECK ((char_length(trim(`definition_version`)) > 0)),
  CONSTRAINT `ck_e1_6` CHECK ((char_length(trim(`label`)) > 0)),
  CONSTRAINT `ck_e1_7` CHECK ((char_length(trim(`unit`)) > 0)),
  CONSTRAINT `ck_e1_8` CHECK ((char_length(trim(`direction`)) > 0)),
  CONSTRAINT `ck_e1_9` CHECK ((json_type(`thresholds`) = _utf8mb4'OBJECT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='지표·판정 기준 버전';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `observation_batches` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '배치',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `stream_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '재연결 스트림',
  `batch_sequence` int NOT NULL COMMENT '스트림 내 배치 순번',
  `observation_revision` int NOT NULL DEFAULT '1' COMMENT '관찰 입력 버전',
  `payload_hash` char(64) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '압축 자료 해시',
  `object_key` varchar(1024) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'S3 압축 좌표·특징',
  `received_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '수신 시각',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 24 hour)) COMMENT '완료 후 24시간 이내 정리',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c5_1` (`round_id`,`stream_id`,`batch_sequence`),
  UNIQUE KEY `uq_c5_2` (`object_key`),
  KEY `ix_c5_expiry` (`expires_at`),
  CONSTRAINT `fk_c5_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c5_1` CHECK ((`batch_sequence` >= 0)),
  CONSTRAINT `ck_c5_2` CHECK ((`observation_revision` >= 1)),
  CONSTRAINT `ck_c5_3` CHECK (regexp_like(`payload_hash`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_c5_4` CHECK ((char_length(trim(`object_key`)) > 0)),
  CONSTRAINT `ck_c5_5` CHECK ((`expires_at` > `received_at`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='원시 관찰 배치 참조';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `observation_quality` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '품질 요약',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '버전이 고정된 지표',
  `observation_revision` int NOT NULL DEFAULT '1' COMMENT '관찰 버전',
  `valid_duration_ms` int NOT NULL COMMENT '해당 지표 유효 관찰 시간',
  `valid_intervals` json NOT NULL COMMENT '유효 구간 배열',
  `effective_fps` decimal(7,3) NOT NULL COMMENT '실제 분석률',
  `coverage_ratio` decimal(5,4) NOT NULL COMMENT '0~1',
  `quality_flags` json NOT NULL DEFAULT (json_array()) COMMENT '가림·화면 밖·누락 사유',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c6_1` (`round_id`,`metric_id`,`observation_revision`),
  KEY `ix_c6_metric_id` (`metric_id`),
  CONSTRAINT `fk_c6_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_c6_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c6_1` CHECK ((`observation_revision` >= 1)),
  CONSTRAINT `ck_c6_2` CHECK ((`valid_duration_ms` >= 0)),
  CONSTRAINT `ck_c6_3` CHECK ((json_type(`valid_intervals`) = _utf8mb4'ARRAY')),
  CONSTRAINT `ck_c6_4` CHECK ((`effective_fps` >= 0)),
  CONSTRAINT `ck_c6_5` CHECK ((`coverage_ratio` between 0 and 1)),
  CONSTRAINT `ck_c6_6` CHECK ((json_type(`quality_flags`) = _utf8mb4'ARRAY'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='지표별 관찰 품질';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `outbox_events` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'message_id',
  `job_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '분석 작업이면 연결',
  `aggregate_type` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'ROUND / SESSION / DELETION 등',
  `aggregate_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '논리 식별자, DB FK 아님',
  `event_type` varchar(60) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '이벤트 종류',
  `routing_key` varchar(80) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '허용된 routing idempotency_key',
  `schema_version` int NOT NULL DEFAULT '1' COMMENT '메시지 계약 버전',
  `payload` json NOT NULL COMMENT '메시지 본문, 대형 미디어 없음',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / PUBLISHING / SENT / FAILED',
  `publish_attempts` int NOT NULL DEFAULT '0' COMMENT '발행 횟수',
  `locked_until` datetime(6) DEFAULT NULL COMMENT '발행기 점유 만료',
  `available_at` datetime(6) NOT NULL COMMENT '재발행 가능 시각',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `published_at` datetime(6) DEFAULT NULL COMMENT 'confirm 확인 시각',
  `lease_token` bigint NOT NULL DEFAULT '0' COMMENT '발행기 claim마다 증가하는 토큰',
  PRIMARY KEY (`id`),
  KEY `ix_outbox_pending` (`available_at`,`created_at`),
  KEY `ix_outbox_claim` (`locked_until`),
  KEY `ix_f2_job_id` (`job_id`),
  CONSTRAINT `fk_f2_job_id` FOREIGN KEY (`job_id`) REFERENCES `analysis_jobs` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f2_1` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'PUBLISHING',_utf8mb4'SENT',_utf8mb4'FAILED'))),
  CONSTRAINT `ck_f2_10` CHECK ((`lease_token` >= 0)),
  CONSTRAINT `ck_f2_11` CHECK (((`status` <> _utf8mb4'PUBLISHING') or (`locked_until` is not null))),
  CONSTRAINT `ck_f2_12` CHECK (((`status` <> _utf8mb4'SENT') or (`published_at` is not null))),
  CONSTRAINT `ck_f2_2` CHECK ((`aggregate_type` in (_utf8mb4'ROUND',_utf8mb4'SESSION',_utf8mb4'USER',_utf8mb4'DELETION',_utf8mb4'CHAT',_utf8mb4'KNOWLEDGE'))),
  CONSTRAINT `ck_f2_3` CHECK ((char_length(trim(`aggregate_type`)) > 0)),
  CONSTRAINT `ck_f2_4` CHECK ((char_length(trim(`event_type`)) > 0)),
  CONSTRAINT `ck_f2_5` CHECK ((char_length(trim(`routing_key`)) > 0)),
  CONSTRAINT `ck_f2_6` CHECK ((`schema_version` >= 1)),
  CONSTRAINT `ck_f2_7` CHECK ((json_type(`payload`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_f2_8` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_f2_9` CHECK ((`publish_attempts` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='DB→RabbitMQ 전달 기록';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `processed_events` (
  `event_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '발행자가 부여한 안정적인 이벤트 ID',
  `job_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '작업 결과이면 연결',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '실시간 결과이면 연결',
  `consumer_name` varchar(80) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'Spring 결과 소비자',
  `payload_hash` char(64) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '동일 ID·다른 본문 탐지',
  `received_attempt` int DEFAULT NULL COMMENT '수신 시도 번호',
  `received_lease_token` bigint DEFAULT NULL COMMENT '수신 실행 토큰',
  `outcome` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'APPLIED / IGNORED_STALE / REJECTED',
  `processed_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '트랜잭션 완료 시각',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 7 day)) COMMENT '중복 방지 기록 정리 기한',
  PRIMARY KEY (`event_id`),
  KEY `ix_f3_job_id` (`job_id`),
  KEY `ix_f3_round_id` (`round_id`),
  KEY `ix_f3_expiry` (`expires_at`),
  CONSTRAINT `fk_f3_job_id` FOREIGN KEY (`job_id`) REFERENCES `analysis_jobs` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_f3_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_f3_1` CHECK ((`outcome` in (_utf8mb4'APPLIED',_utf8mb4'IGNORED_STALE',_utf8mb4'REJECTED'))),
  CONSTRAINT `ck_f3_2` CHECK ((char_length(trim(`consumer_name`)) > 0)),
  CONSTRAINT `ck_f3_3` CHECK (regexp_like(`payload_hash`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_f3_4` CHECK ((`received_attempt` >= 0)),
  CONSTRAINT `ck_f3_5` CHECK ((`received_lease_token` >= 0)),
  CONSTRAINT `ck_f3_6` CHECK ((char_length(trim(`outcome`)) > 0)),
  CONSTRAINT `ck_f3_7` CHECK ((`expires_at` > `processed_at`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='소비 결과 중복 방지';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `questions` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '질문 식별자',
  `text` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '질문 원문',
  `category` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'GENERAL / EXPERIENCE / MOTIVATION / TECHNICAL',
  `job_role` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '대상 직무',
  `rubric` json NOT NULL COMMENT '평가 기준',
  `version` int NOT NULL DEFAULT '1' COMMENT '1 이상',
  `active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '선택 가능 여부',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  PRIMARY KEY (`id`),
  CONSTRAINT `ck_b1_1` CHECK ((`category` in (_utf8mb4'GENERAL',_utf8mb4'EXPERIENCE',_utf8mb4'MOTIVATION',_utf8mb4'TECHNICAL'))),
  CONSTRAINT `ck_b1_2` CHECK ((char_length(trim(`text`)) > 0)),
  CONSTRAINT `ck_b1_3` CHECK ((char_length(trim(`category`)) > 0)),
  CONSTRAINT `ck_b1_4` CHECK ((char_length(trim(`job_role`)) > 0)),
  CONSTRAINT `ck_b1_5` CHECK ((json_type(`rubric`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_b1_6` CHECK ((`version` >= 1)),
  CONSTRAINT `ck_b1_7` CHECK ((char_length(`text`) <= 2000))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='예시 질문 은행';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `realtime_tickets` (
  `channel` varchar(8) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'AUDIO 또는 VIDEO 채널',
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '티켓 레코드',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '허용 라운드',
  `token_hash` char(64) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'SHA-256 해시만 저장',
  `input_revision` int NOT NULL DEFAULT '1' COMMENT '발급 당시 버전',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 60 second)) COMMENT '발급 후 60초',
  `consumed_at` datetime(6) DEFAULT NULL COMMENT '원자적 1회 사용',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '발급 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_b4_1` (`token_hash`),
  KEY `ix_b4_round_id` (`round_id`),
  KEY `ix_b4_expiry` (`expires_at`),
  CONSTRAINT `fk_b4_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_b4_1` CHECK (regexp_like(`token_hash`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_b4_2` CHECK ((`input_revision` >= 1)),
  CONSTRAINT `ck_b4_3` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_b4_4` CHECK (((`consumed_at` is null) or ((`consumed_at` >= `created_at`) and (`consumed_at` < `expires_at`)))),
  CONSTRAINT `ck_ticket_channel` CHECK ((`channel` in (_utf8mb4'AUDIO',_utf8mb4'VIDEO')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='일회용 촬영 연결 티켓';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `report_metrics` (
  `report_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '보고서 버전',
  `metric_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '지표 정의 버전',
  `observation_quality_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '비언어 지표 품질 요약',
  `value` decimal(18,6) DEFAULT NULL COMMENT '측정값; 측정 불가이면 NULL',
  `numerator` decimal(18,6) DEFAULT NULL COMMENT '분자: 횟수·시간',
  `denominator` decimal(18,6) DEFAULT NULL COMMENT '분모: 유효 분·유효 ms',
  `valid_duration_ms` int NOT NULL COMMENT '유효 관찰 시간 ms',
  `measurement_status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'MEASURED / NOT_MEASURABLE / FAILED',
  `reason_codes` json NOT NULL DEFAULT (json_array()) COMMENT '미측정·실패 사유 배열',
  `details` json NOT NULL COMMENT '계산식·루브릭·schema_version',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '게시 시각',
  PRIMARY KEY (`report_id`,`metric_id`),
  KEY `ix_e5_metric_id` (`metric_id`),
  KEY `ix_e5_observation_quality_id` (`observation_quality_id`),
  CONSTRAINT `fk_e5_metric_id` FOREIGN KEY (`metric_id`) REFERENCES `metric_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e5_observation_quality_id` FOREIGN KEY (`observation_quality_id`) REFERENCES `observation_quality` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e5_report_id` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_e5_1` CHECK ((`measurement_status` in (_utf8mb4'MEASURED',_utf8mb4'NOT_MEASURABLE',_utf8mb4'FAILED'))),
  CONSTRAINT `ck_e5_2` CHECK ((`valid_duration_ms` >= 0)),
  CONSTRAINT `ck_e5_3` CHECK ((char_length(trim(`measurement_status`)) > 0)),
  CONSTRAINT `ck_e5_4` CHECK ((json_type(`reason_codes`) = _utf8mb4'ARRAY')),
  CONSTRAINT `ck_e5_5` CHECK ((json_type(`details`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_e5_6` CHECK ((((`measurement_status` = _utf8mb4'MEASURED') and (`value` is not null)) or ((`measurement_status` in (_utf8mb4'NOT_MEASURABLE',_utf8mb4'FAILED')) and (`value` is null) and (json_length(`reason_codes`) > 0)))),
  CONSTRAINT `ck_e5_7` CHECK (((`numerator` >= 0) and (`denominator` > 0))),
  CONSTRAINT `ck_e5_8` CHECK (((`numerator` is null) = (`denominator` is null)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='보고서별 측정 지표';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_metric_insert` BEFORE INSERT ON `report_metrics` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0; DECLARE unit_name VARCHAR(24);
 SELECT unit INTO unit_name FROM metric_definitions WHERE id=NEW.metric_id;
 IF NEW.observation_quality_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM observation_quality q JOIN reports r ON r.round_id=q.round_id AND r.observation_revision=q.observation_revision WHERE r.id=NEW.report_id AND q.id=NEW.observation_quality_id AND q.metric_id=NEW.metric_id AND q.valid_duration_ms=NEW.valid_duration_ms;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='metric quality mismatch'; END IF;
 END IF;
 IF NEW.measurement_status='MEASURED' AND unit_name IN ('COUNT_PER_MIN','RATIO') THEN
  IF NEW.numerator IS NULL OR NEW.denominator IS NULL OR NEW.denominator<=0 OR NEW.valid_duration_ms=0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='missing positive denominator'; END IF;
  IF ABS(NEW.value-NEW.numerator/NEW.denominator)>0.000001 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='metric calculation mismatch'; END IF;
  IF unit_name='RATIO' AND NEW.value NOT BETWEEN 0 AND 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='ratio out of range'; END IF;
 END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_metric_immutable` BEFORE UPDATE ON `report_metrics` FOR EACH ROW BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='published metric immutable';
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reports` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '보고서',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `transcript_revision_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '사용한 확정 전사',
  `version` int NOT NULL DEFAULT '1' COMMENT '보고서 버전',
  `input_revision` int NOT NULL DEFAULT '1' COMMENT '평가 입력 버전',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'PARTIAL / READY',
  `summary` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '요약',
  `strengths` json NOT NULL DEFAULT (json_array()) COMMENT '잘한 점',
  `limitations` json NOT NULL DEFAULT (json_array()) COMMENT '누락·제한',
  `input_snapshot` json NOT NULL COMMENT '사용한 지표·관찰 버전·모델·근거 ID 명세',
  `model_version` varchar(100) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'LLM 모델 또는 비LLM 부분 보고서 식별',
  `prompt_version` varchar(60) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '프롬프트 버전',
  `rubric_version` varchar(60) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '평가 기준',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '게시 시각',
  `observation_revision` int DEFAULT '1' COMMENT '보고서가 고정한 관측 버전',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_d1_1` (`round_id`,`version`),
  KEY `fk_d1_round_id_transcript_revision_id` (`round_id`,`transcript_revision_id`),
  KEY `ix_d1_transcript_revision_id` (`transcript_revision_id`),
  CONSTRAINT `fk_d1_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_d1_round_id_transcript_revision_id` FOREIGN KEY (`round_id`, `transcript_revision_id`) REFERENCES `transcript_revisions` (`round_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_d1_1` CHECK ((`status` in (_utf8mb4'PARTIAL',_utf8mb4'READY'))),
  CONSTRAINT `ck_d1_10` CHECK ((char_length(trim(`prompt_version`)) > 0)),
  CONSTRAINT `ck_d1_11` CHECK ((char_length(trim(`rubric_version`)) > 0)),
  CONSTRAINT `ck_d1_12` CHECK ((`observation_revision` >= 1)),
  CONSTRAINT `ck_d1_13` CHECK (((`status` <> _utf8mb4'READY') or (`transcript_revision_id` is not null))),
  CONSTRAINT `ck_d1_2` CHECK ((`version` >= 1)),
  CONSTRAINT `ck_d1_3` CHECK ((`input_revision` >= 1)),
  CONSTRAINT `ck_d1_4` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_d1_5` CHECK ((char_length(trim(`summary`)) > 0)),
  CONSTRAINT `ck_d1_6` CHECK ((json_type(`strengths`) = _utf8mb4'ARRAY')),
  CONSTRAINT `ck_d1_7` CHECK ((json_type(`limitations`) = _utf8mb4'ARRAY')),
  CONSTRAINT `ck_d1_8` CHECK ((json_type(`input_snapshot`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_d1_9` CHECK ((char_length(trim(`model_version`)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='버전별 면접 보고서';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_report_insert` BEFORE INSERT ON `reports` FOR EACH ROW BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM rounds r JOIN sessions s ON s.id=r.session_id
 WHERE r.id=NEW.round_id AND r.input_revision=NEW.input_revision AND r.status<>'CANCELLED' AND s.status NOT IN ('DELETING','DELETED');
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='stale/deleted report input'; END IF;
 IF NEW.transcript_revision_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM transcript_revisions WHERE id=NEW.transcript_revision_id AND round_id=NEW.round_id AND status='FINAL';
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='report requires same-round FINAL transcript'; END IF;
 END IF;
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_report_immutable` BEFORE UPDATE ON `reports` FOR EACH ROW BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='published report immutable';
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rounds` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `session_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '면접 세션',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '사용자당 진행 라운드 제약용',
  `question_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '예시 질문일 때만',
  `parent_round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '꼬리질문 원 라운드',
  `retry_of_round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '재답변 대상',
  `candidate_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '선택한 꼬리질문 후보',
  `sequence_no` int NOT NULL COMMENT '세션 내 1부터 증가',
  `kind` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'ROOT / FOLLOWUP / RETRY',
  `status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'CREATED' COMMENT 'CREATED / RECORDING / FINALIZING / ANALYZING / PARTIAL_READY / READY / FAILED / CANCELLED',
  `question_snapshot` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '실제로 보여준 질문',
  `question_category` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '평가·비교용 유형',
  `rubric_snapshot` json NOT NULL COMMENT '평가 기준·버전',
  `capture_config` json NOT NULL COMMENT '코덱·해상도·방향·분석 설정',
  `input_revision` int NOT NULL DEFAULT '1' COMMENT '현재 평가 입력 버전, 1 이상',
  `stage_status` json NOT NULL COMMENT '단계 상태 요약, 작업 상태에서 갱신',
  `started_at` datetime(6) DEFAULT NULL COMMENT '시작 시각',
  `ended_at` datetime(6) DEFAULT NULL COMMENT '종료 시각',
  `duration_ms` int DEFAULT NULL COMMENT '실제 캡처 길이',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `uq_rounds_active_user_guard` tinyint GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'CREATED',_utf8mb4'RECORDING',_utf8mb4'FINALIZING',_utf8mb4'ANALYZING')) then 1 else NULL end)) STORED,
  `uq_rounds_root_guard` tinyint GENERATED ALWAYS AS ((case when (`kind` = _utf8mb4'ROOT') then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_b3_1` (`session_id`,`sequence_no`),
  UNIQUE KEY `uq_b3_2` (`session_id`,`id`),
  UNIQUE KEY `uq_b3_3` (`candidate_id`),
  UNIQUE KEY `uq_rounds_active_user` (`user_id`,`uq_rounds_active_user_guard`),
  UNIQUE KEY `uq_rounds_root` (`session_id`,`uq_rounds_root_guard`),
  UNIQUE KEY `uq_followup_parent` (`parent_round_id`),
  KEY `fk_b3_session_id_user_id` (`session_id`,`user_id`),
  KEY `fk_b3_session_id_parent_round_id` (`session_id`,`parent_round_id`),
  KEY `fk_b3_session_id_retry_of_round_id` (`session_id`,`retry_of_round_id`),
  KEY `ix_b3_user_id` (`user_id`),
  KEY `ix_b3_question_id` (`question_id`),
  KEY `ix_b3_parent_round_id` (`parent_round_id`),
  KEY `ix_b3_retry_of_round_id` (`retry_of_round_id`),
  CONSTRAINT `fk_b3_candidate_id` FOREIGN KEY (`candidate_id`) REFERENCES `followup_candidates` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_b3_question_id` FOREIGN KEY (`question_id`) REFERENCES `questions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_b3_session_id_parent_round_id` FOREIGN KEY (`session_id`, `parent_round_id`) REFERENCES `rounds` (`session_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_b3_session_id_retry_of_round_id` FOREIGN KEY (`session_id`, `retry_of_round_id`) REFERENCES `rounds` (`session_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_b3_session_id_user_id` FOREIGN KEY (`session_id`, `user_id`) REFERENCES `sessions` (`id`, `user_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_b3_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_b3_1` CHECK ((`kind` in (_utf8mb4'ROOT',_utf8mb4'FOLLOWUP',_utf8mb4'RETRY'))),
  CONSTRAINT `ck_b3_10` CHECK ((json_type(`capture_config`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_b3_11` CHECK ((`input_revision` >= 1)),
  CONSTRAINT `ck_b3_12` CHECK ((json_type(`stage_status`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_b3_13` CHECK ((`duration_ms` between 1 and 300000)),
  CONSTRAINT `ck_b3_14` CHECK ((char_length(`question_snapshot`) <= 2000)),
  CONSTRAINT `ck_b3_15` CHECK (((not((`parent_round_id` <=> `id`))) and (not((`retry_of_round_id` <=> `id`))))),
  CONSTRAINT `ck_b3_16` CHECK ((((`kind` = _utf8mb4'ROOT') and (`parent_round_id` is null) and (`retry_of_round_id` is null) and (`candidate_id` is null)) or ((`kind` = _utf8mb4'FOLLOWUP') and (`parent_round_id` is not null) and (`candidate_id` is not null) and (`retry_of_round_id` is null)) or ((`kind` = _utf8mb4'RETRY') and (`retry_of_round_id` is not null) and (`parent_round_id` is null) and (`candidate_id` is null)))),
  CONSTRAINT `ck_b3_17` CHECK (((`ended_at` is null) or ((`started_at` is not null) and (`ended_at` >= `started_at`)))),
  CONSTRAINT `ck_b3_2` CHECK ((`status` in (_utf8mb4'CREATED',_utf8mb4'RECORDING',_utf8mb4'FINALIZING',_utf8mb4'ANALYZING',_utf8mb4'PARTIAL_READY',_utf8mb4'READY',_utf8mb4'FAILED',_utf8mb4'CANCELLED'))),
  CONSTRAINT `ck_b3_3` CHECK ((`question_category` in (_utf8mb4'GENERAL',_utf8mb4'EXPERIENCE',_utf8mb4'MOTIVATION',_utf8mb4'TECHNICAL'))),
  CONSTRAINT `ck_b3_4` CHECK ((`sequence_no` >= 1)),
  CONSTRAINT `ck_b3_5` CHECK ((char_length(trim(`kind`)) > 0)),
  CONSTRAINT `ck_b3_6` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_b3_7` CHECK ((char_length(trim(`question_snapshot`)) > 0)),
  CONSTRAINT `ck_b3_8` CHECK ((char_length(trim(`question_category`)) > 0)),
  CONSTRAINT `ck_b3_9` CHECK ((json_type(`rubric_snapshot`) = _utf8mb4'OBJECT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='질문 하나 + 답변 하나';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `session_baselines` (
  `session_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '면접 세션',
  `baseline_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '자동 비교 기준 ID',
  `baseline_snapshot` json NOT NULL COMMENT '선택 당시 기준·정의 버전',
  PRIMARY KEY (`session_id`,`baseline_id`),
  KEY `ix_e3_goal_id` (`baseline_id`),
  CONSTRAINT `fk_e3_goal_id` FOREIGN KEY (`baseline_id`) REFERENCES `feedback_baselines` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_e3_session_id` FOREIGN KEY (`session_id`) REFERENCES `sessions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_e3_1` CHECK ((json_type(`baseline_snapshot`) = _utf8mb4'OBJECT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='세션에 자동 고정한 비교 기준';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sessions` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '면접 세션',
  `user_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '소유자',
  `status` varchar(24) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / COMPLETED / CANCELLED / DELETING / DELETED',
  `job_role` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '연습 직무',
  `answer_limit_sec` int NOT NULL DEFAULT '300' COMMENT '30~300초',
  `followup_limit` smallint NOT NULL DEFAULT '2' COMMENT '서버 고정 2; 사용자 설정 없음',
  `retry_limit` smallint NOT NULL DEFAULT '3' COMMENT '기본 3',
  `settings_snapshot` json NOT NULL COMMENT '질문 설정·정책 한도·촬영 조건',
  `policy_version` varchar(40) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '적용 정책',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `ended_at` datetime(6) DEFAULT NULL COMMENT '종료 시각',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 365 day)) COMMENT '기록 만료, 기본 365일',
  `deleted_at` datetime(6) DEFAULT NULL COMMENT '삭제 접수 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_b2_1` (`id`,`user_id`),
  KEY `ix_sessions_history` (`user_id`,`created_at` DESC,`id` DESC),
  KEY `ix_b2_user_id` (`user_id`),
  KEY `ix_b2_expiry` (`expires_at`),
  CONSTRAINT `fk_b2_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_b2_1` CHECK ((`status` in (_utf8mb4'ACTIVE',_utf8mb4'COMPLETED',_utf8mb4'CANCELLED',_utf8mb4'DELETING',_utf8mb4'DELETED'))),
  CONSTRAINT `ck_b2_2` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_b2_3` CHECK ((char_length(trim(`job_role`)) > 0)),
  CONSTRAINT `ck_b2_4` CHECK ((json_type(`settings_snapshot`) = _utf8mb4'OBJECT')),
  CONSTRAINT `ck_b2_5` CHECK ((char_length(trim(`policy_version`)) > 0)),
  CONSTRAINT `ck_b2_6` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `ck_b2_7` CHECK (((`answer_limit_sec` between 30 and 300) and (`followup_limit` = 2) and (`retry_limit` = 3)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='한 번의 면접 연습 전체';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `transcript_revisions` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '전사 버전',
  `round_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '라운드',
  `source_revision_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '수정 전 전사',
  `revision_no` int NOT NULL DEFAULT '1' COMMENT '라운드 내 버전',
  `status` varchar(16) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN / FINAL / FAILED',
  `source` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'STT / USER_CORRECTED',
  `model_version` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT 'STT 제공사·버전',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `finalized_at` datetime(6) DEFAULT NULL COMMENT '확정 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c3_1` (`round_id`,`revision_no`),
  UNIQUE KEY `uq_c3_2` (`round_id`,`id`),
  KEY `fk_c3_round_id_source_revision_id` (`round_id`,`source_revision_id`),
  KEY `ix_c3_source_revision_id` (`source_revision_id`),
  CONSTRAINT `fk_c3_round_id` FOREIGN KEY (`round_id`) REFERENCES `rounds` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_c3_round_id_source_revision_id` FOREIGN KEY (`round_id`, `source_revision_id`) REFERENCES `transcript_revisions` (`round_id`, `id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c3_1` CHECK ((`status` in (_utf8mb4'OPEN',_utf8mb4'FINAL',_utf8mb4'FAILED'))),
  CONSTRAINT `ck_c3_2` CHECK ((`source` in (_utf8mb4'STT',_utf8mb4'USER_CORRECTED'))),
  CONSTRAINT `ck_c3_3` CHECK ((`revision_no` >= 1)),
  CONSTRAINT `ck_c3_4` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_c3_5` CHECK ((char_length(trim(`source`)) > 0)),
  CONSTRAINT `ck_c3_6` CHECK ((char_length(trim(`model_version`)) > 0)),
  CONSTRAINT `ck_c3_7` CHECK (((`status` = _utf8mb4'FINAL') = (`finalized_at` is not null))),
  CONSTRAINT `ck_c3_8` CHECK (((`source` <> _utf8mb4'USER_CORRECTED') or (`source_revision_id` is not null))),
  CONSTRAINT `ck_c3_9` CHECK ((not((`source_revision_id` <=> `id`))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='전사 버전 헤더';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_transcript_final` BEFORE UPDATE ON `transcript_revisions` FOR EACH ROW BEGIN
IF OLD.status='FINAL' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='FINAL transcript immutable'; END IF;
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `transcript_spans` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '발화 구간',
  `transcript_revision_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '전사 버전',
  `sequence` int NOT NULL COMMENT '버전 내 구간 순서',
  `start_ms` int NOT NULL COMMENT '캡처 시작 기준',
  `end_ms` int NOT NULL COMMENT '종료 시간',
  `text` text COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '전사 또는 수정된 발화',
  `confidence` decimal(5,4) DEFAULT NULL COMMENT '제공사가 지원할 때 0~1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_c4_1` (`transcript_revision_id`,`sequence`),
  KEY `ix_spans_time` (`transcript_revision_id`,`start_ms`),
  CONSTRAINT `fk_c4_transcript_revision_id` FOREIGN KEY (`transcript_revision_id`) REFERENCES `transcript_revisions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c4_1` CHECK ((`sequence` >= 0)),
  CONSTRAINT `ck_c4_2` CHECK ((char_length(trim(`text`)) > 0)),
  CONSTRAINT `ck_c4_3` CHECK ((`confidence` between 0 and 1)),
  CONSTRAINT `ck_c4_4` CHECK (((`start_ms` >= 0) and (`end_ms` > `start_ms`) and (`end_ms` <= 300000)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='확정 발화 구간';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_span_insert` BEFORE INSERT ON `transcript_spans` FOR EACH ROW BEGIN

 DECLARE st VARCHAR(16);
 SELECT status INTO st FROM transcript_revisions WHERE id=NEW.transcript_revision_id FOR UPDATE;
 IF NOT(st <=> 'OPEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span parent must be OPEN'; END IF;

END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!50003 SET @saved_cs_client      = @@character_set_client */ ;
/*!50003 SET @saved_cs_results     = @@character_set_results */ ;
/*!50003 SET @saved_col_connection = @@collation_connection */ ;
/*!50003 SET character_set_client  = utf8mb4 */ ;
/*!50003 SET character_set_results = utf8mb4 */ ;
/*!50003 SET collation_connection  = utf8mb4_0900_as_cs */ ;
/*!50003 SET @saved_sql_mode       = @@sql_mode */ ;
/*!50003 SET sql_mode              = 'ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION' */ ;
DELIMITER ;;
/*!50003 CREATE*/ /*!50003 TRIGGER `tr_span_update` BEFORE UPDATE ON `transcript_spans` FOR EACH ROW BEGIN

 DECLARE st VARCHAR(16);
 SELECT status INTO st FROM transcript_revisions WHERE id=NEW.transcript_revision_id FOR UPDATE;
 IF NOT(st <=> 'OPEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span parent must be OPEN'; END IF;
IF OLD.transcript_revision_id<>NEW.transcript_revision_id THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span revision immutable'; END IF;
END */;;
DELIMITER ;
/*!50003 SET sql_mode              = @saved_sql_mode */ ;
/*!50003 SET character_set_client  = @saved_cs_client */ ;
/*!50003 SET character_set_results = @saved_cs_results */ ;
/*!50003 SET collation_connection  = @saved_col_connection */ ;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `upload_chunks` (
  `media_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '미디어',
  `sequence` int NOT NULL COMMENT '0부터 시작',
  `object_key` varchar(1024) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'S3 조각 키',
  `checksum` char(64) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'SHA-256',
  `byte_count` int NOT NULL COMMENT '1~8 MiB',
  `received_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '수신 시각',
  `expires_at` datetime(6) NOT NULL DEFAULT ((now(6) + interval 24 hour)) COMMENT '임시 보관 만료',
  PRIMARY KEY (`media_id`,`sequence`),
  UNIQUE KEY `uq_c2_1` (`object_key`),
  KEY `ix_c2_expiry` (`expires_at`),
  CONSTRAINT `fk_c2_media_id` FOREIGN KEY (`media_id`) REFERENCES `media_assets` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `ck_c2_1` CHECK ((`sequence` >= 0)),
  CONSTRAINT `ck_c2_2` CHECK ((char_length(trim(`object_key`)) > 0)),
  CONSTRAINT `ck_c2_3` CHECK (regexp_like(`checksum`,_utf8mb4'^[0-9a-f]{64}$',_utf8mb4'c')),
  CONSTRAINT `ck_c2_4` CHECK ((`byte_count` between 1 and 8388608)),
  CONSTRAINT `ck_c2_5` CHECK ((`expires_at` > `received_at`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='업로드 조각';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '사용자 식별자',
  `provider` varchar(32) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'v1 GOOGLE',
  `provider_subject` varchar(255) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT 'OIDC sub',
  `display_name` varchar(100) COLLATE utf8mb4_0900_as_cs DEFAULT NULL COMMENT '화면 표시 이름',
  `status` varchar(20) COLLATE utf8mb4_0900_as_cs NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DELETING / DELETED',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
  `deleted_at` datetime(6) DEFAULT NULL COMMENT '삭제 접수 시각',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_a1_1` (`provider`,`provider_subject`),
  CONSTRAINT `ck_a1_2` CHECK ((`status` in (_utf8mb4'ACTIVE',_utf8mb4'DELETING',_utf8mb4'DELETED'))),
  CONSTRAINT `ck_a1_3` CHECK ((char_length(trim(`provider`)) > 0)),
  CONSTRAINT `ck_a1_4` CHECK ((char_length(trim(`provider_subject`)) > 0)),
  CONSTRAINT `ck_a1_5` CHECK ((char_length(trim(`status`)) > 0)),
  CONSTRAINT `ck_users_provider` CHECK ((`provider` in (_utf8mb4'GOOGLE',_utf8mb4'EMAIL',_utf8mb4'SOCIAL')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='사용자';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;
