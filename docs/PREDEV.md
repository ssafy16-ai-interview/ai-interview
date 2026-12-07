# 개발 착수 전 점검표

개발(ENV-01)에 들어가기 전에 끝내거나 합의해야 할 것을 모은다. 항목이 끝나면 상태를 고치고 근거(문서·커밋·링크)를 적는다. 상태는 `완료`, `진행 중`, `합의 필요`, `미착수` 중 하나다. 확인하지 않은 것은 "미확인"이라고 쓴다.

마지막 확인: 2026-12-04 (노션 메인·하위 페이지 전체를 읽은 기준)

## 1. 설계 산출물 (노션)

질문 "기능 명세서·사용자 시나리오가 다 나왔나"에 대한 답: **설계 문서는 v2.0으로 모두 있다.** 링크는 `docs/spec/README.md`.

| 산출물 | 노션 문서 | 상태 | 메모 |
| --- | --- | --- | --- |
| 서비스 기획 | 01 서비스 기획서, Idea FIX, 프로젝트 기획서 | 완료 | 서비스명·팀명은 아직 "-" |
| 요구사항 (FR·NFR) | 02 요구사항 정의서 | 완료 | |
| 사용자 시나리오·유스케이스 | 03 유스케이스·사용자 시나리오·다이어그램 | 완료 | UC-07은 Spring Session 기준으로 남아 있음(현재 기준은 JWT, `docs/spec/README.md`) |
| 화면 설계 | 04 화면 설계서·와이어프레임 (S01~S14) + Figma(노션 메인에 링크) | 완료 | |
| 정책 | 05 서비스 정책서 (POL-01~58) | 완료 | 영상 보관 30일(11번 문서에 "영상 30일 만료" 표기) |
| 아키텍처 | 08 시스템 아키텍처 설계서 | 완료 | |
| DB | 09 ERD, 09-1 V1~V5 SQL | 완료 | MySQL 8.4.7 실행 검증까지 됨 |
| API·실시간·서버 내부 계약 | 10 API·실시간 이벤트 명세서 | 완료 | 두 사람 경계(아래 4절)가 여기에 정의돼 있음 |
| 화면–API–DB 추적 | 11 개발 착수 점검·추적표 | 완료 | |
| 기능별 작업·완료 기준 | 12 (작업 22개) | 완료 | 기능 명세서 역할. 진행 상태는 `docs/REQUIREMENTS.md` |
| 06·07 | 없음 | 확인 필요 | 번호가 비어 있다. 빠진 문서인지 의도인지 승규 형에게 확인 |
| 파일·폴더 구조 | `docs/STRUCTURE.md` | 진행 중 | **승규 형이 채우기로 함.** 다른 사람은 이 파일을 고치지 않는다 |

## 2. 팀 결정 (합의 필요)

