# HANDOFF

다른 팀원이나 새 세션이 이 파일만 읽고 이어서 작업할 수 있게 쓴다. 실제 코드, 커밋과 일치해야 한다. 갱신 절차는 `.claude/skills/handoff/SKILL.md`.

## 현재 상태 (2026-12-04 기준)

- 완료: 작업 규칙(`AGENTS.md`), 팀 안내(`TEAM.md`), 진행 문서(`docs/`), 점검 도구(`scripts/`), Claude Code 설정(`.claude/`)
- 설계: 노션 01~12(v2.0)에 있다. DB는 V1~V5 SQL과 MySQL 8.4.7 실행 검증까지 끝났다(노션 09-1). SQL 파일은 아직 이 저장소에 없다
- 코드: AI-01 측정 도구만 있다(`vision/experiments/`, main). 서비스 기능 코드는 **없음.** 최상위 폴더(`frontend/`, `backend/`, `vision/`, `contracts/`, `infra/`, `tests/`)에는 역할·담당을 적은 README만 있다. 실제 프로젝트 생성은 ENV-01

## 실행 방법

아직 실행할 앱이 없다. 점검 도구만 동작한다.

```bash
bash scripts/env_check.sh
bash scripts/check.sh
```

## 알려진 약점과 위험

- 일정: 12/24 마감까지 작업 22개가 모두 미착수다. 첫 데모 범위부터 끝낸다
- Spring Boot 4.1.x + Spring AI 2.0.x 조합은 실제 의존성 해석·기동을 아직 확인하지 않았다(ENV-01)
- 5분 영상 → 120초 보고서: 비전만 공개 웹캠 영상 5분으로 재면 진영 노트북 CPU에서 153~159초다(실시간 대비 0.51~0.53배, 2차 측정). **녹화 후 일괄 처리로는 예산 초과**이고, 녹화 중 실시간 처리가 필수다. STT·LLM 시간은 아직 재지 않았다
- 인증을 이메일 + 소셜 3종으로 넓혔다(C-03). AUTH-01이 첫 데모 경로의 선행이라 늦어지면 전체가 밀린다. 밀리면 소셜 제공사부터 뒤로 미룬다

## 다음 할 일

1. `docs/PREDEV.md`의 「합의 필요」 항목을 화·목 회의에서 정한다: 평가 기준 초안, 공개 여부, 첫 데모 범위
2. 승규: `docs/STRUCTURE.md`에 파일 구조 작성. 진영: S3 버킷, 승규 형 Organization 초대
3. ENV-01: Gradle 멀티모듈(api, ai-worker) + Vue 프로젝트 생성, 버전 고정, Docker Compose로 MySQL·RabbitMQ·Qdrant 로컬 기동, 노션 09-1의 V1~V5 SQL을 Flyway 경로로 옮기기
4. AI-01: 측정 기록은 `docs/research/ai-01-timing.md`(1차 노션 test, 2차 VCD 공개 영상 5분). 남은 것: 640px JPEG 실시간 수신 경로 측정, 손 추론 비용 줄이기 실험, STT·LLM 단계 시간

## 물어볼 것

- (없음)
