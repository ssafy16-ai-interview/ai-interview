# WBS

문서 이력 기준은 main의 c6c5c2b이며 확인일은 2026-12-23이다. 구현 코드와 운영 확인의 기준은 896c62e다. SSAFY Java 자율 도메인 13회차 명세서 5쪽·11쪽의 WBS 제출 항목과 노션 12번의 작업 ID 22개에 대응한다.

## 작성 기준

- 기능·검증 상태는 [REQUIREMENTS](../REQUIREMENTS.md), [HANDOFF](../HANDOFF.md), 실제 코드와 테스트 기록을 함께 확인했다.
- 담당은 [TEAM](../../TEAM.md)을 따른다. FE-01은 승규의 초기 구현과 진영의 12-22 이후 화면 작업을 함께 적었다.
- 관측 기간은 아래 코드 경로의 변경 또는 제목에 해당 작업 ID가 있는 커밋을 c6c5c2b까지 읽어 얻은 첫·마지막 변경일이다. 날짜는 한국 표준시(UTC+09:00)로 환산했다. 한 기간 안에 기획·초기 구현·수정이 포함된다.
- 기능별 진행 상태와 남은 검증은 표의 마지막 칸을 따른다. 산출물 완료 여부는 [제출 목록](README.md)에서 관리한다.
- 선행 관계는 노션 12번·REQUIREMENTS의 설계 관계이며 실제 초기 구현은 병렬로 진행됐다.
- [간트차트](gantt.md)는 같은 관측 기간을 그린다. 12-23~12-24의 제출 마무리는 제안 일정이다.

## 작업 분해