| 항목 | 상태 | 지금 안 | 근거·위치 |
| --- | --- | --- | --- |
| 역할 분담 | 완료 (12-04) | 진영: AI + 서버 2개(영상 분석 `vision/`, LLM 호출 `backend/ai-worker/`). 승규: 프론트, API 서버, DB | 노션 feature & Workflow 메모, `TEAM.md` 「맡은 일」 |
| AI가 무엇을 검출할지 (평가 기준) | 합의 필요 | 초안: `docs/spec/evaluation-criteria.md` | 노션 feature & Workflow TODO "확정" |
| 비언어 기준 근거 (취업 프로 검토 여부) | 합의 필요 | 관찰 목록과 영상 몇 개로 취업 프로님께 검토 요청(MM) | 같은 TODO |
| 브랜치·PR·폴더 담당 규칙 | 진행 중 | `AGENTS.md` 3절. 이 PR에서 합의 | |
| 저장소 공개 여부 | 합의 필요 | public 전환 시 `main` 보호 규칙 사용 가능, 실명·노션 링크 공개됨 | `TEAM.md` 「확인해 주세요」 |
| 인증 확장(이메일 가입 + Google·네이버·카카오) | 완료 (12-04 합의) | AUTH-01 범위에 넣는다. 사용자·자격 증명·소셜 연결 분리, 자동 병합 금지, 후속 마이그레이션(V6~)으로 확장 | `docs/spec/CHANGES.md` C-03 |
| 화면 10개(Figma) | 합의 필요 | 승규 STRUCTURE.md 제안. 노션은 14개 화면 | `docs/spec/CHANGES.md` C-02 |
| 첫 데모 범위 | 합의 필요 | 노션 12: 로그인 → 질문 1개 → 촬영 → 보고서·근거 재생 → 기록 재조회 | `docs/REQUIREMENTS.md` |
| 정기 회의 | 완료 | 화·목 (진행 상황, 문제와 해결, 다음 회의까지 할 분량) | 노션 feature & Workflow |
| 팀명·서비스명 | 미착수 | | 노션 메인 "-" |
| AI: 평가용 STT 방식 | 합의 필요 | 진영 제안: 조각 결과를 그대로 쓴다(녹화 뒤 3~4초). 대안은 녹화 뒤 통째 재전사(약 60초, CER 평균 16.0% → 11.4%). 120초 예산 안에는 둘 다 들어간다 | `docs/research/ai-01-timing.md` 8·9차 |
| AI: ai-worker 의 전사 읽기 | 진영 결정(12-07), 승규 확인 필요 | (B) api 내부 API 로 받는다. worker 는 DB 에 직접 붙지 않는다(EvaluateJobHandler 의 transcripts 함수 자리에 연결) | `messaging/EvaluateJobHandler` |
| AI: RAG 게시 판 목록 전달 | 진영 결정(12-07), 승규 확인 필요 | (A) api 가 질문과 함께 문서→게시 판 목록을 넘긴다(위 결정을 따름) | `KnowledgeRetriever.search(query, published)` |
| AI: 20명 동시 사용과 STT 방식 | 합의 필요 | 진영은 녹화 뒤 통째 전사를 원했으나, 20명 동시 계산상 로컬 통째 전사는 120초를 못 지킨다(마지막 사람 약 10분 대기). 조각 전사 또는 GMS whisper-1 중 재결정 필요 | `docs/research/perf-01-load.md` |
| AI: 행동 평가 전문가 설문(1~5점) | 진영 진행 | 컨설턴트님·프로님께 보낼 구글폼. 팀 촬영·동의 영상만 사용 | `docs/research/ai-02-rating-form.md` |
| AI: 말하기 지표 이름(SPEECH_RATE·FILLER_RATE·LONG_SILENCE) | 합의 필요 | 계약 MetricKey·metric_definitions 에 넣을지 승규와 결정. 계약은 같이 쓰는 곳이라 PR 필요 | HANDOFF 8번, COMPARE-01 |
| AI: 모든 항목 충족 시 꼬리질문 | 합의 필요 | 지금은 꼬리질문 없음. 대안: 결과·배운 점처럼 깊이를 더 볼 항목으로 "더 깊게" 질문 1개 | HANDOFF 6번 |
| AI: 언어 평가 기준 검증 데이터 | 합의 필요 | 답변 20~30개를 두 사람이 따로 채점(평가 기준 E). 계산 도구는 준비됨 | `ai-03-feedback.md` 4차 |
| AI: RAG 자료 밖 질문 안내 문구 | 합의 필요 | 지금은 임시 고정 문구(`KnowledgeAnswerService.NO_EVIDENCE_MESSAGE`) | HANDOFF 7번 |
| AI: 씨앗 자료에 사용자 표현 추가(예: "눈 맞춤", "웃음") | 합의 필요 | 놓친 근거 3개가 모두 질문·자료 표현 차이 | `docs/research/rag-eval.md` |
| AI: 긴 침묵 셈 방식 | 합의 필요 | (1) 답변 시작부터 첫 발화까지의 침묵을 셀지(지금은 안 셈, 생각 시간일 수 있음) (2) 보고서 값을 "횟수"로 둘지 "분당"으로 둘지. 지금 분당 값의 분모는 발화 시간이라 침묵이 길수록 오히려 커진다. 진영 제안: 횟수 + 위치로 보고 | 12-06 코드 리뷰, `SpeechReportMetrics` |
| AI: 비언어 대본 촬영(손·안경 만지기, 몸 흔들림) | 합의 필요 | 공개 데이터 없음. 촬영 안내·평가 도구 준비됨 | `docs/research/ai-02-behavior.md` 7절 |

## 3. 기술 확인 (실측·공식 문서)

| 항목 | 상태 | 지금 아는 것 | 다음 할 일 |
| --- | --- | --- | --- |
| AI-01 영상 분석 시간 | 진행 중 | 1차 측정 있음: MediaPipe 얼굴+손 5fps, 71.4초 영상 → 24.4초(약 1/3). LLM 직접 분석은 실시간과 비슷하거나 더 느림 | `docs/research/ai-01-timing.md`. 5분 영상·측정 사양을 채워 다시 측정 |
| 의존성 버전 조합 | 미착수 | 노션 기준 Spring Boot 4.1.x + Spring AI 2.0.x + MyBatis Starter 4.0.x. 실제 기동 미확인 | ENV-01, `docs/research/versions.md` |
| STT 제공사·실시간 연결 | 미착수 | 노션 10: Python vision-api의 STT 어댑터가 실시간 음성을 받는다(PCM 16kHz mono 후보) | 제공사 결정, 지연 측정 |
| LLM 모델·비용 | 미착수 | 초기 OpenAI 기준(노션 08) | 1회 평가의 토큰·시간 측정 |
| 로컬 개발 환경 | 진행 중 | 진영 PC: Java 17(21 필요), Docker 꺼짐, ffmpeg 없음 | `bash scripts/env_check.sh` 각자 실행 |

