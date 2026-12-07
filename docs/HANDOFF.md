# HANDOFF

다른 팀원이나 새 세션이 이 파일만 읽고 이어서 작업할 수 있게 쓴다. 실제 코드, 커밋과 일치해야 한다. 갱신 절차는 `.claude/skills/handoff/SKILL.md`.

## 현재 상태 (2026-12-04 기준)

- 완료: 작업 규칙(`AGENTS.md`), 팀 안내(`TEAM.md`), 진행 문서(`docs/`), 점검 도구(`scripts/`), Claude Code 설정(`.claude/`)
- 설계: 노션 01~12와 최신 Figma의 적용 기준은 `docs/spec/implementation-baseline.md`에 있다. 09-1 V1~V5 SQL을 API의 Flyway 경로에 이관했다.
- 코드: ENV-01에서 Vue 진입점, API·Worker 모듈, 로컬 인프라와 빌드 CI를 구성했다. AI-01 측정 도구는 `vision/experiments/`에 있다.
- FE-01: 최신 Figma의 S01 로그인, S02 회원가입, S03 홈, S08 마이페이지와 공통 헤더·입력·버튼·모달을 연결했다. `frontend/src/router.ts`와 `frontend/src/features/auth/preview.ts`가 화면 접근과 미리보기 상태를 관리한다.
- FE-01 검증: Vue 타입 검사·라우터 테스트 2건·빌드 통과. Edge에서 테스트 계정 가입·로그인·내 정보 변경·로그아웃, 게스트 경로 보호, 입력 오류, 모달 Esc·포커스 복귀, 390px 가로 넘침과 소셜 로고 로딩을 확인했다.
- FE-01 S04·S05: 예시/직접 질문, 브라우저 웹캠 미리보기, 최대 5분 타이머, 수동 마치기를 연결했다. Edge 합성 웹캠으로 화면 간 스트림 인계, 권한 거부·장치 없음, 미리보기 숨기기, 이탈·시간 만료 시 트랙 해제를 확인했다. 실제 하드웨어는 미확인이다. 프론트 타입 검사·테스트 7건·빌드 통과.
- FE-01 S06·S07: 답변 종료 후 예시 전문이 있는 언어 피드백을 먼저 열고, 비언어 화면에서 예시 준비·완료 상태를 본다. 코칭은 언어 피드백에 통합했다. 꼬리질문은 세션당 최대 2회 제공하며 사용 횟수 표시는 숨긴다. 면접 마무리를 눌러 기본 질문과 완료한 꼬리질문의 전문·피드백을 브라우저에 한 세션으로 저장한다. `frontend/src/features/interview/history.ts`와 `/history`에서 저장·재조회를 처리한다.
- FE-01 사전정보·기록: `/practice/preparation`의 본문 전체 폭에 직무·공고·자기소개서를 배치한다. `frontend/src/features/interview/preparation.ts`가 브라우저에서 원문 문장을 고른다. 사전정보 중 직무만 저장하며 일반 연습은 사전정보를 건너뛸 수 있다. 종료 화면과 기록 상세에 제목·메모 입력을 추가했다. 기록 상세에서는 오른쪽 버튼으로 왼쪽의 제목·메모를 편집하고, 각 질문 오른쪽의 확인 버튼으로 질문별 피드백을 연다.
- FE-01 검증: Edge 합성 웹캠으로 실험용 계정 빠른 시작과 이메일 로그인, 한 세션에 세 질문 저장, 새로고침 후 예시 전문과 비언어 피드백 다시 보기, 390px 가로 폭 확인.
- 사전정보·상세 검증: Vue 타입 검사·테스트 14건·빌드 통과. Edge에서 공고 붙여넣기, UTF-8 `.txt` 로딩, 입력 수정 후 재확인, 건너뛰기, 새 기록과 이전 형식 기록의 상세 열기, 새로고침 및 390px 화면 폭을 확인했다.
- 기록 편집 검증: Edge에서 2560px 사전정보 카드 전체 폭, 390px 입력 배치, 종료 화면 저장, 기록 상세 인라인 수정·취소, 질문별 확인 버튼 및 새 기록과 이전 형식 기록의 새로고침 후 유지 여부를 확인했다.
- FE-01 전체 흐름 미리보기: 촬영 동의 후 카메라·마이크를 각각 점검하고 실패한 장치만 재요청한다. 현재 답변을 녹화하고 결과에서 탭 메모리의 영상 및 예시 구간을 재생한다. 정상·부분 결과·업로드/분석 실패와 재시도·영상 근거 만료는 설정에서 선택하는 예시 상태다. 꼬리질문 2회와 다시 답변 3회 예산은 별개다. 기록에서 기간·결과 상태 필터와 목록·상세 삭제를 제공하고, 상세 분석에서 같은 기본 질문의 이전 답변 시간과 비교한다.
- 계정 미리보기: 이메일 가입·로그인과 함께 소셜 로그인·연결 및 해제, 비밀번호 재설정, 로그인 만료, 계정 삭제, 촬영 동의 철회를 시연할 수 있다. 계정 변경과 외부 연결은 현재 앱 실행 중에만 적용한다. 기록 삭제는 현재 브라우저의 계정별 예시 기록에 적용한다.
- 브라우저 코멘트 반영: 설정의 두 카드 상단을 맞추고 진행 방식 안내를 제거했다. 마이페이지의 기본 정보는 조회용이며, 계정 수정 모달에서 이름과 비밀번호를 함께 바꿀 수 있다. 비밀번호 변경에는 현재 비밀번호가 필요하다.
- 코멘트 반영 검증: Edge에서 마이크만 거부된 뒤 카메라를 유지한 채 마이크를 다시 요청하고 녹화에 두 트랙을 전달하는 것을 확인했다. 2560px 카드 정렬, 390px 가로 넘침, 상세 분석, 기록 목록 취소·삭제, 계정 모달 저장·취소 및 바뀐 비밀번호 로그인도 확인했다. 사용자의 실제 장치 권한 상태는 미확인이다.
- 전체 흐름 검증: Vue 타입 검사·테스트 16건·빌드 통과. Edge 합성 카메라·마이크로 권한 거부 후 다시 허용, 로컬 녹화·재생, 업로드·분석 실패 재시도, 비언어 부분 결과와 영상 만료, 재답변·꼬리질문, 기록 필터·비교·삭제와 브라우저 계정 간 조회 제한, 개인정보 동의 철회, 비밀번호 재설정·소셜 로그인·세션 만료를 확인했다.

