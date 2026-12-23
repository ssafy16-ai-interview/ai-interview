# 구현 기준

2026-12-23 보완 — 이 문서의 체크와 환경 값은 12-04 개발 착수 당시 기록이다. 현재 구현·운영·제출 상태는 [초기 구현 기준 기록 이후 진행 상태](../REQUIREMENTS.md), [WBS](../deliverables/wbs.md), [운영 확인](../deploy-gce.md#현재-운영-확인-2026-12-23)을 따른다.

2026-12-04 착수 기준. [설계 원문 목록](README.md)과 [C-02·C-03 변경 기록](CHANGES.md)을 함께 적용한다.

- [프로젝트 메인](https://www.notion.so/41ba8b65befa81f58815d9de02ffcba0), 노션 01~05, 08~12, [09-1 SQL](https://www.notion.so/423a8b65befa8151a9faea55e60465e6), Idea FIX, feature & Workflow의 관련 본문을 확인했다. 09-1의 별도 ZIP은 미확인이다. V1~V5는 09-1 페이지의 각 SQL 코드 블록에서 가져왔다.
- [최신 Figma 82:659](https://www.figma.com/design/u0aZRYbh4WoiqwpN0e5cCE?node-id=82-659)의 S01~S10과 M01~M19를 기준으로 한다. 노션 04·11·12의 14개 화면 번호와 이전 Figma 링크는 기능 추적용으로만 사용한다. C-02의 팀 상태는 제안이다.
- C-03의 이메일·Google·네이버·카카오 인증은 JWT V5의 회전·재사용 탐지를 유지한다. 기존 Google 제약 확장은 AUTH-01의 후속 마이그레이션 작업이다. 서버가 소유권을 확인하고 타인 객체는 404를 반환한다.
- 꼬리질문은 미리보기에 질문 1개만 보내며 FOLLOWUP 생성 성공 시에만 최대 2회 예산을 소비한다. 취소 후에도 소비 횟수를 유지한다. RETRY와 완료 답변 수는 별도 집계한다.
- 영상은 객체 저장소에 두고 코드가 계산한 시간·관측량으로 근거와 비교를 구성한다. 미관측과 관측 0회를 구분한다. 공용 Qdrant에는 검수된 지식만 넣고 실제 검색 근거만 인용한다.

## 화면–API–DB 대응

API 경로는 `/api/v1` 기준이다. 신규 인증 계약은 AUTH-01에서 OpenAPI와 함께 구체화한다.

| 화면 | API | DB |
| --- | --- | --- |
| S01 비로그인 메인·로그인 | 이메일 로그인, 소셜 login/callback, auth/refresh, me | users, 인증 자격 증명·소셜 연결, auth_token_families, auth_refresh_tokens |
| S02 회원가입 | 이메일 가입, 소셜 가입 완료 | users, 인증 자격 증명·소셜 연결, consent_records |
| S03 로그인 후 메인 | sessions, 진행 round status, me/progress | sessions, rounds, feedback_comparisons |
| S04 면접 연습 설정 | questions, sessions 생성, consents, rounds start | questions, sessions, ROOT rounds, session_baselines, consent_records |
| S05 면접 진행 | uploads/chunks, finish, cancel, realtime-ticket, WSS | media_assets, upload_chunks, rounds, realtime_tickets, observation_batches |
| S06 질문별 분석 결과 | round status/events/report/transcript, playback, followup-status, chat/citations | analysis_jobs, reports, feedback_items, evidence, followup_candidates, chat_messages, chat_citations |
| S07 면접 세션 종료 | sessions/{id}/complete, sessions/{id} | sessions, rounds |
| S08 마이페이지 | me, auth/logout, 비밀번호 재설정, 소셜 연결·해제 | users, 자격 증명·소셜 연결, auth_token_families |
| S09 내 면접 연습 리스트 | sessions 기간 조회, DELETE sessions/{id}, deletion-jobs | sessions, rounds, deletion_jobs, deletion_tombstones |
| S10 면접 세션 분석 | sessions/{id}, round report, feedback-comparison | sessions, rounds, reports, feedback_comparisons |

## 구현 순서와 증거

1. ENV-01에서 재현 가능한 빌드, Compose, MySQL Flyway 신규 실행, API health 및 Worker 컨텍스트를 확인한다. 실제 모델 호출과 GitHub CI 결과는 별도로 기록한다.
2. AUTH-01·FE-01·FE-04에서 로그인·회원가입·홈·마이페이지를 연결하고 갱신·로그아웃·소유권·계정 연결 충돌을 시험한다.
3. CORE·MEDIA·PIPE·REPORT·FE-02에서 첫 질문 촬영 → 업로드 → 실제 보고서 → 영상 구간 재생을 검증한다. HISTORY에서 재로그인 후 조회를 검증한다.
4. FLOW·COMPARE·RAG·CHAT·DATA에서 꼬리질문 한도·동시 요청, 관측 품질에 따른 비교, 실제 검색 인용, 삭제 경합을 검증한다. QA·PERF·DEPLOY에서 통합·성능·운영 증거를 남긴다. 120초는 실측 전 목표다.
