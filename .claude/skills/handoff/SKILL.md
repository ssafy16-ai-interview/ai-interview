---
name: handoff
description: 인수인계 문서(docs/HANDOFF.md) 갱신. 대화가 길어졌을 때, 하루를 마칠 때, 상대 팀원에게 넘길 때 사용.
---

# handoff — 인수인계 문서 갱신

## 절차

1. `git log --oneline -20`, `git status`, `docs/REQUIREMENTS.md`, `docs/DECISIONS.md`, `docs/spec/CHANGES.md`를 읽는다.
2. `bash scripts/check.sh`를 돌려 현재 통과와 실패를 확인한다. 실행된 테스트가 0건이면 "미검증"으로 쓴다.
3. `docs/HANDOFF.md`를 **현재 코드와 커밋 기준으로** 갱신한다.
   - 현재 상태: 완료 / 진행 중 / 미착수를 작업 ID로 (완료는 증거 커밋 해시와 함께)
   - 실행 방법: 실제로 동작하는 명령 그대로 (로컬 Compose, 백엔드, 프론트)
   - 구조: 요청이 어디로 들어와 어디서 끝나는지와 핵심 파일 3~5개
   - 측정값: AI-01·PERF-01 등 실측한 수치와 조건. 재지 않은 것은 "미측정"
   - 알려진 약점과 위험: 구체적으로
   - 다음 할 일: 우선순위 순 3개 이내, 누가 맡는지
4. 안 된 것은 안 됐다고 쓴다. 문서에만 있고 코드에 없는 기능이 없어야 한다.
5. `docs: handoff 갱신`으로 커밋하고 `docs/WORKLOG.md`에 한 줄 더한다.
6. 새 세션에서 쓸 첫 문장을 출력한다.
   `AGENTS.md, docs/HANDOFF.md, docs/REQUIREMENTS.md를 읽고 현재 상태를 3줄로 요약해 확인받은 뒤, 다음 미완료 작업부터 이어서 해.`
