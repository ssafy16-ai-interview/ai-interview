# 최종 산출물 목록

SSAFY 16기 Java 자율 도메인 13회차 명세서 1.6(10~11쪽)의 제출 항목과 현재 면뽀 구현을 대조한 목록이다. 확인일은 2026-12-23이며 이번 제출본의 구현 기준은 64cb026이다. 개별 테스트·측정·배포 기록은 원래 확인 시점을 따른다.

- [운영 서비스](https://myunbbo.p-e.kr/)와 [합성 샘플 보고서](https://myunbbo.p-e.kr/sample)
- [WBS](wbs.md)와 [간트차트](gantt.md)
- [PDF 6종·DB 3종·최종 보고서 제출물](../제출물/README.md)
- [구현·진행 상태](../REQUIREMENTS.md)와 [운영 확인 기록](../deploy-gce.md#현재-운영-확인-2026-12-23)

## 공식 제출 항목

| 분류 | 산출물 | 현재 위치와 증거 | 상태 |
| --- | --- | --- | --- |
| 설계 | 요구사항 정의서 | [제출 PDF](../제출물/발표증빙자료/01_요구사항정의서.pdf), [기획서](../PROPOSAL.md) | 4쪽 PDF 작성. 공식 F1301~F1310 대응 포함 |
| 설계 | Use-Case Diagram | [제출 PDF](../제출물/발표증빙자료/02_유즈케이스다이어그램.pdf), [usecase.md](usecase.md) | 5쪽 PDF 작성. 다이어그램과 명세 |
| 설계 | ER Diagram | [제출 PDF](../제출물/발표증빙자료/03_ERD.pdf), [erd.md](erd.md), Flyway V1~V10 | 12쪽 PDF, 40테이블·400컬럼·외래 키 70개 |
| 설계 | WBS | [제출 PDF](../제출물/발표증빙자료/04_WBS.pdf), [wbs.md](wbs.md) | 4쪽 PDF, 작업 22개·담당·선행·근거 기간 |
| 설계 | Gantt Chart | [제출 PDF](../제출물/발표증빙자료/05_간트차트.pdf), [gantt.md](gantt.md) | 2쪽 PDF, 변경 관측 기간과 제안 일정 |
| 설계 | 화면 설계서 | [제출 PDF](../제출물/발표증빙자료/06_화면설계서.pdf), [설계 변경](../spec/CHANGES.md) | 사용자 지정 Figma 14개 보관 화면 기준 25쪽. 모달·예외·현재 구현 대응 포함 |
| 구현 | Spring Boot 소스 | backend/api·backend/ai-worker·backend/common | 구현. 896c62e main CI backend 통과 |
| 구현 | Vue 소스 | frontend | 구현. 12-23 타입 검사·170개 테스트·빌드 통과 |
| 구현 | DB Schema.sql | [Schema.sql](../제출물/DB스키마/Schema.sql), [SeedData.sql](../제출물/DB스키마/SeedData.sql), [DB_README.md](../제출물/DB스키마/DB_README.md) | 새 MySQL 8.4.7에서 복원·구조·44행 기준 데이터·무결성·Flyway 10 검증 |
| 구현 | 활용 데이터셋 | [가이드 6개](../../backend/ai-worker/src/main/resources/knowledge/seed/), [게시 V8](../../backend/api/src/main/resources/db/migration/V8__report_chat_seed_knowledge.sql), [합성 샘플](../../frontend/src/features/sample/sampleReport.ts), 연구 기록 | 자료 있음. 제출용 목록·출처·허용 범위·재현 방법 취합 후속 |
| 결과 | 최종 보고서 | [최상단 README](../../README.md), [제출용 사본](../제출물/최종보고서/README.md) | 목적·구현·실측·한계·역할과 외부 API 키 적용 정리 |
| 결과 | 발표 자료(PPT/PDF) | [발표 PPTX](../제출물/발표자료/면뽀%20—%20AI%20면접%20연습%20코치.pptx) | 사용자 제공 원본 16슬라이드 등록. ZIP·XML 검사 통과, PowerPoint 표시·애니메이션 미검증 |
| 결과 | 외부 API·생성형 AI 활용 정리 | [README 5~7장](../../README.md#5-사용-외부-api), [공식 문서·코드 대조](../research/external-api-setup.md) | 외부 API별 용도·입력·키 발급·환경 매핑·실행·검증 범위 포함 |
| 제출 | 지정 이름의 ZIP·lab.ssafy.com 업로드 | Final_[주제명]_지역_반_성명1_성명2.zip | ZIP 작성·업로드 이행은 미확인 |

활용 데이터셋에는 팀 자체 작성 자료와 합성 자료, 사용 근거와 재현 방법을 정리한다. 공개 연구 데이터는 각 출처의 이용 범위와 배포 허용 여부를 확인한다. 팀원 영상·음성과 운영 계정 데이터의 취급은 AGENTS.md의 개인정보·동의 규칙을 따른다.

## 보조 산출물과 실행 근거

| 자료 | 위치 | 범위 |
| --- | --- | --- |
| README | [프로젝트 소개·실행](../../README.md) | 현재 기능·운영·제약·로컬 실행 |
| 기획서 Markdown | [PROPOSAL.md](../PROPOSAL.md) | 12-23 현재 구현과 목표를 대조해 갱신 |
| 초기 기획서 PDF | [PROPOSAL.pdf](../PROPOSAL.pdf) | 12-08 보관본. 현재 구현 확인은 Markdown·제출 목록을 따른다 |
| 클래스 다이어그램 | [class-diagram.md](class-diagram.md) | 12-21 코드 기준 핵심 흐름 6개. 이후 사전정보·전사 보정은 알고리즘 문서 보완 |
| 알고리즘 적용 | [algorithms.md](algorithms.md) | nonverbal-v2·선택 Gemini 전사 보정 포함, 임시 기준 표시 |
| 검증 보고서 | [verification-report.md](verification-report.md) | 기존 측정 조건 유지, 12-22 전사 측정·12-23 실행/운영 확인 보완 |
| 연구 원본 | [research/](../research/), [비언어 행동 근거](../research/ai-02-evidence.md) | 측정별 날짜·환경·한계, 12-23 문헌 조사(#106). 전문가 검증 후속 |
| 서비스 간 규격 | [contracts/](../../contracts/) | 내부 API·작업·결과·실시간. 사용자 API는 컨트롤러와 유스케이스 표 확인 |
| 운영 절차 | [deploy-gce.md](../deploy-gce.md) | 운영 확인 시점·Compose 파일·기능 플래그 |
| CI | [896c62e 실행 결과](https://github.com/ssafy16-ai-interview/ai-interview/actions/runs/51007490839) | backend·frontend·vision 모두 통과 |

## 공식 필수 기능과 면뽀 대응

도메인 데이터는 면접 기록으로 대응했다. 아래는 구현 존재 확인이며 최신 운영의 전체 종단 시나리오는 QA-01로 후속 검증한다.

| 공식 ID | 대응 화면·API | 확인한 상태 |
| --- | --- | --- |
| F1301 작성 | 면접 설정, POST /api/v1/sessions | 본인 세션·기본 질문 생성 구현 |
| F1302 조회 | 기록 목록·상세, GET /api/v1/sessions·/sessions/{id} | 구현. 명세의 작성자 정보 표시 세부 조건은 보완 필요 |
| F1303 수정 | 기록 상세 제목·메모, PATCH /api/v1/sessions/{id}/notes | 기존 값 편집·저장·조회 반영 구현 |
| F1304 삭제 | 기록 삭제 확인창, DELETE /api/v1/sessions/{id} | 삭제 접수 후 접근 차단·정리 구현 |
| F1305 회원 작성 | 회원가입, POST /api/v1/auth/signup | 이메일 가입 구현 |
| F1306 회원 조회 | 마이페이지, GET /api/v1/me | 본인 정보 조회 구현 |
| F1307 회원 수정 | 계정 수정, PATCH /api/v1/me | 이름·비밀번호 수정 구현 |
| F1308 회원 삭제 | 탈퇴 확인, DELETE /api/v1/me | 접근 차단·삭제 작업 구현 |
| F1309 로그인·로그아웃 | POST /api/v1/auth/login·/auth/logout | 이메일 인증·JWT/refresh·로그아웃 구현 |
| F1310 AI 요청·응답 | 보고서 코치 입력·전송·대기·오류·응답 | 실제 AI Worker/RAG 경로 구현·운영 활성 |

추가 기능은 영상 업로드·기록 필터, 심화는 저장된 답변의 AI 평가·보고서 기반 코치로 대응한다. 공지사항은 frontend/src/notices.ts에서 관리하는 정적 공지 목록이다.

## 노션 설계와 현재 구현

노션 01~12는 설계 원본이고, 현재 구현의 변경 근거는 [CHANGES](../spec/CHANGES.md)와 코드·이 문서에 있다. 12-23 노션의 프로젝트 메인·화면 설계·작업 목록·산출물 페이지를 읽었다. 반환된 원본 편집 시점은 11-30~12-04이며 계정·배포·일정 상태에 과거 내용이 있다. 화면 설계는 노션 04와 이후 변경 기록을 함께 본다.

## 남은 제출 확인

- QA-01 전체 시나리오의 실행 증거와 운영 홈 이어가기 실제 동작
- 최종 화면 자료, 최종 보고서·발표 자료
- DB Schema.sql, 데이터셋 목록·출처·이용 범위·재현 방법
- 지정 ZIP 내용과 lab.ssafy.com 업로드 이행
- NF1303 조회 응답 시간, NF1304 정확도와 검증 한계
