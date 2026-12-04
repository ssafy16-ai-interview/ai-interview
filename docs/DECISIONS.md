# DECISIONS

설계 결정의 기준은 노션 설계 문서 v2.0이다. 이 파일에는 **설계에 없는 결정**과 **오류 기록**만 쌓는다. 뒤집힌 결정은 지우지 말고 취소선을 긋고 새 줄을 더한다. 설계 자체가 바뀌는 것은 `docs/spec/CHANGES.md`에 적는다.

| 날짜 | 결정 | 근거 | 안 고른 대안 | 검증 |
| --- | --- | --- | --- | --- |
| 2026-12-04 | 작업 규칙(시작·마무리 순서), 진행 문서 5종, 점검 스크립트, handoff/review 절차를 개발 착수 전에 먼저 둔다 | 두 사람이 각자 AI 도구로 일하면 진행 상태와 결정이 흩어지기 쉽다 | 규칙 없이 시작 | `bash scripts/check.sh` |
| 2026-12-04 | 규칙 본문은 `AGENTS.md`에 두고 `CLAUDE.md`는 `@AGENTS.md`로 불러오기만 한다 | 진영은 Claude Code, 승규는 ChatGPT 계열을 쓴다. Codex는 `AGENTS.md`를 자동으로 읽는다 | 두 파일에 같은 내용 복사(어긋날 위험) | |
| 2026-12-04 | 노션 설계 원문은 저장소에 복사하지 않고 링크만 둔다(`docs/spec/README.md`) | 노션이 계속 고쳐지는 중이라 두 벌을 맞추기 어렵다 | 마크다운으로 내보내 저장소에 두기 | |
| 2026-12-04 | 팀 저장소는 GitHub Organization `ssafy16-ai-interview` 아래 `ai-interview`에 두고, 커밋 기록을 새로 시작한다. 커밋 작성자 이메일은 GitHub noreply 주소를 쓴다 | 공개 저장소로 둘 예정이라 개인 이메일이 커밋 기록에 남지 않아야 한다. 두 사람이 같은 권한(Owner)을 가진다 | 개인 계정 저장소를 Organization으로 옮기기(기존 커밋의 개인 이메일이 남음) | |
| 2026-12-04 | 저장소는 하나(모노레포)로 두고, 작업별 브랜치 + PR, 폴더별 담당, 「같이 쓰는 곳」은 상대 확인 후 병합 | 두 사람이 서로 덮어쓰지 않으면서 규칙·문서는 한 벌로 유지한다 | frontend·backend·vision 저장소 분리(규칙·문서가 여러 벌이 되고 API 변경 PR이 쪼개짐), main 직접 push | `bash scripts/check.sh` (main 위 커밋·같이 쓰는 곳 변경 표시) |
| 2026-12-04 | 역할 확정: 진영은 AI(`vision/`, `backend/ai-worker/`), 승규는 프론트·API·DB(`frontend/`, `backend/api/`). 각자 개발 진행 | 노션 feature & Workflow 메모의 "AI + 서버 2개" 분담을 v2.0 실행 단위에 맞춤 | FE·미디어 / BE·AI로 나누기(노션 12 제안) | |
| 2026-12-04 | 기능 코드 폴더(`backend/`, `frontend/`)는 뼈대 단계에서 만들지 않고 ENV-01에서 만든다 | 버전 조합을 확인하기 전에 빈 프로젝트를 만들면 다시 만들게 된다 | 지금 Spring Initializr·create-vue로 생성 | |