- PIPE-01 API는 작업의 리비전·시도·lease와 확정 전사를 확인하고, 언어 카드를 부분 보고서로 저장한다. 이벤트 ID·본문 해시를 기존 DB에서 관리한다. 결과 리스너는 기본 비활성이다. 활성화 조건과 테스트 재현은 [PIPE-01 검증 기록](research/pipe-01-rabbitmq.md)을 참고한다.
- REPORT-01·HISTORY-01 실계정은 답변 종료 후 서버 라운드의 상태를 읽고, 언어 부분 보고서와 답변 전문을 면접 기록에서 다시 열 수 있다. 서버 목록은 상태·기간 필터와 커서를 지원한다. 이전 미리보기 기록은 별도 링크에서 연다.
- 검증: 로컬 RabbitMQ와 MySQL에서 합성 결과의 저장 및 본인 HTTP 재조회, 타인 조회 404를 확인했다. Edge에서는 합성 HTTP 응답으로 기록 목록·상세·보고서 이동, 새로고침, 비언어 탭의 부분 보고서 안내를 확인했다.
- Worker의 큐 수신·전사 조회·평가 호출·결과 발행, API의 outbox·자동 재시도, 행동·증빙 조립 이후 READY 보고서와 실제 꼬리질문 진행은 후속이다.
- 로컬 `mock-interview` 프로필에서 영상 원본을 확정하면 합성 전사와 분석 작업·outbox가 저장된다. API 내부 모의 Worker가 RabbitMQ로 피드백을 반환하며 API는 기존 보고서 처리기로 저장한다. [로컬 실행 방법](research/mock-interview.md)
- FLOW-01은 서버 후보를 미리 보여주고 확인할 때 새 라운드를 생성한다. 꼬리질문 2회와 재답변 3회는 서버에서 따로 계산한다. 같은 요청 키의 생성 응답은 한 번만 반영하고, 진행 중 답변이 있으면 세션 완료를 막는다.
- HISTORY-01 실계정의 제목(최대 100자)과 메모(최대 2,000자)는 기록 상세에서 편집하고 기존 세션 설정 JSON에 저장한다. 목록에는 사용자가 입력한 제목을 표시한다.
- DATA-01 면접 기록 삭제는 접수 즉시 목록·상세·보고서·재생 접근을 차단한다. Mock 프로필은 로컬 파일과 세션 DB를 정리하고 삭제 진행 상태를 남긴다. GCS 물리 삭제와 계정·동의 관리 전반은 후속이다.

