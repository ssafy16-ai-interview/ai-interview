# 설계 문서 (노션)

원본은 노션 「SSAFY 최종 관통 프로젝트」(이승규 워크스페이스, 진영은 게스트) 아래 문서들이다. 이 저장소에는 원문을 복사하지 않고 링크만 둔다. 설계를 바꿀 때는 원본보다 먼저 `CHANGES.md`에 적는다.

메인: https://app.notion.com/p/SSAFY-41ba8b65befa81f58815d9de02ffcba0

| 번호 | 문서 | 주로 읽는 작업 | 링크 |
| --- | --- | --- | --- |
| 01 | 서비스 기획서 | 전체 | https://app.notion.com/p/421a8b65befa8181ab52d37b0fc4bf64 |
| 02 | 요구사항 정의서 (FR·NFR) | 전체 | https://app.notion.com/p/421a8b65befa81b6a75adbcee8497c6d |
| 03 | 유스케이스·사용자 시나리오 | CORE, FLOW, COMPARE, CHAT | https://app.notion.com/p/421a8b65befa8188ae70f19a1e13b652 |
| 04 | 화면 설계서·와이어프레임 (S01~S14) | FE-01, FE-02, MEDIA-02 | https://app.notion.com/p/423a8b65befa81c59463ebc590b04239 |
| 05 | 서비스 정책서 (POL-01~58) | 전체 | https://app.notion.com/p/421a8b65befa81ef95e1dc655452d596 |
| 08 | 시스템 아키텍처 설계서 | ENV, PIPE, RAG, DEPLOY | https://app.notion.com/p/421a8b65befa811b8feefc882b886f99 |
| 09 | 데이터베이스 설계서·ERD (V1~V5 SQL) | AUTH, CORE, 모든 BE | https://app.notion.com/p/421a8b65befa81949e51e86cbbb90518 |
| 10 | API·실시간 이벤트 명세서 | 모든 BE·FE 연동 | https://app.notion.com/p/421a8b65befa819cbb9fd42a1d503ced |
| 11 | 개발 착수 점검·화면–API–DB 추적표 | 전체 | https://app.notion.com/p/428a8b65befa81478bfef4429b78f201 |
| 12 | 기능별 개발 작업·완료 기준 (22개) | 전체 (`docs/REQUIREMENTS.md`의 원본) | https://app.notion.com/p/428a8b65befa81c19608d4ae027ed121 |

06·07은 노션 문서 목록에 없다.

## 노션과 맞지 않는 것으로 알려진 곳 (2026-12-04 읽기 기준)

- 03 UC-07과 Reference 페이지는 Spring Session 로그인으로 적혀 있다. V5부터는 JWT가 기준이다(11번 문서).
- 산출물 페이지는 "V1~V4 38테이블·390컬럼"을 최신이라고 하지만, 최신은 V5 기준 393컬럼이다.

## 읽는 순서 (처음이면)

01 → 12(작업 목록) → 11(화면–API–DB 연결) → 맡은 작업에 해당하는 문서.
