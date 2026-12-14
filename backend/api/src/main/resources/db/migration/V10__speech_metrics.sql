-- COMPARE-01: 말하기 지표 정의(ai-worker SpeechReportMetrics). 발화 시간 1분당 값이다.
-- 판정 기준은 검증 전이라 NULL, 상태는 UNVALIDATED. 말 속도는 빠름·느림 둘 다 문제라 방향이 없다(DESCRIPTIVE).
INSERT INTO metric_definitions (id, metric_key, definition_version, label, unit, direction, validation_status) VALUES
 (UUID(), 'SPEECH_RATE',  'speech-v1', '말 속도(음절/분)',        'COUNT_PER_MIN', 'DESCRIPTIVE',  'UNVALIDATED'),
 (UUID(), 'FILLER_RATE',  'speech-v1', '군말(분당)',              'COUNT_PER_MIN', 'LOWER_BETTER', 'UNVALIDATED'),
 (UUID(), 'LONG_SILENCE', 'speech-v1', '3초 이상 침묵(분당)',     'COUNT_PER_MIN', 'LOWER_BETTER', 'UNVALIDATED');