## 실행 방법

PowerShell 기준 실행 방법은 루트 `README.md`에 있다. Compose로 데이터 서비스를 띄우고 API를 기동하면 Flyway가 실행된다. Vue와 Worker는 별도로 실행한다.

```bash
bash scripts/env_check.sh
bash scripts/check.sh
```

## 알려진 약점과 위험

- ENV-01의 실행 증거와 미확인 항목은 `docs/research/env-01-versions.md`에 기록한다. 인증과 10개 화면 연결은 각각 AUTH-01과 FE-01 범위다.
- 일반 이메일 계정은 MySQL에 저장하며 새로고침 후 refresh 쿠키로 복구한다. 실험용 계정은 Vite 개발 모드에서 연결하는 별도 미리보기다. 실제 소셜 로그인, 비밀번호 재설정 및 서버 면접 기록은 후속이다.
- S04·S05는 브라우저에 실제 영상과 음성을 녹화한다. 서버 면접 세션 생성, 동의 버전 저장, 실제 업로드·분석·STT는 후속 작업이다.
- S06·S07의 비언어 대기 시간은 6초로 설정한 예시다. 실제 전사, 결과 API와 꼬리질문 생성·판정, 저장된 원본 근거와 관측 지표 비교는 후속이다. 기록 미리보기는 브라우저 저장소를 사용하며 개발 서버 주소가 바뀌거나 사이트 데이터를 지우면 기존 기록이 보이지 않는다. 실제 분석 지연은 미측정이다.
- 사전정보 미리보기는 키워드 기준 원문 발췌다. 공고 URL 수집과 사전정보 기반 AI 질문 생성은 후속이다.
- 5분 영상 → 120초 보고서: 비전만 공개 웹캠 영상 5분으로 재면 진영 노트북 CPU에서 153~159초다(실시간 대비 0.51~0.53배, 2차 측정). **녹화 후 일괄 처리로는 예산 초과**이고, 녹화 중 실시간 처리가 필수다. STT·LLM 시간은 아직 재지 않았다
- AUTH-01은 V6와 이메일 가입·로그인·갱신·로그아웃·본인 조회를 Spring API 및 Vue 일반 가입·로그인 폼에 연결했다. 개발 모드 실험용 계정 버튼은 브라우저 미리보기로 유지한다. 실제 소셜 인증·비밀번호 재설정·계정 수정 및 서버 면접 기록은 후속이다.
- AUTH-01 검증: MySQL 8.4 HTTP 통합 테스트로 Flyway V1~V6, 중복 가입 롤백, 로그인 실패, JWT/refresh 회전·재사용 폐기, 로그아웃 및 CSRF·Origin 검증을 확인했다. Edge에서 Vue 폼의 실제 가입·로그인, 마이페이지, 새로고침 시 쿠키 회전 및 로그아웃 후 접근 차단을 확인했다.
- CORE-01: 실계정으로 **면접 시작**을 누르면 `POST /api/v1/sessions` 성공 후 촬영 화면을 연다. 세션·ROOT 질문 스냅샷·멱등 응답을 기존 MySQL 테이블에 함께 기록한다. `GET /api/v1/sessions/{id}`는 본인 조회만 지원한다. 촬영 전 ROOT는 이어가거나 취소할 수 있다.
- CORE-01 검증: MySQL HTTP 통합 테스트로 동시 요청의 중복 방지, 소유권, 취소, 질문 은행 스냅샷을 확인했다. Edge에서 가상 카메라·마이크로 실계정 가입·로그인, 면접 저장 후 촬영 화면 이동, 저장된 45초 타이머, 진행 중 면접 이어가기와 취소 후 새 생성까지 확인했다. 프론트 타입 검사·단위 테스트 16건·빌드가 통과했다.
- MEDIA-02: 실계정 첫 질문의 촬영 시작 API는 `RECORDING`과 `started_at`을, 수동 종료와 시간 만료가 쓰는 임시 종료 API는 `FINALIZING`과 `ended_at`을 저장한다. 이후 MEDIA-01 영상 업로드를 시도한다. 시작·종료 재시도는 저장한 시각을 유지한다. 설정에서 이전 촬영을 명시적으로 정리하면 다음 면접을 시작할 수 있다.
- MEDIA-02 검증: MySQL 통합 테스트에서 본인 소유권, 역순 호출·지원하지 않는 형식 거부, 상태와 두 시각의 DB 일치, 재시도 및 정리 후 신규 면접을 확인했다. Edge 가상 장치로 시작·종료 응답을 각각 유실시켜 재시도 결과를 확인했고, 종료 성공 후 화면 이동과 브라우저 시계를 앞당긴 제한 시간 자동 종료를 검증했다.
- MEDIA-01은 이메일 실계정 답변 종료 후 GCS 청크 업로드를 요청하고 원본을 검증해 `media_assets`에 저장한다. 완료 화면에서 본인 재생 주소를 요청할 수 있다. 실제 버킷·IAM·브라우저의 원격 재생과 물리 삭제는 미검증이다. 정식 분석 발행, 저장 영상의 면접 기록 내 서버 탐색, 촬영한 탭을 닫은 후 미완료 업로드 복구는 후속이다. [GCS 설정 및 검증](research/media-01-gcs.md)
- DEPLOY-01은 Compute Engine VM 한 대용 Compose로 시작한다. Caddy가 Vue 정적 빌드를 제공하고 `/api/*`를 Spring으로 전달한다. MySQL·RabbitMQ·Qdrant는 Compose 내부에 두고 ai-worker는 선택 프로필로 실행한다. 실제 GCP VM 배포와 영상 분석 연결은 후속이다.
- DEPLOY-01 검증: 로컬 Docker에서 Compose의 전체 이미지 빌드와 ai-worker 포함 기동, 게이트웨이 외의 호스트 포트 비공개를 확인했다. Edge 가상 장치로 HTTP 및 로컬 TLS에서 가입·로그인·새로고침·촬영·답변 종료를 확인했다. TLS에서 Secure 로그인 쿠키를 확인했고, 종료 후 MySQL에 두 시각이 저장됐으며 업로드 요청과 미디어 행은 없었다.

