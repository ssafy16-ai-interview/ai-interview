-- Myunbbo database submission - SeedData.sql
-- Source: 64cb0265656adaed30185c411a3cf689a25105ad
-- Required reference data only; no users, credentials, sessions, media or transcripts.
-- Apply once after Schema.sql in a fresh database; not an idempotent update script.
-- Metric definitions remain UNVALIDATED. Knowledge content is team-authored lexical seed data.

SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_cs;
SET time_zone = '+00:00';
SET SESSION sql_mode='STRICT_TRANS_TABLES,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION,ONLY_FULL_GROUP_BY';
START TRANSACTION;

-- BEGIN V7__nonverbal_metrics.sql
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
-- END V7__nonverbal_metrics.sql

-- BEGIN V8__report_chat_seed_knowledge.sql
-- Reviewed team-authored seed excerpts for the keyless report chat.
-- READY refers to completed lexical indexing for the report-chat-seed-v1 collection.

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('d73dc225-a392-5763-899b-4f36994e0c33','듣기 쉬운 답변 순서','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('2faf8d12-013b-522a-94bc-95034bb4c7bf','d73dc225-a392-5763-899b-4f36994e0c33',1,'repo:knowledge/seed/answer-structure.md','9259414a91ffa6791c6359f5414d420d949a8f27283808df5155cf5ab6137f2f','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',3,3,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('ca6056bf-c42e-5323-a4cb-a3fbab77b965','2faf8d12-013b-522a-94bc-95034bb4c7bf',0,'면접 답변은 처음 한두 문장에 핵심 답을 먼저 말하고, 그 뒤에 근거와 사례를 붙이면 듣는 사람이 따라가기 쉽다. 예를 들어 강점을 묻는다면 강점 이름을 먼저 말하고, 그 강점이 드러난 경험을 이어서 말한다.',32,'결론부터 말하기','09c7bc700537ba154cdc1bddb8ed43ff2b546d9bbd6206b6ad2868dacc68a923',JSON_OBJECT('language','ko')),
       ('2ab31b36-983a-5174-87fb-505e6c232b1a','2faf8d12-013b-522a-94bc-95034bb4c7bf',1,'질문 하나에 대한 답변은 핵심만 담아 1~2분 안팎으로 정리하는 연습을 많이 한다. 너무 짧으면 근거가 부족하고, 너무 길면 핵심이 흐려진다. 서비스에서 질문마다 정한 답변 제한 시간이 있으면 그 시간을 기준으로 연습한다.',31,'답변 길이','e0950c37595fe0c180fc48ed63ee2a2350c670be9117e0c9141d234bd85cdfd8',JSON_OBJECT('language','ko')),
       ('e43fb7cb-7b5b-5ba2-be46-71128e40fdc1','2faf8d12-013b-522a-94bc-95034bb4c7bf',2,'답변 끝에 처음 말한 결론을 한 문장으로 다시 짚으면 정리된 인상을 준다. 같은 말을 길게 반복하지는 않는다.',17,'마무리 문장','25ff429ca122e46256c717bcd5e93ca6586a7a2661f5145c6d84ff714f3f14cf',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='2faf8d12-013b-522a-94bc-95034bb4c7bf' WHERE id='d73dc225-a392-5763-899b-4f36994e0c33';

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('70d38147-cb10-5f15-a6c0-0a564eb762b2','경험 질문 답변 구조 (STAR)','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음. STAR(상황·과제·행동·결과)는 널리 쓰이는 일반 개념','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('9b04b18e-bc79-55dd-b958-d87c739b9f0d','70d38147-cb10-5f15-a6c0-0a564eb762b2',1,'repo:knowledge/seed/experience-star.md','e0e785400a7b8481e0fd7d573288f9d991e1c9530f47b58274337c664bc9e0db','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',4,4,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('f27c7c8e-0aad-5fc8-9863-2c6864e23fdc','9b04b18e-bc79-55dd-b958-d87c739b9f0d',0,'"~했던 경험을 말해 주세요"처럼 과거에 실제로 한 일을 묻는 질문이다. 면접관은 그 경험에서 지원자가 어떻게 생각하고 행동했는지를 보고, 비슷한 상황에서 앞으로 어떻게 할지를 가늠한다. 그래서 일반론보다 실제 사례 하나를 구체적으로 말하는 것이 좋다.',33,'경험 질문이란','2db3dd56f75052049900f98a91ecc7f9b72fe777b2f8c00f3fdf0f9c47c5e554',JSON_OBJECT('language','ko')),
       ('349c9fbf-0b56-5464-aee8-2e9607f65c92','9b04b18e-bc79-55dd-b958-d87c739b9f0d',1,'STAR는 상황(Situation), 과제(Task), 행동(Action), 결과(Result)의 앞 글자다. - 상황: 언제, 어디서, 어떤 팀이나 프로젝트였는지 한두 문장으로 말한다. - 과제: 그 상황에서 해결해야 했던 문제나 맡은 목표를 말한다. - 행동: 본인이 직접 한 일을 순서대로 말한다. 답변에서 가장 길고 구체적이어야 하는 부분이다. - 결과: 무엇이 달라졌는지 말한다. 숫자로 말할 수 있으면 더 분명하다. 결과가 기대에 못 미쳤다면 그 사실과 이후에 바꾼 점을 말한다.',62,'STAR 구조','b492a21150b17dd0b8999ebc6a2b711c8034a2e3d25cbf29a06b56b51165c2e0',JSON_OBJECT('language','ko')),
       ('5077ead8-46d2-5bae-a384-b1f3b4487a2e','9b04b18e-bc79-55dd-b958-d87c739b9f0d',2,'팀 프로젝트 경험에서 "우리 팀은 ~했다"로만 말하면 지원자가 실제로 무엇을 했는지 알기 어렵다. "저는 ~을 맡아 ~을 했다"처럼 주어를 본인으로 바꿔 말한다. 다른 사람이 한 일을 본인 일처럼 말하지 않는다. 확인 질문이 이어지면 쉽게 드러난다.',35,'본인 행동을 분명히 말하기','abc7d150c75e3458836a2624347d425833a1f31e9a12937ebef7539ab68d08cb',JSON_OBJECT('language','ko')),
       ('6d6406be-9b59-5c73-b8e6-f20b0099bef0','9b04b18e-bc79-55dd-b958-d87c739b9f0d',3,'결과 다음에 그 경험에서 배운 점을 한 문장으로 말하고, 지원하는 직무에서 그 점을 어떻게 쓸 수 있는지 잇는다. 배운 점은 "협업이 중요하다"처럼 누구나 할 수 있는 말보다 그 경험에서만 나올 수 있는 구체적인 깨달음이 좋다.',35,'배운 점과 직무 연결','81b2df3037b14486d7d2030c62329d2e6cba138f42764bd00876295888612d8a',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='9b04b18e-bc79-55dd-b958-d87c739b9f0d' WHERE id='70d38147-cb10-5f15-a6c0-0a564eb762b2';

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('d1a6b3de-0ff7-5e6f-92c6-46bd3193294d','꼬리질문에 대응하는 법','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('ffd9222d-5321-550a-8bd1-f1ee7f02e6a5','d1a6b3de-0ff7-5e6f-92c6-46bd3193294d',1,'repo:knowledge/seed/followup-questions.md','a762682701231bdd9b1bafae4546d7a9bdcdf28cc76703dcf43f6130baffd7bf','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',3,3,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('7a524791-c7bf-559c-97d4-9a02958056eb','ffd9222d-5321-550a-8bd1-f1ee7f02e6a5',0,'꼬리질문은 처음 답변에서 부족했던 부분을 확인하려고 나온다. 본인이 한 일, 결과의 크기, 선택한 이유가 흐릿할 때 자주 이어진다. 꼬리질문을 받았다는 것만으로 답변이 틀렸다는 뜻은 아니다.',25,'꼬리질문이 나오는 이유','3362931d95d24be594c3d9d30eb933806c16913d3f84802ba9395e7598e96089',JSON_OBJECT('language','ko')),
       ('e875e0a9-8ca5-5aa3-8d1e-42f76c494cbd','ffd9222d-5321-550a-8bd1-f1ee7f02e6a5',1,'질문이 무엇을 확인하려는지 먼저 파악하고, 그 부분만 짧고 구체적으로 답한다. 처음 답변을 처음부터 다시 말하지 않는다. 기억이 정확하지 않은 숫자나 사실은 지어내지 말고 "정확한 수치는 기억나지 않지만 대략 ~ 정도였다"처럼 확실한 범위만 말한다.',33,'대응 방법','4ebd9afb0cc80105c74232b60d2009176b07e4e267933d4a9b438213cfca21d5',JSON_OBJECT('language','ko')),
       ('152a0d62-5ed7-5d9d-8405-b54c2cab0991','ffd9222d-5321-550a-8bd1-f1ee7f02e6a5',2,'자기소개서와 답변에 쓴 경험마다 "왜 그렇게 했는지", "다른 방법은 없었는지", "다시 한다면 무엇을 바꿀지"를 스스로 물어보고 답을 정리해 둔다.',19,'미리 준비하기','9be1b6d307094e5d9278f5cb10f6122206a4ce7d7e5fbaa5a57cf976d0863f87',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='ffd9222d-5321-550a-8bd1-f1ee7f02e6a5' WHERE id='d1a6b3de-0ff7-5e6f-92c6-46bd3193294d';

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('4cea5c8c-3208-5ae2-b2c5-8ac510f3c606','지원 동기 답변','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('3390f1a2-723b-54eb-8242-b3e9c3e7ed37','4cea5c8c-3208-5ae2-b2c5-8ac510f3c606',1,'repo:knowledge/seed/motivation.md','48918c7c0ebdb0e2750529157a8f54e86d40842368148d42a775f46b6867bef9','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',2,2,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('70c9e87d-617b-5413-8a9b-7d648bcb1e65','3390f1a2-723b-54eb-8242-b3e9c3e7ed37',0,'지원 동기 질문은 왜 이 회사와 이 직무를 골랐는지, 그 선택이 지원자의 경험과 어떻게 이어지는지를 본다. 회사 칭찬만 늘어놓기보다 본인의 경험과 관심이 그 직무로 이어진 과정을 말하는 것이 좋다.',29,'지원 동기에서 보는 것','a0d640ecd314655ec7cf77719a525cbd7092f37ef5dbd5f1c1346eb32c915fa9',JSON_OBJECT('language','ko')),
       ('dccd824e-caf9-5385-b4c0-c7ced9a5b601','3390f1a2-723b-54eb-8242-b3e9c3e7ed37',1,'1. 직무를 고른 이유를 한 문장으로 말한다. 2. 그 이유가 생긴 경험을 짧게 말한다. 3. 회사에서 하고 싶은 일과 본인이 기여할 수 있는 점을 잇는다. 회사 정보는 공식 홈페이지나 공시처럼 확인할 수 있는 자료를 근거로 말한다. 확인하지 않은 소문이나 추측은 말하지 않는다.',42,'구성','e27150d616e8ca61d433104c50f886657d6b7ba940cdccf82eb56f8603124851',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='3390f1a2-723b-54eb-8242-b3e9c3e7ed37' WHERE id='4cea5c8c-3208-5ae2-b2c5-8ac510f3c606';

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('bbfde67d-1594-5d4c-8c60-26d06566c827','화상 면접 비언어 습관','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음. 서비스 관찰 항목은 docs/spec/evaluation-criteria.md C','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('47e6dcf8-eb66-5425-a441-c0a28c7bfeab','bbfde67d-1594-5d4c-8c60-26d06566c827',1,'repo:knowledge/seed/nonverbal.md','4f54dfcad40e190bc2b9e50e57a89fb9cca79920c20e86b7e2727ab96f5e3e72','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',4,4,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('3fcf5cc7-703b-55e3-a6cd-edf5fc001360','47e6dcf8-eb66-5425-a441-c0a28c7bfeab',0,'이 서비스는 영상에서 고개 방향, 손이 얼굴 근처에 간 구간, 시선 방향, 미소 같은 행동을 관찰해서 보여 준다. 이것은 점수가 아니라 "의도와 다르게 보일 수 있는 습관"의 기록이다. 감정이나 성격을 판정하지 않는다. 표시된 구간을 영상으로 직접 보고 고칠지 판단한다.',39,'관찰 결과를 읽는 법','3db2def76b1b9f9c72d5228c22d5f28b9a022ef65d0e80027326b6353b06541b',JSON_OBJECT('language','ko')),
       ('1e2a02e0-05a7-567d-8058-7d9b1d9a2b0d','47e6dcf8-eb66-5425-a441-c0a28c7bfeab',1,'화상 면접에서는 화면 속 면접관 얼굴을 보면 상대에게는 아래를 보는 것처럼 보일 수 있다. 중요한 말을 할 때 카메라 렌즈를 보는 연습을 해 본다. 메모를 자주 내려다보면 시선이 자주 벗어난 것으로 보일 수 있다.',34,'시선','c40a96640861a05d792cf223d76b678f9ced0f4469ddfe4ac3d38925ec2c03d1',JSON_OBJECT('language','ko')),
       ('88fff121-03a7-5699-9e18-351337e249a2','47e6dcf8-eb66-5425-a441-c0a28c7bfeab',2,'턱을 괴거나 얼굴, 머리, 안경을 자주 만지는 동작은 긴장한 인상을 줄 수 있다. 손을 책상 위나 무릎에 편하게 두는 자세를 정해 두면 줄이기 쉽다. 한두 번 만지는 것은 자연스러운 동작이다.',30,'손과 얼굴','1878a6a22cc137782ff3a71dff945570911e9d79cf85e06709353904a397bf7e',JSON_OBJECT('language','ko')),
       ('2775cc7e-df6b-5edb-8b99-2ab7747a99f8','47e6dcf8-eb66-5425-a441-c0a28c7bfeab',3,'답변 중간중간 자연스러운 미소는 밝은 인상을 준다. 일부러 계속 웃을 필요는 없다. 원래 표정이 차분한 사람도 있으니 본인 기준에서 너무 굳어 있지 않은지만 확인한다.',24,'표정','c744fb7271acd205c412fdf6535d632cf410c170423c3aaea91e8c11c052a06b',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='47e6dcf8-eb66-5425-a441-c0a28c7bfeab' WHERE id='bbfde67d-1594-5d4c-8c60-26d06566c827';

INSERT INTO knowledge_documents (id,title,source_type,rights_note,status)
VALUES ('8d29d982-cdc0-5a45-a27d-6002aaf8669f','말하기 습관 (속도·군말·침묵)','MARKDOWN','팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음. 서비스 지표 정의는 docs/spec/evaluation-criteria.md B','DRAFT');
INSERT INTO knowledge_versions (id,document_id,version_no,object_key,checksum,status,embedding_model,
    embedding_dimensions,chunker_version,collection_name,chunk_count,indexed_count,indexed_at)
VALUES ('8421f66e-0887-5fc2-ab9b-2693b832404e','8d29d982-cdc0-5a45-a27d-6002aaf8669f',1,'repo:knowledge/seed/speaking.md','31097b2eaa72a7c68bc973631e86b80bb6488cca3dd21eefa63b0599ae4b6741','READY',
    'lexical-v1',1,'markdown-headings-v1','report-chat-seed-v1',3,3,UTC_TIMESTAMP(6));
INSERT INTO knowledge_chunks (id,version_id,ordinal_no,content,token_count,section_title,checksum,metadata)
VALUES ('dd5a7320-6966-5054-a9a8-cde9b5d64600','8421f66e-0887-5fc2-ab9b-2693b832404e',0,'긴장하면 말이 빨라지기 쉽다. 녹화한 답변을 다시 들어 보고, 중요한 문장 앞에서 잠깐 쉬어 강조하는 연습을 한다. 서비스의 말 속도는 음절 수를 발화 시간으로 나눈 값이다. 기준은 사람마다 달라서 본인의 이전 기록과 비교해 보는 것이 좋다.',36,'말 속도','37118485881a68ecc7becb4ed5b7107c85e063b805fc1dba746a75bc6d0e2f51',JSON_OBJECT('language','ko')),
       ('8866deaa-a8a9-583d-a096-bf6cadeabd18','8421f66e-0887-5fc2-ab9b-2693b832404e',1,'"음", "어" 같은 군말은 생각할 시간을 벌려고 나온다. 몇 번 나오는 것은 자연스럽다. 너무 잦으면 준비가 부족해 보일 수 있다. 군말 대신 짧게 멈추고 다음 문장을 시작하는 연습이 도움이 된다.',30,'군말','6e2f1efefdf0085a87bc53044ed1b842600c06119769cea90831d0c497411316',JSON_OBJECT('language','ko')),
       ('d457d610-17e5-5adb-9d7c-45e457dfedf7','8421f66e-0887-5fc2-ab9b-2693b832404e',2,'질문을 받고 몇 초 생각한 뒤 답하는 것은 괜찮다. "잠시 생각해 보겠습니다"라고 말하고 정리해도 된다. 답변 중간에 긴 침묵이 자주 생기면 답변 순서를 미리 정리해 두지 못한 경우가 많다.',29,'침묵','058c6063144dddcb48bb5637e620469825b8230a2ff6c58c7709e07822742507',JSON_OBJECT('language','ko'));
UPDATE knowledge_documents SET status='PUBLISHED',active_version_id='8421f66e-0887-5fc2-ab9b-2693b832404e' WHERE id='8d29d982-cdc0-5a45-a27d-6002aaf8669f';
-- END V8__report_chat_seed_knowledge.sql

-- BEGIN V10__speech_metrics.sql
-- COMPARE-01: 말하기 지표 정의(ai-worker SpeechReportMetrics). 발화 시간 1분당 값이다.
-- 판정 기준은 검증 전이라 NULL, 상태는 UNVALIDATED. 말 속도는 빠름·느림 둘 다 문제라 방향이 없다(DESCRIPTIVE).
INSERT INTO metric_definitions (id, metric_key, definition_version, label, unit, direction, validation_status) VALUES
 (UUID(), 'SPEECH_RATE',  'speech-v1', '말 속도(음절/분)',        'COUNT_PER_MIN', 'DESCRIPTIVE',  'UNVALIDATED'),
 (UUID(), 'FILLER_RATE',  'speech-v1', '군말(분당)',              'COUNT_PER_MIN', 'LOWER_BETTER', 'UNVALIDATED'),
 (UUID(), 'LONG_SILENCE', 'speech-v1', '3초 이상 침묵(분당)',     'COUNT_PER_MIN', 'LOWER_BETTER', 'UNVALIDATED');
-- END V10__speech_metrics.sql

COMMIT;
