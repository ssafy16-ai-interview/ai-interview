#!/usr/bin/env bash
# 커밋·PR 전 점검: 테스트, 키 하드코딩, git 상태, 최신 main 반영, 문서 갱신.
# 사용: bash scripts/check.sh      ([!!]가 하나라도 있으면 종료 코드 1)
# 파일을 바꾸지 않는다 (테스트 실행과 git fetch 만 한다).
set -u
cd "$(dirname "$0")/.." || exit 1
fails=0
ok()   { printf '  [OK] %s\n' "$1"; }
ng()   { printf '  [!!] %s\n' "$1"; fails=$((fails + 1)); }
note() { printf '  [..] %s\n' "$1"; }
LOG=${TMPDIR:-/tmp}
ran_tests=0

echo "== 1. 백엔드 테스트 (검증 0건은 통과가 아니다)"
if [ -f backend/gradlew ]; then
  (cd backend && ./gradlew test -q) >"$LOG/aii-gradle.log" 2>&1; rc=$?
  if [ $rc -eq 0 ]; then
    if ls backend/*/build/test-results/test/*.xml >/dev/null 2>&1; then
      ok "gradle test 통과 (결과: backend/*/build/test-results)"; ran_tests=1
    else
      ng "gradle test 는 성공했지만 실행된 테스트 결과가 없음 (미검증)"
    fi
  else
    ng "gradle test 실패 (전체 로그 $LOG/aii-gradle.log)"
    grep -E "FAILED|error:" "$LOG/aii-gradle.log" | head -8
  fi
else
  note "backend/gradlew 없음 (ENV-01 전). 백엔드 미검증"
fi

echo "== 2. 프론트 타입 검사·테스트"
if [ -f frontend/package.json ]; then
  if [ -d frontend/node_modules ]; then
    # 스크립트 이름은 frontend/package.json·CI(.github/workflows/env01.yml)와 같게 둔다.
    if grep -q '"typecheck"' frontend/package.json; then
      (cd frontend && npm run -s typecheck) >"$LOG/aii-tsc.log" 2>&1 && ok "typecheck 통과" || { ng "typecheck 실패 ($LOG/aii-tsc.log)"; tail -8 "$LOG/aii-tsc.log"; }
    else ng "package.json 에 typecheck 스크립트 없음 (미검증)"; fi
    if grep -q '"test"' frontend/package.json; then
      (cd frontend && npm test) >"$LOG/aii-fe-test.log" 2>&1 && { ok "npm test 통과 ($(grep -E '^(# |ℹ )pass' "$LOG/aii-fe-test.log"))"; ran_tests=1; } || { ng "npm test 실패 ($LOG/aii-fe-test.log)"; tail -8 "$LOG/aii-fe-test.log"; }
    else ng "package.json 에 test 스크립트 없음 (미검증)"; fi
  else
    ng "frontend/node_modules 없음 → cd frontend && npm ci"
  fi
else
  note "frontend/package.json 없음 (ENV-01 전). 프론트 미검증"
fi

echo "== 2-1. vision 단위 테스트"
vpy=""
for c in vision/.venv/Scripts/python.exe vision/.venv/bin/python; do [ -x "$c" ] && { vpy="$c"; break; }; done
if [ -z "$vpy" ]; then
  note "vision/.venv 없음. vision 미검증 (vision/experiments/README.md 참고)"
else
  for d in vision/tests vision/experiments/tests; do
    [ -d "$d" ] || continue
    if "$vpy" -m unittest discover -s "$d" >"$LOG/aii-vision.log" 2>&1; then
      ok "$d 통과 ($(grep -oE 'Ran [0-9]+ tests?' "$LOG/aii-vision.log"))"; ran_tests=1
    else
      ng "$d 실패 ($LOG/aii-vision.log)"; tail -8 "$LOG/aii-vision.log"
    fi
  done
fi
[ $ran_tests -eq 0 ] && note "이번 점검에서 실행된 테스트 0건 → 기능 작업이라면 '미검증'으로 보고한다"

echo "== 3. 키·토큰 하드코딩"
hits=$(grep -rInE "(sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}|GOCSPX-[A-Za-z0-9_-]{10,}|api[_-]?key[[:space:]]*[:=][[:space:]]*['\"][A-Za-z0-9_-]{12,}|(secret|password)[[:space:]]*[:=][[:space:]]*['\"][^'\"]{8,})" \
  --exclude-dir=.git --exclude-dir=node_modules --exclude-dir=build --exclude-dir=dist --exclude-dir=.gradle --exclude-dir=.venv \
  --exclude=check.sh --exclude=.env . 2>/dev/null | head -5)
if [ -z "$hits" ]; then ok "의심 문자열 없음"; else ng "확인 필요:"; echo "$hits"; fi
if git ls-files --error-unmatch .env >/dev/null 2>&1; then ng ".env 가 git 에 올라가 있음"; fi
big=$(git ls-files 2>/dev/null | grep -iE '\.(mp4|webm|mov|mkv|wav|m4a)$' | head -3)
[ -z "$big" ] && ok "영상·음성 파일이 git 에 없음" || ng "영상·음성 파일이 git 에 있음 (AGENTS.md 2절): $big"