| ID | 작업과 산출물 | 담당 | 선행 | Git 관측 기간 | 근거 커밋(처음 → 마지막) | 현재 구현과 남은 검증 |
| --- | --- | --- | --- | --- | --- | --- |
| ENV-01 | 환경·CI | 둘 다 | 없음 | 2026-12-04 ~ 2026-12-21 | `f60f438` → `c9187a7` | 빌드·CI 구현, 새 PC의 DB 통합 실행은 후속 |
| AUTH-01 | 이메일·소셜 인증 | 승규 | ENV-01 | 2026-12-04 ~ 2026-12-22 | `614199e` → `896c62e` | 이메일·Google·카카오 경로 구현, 네이버 공개 버튼 숨김, 제공사 실계정 재검증 필요 |
| FE-01 | 공통 화면·질문 준비·공지 | 진영·승규 | ENV-01 | 2026-12-04 ~ 2026-12-22 | `f60f438` → `24373a7` | 운영 배포, 실제 장비·다양한 브라우저 확인 후속 |
| FE-04 | 계정·동의·개인정보 | 승규 | AUTH-01, FE-01 | 2026-12-04 ~ 2026-12-22 | `614199e` → `604fbd4` | 조회·수정·동의·철회·삭제 구현, 답변 평가 동의 검사·운영 삭제 종단 검증 후속 |
| CORE-01 | 세션·기본 질문 | 승규 | AUTH-01 | 2026-12-06 ~ 2026-12-22 | `dd9a820` → `645280e` | 생성·본인 상세·촬영 전 취소·녹화 재시작 구현 |
| AI-01 | 전사·처리 시간 검증 | 진영 | ENV-01 | 2026-12-04 ~ 2026-12-22 | `186359f` → `604fbd4` | 조각 STT·선택 Gemini 보정 구현, 운영 5분 전체 경로 측정 후속 |
| AI-02 | 비언어 관측·품질 | 진영 | AI-01 | 2026-12-04 ~ 2026-12-23 | `bdb1f7d` → `c6c5c2b` | nonverbal-v2와 행동 근거 조사(#106), 실제 이벤트 정답·전문가·시선 검증 후속 |
| MEDIA-01 | 영상 업로드·보관·재생 | 승규 | CORE-01 | 2026-12-07 ~ 2026-12-21 | `bc8005e` → `2cd0371` | GCS 업로드·본인 재생 구현, 운영 보관·물리 삭제 확인 후속 |
| MEDIA-02 | 장치·녹화·실시간 전송 | 승규·진영 | FE-04, MEDIA-01, AI-01 | 2026-12-04 ~ 2026-12-22 | `a6ff3ee` → `181f6fa` | 녹화·MP4·무음 안내·이탈 확인·끊김 재전송 구현, 실제 장비 검증 후속 |
| PIPE-01 | 비동기 분석 파이프라인 | 승규·진영 | ENV-01, CORE-01 | 2026-12-06 ~ 2026-12-22 | `969c7d1` → `de771ef` | RabbitMQ·outbox·결과 저장 구현, 장애 종단 시나리오 추가 확인 필요 |
| AI-03 | 언어 평가·근거·꼬리질문 후보 | 진영 | AI-01, PIPE-01 | 2026-12-04 ~ 2026-12-22 | `6af54d7` → `de771ef` | 운영 Claude 평가 구현, 사람 채점 일치·최신 운영 근거 비율 후속 |
| REPORT-01 | 보고서·분석 상태 | 승규 | AI-02, AI-03, MEDIA-01 | 2026-12-07 ~ 2026-12-22 | `bfb929e` → `79717cf` | 보고서·전사·부분 결과 구현, 진행 표시는 폴링, SSE 후속 |
| FE-02 | 보고서·증빙 화면 | 승규 | REPORT-01, FE-01 | 2026-12-07 ~ 2026-12-22 | `bfb929e` → `79717cf` | 언어·비언어·관련 발화·영상 구간 재생 구현 |
| FLOW-01 | 꼬리질문·재답변·마치기 | 승규·진영 | FE-02, AI-03 | 2026-12-04 ~ 2026-12-21 | `2718a3e` → `70065dd` | 서버 횟수·상태 검사 구현, 운영 전체 흐름 재검증 후속 |
| HISTORY-01 | 홈 이어가기·면접 기록 | 승규 | CORE-01, REPORT-01 | 2026-12-04 ~ 2026-12-22 | `f60f438` → `3aa204c` | 목록·상세·제목·메모·필터·홈 이어가기 배포, 운영 이어가기 실제 동작 미검증 |
| COMPARE-01 | 이전 답변 비교 | 진영 | REPORT-01, AI-02 | 2026-12-04 ~ 2026-12-22 | `52fe650` → `96def35` | 비교 저장·표시 구현, 검증 전 기준은 판정 보류 |
| RAG-01 | 가이드 색인·검색 | 진영 | ENV-01 | 2026-12-04 ~ 2026-12-14 | `04e7dc5` → `f7b62cf` | 팀 가이드 6개·Qdrant 색인·검색 구현, 실제 사용자 질문 검증 후속 |
| CHAT-01 | 보고서 기반 AI 코치 | 승규·진영 | RAG-01, FE-04, REPORT-01 | 2026-12-07 ~ 2026-12-21 | `3c01264` → `284b010` | 실제 LLM·근거 인용·저장 구현, 인용 내용의 타당성 검증 후속 |
| DATA-01 | 삭제·철회·자동 만료 | 승규 | AUTH-01, MEDIA-01, RAG-01 | 2026-12-07 ~ 2026-12-15 | `3c01264` → `fd0d541` | 삭제 접수·즉시 접근 차단·정리 작업 구현, 운영 객체 삭제 재검증 후속 |
| QA-01 | 최종 종단 검증 | 둘 다 | FE-02, FLOW-01, HISTORY-01, COMPARE-01, CHAT-01, DATA-01 | 일괄 실행 기록 미확인 | [검증 보고서](verification-report.md) | 개별 테스트·측정 기록 있음, 최종 통합 시나리오의 일괄 실행 기록 미확인 |
| PERF-01 | 응답·동시 부하 측정 | 둘 다 | AI-01, QA-01 | 2026-12-07 ~ 2026-12-21 | `5625d28` → `2609be0` | STT 부하 실측, 운영 전체 부하·조회 응답 시간 측정 후속 |
| DEPLOY-01 | 운영 배포·인수 | 둘 다 | ENV-01, QA-01, PERF-01 | 2026-12-07 ~ 2026-12-22 | `580de12` → `604fbd4` | 운영 배포·health 확인, 최종 인수 시나리오 후속 |

## 관측 기간을 확인한 경로

각 줄은 위 표의 기간을 산출할 때 확인한 경로다. 제목에 해당 작업 ID가 있는 커밋도 포함했다. 같은 커밋이 여러 작업을 함께 구현한 경우 각 작업에 포함된다.

- `ENV-01` — `backend/build.gradle`, `.github/workflows/env01.yml`
- `AUTH-01` — `backend/api/src/main/java/com/interviewcoach/api/auth`, `frontend/src/components/SocialButtons.vue`
- `FE-01` — `frontend/src/router.ts`, `frontend/src/views/InterviewPreparationView.vue`, `frontend/src/views/NoticeBoardView.vue`
- `FE-04` — `backend/api/src/main/java/com/interviewcoach/api/auth/ConsentController.java`, `frontend/src/views/AccountView.vue`, `frontend/src/views/PrivacyView.vue`
- `CORE-01` — `backend/api/src/main/java/com/interviewcoach/api/session/SessionService.java`
- `AI-01` — `vision/experiments/scripts/ai01_timing.py`, `vision/app/stt/gemini_fix.py`
- `AI-02` — `vision/app/detectors/rules.py`, `vision/experiments/scripts/behavior_rules.py`
- `MEDIA-01` — `backend/api/src/main/java/com/interviewcoach/api/media`
- `MEDIA-02` — `frontend/src/views/InterviewRoomView.vue`, `vision/app/main.py`
- `PIPE-01` — `backend/api/src/main/java/com/interviewcoach/api/analysis`, `backend/ai-worker/src/main/java/com/interviewcoach/worker/messaging`
- `AI-03` — `backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback`
- `REPORT-01` — `backend/api/src/main/java/com/interviewcoach/api/report`
- `FE-02` — `frontend/src/components/ServerRoundReport.vue`, `frontend/src/components/NonverbalBars.vue`
- `FLOW-01` — `backend/api/src/main/java/com/interviewcoach/api/session/SessionFlow.java`
- `HISTORY-01` — `frontend/src/views/HomeView.vue`, `frontend/src/components/ServerInterviewHistory.vue`
- `COMPARE-01` — `backend/ai-worker/src/main/java/com/interviewcoach/worker/compare`
- `RAG-01` — `backend/ai-worker/src/main/java/com/interviewcoach/worker/rag`, `backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/QdrantKnowledge.java`
- `CHAT-01` — `backend/api/src/main/java/com/interviewcoach/api/chat`, `backend/ai-worker/src/main/java/com/interviewcoach/worker/chat`
- `DATA-01` — `backend/api/src/main/java/com/interviewcoach/api/session/SessionDeletion.java`, `backend/api/src/main/java/com/interviewcoach/api/media/SessionPurge.java`, `backend/api/src/main/java/com/interviewcoach/api/media/MediaRetention.java`
- `PERF-01` — `docs/research/perf-01-load.md`, `vision/experiments/scripts/perf01_stt_load.py`
- `DEPLOY-01` — `docs/deploy-gce.md`, `infra/compose/compose.gce.yml`

조회 명령의 형식은 다음과 같다.

```bash
git log c6c5c2b --no-merges --format='%h %aI' -- <위에 적힌 경로>
git log c6c5c2b --no-merges --format='%h %aI' --grep='<작업 ID>'
```

## 설계·제출 작업

| 구분 | 담당 | 확인한 이력 또는 산출물 | 상태와 다음 확인 |
| --- | --- | --- | --- |
| 도메인·서비스 설계 | 둘 다 | 노션 01~12, 기획서의 11-24 설계 시작 기록, 저장소 첫 커밋 a228cdd(12-04) | 설계 기록 있음. 11-24는 기획서 일정이며 Git 밖의 기록이다 |
| 요구사항·화면·ERD·API | 둘 다 | [기획서](../PROPOSAL.md), [유스케이스](usecase.md), [ERD](erd.md), [노션 화면 설계](https://app.notion.com/p/423a8b65befa81c59463ebc590b04239), contracts와 컨트롤러 | 현재 화면·API와 설계 변경 내역을 제출본에 반영 |
| S01 기획서 | 둘 다 | PROPOSAL.md·PROPOSAL.pdf | 파일 있음. 12-10 제출 이행 여부는 미확인 |
| S02 완성품 | 둘 다 | 운영 URL·샘플 보고서, 896c62e main CI | 배포 확인. 최종 통합 검증 후속 |
| S03 최종 제출 | 둘 다 | 이 WBS·간트와 [산출물 목록](README.md) | 진행 중. 최종 보고서·발표 자료·DB Schema.sql·데이터셋·ZIP·업로드 확인 필요 |

## 12-23~12-24 마무리 계획

작성자가 제안한 일정이다. 담당·완료 시각은 팀 협의와 실제 검증 결과에 맞춰 갱신한다.

| 날짜 | 작업 | 담당 제안 | 완료 증거 |
| --- | --- | --- | --- |
| 12-23 | WBS·간트 작성, README·진행 문서·산출물 목록의 구현·배포 상태 대조 | 승규 | 이 문서 변경, 링크·날짜·작업 ID 검사 |
| 12-23 | 합성 계정으로 가입→질문→녹화 또는 MP4→보고서·근거 재생→코치→완료→기록 수정·삭제, 홈 이어가기 검증 | 둘 다 | QA-01 실행 기록. 현재 미확인 |
| 12-23~12-24 | 최신 화면과 실제 동작을 담은 최종 보고서·발표 자료 정리 | 둘 다 | 최종 보고서, PPT/PDF. 현재 미확인 |
| 12-24 | 스키마·데이터·소스·설계 자료 취합, ZIP 확인과 lab.ssafy.com 제출 | 둘 다 | 제출 ZIP과 업로드 확인. 현재 미확인 |

완료 기준은 명세서 11쪽의 전체 제출 항목과 S03을 함께 확인한다. [최종 산출물 목록](README.md)
