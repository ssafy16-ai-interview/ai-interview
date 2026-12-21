# 최종 산출물 목록

SSAFY 16기 1학기 최종 관통 프로젝트 「면뽀」의 제출 산출물을 한곳에 모은 목록이다. 산출물 목록은 [기획서](../PROPOSAL.md) 「최종 산출물」을 따랐다.

- **서비스 URL**: https://myunbbo.p-e.kr
- **가입 없이 샘플 보고서 보기**: https://myunbbo.p-e.kr/sample (합성 데이터)
- **소스 코드**: 이 저장소(`frontend/`, `backend/api`, `backend/ai-worker`, `backend/common`, `vision/`, `infra/`)

이 폴더의 문서 다섯 개(ERD, 유스케이스, 클래스 다이어그램, 알고리즘, 검증 보고서)는 2026-12-21 `main` `9f85544` 코드를 읽고 썼다. 그 뒤 코드가 바뀌면 문서도 다시 확인해야 한다.

## 목록

| 산출물 | 파일·링크 | 기준 커밋·날짜 | 상태 |
| --- | --- | --- | --- |
| README | [README.md](../../README.md) | `3385e4a` 12-21 | 완료 |
| 기획서(개요·요구사항 명세·화면·시스템 설계·알고리즘 기획) | [PROPOSAL.md](../PROPOSAL.md), [PDF](../PROPOSAL.pdf) | md `4f736e0` 12-10, PDF `05d2f7b` 12-08 | 완료. 표 수는 당시 기준(아래 「알려진 차이」) |
| 요구사항 명세 | [PROPOSAL.md](../PROPOSAL.md) 2장(기능 F01~F15·비기능), 작업별 상태는 [REQUIREMENTS.md](../REQUIREMENTS.md) | REQUIREMENTS `3385e4a` 12-21 | 완료. 작업 상태는 계속 갱신 |
| 유스케이스 | [usecase.md](usecase.md) | `9f85544` 12-21 | 완료. UC 28개 중 미구현 4개 표시 |
| 클래스 다이어그램 | [class-diagram.md](class-diagram.md) | `9f85544` 12-21 | 완료. 핵심 흐름 6개 |
| ERD | [erd.md](erd.md) | `9f85544` 12-21(마이그레이션 마지막 변경 `4f58737` 12-14) | 완료. 40개 표·400컬럼·외래 키 70개 |
| DDL | [Flyway 마이그레이션 V1~V10](../../backend/api/src/main/resources/db/migration/), 순서표는 [erd.md](erd.md) 「DDL」 | `4f58737` 12-14 | 완료 |
| 알고리즘 적용 기획서 | [algorithms.md](algorithms.md) (기획 단계 요약은 PROPOSAL 5장) | `9f85544` 12-21 | 완료. [임시] 값 표시 |
| 언어 평가·RAG 검증 보고서 | [verification-report.md](verification-report.md) | `9f85544` 12-21 | 완료. 측정하지 않은 항목 표 포함 |
| 측정 원본 기록 | [docs/research/](../research/) | 항목별 날짜 | 계속 갱신 |
| 서비스 간 규격(API·이벤트·실시간) | [contracts/](../../contracts/) | `9944814` 12-11 | 현행 |
| 평가 기준 | [evaluation-criteria.md](../spec/evaluation-criteria.md) | `5af9d58` 12-14 | 초안. 사람 채점 검증 전 |
| 배포 절차 | [deploy-gce.md](../deploy-gce.md) | `2e358c1` 12-15 | 현행 |
| 실행 화면 | 서비스 URL과 `/sample` | - | 저장소에 화면 캡처 파일은 없다 |

## 노션 설계 문서와의 관계

설계 단계 문서(01 서비스 기획서 ~ 12 기능별 작업)의 원본은 노션에 있고, 저장소에는 링크만 둔다. 목록과 링크는 [docs/spec/README.md](../spec/README.md)에 있다.

| 노션 문서 | 이 폴더에서 대응하는 문서 | 어느 쪽이 지금 코드와 맞나 |
| --- | --- | --- |
| 03 유스케이스·사용자 시나리오 | [usecase.md](usecase.md) | 저장소. 노션 UC-07은 Spring Session 로그인 기준이고, 지금은 JWT다 |
| 09 데이터베이스 설계서·ERD (V1~V5 SQL) | [erd.md](erd.md) | 저장소. 노션은 V5까지다. V6(이메일 로그인), V7·V10(지표 정의), V8(면접 가이드), V9(소셜 로그인)가 없다 |
| 10 API·실시간 이벤트 명세서 | [contracts/](../../contracts/), [usecase.md](usecase.md)의 API 표 | 저장소의 규격 파일과 컨트롤러 |

노션 문서는 이 작업에서 열거나 고치지 않았다. 위 노션 쪽 설명은 [docs/spec/README.md](../spec/README.md) 「노션과 맞지 않는 것으로 알려진 곳」(2026-12-04 읽기 기준)과 그 문서의 링크 표 제목에 근거한다. 설계 변경 내역은 [CHANGES.md](../spec/CHANGES.md)에 있다.

## 알려진 차이

| 위치 | 적힌 값 | 지금 코드 | 이유 |
| --- | --- | --- | --- |
| [PROPOSAL.md](../PROPOSAL.md) 「DB 설계」, 기술 스택 표 | 39개 테이블 | 40개 | 기획서 마지막 수정(12-10) 뒤 V9(12-11)가 `auth_social_identities`를 더했다 |
| docs/spec/README.md가 인용한 노션 산출물 페이지 | V1~V4 38테이블·390컬럼 | V10 40테이블·400컬럼 | 노션이 V4 기준이다. 같은 방법으로 세면 V4 38·390, V5 38·393이 나와 기존 기록과 맞는다([erd.md](erd.md) 「센 방법」) |
| PROPOSAL 기능 요구사항 F15 「자막 수정」 | 심화 기능 | 미구현 | DB 컬럼만 있다([usecase.md](usecase.md) UC-26) |
