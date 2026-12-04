#!/usr/bin/env bash
# 세션을 열 때 도는 스크립트: 최신 main 과의 차이, 최근 커밋, 읽을 문서를 보여 준다.
# 아무것도 바꾸지 않는다 (fetch 만 한다). 사용: bash scripts/session_start.sh
cd "$(dirname "$0")/.." || exit 0
git rev-parse --is-inside-work-tree >/dev/null 2>&1 || exit 0

echo "== 작업 시작 점검 (AGENTS.md 0절)"
# POSIX 표기: 윈도우 Git Bash 에는 Asia/Seoul 시간대 파일이 없어 UTC 로 떨어진다
echo "  지금 시각 (KST): $(TZ=KST-9 date '+%m-%d %H:%M')  ← WORKLOG 에는 이 작업 시작 시각을 쓴다"

branch=$(git branch --show-current 2>/dev/null)
dirty=$(git status --porcelain | wc -l | tr -d ' ')

if git remote get-url origin >/dev/null 2>&1; then
  git fetch -q origin main 2>/dev/null || echo "  [!!] git fetch 실패 (네트워크 확인). 아래는 마지막으로 받은 상태 기준"
  if git rev-parse --verify -q origin/main >/dev/null 2>&1; then
    behind=$(git rev-list --count HEAD..origin/main)
    ahead=$(git rev-list --count origin/main..HEAD)
    echo "  브랜치: $branch  (origin/main 보다 ${behind} 커밋 뒤, ${ahead} 커밋 앞)"
    [ "$behind" != "0" ] && echo "  [!!] 최신이 아님 → git pull --ff-only (내 커밋이 있으면 git pull --rebase)"
    echo "  최근 커밋 (origin/main):"
    git log --oneline -8 origin/main 2>/dev/null | sed 's/^/    /'
  fi
else
  echo "  브랜치: $branch  (원격 저장소 origin 없음: 팀 저장소를 연결하면 최신 비교가 켜진다)"
  git log --oneline -8 2>/dev/null | sed 's/^/    /'
fi
[ "$dirty" != "0" ] && echo "  [..] 커밋 안 된 변경 ${dirty}개 (받기 전에 먼저 확인)"

if [ -f docs/WORKLOG.md ]; then
  echo "  작업 기록 마지막 5줄 (docs/WORKLOG.md):"
  grep -E '^\| [0-9]' docs/WORKLOG.md | tail -5 | cut -c1-200 | sed 's/^/    /'
fi
echo "  먼저 읽을 문서: docs/WORKLOG.md → docs/HANDOFF.md → docs/REQUIREMENTS.md → docs/DECISIONS.md → docs/STRUCTURE.md"
echo "  끝나면 코드와 같은 커밋 안에서 문서를 고치고 docs/WORKLOG.md 에 한 줄 더한다 (AGENTS.md 0절)"
exit 0
