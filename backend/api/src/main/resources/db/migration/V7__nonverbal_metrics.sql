-- vision 관찰 배치(contracts/openapi/internal.yaml MetricKey)가 가리킬 지표 정의.
-- 판정 기준(thresholds)은 검증 전이라 NULL, 상태는 UNVALIDATED (docs/spec/evaluation-criteria.md C-3).
INSERT INTO metric_definitions (id, metric_key, definition_version, label, unit, direction, validation_status) VALUES
 (UUID(), 'HAND_NEAR_FACE',        'nonverbal-v1', '얼굴에 손이 감',      'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'HEAD_TURN',             'nonverbal-v1', '고개 돌림',          'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'HEAD_DOWN',             'nonverbal-v1', '고개 숙임',          'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'GAZE_AWAY',             'nonverbal-v1', '시선 이탈',          'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'HAIR_TOUCH',            'nonverbal-v1', '머리 만지기',        'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'GLASSES_TOUCH',         'nonverbal-v1', '안경 고쳐 쓰기',     'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'HEAD_DIRECTION_CHANGE', 'nonverbal-v1', '고개 흔들림',        'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'BODY_SWAY',             'nonverbal-v1', '몸 흔들림',          'COUNT_PER_MIN', 'LOWER_BETTER',  'UNVALIDATED'),
 (UUID(), 'SMILE',                 'nonverbal-v1', '자연스러운 미소',    'RATIO',         'HIGHER_BETTER', 'UNVALIDATED'),
 (UUID(), 'BROW_DOWN',             'nonverbal-v1', '미간 찌푸림(참고값)', 'RATIO',         'LOWER_BETTER',  'UNVALIDATED');
