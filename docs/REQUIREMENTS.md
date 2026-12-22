# REQUIREMENTS

작업의 내용·완료 기준은 노션 12번 「기능별 개발 작업·완료 기준」이 기준이다. 이 파일은 **진행 상태만** 적는다. 상태는 `미착수`, `진행 중`, `완료`, `보류` 중 하나이고, `완료`는 테스트·실행 증거와 커밋이 있을 때만 쓴다. 자기 작업의 줄만 고친다.

## 첫 데모 (노션 11·12)

로그인 → 질문 1개 → 실제 촬영 → 실제 보고서·근거 재생 → 기록 재조회. 꼬리질문·RAG 챗봇·자동 비교는 첫 데모 뒤에 붙이지만 최종 P0에서 빠지지 않는다.

## 작업 22개

담당은 `TEAM.md` 「맡은 일」(12-04 확정)을 따른다.

| ID | 영역 | 작업 | 선행 | 담당 | 상태 | 증거 |
| --- | --- | --- | --- | --- | --- | --- |
| ENV-01 | 공통 | 개발 환경·버전·CI | 없음 | 둘 다 | 진행 중 | `ApiApplicationTest`, `AiWorkerApplicationTest`, `router.test.mjs`, `docs/research/env-01-versions.md` |
| AUTH-01 | BE/FE | JWT 인증 및 이메일 가입·Google·네이버·카카오 로그인(C-03) | ENV-01 | 승규 | 진행 중 (V6 이메일 인증과 V9 소셜 인증. 네이버·카카오 계정 확인과 재인증 추가. `SocialLoginIntegrationTest` 12건, 모의 브라우저 계정 전환과 프론트 테스트 105건 통과. 수정본 운영 실계정 검증 후속) | `ApiApplicationTest`, `SocialLoginIntegrationTest`, `docs/research/auth-01-social.md`, C-11·C-31·C-42 |
| FE-01 | FE | Vue 공통 골격·10개 주요 화면(C-02) | ENV-01 | 승규 | 진행 중 | 사전정보(C-37 공고 직무·요건 추출, PDF·사진 브라우저 추출과 제안 질문 전달), 장치별 점검·로컬 녹화·재생, 언어·비언어 피드백, 꼬리질문·다시 답변, 기록 필터·삭제·분석, 계정 수정 및 개인정보 미리보기(C-05~C-10). C-35 화면 적용 후 프론트 테스트 17건과 Edge 녹화·기록 동선 확인. 12-21 가입 화면 정리와 첫 화면 문구 수정 후 타입 검사·테스트 77건·빌드, 375px·1440px 가입 화면, 로컬 Mock 가입·로그인, 첫 화면 문구 확인. `frontend/test/`, `docs/HANDOFF.md` |
| FE-04 | FE/BE | 처리 동의·계정·개인정보 화면 | AUTH-01, FE-01 | 승규 | 진행 중 (본인 이름·비밀번호 변경 및 처리 동의 조회·철회, 영상 청크·확정에 저장 동의 검사. 계정 삭제·보관 자동 만료 후속) | `ApiApplicationTest`, C-21 |
| CORE-01 | BE/FE | 질문·세션·ROOT 라운드 | AUTH-01 | 승규 | 진행 중 (생성·본인 상세·촬영 전 ROOT 취소와 시작 연동 구현) | `ApiApplicationTest`, `docs/spec/CHANGES.md` C-12 |
| AI-01 | AI | 5분 실영상 PoC·시간 예산 | ENV-01 | 진영 | 진행 중 (비전 실시간 대비 0.51~0.53배·손 5fps 시 약 0.38배, STT faster-whisper small CER 17%·0.17배(녹화 중 조각 처리 필요), LLM gpt-4.1-mini 17.4초. 실시간 수신 경로 측정·실제 5분 LLM 남음) | `vision/experiments/scripts/ai01_timing.py`·`ai01_stt.py`·`ai01_stream.py`, `docs/research/ai-01-timing.md` 2~6차 |
| AI-02 | AI | 비언어 감지와 관측 품질 | AI-01 | 진영 | 진행 중 (규칙 `nonverbal-v1`: hand_near_face 외 C-3·P1 행동 8개 구현, GPT·Gemini 교차 판정 3차, 공개 데이터 검증 4차(미소 DISFA F1 0.86, 시선 MPIIFaceGaze 가로 2.9°). 머리·안경·몸 흔들림은 대본 촬영 필요, 사람 최종 검수 전. 12-14: 촬영 큐 시트·정답 CSV 초안 생성 `ai02_shotlist.py`. 12-21: 리허설에서 프레임이 약 2fps로 빠져 턱 괴기·고개 돌림을 놓친 것을 원본 재생으로 확인하고, 행이 없는 1초 이하 틈을 잇게 고침(9차, 영상 1개). 12-22: `nonverbal-v2` 최소 시간 손 0.5·고개 돌림 0.8·고개 숙임 1.0·시선 1.2초, 팀 촬영본 2개·리허설로 전후 비교(10fps 이벤트 16→18, 10→13). 정답 시간표가 없어 정밀도·재현율 미측정(10차)) | `vision/experiments/scripts/behavior_rules.py`·`ai02_features.py`·`disfa_eval.py`·`mpii_gaze_eval.py`, 단위 테스트 41개(`vision/experiments/tests`), `docs/research/ai-02-behavior.md` 1~4차·9~10차, `vision/tests/test_nonverbal_observe.py` `DroppedFramesTest`·`ShorterMinimumTest`, C-44 |
| MEDIA-01 | BE | 원본 저장·청크 업로드 | CORE-01 | 승규 | 진행 중 (GCS 청크·원본 저장과 본인 재생 주소 요청 구현. 실제 버킷·권한·물리 삭제 검증 후속) | C-16, C-17, `MediaUploadIntegrationTest` |
| MEDIA-02 | FE/AI | 환경 점검·촬영·실시간 전송 | FE-04, MEDIA-01, AI-01 | 승규(FE)·진영(vision 수신) | 진행 중 (FastAPI 운영 경로에서 촬영 중 관측·전사와 최대 300 MiB MP4 조기 분석·원본 해시 검증 연결. AudioWorklet 같은 출처 파일 빌드 회귀 테스트 추가. 공개 HTTPS에서 같은 120초 팀 촬영본의 전체 보고서 34.56~36.07초로 30초 목표 미달. FLEURS CER 43.83→14.68%, 얼굴·손 추론 병렬 처리. 12-15 운영 VM에서 디코드 분리 후 120초 영상 관측 19.78→15.90초. 같은 날 111초 팀 촬영본 공개 HTTPS 세 번 27.97·30.66·37.45초에서, 저장 MP4 전사를 먼저 끝내도록 바꾼 뒤 27.57·25.96·25.91초로 세 번 모두 30초 안. 전사가 업로드를 기다리는 동안 영상 관측을 진행하게 바꾼 뒤 26.02·25.17·24.84초. 다른 촬영본·5분 답변·동시 제출은 미측정. 12-21 실시간 경로도 api가 관찰·전사를 거절하면 done 대신 SEND_FAILED, 말소리 없는 MP4도 빈 전사와 비언어 관측 전송. 12-22 분석 프레임 JPEG 인코딩을 워커로 옮겨 바쁜 메인 스레드에서도 10fps 유지(로컬 재현 3.5~5.5→9.9fps, 리허설 PC 원인 미확인). 12-22 녹화 전 마이크 소리 크기 점검·카메라·마이크 선택·녹화 중 무음 경고(기준 −45 dBFS [임시], 실제 마이크 미측정)) | `visionAudio.test.mjs`, `visionEncoder.test.mjs`, `test_recorded_mp4.py`(`test_recording_without_speech_gives_empty_transcript`), `test_vision_api.py`(`test_rejected_observations_report_send_failed_without_transcript`, `test_rejected_transcript_reports_send_failed`, `test_recording_without_speech_still_sends_observations`), `audioLevel.test.mjs`, `deviceChoice.test.mjs`, [마이크 기준](research/media-02-mic-level.md), [MP4 검증](research/media-02-mp4.md), C-13·C-26·C-27·C-32·C-33 |
| PIPE-01 | BE/AI | RabbitMQ 비동기 분석 | ENV-01, CORE-01 | 승규(api)·진영(worker) | 진행 중 (로컬 Mock 프로필에서 영상 확정·outbox 발행·결과 저장 연결. 실제 Worker 수신·확정 전사 조회와 운영 재시도 후속) | `AnalysisBrokerIntegrationTest`, `StoredAnalysisResultTest`, `MockInterviewIntegrationTest`, `AnalysisResultListenerTest`(12-21 언어 실패 시 라운드 FAILED·DB 일시 오류 재시도), C-18 |
| AI-03 | BE/AI | 언어 피드백 | AI-01, PIPE-01 | 진영 | 진행 중 (운영 Spring AI Worker에서 Claude 언어 평가·보고서 저장 연결. 120초 실제 MP4의 전체 보고서와 26초 합성 영상의 꼬리질문 라운드 생성 확인. 전사 품질 후속. 12-21 프롬프트 v5로 카드마다 관련 발화 요구, 합성 12개 Haiku 실측에서 발화가 붙은 카드 100%(프롬프트 준수율, 운영 미측정)) | `backend/ai-worker/.../feedback/`, `FeedbackValidatorTest`, [운영 검증](research/media-02-mp4.md#claude-언어-평가-재검증-2026-12-10) |
| REPORT-01 | BE | 보고서 조립·상태·SSE | AI-02, AI-03, MEDIA-01 | 승규 | 진행 중 (본인 라운드 상태·보고서·전사 조회, 확정 전사 기반 말하기 지표 표시. SSE는 후속) | `ReportController`, `StoredAnalysisResultTest`, C-28·C-34 |
| FE-02 | FE | 분석·보고서·증빙 UI | REPORT-01, FE-01 | 승규 | 진행 중 (실계정 보고서·답변 전문·본인 영상 재생, 비언어 탭 준비·결과·제공 불가 상태 표시. 감지 시각이 있는 비언어 카드에서 원본의 대표 장면과 구간 재생 연결. C-35 배치에서 Edge의 합성 응답으로 영상 재생·코치·비언어 비교 확인) | `ServerRoundReport.vue`, `docs/HANDOFF.md` |
| FLOW-01 | BE/FE/AI | 꼬리질문 2회·재답변·마치기 | FE-02, AI-03 | 승규(흐름·화면)·진영(꼬리질문 생성, ai-worker) | 진행 중 (서버 후보 미리보기·선택, 횟수 제한, 생성 응답 재사용·완료. 운영 실제 2분 MP4에서 Claude 후보와 FOLLOWUP 라운드 생성 확인, 평가 단계에서 현재 질문 반복 제외) | `SessionFlow`, `MockInterviewIntegrationTest`, `LanguageFeedbackServiceTest`, C-19 |
| HISTORY-01 | BE/FE | 홈·면접 기록·기간 필터 | CORE-01, REPORT-01 | 승규 | 구현 (홈 최근 기록, 본인 세션 목록·상세, 상태·기간 필터, 커서, 보고서 링크, 제목·메모 서버 편집, 같은 기본 질문 녹화 시간 비교) | `SessionHistory`, `MockInterviewIntegrationTest`, `ServerInterviewHistory.vue`, C-20·C-24 |
| COMPARE-01 | BE/AI | 이전 피드백 자동 비교 | REPORT-01, AI-02 | 진영 | 진행 중 (비교 규칙 첫 구현: 정의 버전·측정 불가·관측 시간 부족은 비교 불가, 임계값 검증 전은 PENDING_CRITERIA, 방향별 개선·연습 필요. 단위 테스트 8개. 말하기·비언어 지표 → report_metrics 줄 → 보고서 단위 비교(compareReport)와 테스트 10개(12-05). 비언어 지표 연결과 저장은 REPORT-01 뒤). 12-14: ai-worker `ReportComparisonJob`이 READY 보고서의 말하기·비언어 지표를 report_metrics에 저장하고 같은 질문의 직전 보고서와 비교해 feedback_comparisons에 남긴다. 보고서 API `metric_comparisons`와 비언어 탭 비교 표 연결. 기준 검증 전이라 결과는 PENDING_CRITERIA. 12-21: 실패 보고서 3회 후 건너뜀(워커 재시작 시 다시 시도). 12-21: 보고서 비교 표 위에 바뀐 수치만 쓰는 한 줄 요약, 비언어 표 판정 칸을 차이 칸으로). 12-22: 비언어 규칙 버전(`behavior_events.model_version`)이 다른 답변끼리는 비언어 지표를 DEFINITION_CHANGED로 비교하지 않음(C-44) | `backend/ai-worker/.../compare/FeedbackComparator.java`, `FeedbackComparatorTest`(`changedRulesAreNotComparedEvenWithTheSameDefinition`), `ReportComparisonJobRetryTest`, `ReportComparisonJobTest`(`doesNotCompareNonverbalMetricsAcrossRuleVersions`, MySQL 필요·로컬 미실행), `frontend/test/changeSummary.test.mjs`, C-44 |
| RAG-01 | BE | 지식 수집·색인·검색 | ENV-01 | 진영 | 진행 중 (청크·색인·검색·인용 검증, 씨앗 지식 6개(자체 작성), 실제 임베딩 1위 8/10·3위 9/10. 색인 작업 흐름 `KnowledgeIndexJob`, Qdrant 실제 연결 확인, NO_EVIDENCE 임계값 0.29(Qdrant 에서도 같은 점수), 자료 적합성 2차 판단 `KnowledgeAnswerService`(12-06). DB 저장 연결은 api 쪽. 12-14: 게시 자료 6개 모두 팀 자체 작성 확인, 외부 자료 확인 목록 작성. 외부 자료를 넣을 때의 판단은 사람) | `backend/ai-worker/.../rag/`, `RagTest`·`KnowledgeIndexJobTest`·`QdrantStoreSmokeTest`·`QdrantThresholdSmokeTest`·`KnowledgeAnswerServiceTest`·`KnowledgeAnswerSmokeTest`, `docs/research/rag-01-knowledge.md` 1~6차 |
| CHAT-01 | BE/FE | RAG 면접 코치 | RAG-01, FE-04, REPORT-01 | 진영(AI)·승규(FE) | 진행 중 (로컬 모의 보고서 채팅·동의 검사·답변과 인용 저장. 12-14: `CHAT_ANSWER_WORKER`로 ai-worker `ChatAnswerJob`이 보고서·Qdrant 가이드 근거로 답을 흘려 저장, 인용 검증·재시도, 화면은 폴링으로 이어 표시. 실제 GMS·Qdrant로 GROUNDED 답과 면접 밖 질문 NO_EVIDENCE 확인, 프롬프트 v2. 12-15 운영 GCE 배포, 평가 36개: gpt-4.1-mini 22/24·12/12, 운영 Haiku 4.5 20/24·12/12, 화면이 마크다운을 안 그려 v3에서 굵게 금지 19/24·12/12. 12-11: `CHAT_ANSWER_WORKER`를 끈 api 단어 검색 경로에서 ‘주세요’ 같은 일반 요청 표현을 검색어에서 제외(lexical-v2)) | `MockReportChat`, `MockInterviewIntegrationTest`, `ReportChatEvidence`, `StoredAnalysisResultTest`, C-22·C-30 |
| DATA-01 | BE | 삭제·철회·보관 만료 | AUTH-01, MEDIA-01, RAG-01 | 승규 | 진행 중 (본인 세션·계정 삭제, 영상·조각·세션 자동 만료, GCS 삭제 API 연동. 실제 버킷의 보관 정책 검증 후속) | `SessionDeletion`, `SessionPurge`, `MediaRetention`, `MediaUploadIntegrationTest`, C-23·C-25 |
| QA-01 | 공통 | 핵심 흐름 통합 검증 | FE-02, FLOW-01, HISTORY-01, COMPARE-01, CHAT-01, DATA-01 | 둘 다 | 미착수 | |
| PERF-01 | 공통 | 동시성·2분 목표 검증 | AI-01, QA-01 | 둘 다 | 진행 중 (STT 동시 실측 12-21: 4 vCPU 1대로 20명 불가, 영상·LLM 포함 부하 미측정) | `docs/research/perf-01-load.md` 「운영 VM STT 동시 실측」, `vision/experiments/scripts/perf01_stt_load.py` |
| DEPLOY-01 | 공통 | Compute Engine 배포·운영 인수 | ENV-01, QA-01, PERF-01 | 둘 다 | 진행 중 (단일 VM에서 Vue·API·Vision·Worker와 GCS 설정 전달 확인, 실제 GCE·GCS 종단 검증 후속) | `infra/compose/compose.gce.yml`, `docs/deploy-gce.md`, C-15 |

## 제출 요건

| 번호 | 요구 | 상태 | 증거 |
| --- | --- | --- | --- |
| S01 | 기획서 제출 (12/10) | 미착수 | |
| S02 | 완성품 (12/17 목표) | 미착수 | |
| S03 | 최종 제출 (12/24): 서비스 URL·제출 파일 | 미착수 | |
