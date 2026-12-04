-- MySQL trigger guards; service authorization + parent row locks remain mandatory.
DELIMITER $$

CREATE TRIGGER tr_report_insert BEFORE INSERT ON reports
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM rounds r JOIN sessions s ON s.id=r.session_id
 WHERE r.id=NEW.round_id AND r.input_revision=NEW.input_revision AND r.status<>'CANCELLED' AND s.status NOT IN ('DELETING','DELETED');
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='stale/deleted report input'; END IF;
 IF NEW.transcript_revision_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM transcript_revisions WHERE id=NEW.transcript_revision_id AND round_id=NEW.round_id AND status='FINAL';
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='report requires same-round FINAL transcript'; END IF;
 END IF;
END$$

CREATE TRIGGER tr_report_immutable BEFORE UPDATE ON reports
FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='published report immutable';
END$$

CREATE TRIGGER tr_evidence_insert BEFORE INSERT ON evidence
FOR EACH ROW
BEGIN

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

END$$

CREATE TRIGGER tr_evidence_update BEFORE UPDATE ON evidence
FOR EACH ROW
BEGIN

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

END$$

CREATE TRIGGER tr_followup_source_insert BEFORE INSERT ON followup_sources
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM followup_candidates c JOIN reports r ON r.id=c.report_id JOIN transcript_spans t ON t.transcript_revision_id=r.transcript_revision_id WHERE c.id=NEW.candidate_id AND t.id=NEW.transcript_span_id;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='followup source revision mismatch'; END IF;

END$$

CREATE TRIGGER tr_followup_source_update BEFORE UPDATE ON followup_sources
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM followup_candidates c JOIN reports r ON r.id=c.report_id JOIN transcript_spans t ON t.transcript_revision_id=r.transcript_revision_id WHERE c.id=NEW.candidate_id AND t.id=NEW.transcript_span_id;
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='followup source revision mismatch'; END IF;

END$$

CREATE TRIGGER tr_metric_insert BEFORE INSERT ON report_metrics
FOR EACH ROW
BEGIN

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

END$$

CREATE TRIGGER tr_metric_immutable BEFORE UPDATE ON report_metrics
FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='published metric immutable';
END$$

CREATE TRIGGER tr_comparison_insert BEFORE INSERT ON feedback_comparisons
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM feedback_baselines b JOIN report_metrics rm ON rm.report_id=NEW.report_id AND rm.metric_id=NEW.metric_id JOIN reports rp ON rp.id=rm.report_id JOIN rounds r ON r.id=rp.round_id JOIN metric_definitions m ON m.id=rm.metric_id
 WHERE b.id=NEW.baseline_id AND b.user_id=r.user_id AND b.metric_id=NEW.metric_id AND (NEW.value <=> rm.value) AND NEW.valid_duration_ms=rm.valid_duration_ms
 AND (NOT NEW.comparable OR (m.validation_status='VALIDATED' AND b.baseline_report_id IS NOT NULL AND rm.measurement_status='MEASURED'));
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='comparison source or criteria mismatch'; END IF;

END$$

CREATE TRIGGER tr_comparison_update BEFORE UPDATE ON feedback_comparisons
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 SELECT COUNT(*) INTO n FROM feedback_baselines b JOIN report_metrics rm ON rm.report_id=NEW.report_id AND rm.metric_id=NEW.metric_id JOIN reports rp ON rp.id=rm.report_id JOIN rounds r ON r.id=rp.round_id JOIN metric_definitions m ON m.id=rm.metric_id
 WHERE b.id=NEW.baseline_id AND b.user_id=r.user_id AND b.metric_id=NEW.metric_id AND (NEW.value <=> rm.value) AND NEW.valid_duration_ms=rm.valid_duration_ms
 AND (NOT NEW.comparable OR (m.validation_status='VALIDATED' AND b.baseline_report_id IS NOT NULL AND rm.measurement_status='MEASURED'));
 IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='comparison source or criteria mismatch'; END IF;

END$$

CREATE TRIGGER tr_transcript_final BEFORE UPDATE ON transcript_revisions
FOR EACH ROW
BEGIN
IF OLD.status='FINAL' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='FINAL transcript immutable'; END IF;
END$$

CREATE TRIGGER tr_span_insert BEFORE INSERT ON transcript_spans
FOR EACH ROW
BEGIN

 DECLARE st VARCHAR(16);
 SELECT status INTO st FROM transcript_revisions WHERE id=NEW.transcript_revision_id FOR UPDATE;
 IF NOT(st <=> 'OPEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span parent must be OPEN'; END IF;

END$$

CREATE TRIGGER tr_span_update BEFORE UPDATE ON transcript_spans
FOR EACH ROW
BEGIN

 DECLARE st VARCHAR(16);
 SELECT status INTO st FROM transcript_revisions WHERE id=NEW.transcript_revision_id FOR UPDATE;
 IF NOT(st <=> 'OPEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span parent must be OPEN'; END IF;
IF OLD.transcript_revision_id<>NEW.transcript_revision_id THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='span revision immutable'; END IF;
END$$

CREATE TRIGGER tr_chat_owner_insert BEFORE INSERT ON chat_conversations
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 IF NEW.context_report_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM reports rp JOIN rounds r ON r.id=rp.round_id WHERE rp.id=NEW.context_report_id AND r.user_id=NEW.user_id;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='chat report ownership mismatch'; END IF;
 END IF;

END$$

CREATE TRIGGER tr_chat_owner_update BEFORE UPDATE ON chat_conversations
FOR EACH ROW
BEGIN

 DECLARE n INT DEFAULT 0;
 IF NEW.context_report_id IS NOT NULL THEN
  SELECT COUNT(*) INTO n FROM reports rp JOIN rounds r ON r.id=rp.round_id WHERE rp.id=NEW.context_report_id AND r.user_id=NEW.user_id;
  IF n<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='chat report ownership mismatch'; END IF;
 END IF;
IF NOT(OLD.context_report_id <=> NEW.context_report_id) OR OLD.user_id<>NEW.user_id THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='conversation context immutable'; END IF;
END$$

CREATE TRIGGER tr_chat_citation BEFORE INSERT ON chat_citations
FOR EACH ROW
BEGIN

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

END$$

CREATE TRIGGER tr_citation_immutable BEFORE UPDATE ON chat_citations
FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='citation immutable';
END$$
DELIMITER ;
