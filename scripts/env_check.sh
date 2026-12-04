#!/usr/bin/env bash
# 시작할 때 한 번 돌리는 환경 점검. 문제는 [!!], 참고는 [..] 로 표시한다. 아무것도 설치·변경하지 않는다.
# 사용: bash scripts/env_check.sh
set -u
cd "$(dirname "$0")/.." || exit 1
ok()   { printf '  [OK] %s\n' "$1"; }
ng()   { printf '  [!!] %s\n' "$1"; }
note() { printf '  [..] %s\n' "$1"; }

echo "== 환경 점검"
if command -v java >/dev/null 2>&1; then
  jv=$(java -version 2>&1 | head -1)
  echo "$jv" | grep -qE '"21(\.|")' && ok "Java 21 ($jv)" || ng "Java 21 아님: $jv (노션 08 기준 Java 21)"
else ng "java 없음 (Java 21 필요)"; fi

if command -v node >/dev/null 2>&1; then ok "node $(node -v)"; else ng "node 없음 (Vue 개발에 필요)"; fi
command -v npm >/dev/null 2>&1 && ok "npm $(npm -v)" || note "npm 없음"

if command -v docker >/dev/null 2>&1; then
  docker info >/dev/null 2>&1 && ok "docker 실행 중 (로컬 MySQL·RabbitMQ·Qdrant 용)" || note "docker 는 있지만 데몬이 꺼져 있음"
else note "docker 없음 (로컬 MySQL·RabbitMQ·Qdrant 를 Compose 로 띄울 때 필요)"; fi

command -v python >/dev/null 2>&1 && ok "$(python --version 2>&1) (vision 서버를 쓸 때만 필요)" || note "python 없음 (vision 서버를 쓸 때만 필요)"
command -v ffmpeg >/dev/null 2>&1 && ok "ffmpeg 있음" || note "ffmpeg 없음 (영상 확정·AI-01 측정 때 필요)"

if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  [ -n "$(git config user.email)" ] && ok "git 사용자: $(git config user.name)" || ng "git 사용자 정보 없음 → git config user.name / user.email"
  git remote get-url origin >/dev/null 2>&1 && ok "원격 origin 연결됨" || note "원격 origin 없음 (팀 저장소를 만들면 git remote add origin <주소>)"
else
  ng "git 저장소가 아님"
fi
if command -v gh >/dev/null 2>&1; then
  gh auth status >/dev/null 2>&1 && ok "gh 로그인됨" || note "gh 로그인 안 됨 → gh auth login (없어도 웹에서 PR 가능)"
else note "gh 없음 (없어도 웹에서 PR 가능)"; fi

if [ -f .env ]; then
  ok ".env 있음"
  for k in OPENAI_API_KEY MYSQL_URL OIDC_CLIENT_ID JWT_SIGNING_KEY; do
    grep -qE "^$k=.+" .env && ok "$k 값 있음" || note "$k 비어 있음 (해당 기능을 쓸 때 채운다)"
  done
else
  note ".env 없음 → cp .env.example .env 후 값을 채운다 (커밋하지 않는다)"
fi

for p in 8080 5173 3306 5672 6333; do
  if (exec 3<>/dev/tcp/127.0.0.1/$p) 2>/dev/null; then note "포트 $p 사용 중"; else ok "포트 $p 비어 있음"; fi
done
