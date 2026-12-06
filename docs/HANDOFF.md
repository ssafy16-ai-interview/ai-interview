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
- FE-01 전체 흐름 미리보기: 촬영 동의 후 카메라·마이크로 현재 답변을 녹화하고 결과에서 탭 메모리의 영상 및 예시 구간을 재생한다. 정상·부분 결과·업로드/분석 실패와 재시도·영상 근거 만료는 설정에서 선택하는 예시 상태다. 꼬리질문 2회와 다시 답변 3회 예산은 별개다. 기록에서 기간·결과 상태 필터와 삭제 확인을 제공하고, 성장 기록은 같은 기본 질문의 두 답변 시간을 비교한다.
- 계정 미리보기: 이메일 가입·로그인과 함께 소셜 로그인·연결 및 해제, 비밀번호 재설정, 로그인 만료, 계정 삭제, 촬영 동의 철회를 시연할 수 있다. 계정 변경과 외부 연결은 현재 앱 실행 중에만 적용한다. 기록 삭제는 현재 브라우저의 계정별 예시 기록에 적용한다.
- 전체 흐름 검증: Vue 타입 검사·테스트 16건·빌드 통과. Edge 합성 카메라·마이크로 권한 거부 후 다시 허용, 로컬 녹화·재생, 업로드·분석 실패 재시도, 비언어 부분 결과와 영상 만료, 재답변·꼬리질문, 기록 필터·비교·삭제와 브라우저 계정 간 조회 제한, 개인정보 동의 철회, 비밀번호 재설정·소셜 로그인·세션 만료를 확인했다.

## 실행 방법

PowerShell 기준 실행 방법은 루트 `README.md`에 있다. Compose로 데이터 서비스를 띄우고 API를 기동하면 Flyway가 실행된다. Vue와 Worker는 별도로 실행한다.

```bash
bash scripts/env_check.sh
bash scripts/check.sh
```

## 알려진 약점과 위험

- ENV-01의 실행 증거와 미확인 항목은 `docs/research/env-01-versions.md`에 기록한다. 인증과 10개 화면 연결은 각각 AUTH-01과 FE-01 범위다.
- FE-01의 계정 기능은 Vite 개발 모드 전용 미리보기다. 실험용 계정은 README의 고정 합성 계정으로 로그인하며 세션은 현재 탭에서 유지된다. 직접 가입한 계정은 새로고침 시 사라진다. 운영 인증, 소셜 로그인, 비밀번호 재설정과 서버 면접 기록 연동은 남았다.
- S04·S05는 브라우저에 실제 영상과 음성을 녹화한다. 서버 면접 세션 생성, 동의 버전 저장, 실제 업로드·분석·STT는 후속 작업이다.
- S06·S07의 비언어 대기 시간은 6초로 설정한 예시다. 실제 전사, 결과 API와 꼬리질문 생성·판정, 저장된 원본 근거와 관측 지표 비교는 후속이다. 기록 미리보기는 브라우저 저장소를 사용하며 개발 서버 주소가 바뀌거나 사이트 데이터를 지우면 기존 기록이 보이지 않는다. 실제 분석 지연은 미측정이다.
- 사전정보 미리보기는 키워드 기준 원문 발췌다. 공고 URL 수집과 사전정보 기반 AI 질문 생성은 후속이다.
- 5분 영상 → 120초 보고서: 비전만 공개 웹캠 영상 5분으로 재면 진영 노트북 CPU에서 153~159초다(실시간 대비 0.51~0.53배, 2차 측정). **녹화 후 일괄 처리로는 예산 초과**이고, 녹화 중 실시간 처리가 필수다. STT·LLM 시간은 아직 재지 않았다
- 인증을 이메일 + 소셜 3종으로 넓혔다(C-03). AUTH-01이 첫 데모 경로의 선행이라 늦어지면 전체가 밀린다. 밀리면 소셜 제공사부터 뒤로 미룬다

## 다음 할 일

1. `docs/PREDEV.md`의 「합의 필요」 항목을 화·목 회의에서 정한다: 평가 기준 초안, 공개 여부, 첫 데모 범위
2. 승규: `docs/STRUCTURE.md`에 파일 구조 작성. 진영: S3 버킷, 승규 형 Organization 초대
3. 승규: AUTH-01의 실제 이메일 인증을 연결하고 FE-01의 나머지 화면을 구현한다. ENV-01 실제 모델 호출은 별도 확인한다.
4. AI-01: 측정 기록은 `docs/research/ai-01-timing.md` 1~8차와 종합(측정된 단계 합계 약 20~24초 / 예산 120초, 미디어 확정·보고서 조립 미측정). 녹화 중 조각 STT 틀 `vision/app/stt/chunker.py`(20초 조각, 녹화 뒤 STT 약 3~4초). 9차에서 3묶음 평균 CER 조각 16.0% vs 통째 11.4%, 조각 길이를 늘려도 나아지지 않음. 결정 필요: 평가에 조각 결과를 쓸지, 녹화 뒤 통째 전사(약 60초)를 다시 할지.
   - 6차: STT는 faster-whisper small이 CER 17%·실시간 0.17배, GMS whisper-1은 CER 21%. LLM은 gpt-4.1-mini 17.4초
   - 7차: 실시간 JPEG 경로로 녹화 후 남는 비전 처리 0.012초
   - 남은 것: 실제 5분 답변으로 LLM 시간 재기, MEDIA-02에서 실제 브라우저로 다시 확인