## 다음 할 일

1. `docs/PREDEV.md`의 「합의 필요」 항목을 화·목 회의에서 정한다: 평가 기준 초안, 공개 여부, 첫 데모 범위
2. 승규·진영: 단일 Compute Engine VM에 배포하고 [실행 절차](deploy-gce.md)를 따라 서비스 연결을 확인한다. 원본 영상 저장소는 후속으로 선정한다.
3. 승규: AUTH-01의 실제 이메일 인증을 연결하고 FE-01의 나머지 화면을 구현한다. ENV-01 실제 모델 호출은 별도 확인한다.
4. AI-01: 측정 기록은 `docs/research/ai-01-timing.md` 1~8차와 종합(측정된 단계 합계 약 20~24초 / 예산 120초, 미디어 확정·보고서 조립 미측정). 녹화 중 조각 STT 틀 `vision/app/stt/chunker.py`(20초 조각, 녹화 뒤 STT 약 3~4초). 9차에서 3묶음 평균 CER 조각 16.0% vs 통째 11.4%, 조각 길이를 늘려도 나아지지 않음. 결정 필요: 평가에 조각 결과를 쓸지, 녹화 뒤 통째 전사(약 60초)를 다시 할지.
   - 6차: STT는 faster-whisper small이 CER 17%·실시간 0.17배, GMS whisper-1은 CER 21%. LLM은 gpt-4.1-mini 17.4초
   - 7차: 실시간 JPEG 경로로 녹화 후 남는 비전 처리 0.012초
   - 남은 것: 실제 5분 답변으로 LLM 시간 재기, MEDIA-02에서 실제 브라우저로 다시 확인