echo "== 4. git"
branch=$(git branch --show-current 2>/dev/null)
if [ "$branch" = "main" ]; then
  note "main 브랜치에 있음. 작업은 브랜치를 만들어서 한다 (git switch -c feat/작업ID-설명)"
else
  ok "브랜치: $branch"
fi
ch=$(git status --porcelain | wc -l | tr -d ' ')
if [ "$ch" = "0" ]; then ok "커밋 안 된 변경 없음"; else note "커밋 안 된 변경 ${ch}개"; git status --short | head -10; fi
marks=$(git grep -n -E '^(<<<<<<< |>>>>>>> )' -- . ':!scripts/check.sh' 2>/dev/null | head -5)
[ -z "$marks" ] && ok "충돌 표시 없음" || { ng "충돌 표시가 남아 있음:"; echo "$marks" | cut -c1-120; }
gd=$(git rev-parse --git-dir 2>/dev/null)
if [ -d "$gd/rebase-merge" ] || [ -d "$gd/rebase-apply" ] || [ -f "$gd/MERGE_HEAD" ]; then ng "리베이스·병합이 끝나지 않았음"; else ok "진행 중인 리베이스·병합 없음"; fi

echo "== 5. 최신 main 반영과 문서 갱신 (AGENTS.md 0절)"
if git remote get-url origin >/dev/null 2>&1; then
  git fetch -q origin main 2>/dev/null || note "git fetch 실패. 마지막으로 받은 origin/main 기준으로 본다"
  base=origin/main
else
  note "원격 origin 없음. 커밋 안 된 변경만 본다"
  base=""
fi
if [ -n "$base" ] && git rev-parse --verify -q "$base" >/dev/null 2>&1; then
  behind=$(git rev-list --count HEAD.."$base")
  [ "$behind" = "0" ] && ok "origin/main 의 최신 커밋을 포함함" || ng "origin/main 보다 ${behind} 커밋 뒤처짐 → git fetch && git merge origin/main"
  changed=$( { git diff --name-only "$base"...HEAD; git diff --name-only HEAD; git ls-files --others --exclude-standard; } 2>/dev/null | sort -u)
else
  changed=$( { git diff --name-only HEAD 2>/dev/null; git ls-files --others --exclude-standard; } | sort -u)
fi
if [ "$branch" = "main" ] && [ -n "$base" ] && git rev-parse --verify -q "$base" >/dev/null 2>&1; then
  ahead_code=$(git diff --name-only "$base"...HEAD 2>/dev/null | grep -vE '^docs/|\.md$' | head -5)
  [ -z "$ahead_code" ] || { ng "main 에 문서가 아닌 변경이 커밋돼 있음. 코드는 main 에 직접 push 하지 않는다 → 브랜치로 옮겨 PR"; printf '%s\n' "$ahead_code" | sed 's/^/       /'; }
fi
shared=$(printf '%s\n' "$changed" | grep -E '^(contracts/|infra/|scripts/|AGENTS\.md$|\.env\.example$|backend/api/src/main/resources/db/migration/)' | head -5)
[ -z "$shared" ] || { note "같이 쓰는 곳을 바꿈 → 상대에게 알리고 PR은 상대 확인 후 합친다 (AGENTS.md 3절)"; printf '%s\n' "$shared" | sed 's/^/       /'; }
code=$(printf '%s\n' "$changed" | grep -E '^(backend|frontend|vision|infra|scripts)/' | grep -vE '\.md$' | head -5)
wlog=$(printf '%s\n' "$changed" | grep -x 'docs/WORKLOG.md')
docs=$(printf '%s\n' "$changed" | grep -E '^docs/|^TEAM\.md$' | grep -vx 'docs/WORKLOG.md' | head -1)
if [ -z "$code" ]; then ok "올리지 않은 코드 변경 없음 (문서 갱신 검사 대상 아님)"
else
  [ -n "$wlog" ] && ok "docs/WORKLOG.md 에 기록함" || { ng "코드를 바꿨는데 docs/WORKLOG.md 에 한 줄이 없음"; printf '%s\n' "$code" | sed 's/^/       /'; }
  [ -n "$docs" ] && ok "다른 문서도 고침 ($docs 등)" || note "REQUIREMENTS, HANDOFF 는 그대로임. 작업 상태가 바뀌었으면 같이 고친다"
fi

echo "== 6. 문서"
for f in AGENTS.md CLAUDE.md TEAM.md docs/REQUIREMENTS.md docs/DECISIONS.md docs/HANDOFF.md docs/STRUCTURE.md docs/WORKLOG.md docs/spec/README.md docs/spec/CHANGES.md .env.example; do
  [ -f "$f" ] && ok "$f" || ng "$f 없음"
done

echo
if [ $fails -eq 0 ]; then echo "결과: [!!] 없음"; else echo "결과: [!!] ${fails}개"; exit 1; fi