5. AI-02: 기록은 `docs/research/ai-02-behavior.md` 1~5차. 규칙은 서비스 코드 `vision/app/`으로 옮겼다(`observe()` → ObservationBatch events·quality).
   - 남은 것:
     - 대본 촬영 2종(머리·안경 만지기, 몸 흔들림). 공개 데이터를 찾았지만 없다(5차). 촬영 안내와 평가 도구 `label_eval.py` 는 준비됨(7차)
     - `review.csv` 사람 검수
     - 시선 정책 결정
6. AI-03: ai-worker `feedback/` 패키지(판정·근거 ID 검증·꼬리질문 선택·말하기 지표). 4분 20초 합성 답변 LLM 1회 12.6초. 프롬프트 v2 + `PromptGuard`(전사 속 지시문을 근거에서 제외, 12-06 v2 로 개발 답변 오탐 18/21 → 0/21), temperature 0(같은 답변 3회 중 6항목 5개 일치, 꼬리질문 대상 일치). 기록 `docs/research/ai-03-feedback.md`. 기준 검증(E) 측정 도구 `RubricAgreement`(kappa·반복 일치, 4차) 준비됨, 답변 20~30개와 두 사람 채점 필요. 남은 것: 모든 항목 충족 시 꼬리질문 정책(지금은 없음), PIPE-01 메시지 수신과 저장 연결(계약 PR #5 병합 12-06. 결과 메시지 변환 `messaging/AnalysisMessages` 와 계약 스키마 검증 테스트 완료, RabbitMQ listener 남음), 질문 유형 MOTIVATION 등 기준(평가 기준 A-2 미작성)
7. RAG-01: ai-worker `rag/` 패키지와 자체 작성 씨앗 지식 6개(`docs/research/rag-01-knowledge.md`). 색인 작업 흐름 `KnowledgeIndexJob`, NO_EVIDENCE 임계값 0.29(text-embedding-3-small, 무관 질문 최대 0.250 / 관련 최소 0.348, Qdrant·SimpleVectorStore 점수 같음, 5차). 면접 주변 질문(연봉·이력서·자소서)은 임계값을 넘으므로 `KnowledgeAnswerService` 가 LLM 으로 "자료가 질문에 답하는가"를 한 번 더 본다(6차, 프롬프트 v2, 질문 14개 중 13개 의도대로). Qdrant 실제 연결 스모크 통과(12-06, 덮어쓰기·메타데이터 확인). 평가 질문 36개(`docs/research/rag-eval.md`): Recall@5 21/24, 답변 GROUNDED 21/24·NO_EVIDENCE 10/12, 인용 정확도 41/41. 놓친 근거 있음 질문은 모두 검색 문제(질문·자료 표현 차이). 남은 것: 자료 표현 보강·topK 5 검토(rag-eval 1차), `KnowledgeIndexJob` 결과를 DB에 저장하는 연결(knowledge_index_jobs lease), 검색을 게시 판으로 거르기(새 판 색인 시 옛 판이 섞임, rag-01 7절), 외부 자료 권리 확인
8. COMPARE-01: ai-worker `compare/FeedbackComparator`. `SpeechReportMetrics`·`NonverbalReportMetrics` 가 말하기 지표와 비언어 ObservationBatch(분모 = 유효 관측 시간)를 report_metrics 줄(`ReportMetric`, DB 제약 검사)로 바꾸고, `FeedbackComparator.compareReport` 가 보고서 단위로 지표마다 비교 결과 1줄을 만든다(정의 없는 지표는 예외). 남은 것: 말하기 지표 이름(SPEECH_RATE·FILLER_RATE·LONG_SILENCE, 임시)을 계약 MetricKey·metric_definitions 에 넣을지 승규와 결정, 지표별 임계값 검증(지금은 PENDING_CRITERIA)
9. 개발 환경: ai-worker는 JDK 21이 필요하다. 진영 PC는 `~/.jdks/jdk-21.0.13.1+2`(사용자 폴더 압축 해제)와 `-Porg.gradle.java.installations.paths=...`로 테스트했다. STT 측정은 `vision/.venv`에 faster-whisper 1.2.1을 설치했다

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