5. vision-api(12-07): `vision/app/main.py` FastAPI + `vision/Dockerfile`. 녹화 중 프레임 WebSocket 수신 → 실시간 MediaPipe 추론 → 종료 시 ObservationBatch 를 api `POST /internal/v1/rounds/{id}/observations` 로 전송. 승규 확인 필요 [제안] 3건: 입장권 형식(HMAC, `app/service/ticket.py`), 내부 API Bearer 토큰, rotation_deg 방향. 음성(STT) 미연결
5-1. AI-02: 기록은 `docs/research/ai-02-behavior.md` 1~5차. 규칙은 서비스 코드 `vision/app/`으로 옮겼다(`observe()` → ObservationBatch events·quality).
   - 남은 것:
     - 대본 촬영 2종(머리·안경 만지기, 몸 흔들림). 공개 데이터를 찾았지만 없다(5차). 촬영 안내와 평가 도구 `label_eval.py` 는 준비됨(7차)
     - `review.csv` 사람 검수
     - 시선 정책 결정
6. AI-03: ai-worker `feedback/` 패키지(판정·근거 ID 검증·꼬리질문 선택·말하기 지표). 4분 20초 합성 답변 LLM 1회 12.6초. 프롬프트 v2 + `PromptGuard`(전사 속 지시문을 근거에서 제외, 12-06 v2 로 개발 답변 오탐 18/21 → 0/21), temperature 0(같은 답변 3회 중 6항목 5개 일치, 꼬리질문 대상 일치). 기록 `docs/research/ai-03-feedback.md`. 기준 검증(E) 측정 도구 `RubricAgreement`(kappa·반복 일치, 4차) 준비됨, 답변 20~30개와 두 사람 채점 필요. 남은 것: 모든 항목 충족 시 꼬리질문 정책(지금은 없음), PIPE-01 메시지 수신과 저장 연결(계약 PR #5 병합 12-06. 결과 메시지 변환 `messaging/AnalysisMessages`, 작업 1건 처리 `EvaluateJobHandler`(실패 4종을 FAILED 결과로, 재시도 여부 포함) 완료. 남은 것: 전사 읽는 방법(api DB vs 내부 API) 결정 뒤 RabbitMQ listener·claim 연결), 질문 유형 MOTIVATION 등 기준(평가 기준 A-2 미작성)
7. RAG-01: ai-worker `rag/` 패키지와 자체 작성 씨앗 지식 6개(`docs/research/rag-01-knowledge.md`). 색인 작업 흐름 `KnowledgeIndexJob`, NO_EVIDENCE 임계값 0.29(text-embedding-3-small, 무관 질문 최대 0.250 / 관련 최소 0.348, Qdrant·SimpleVectorStore 점수 같음, 5차). 면접 주변 질문(연봉·이력서·자소서)은 임계값을 넘으므로 `KnowledgeAnswerService` 가 LLM 으로 "자료가 질문에 답하는가"를 한 번 더 본다(6차, 프롬프트 v2, 질문 14개 중 13개 의도대로). Qdrant 실제 연결 스모크 통과(12-06, 덮어쓰기·메타데이터 확인). 평가 질문 36개(`docs/research/rag-eval.md`): Recall@5 21/24, 답변 GROUNDED 21/24·NO_EVIDENCE 10/12, 인용 정확도 41/41. 놓친 근거 있음 질문은 모두 검색 문제(질문·자료 표현 차이). 남은 것: 자료 표현 보강·topK 5 검토(rag-eval 1차), `KnowledgeIndexJob` 결과를 DB에 저장하는 연결(knowledge_index_jobs lease), 게시 판 목록을 api 에서 받아 `KnowledgeRetriever.search(query, published)` 에 넘기는 연결(필터 자체는 12-06 구현·Qdrant 확인, rag-01 7절), 외부 자료 권리 확인
8. COMPARE-01: ai-worker `compare/FeedbackComparator`. `SpeechReportMetrics`·`NonverbalReportMetrics` 가 말하기 지표와 비언어 ObservationBatch(분모 = 유효 관측 시간)를 report_metrics 줄(`ReportMetric`, DB 제약 검사)로 바꾸고, `FeedbackComparator.compareReport` 가 보고서 단위로 지표마다 비교 결과 1줄을 만든다(정의 없는 지표는 예외). 남은 것: 말하기 지표 이름(SPEECH_RATE·FILLER_RATE·LONG_SILENCE, 임시)을 계약 MetricKey·metric_definitions 에 넣을지 승규와 결정, 지표별 임계값 검증(지금은 PENDING_CRITERIA)
9. PERF-01: 20명 동시 부하 1차 추정 `docs/research/perf-01-load.md`(계산, 미측정). 로컬 STT 통째 전사는 20명 동시에서 120초 불가 → STT 방식 재결정 필요. EC2 사양·GMS 한도 확인 필요. 행동 평가 전문가 설문 `docs/research/ai-02-rating-form.md` + `vision/experiments/scripts/ai02_rating_form.gs`(영상 링크 채워 실행)
10. 개발 환경: ai-worker는 JDK 21이 필요하다. 진영 PC는 `~/.jdks/jdk-21.0.13.1+2`(사용자 폴더 압축 해제)와 `-Porg.gradle.java.installations.paths=...`로 테스트했다. STT 측정은 `vision/.venv`에 faster-whisper 1.2.1을 설치했다

## 물어볼 것

- 승규: ObservationBatch 계약 초안 PR #4(`contracts/openapi/internal.yaml`) 확인. 노션 원문에 없는 제안 5개(stream_id 등)가 있다.
- 승규: C-04 표정·인상 피드백이 POL-22(감정 라벨 금지)와 충돌하는지
- 팀: 모니터를 보느라 시선이 살짝 아래로 가는 것을 "카메라를 보지 않음"으로 칠지 (ai-02-behavior.md 3차)
- 승규: 말하기 지표 이름 `SPEECH_RATE`·`FILLER_RATE`·`LONG_SILENCE`(임시)를 contracts MetricKey·metric_definitions 에 넣을지 (공유 영역이라 PR)
- 팀: 평가에 녹화 중 조각 STT 결과(CER 22%)를 쓸지, 녹화 뒤 통째 전사(CER 17%, +약 60초)를 다시 할지 (ai-01 8차)
- 팀: 6개 평가 항목을 모두 충족한 답변의 꼬리질문 정책(지금은 꼬리질문 없음)
- 팀: temperature 0 에서도 흔들리는 경계 항목(예: 상황·과제 MET/PARTIAL)의 화면 표시 방식 (ai-03 2차)
- 팀: RAG 서비스 범위 밖 질문(연봉·합격 발표 등) 안내 문구, CHAT-01 의 "자료가 질문에 답하는가" 2차 판단 (rag-01 4차 보충)
- 진영: 실제 면접 답변으로 PromptGuard 오탐 확인(합성 개발 답변 21개는 통과, ai-03 3차), 팀 녹화 음성으로 조각 STT 재측정
