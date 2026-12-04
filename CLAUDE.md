@AGENTS.md

# Claude Code 전용 메모

- 규칙 본문은 위에서 불러온 `AGENTS.md`다. 규칙을 고칠 때는 이 파일이 아니라 `AGENTS.md`를 고친다(팀원은 Codex·ChatGPT로 같은 파일을 읽는다).
- 세션이 열리면 `scripts/session_start.sh`가 자동으로 돈다(`.claude/settings.json`).
- 인수인계는 `.claude/skills/handoff`, 읽기 전용 점검은 `.claude/skills/review` 절차를 따른다. 다른 도구를 쓰는 팀원도 같은 파일을 절차서로 읽을 수 있다.