## 4. 두 사람의 경계 (서버 내부 계약)

**노션 10번 「서버 내부 계약」에 이미 정의돼 있다.** 새로 만들지 않고 이것을 그대로 쓴다. 바꾸려면 `docs/spec/CHANGES.md`.

| 경계 | 형식 (노션 10·08) | 만드는 쪽 → 받는 쪽 |
| --- | --- | --- |
| 분석 작업 요청 | `AnalysisJob = {schema_version, event_id, job_id, round_id, stage, input_revision, attempt, lease_token, payload_ref}`. RabbitMQ direct exchange `interview.jobs` | api → ai-worker, vision |
| 분석 결과 | exchange `interview.results`. 큰 영상·원문은 큐에 넣지 않고 S3/DB 참조 | ai-worker, vision → api |
| 비전 관측 결과 | `ObservationBatch = {batch_sequence, events:[{type, start_ms, end_ms, measurements}], quality:{metric_key, valid_intervals, effective_fps, quality_flags}}`. 배치 상한 100개·10초 | vision → api (내부 API) |
| 프레임 전송 | video WebSocket: JSON header `{type:"frame", stream_id, sequence, capture_ms, width, height, rotation_deg, byte_count}` + JPEG. 긴 변 640px, 목표 10fps, 최대 256KiB | frontend → vision |

- Python은 MySQL에 직접 쓰지 않는다. 결과 게시는 api가 검증 후 트랜잭션으로 한다(노션 08 4·7절).
- 노션 10 「구현 전 계약 확인 목록」을 개발 시작 때 같이 확인한다.

## 5. 인프라·계정

| 항목 | 상태 | 담당 | 메모 |
| --- | --- | --- | --- |
| GitHub Organization·저장소 | 완료 | 진영 | `ssafy16-ai-interview/ai-interview` (비공개) |
| 승규 형 Organization 초대 | 미착수 | 진영 | 웹에서 Owner로 초대 (토큰 권한 부족) |
| S3 버킷 | 미착수 | 진영 | 서울 리전, 퍼블릭 차단, 원본 30일 자동 삭제, CORS. 버킷 이름만 `.env.example`에 |
| ~~AWS 계정·IAM~~ → GCP 계정 | 결정(12-07) | 진영 | SSAFY 제공 서버 없음, AWS 신규 크레딧 대상 아님 → GCP 무료 체험 $300. 90일이 가입일부터 돌아서 서버가 필요해질 때 가입 |
| ~~EC2 3대~~ → GCP VM | 결정(12-07) | 진영 | 평소 VM 1대에 전부, 부하 측정·시연 때만 큰 VISION VM. `docs/research/perf-01-load.md` |
| OpenAI API 키 | 미착수 | | `.env`에만 |
| 소셜 로그인 앱 등록 (Google·네이버·카카오) | 미착수 | 승규 | AUTH-01. 제공사마다 개발자 콘솔에 앱 등록·리다이렉트 주소 설정. 키 이름은 `.env.example`에 추가(값은 `.env`) |
| 도메인·HTTPS | 미착수 | | 카메라 사용에 HTTPS 필요(localhost 제외) |

## 6. 데이터

| 항목 | 상태 | 메모 |
| --- | --- | --- |
| 질문 은행 | 미착수 | AI Hub 「채용면접 인터뷰 데이터」(dataSetSn 71592): 7개 직군 질문·답변 텍스트, 의도 라벨. 영상 없음, 답변 점수 없음. 내국인 신청·승인 필요. 감정 라벨은 쓰지 않음(POL-22) |
| 내용 평가 검증 샘플 | 미착수 | 답변 20~30개를 두 사람이 따로 채점 → LLM 채점과 비교 |
| 비언어 테스트 영상 | 미착수 | 팀원 본인 동의 영상만. 저장소에 넣지 않음. 행동을 섞어 찍고 정답 구간 표시(AI-02) |
| RAG 지식 자료 | 미착수 | 노션 Reference: 실제 외부 자료 수집·임베딩 안 됨. 이용·인용 가능 여부 검토 후 등록 |

## 7. 제출

| 항목 | 기한 | 상태 |
| --- | --- | --- |
| 기획서 (S01) | 12/10 | 미착수 |
| 완성품 (S02) | 12/17 목표 | 미착수 |
| 최종 제출 (S03): 서비스 URL·제출 파일 | 12/24 | 미착수 |
| SSAFY 제출 저장소 요건 (GitLab 등) | | 미확인 |
