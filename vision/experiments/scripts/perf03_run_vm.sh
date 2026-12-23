#!/usr/bin/env bash
# PERF-01 3차: 운영 VM 에 운영과 같은 이미지로 「따로 떨어진」 전체 스택(project loadtest)을 띄우고
# perf03_e2e_load.py 로 면접 전체 흐름을 N명 동시로 잰다. 운영 DB·큐·GCS·공개 포트는 쓰지 않는다.
#
# 다른 점(운영과): api 를 mock-interview 프로필로 띄워 원본 영상을 GCS 대신 컨테이너 안 디스크에 둔다
# 이 프로필은 원본이 전사보다 먼저 저장되면 합성 전사로 평가를 건다(MockInterviewAnalysis). 그래서 클라이언트는
# --complete-after-vision 으로 업로드 complete 만 vision done 뒤에 불러, 평가가 운영처럼 실제 전사로 EvaluationQueue 에서 걸리게 한다.
# 같은 프로필의 모의 채점 리스너는 ANALYSIS_MOCKWORKER_ENABLED=false 로 끈다.
# 공개 포트 없음: gateway 는 loadtest 네트워크 안에서만 http://gateway 로 받는다. 비밀값은 측정용으로 새로 만든다.
# LLM 키(ANTHROPIC_API_KEY)와 GMS 키(OPENAI_API_KEY)만 운영 ai-worker 에서 읽어 077 파일에 두고 끝나면 지운다.
#
# usage (VM, perf02_*.py·perf03_e2e_load.py 를 $SRC 에 둔 뒤):
#   bash perf03_run_vm.sh smoke            # 30초 답변 1명(서버 최소 30초): 전체 길이 동작 확인
#   bash perf03_run_vm.sh full "1 2 3 4"   # 120초 답변, 단계별(실패·120초 초과면 멈춤)
# GEMINI_FIX=true 면 운영처럼 GMS Gemini 전사 보정까지 켠다(GMS 크레딧을 쓴다). 기본 false.
# 오래 걸리므로: nohup setsid bash perf03_run_vm.sh full > ~/perf03.log 2>&1 &
set -uo pipefail
MODE=${1:-smoke}; LEVELS=${2:-"1 2 3 4"}; GEMINI_FIX=${GEMINI_FIX:-false}
SRC=${SRC:-$HOME/perf03-src}; OUT=${OUT:-$HOME/perf03-out}
P=loadtest; D=$HOME/perf03-run
REPO=https://github.com/ssafy16-ai-interview/ai-interview.git; REF=${REF:-main}
log() { echo "[$(date -u +%T)] $*"; }
C() { sudo docker compose -p $P --env-file "$D/env" -f "$D/repo/infra/compose/compose.local.yml" \
      -f "$D/repo/infra/compose/compose.gce.yml" -f "$D/override.yml" --profile ai "$@"; }
cleanup() {
  log "cleanup"
  C down -v --remove-orphans >/dev/null 2>&1
  sudo rm -rf "$D"
  log "prod: $(sudo docker ps --filter name=ai-interview-gce --format '{{.Names}} {{.Status}}' | sort | tr '\n' ';')"
}
trap cleanup EXIT

act() { sudo docker exec ai-interview-gce-mysql-1 sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT COUNT(*) FROM rounds WHERE status IN (\"RECORDING\",\"FINALIZING\",\"ANALYZING\") AND id <> \"ee8ddc16-1cfc-4819-a645-8a656a8f266d\""' 2>/dev/null; }
guard() { a=$(act); log "prod active rounds: $a"; [ "$a" = "0" ] || { log "ABORT: production in use"; exit 3; }; }
[ -f "$HOME/mc/done.txt" ] || [ ! -d "$HOME/mc" ] || { log "ABORT: model-compare run still going"; exit 3; }
guard
free -m | head -2

sudo rm -rf "$D"; mkdir -p "$D/data" "$D/out" "$OUT"; chmod 777 "$D/out"
git clone -q --depth 1 -b "$REF" "$REPO" "$D/repo" || exit 2
log "compose files from $(git -C "$D/repo" log --oneline -1)"
IMG_API=$(sudo docker inspect -f '{{.Config.Image}}' ai-interview-gce-api-1)
IMG_WK=$(sudo docker inspect -f '{{.Config.Image}}' ai-interview-gce-ai-worker-1)
IMG_VI=$(sudo docker inspect -f '{{.Config.Image}}' ai-interview-gce-vision-1)
IMG_GW=$(sudo docker inspect -f '{{.Config.Image}}' ai-interview-gce-gateway-1)
log "images (prod): $IMG_API $IMG_WK $IMG_VI $IMG_GW, prod source $(git -C ~/intemyu-gce/ai-interview rev-parse --short HEAD)"

( umask 077
  W=ai-interview-gce-ai-worker-1
  { echo "MYSQL_PASSWORD=$(openssl rand -hex 16)"; echo "RABBITMQ_PASSWORD=$(openssl rand -hex 16)"
    echo "JWT_SIGNING_KEY=$(openssl rand -hex 32)"; echo "VISION_TICKET_SECRET=$(openssl rand -hex 32)"
    echo "INTERNAL_API_TOKEN=$(openssl rand -hex 32)"; echo "GCE_SITE_ADDRESS=:80"
    echo "CHAT_PROVIDER=anthropic"; echo "ANTHROPIC_CHAT_MODEL=$(sudo docker exec $W printenv ANTHROPIC_CHAT_MODEL)"
    echo "ANTHROPIC_API_KEY=$(sudo docker exec $W printenv ANTHROPIC_API_KEY)"
    # GMS(Gemini 전사 보정)는 GEMINI_FIX=true 일 때만 키를 넘긴다. 기본은 끔(12-23 GMS 크레딧 소진)
    if [ "$GEMINI_FIX" = true ]; then echo "OPENAI_API_KEY=$(sudo docker exec $W printenv OPENAI_API_KEY)"; fi
    echo "STT_GEMINI_FIX=$GEMINI_FIX"; echo "MAX_LIVE_STREAMS=${MAX_LIVE_STREAMS:-3}"; echo "AUTH_COOKIE_SECURE=false"
  } > "$D/env" )
grep -c '^ANTHROPIC_API_KEY=.\+' "$D/env" | sed 's/^/anthropic key present: /'
echo "gemini fix: $GEMINI_FIX, gms key lines: $(grep -c '^OPENAI_API_KEY=.\+' "$D/env")"

cat > "$D/override.yml" <<EOF
services:
  api:
    image: $IMG_API
    pull_policy: never
    environment:
      SPRING_PROFILES_ACTIVE: mock-interview
      MEDIA_LOCAL_DIRECTORY: /tmp/loadtest-media
      # mock 프로필의 모의 채점 리스너가 같은 평가 큐를 나눠 받지 않게 끈다(켜 두면 일부 답변이 실제 LLM 대신 모의 결과)
      ANALYSIS_MOCKWORKER_ENABLED: 'false'
  ai-worker:
    image: $IMG_WK
    pull_policy: never
  vision:
    image: $IMG_VI
    pull_policy: never
  gateway:
    image: $IMG_GW
    pull_policy: never
    ports: !reset []
EOF
C config -q || exit 4
log "start loadtest stack"
C up -d --no-build --wait mysql rabbitmq api ai-worker vision gateway > "$D/up.log" 2>&1 || { tail -5 "$D/up.log"; C logs --tail 30 api | grep -iv "key\|secret\|password\|token"; exit 5; }
NET=${P}_default
sudo docker ps --filter "label=com.docker.compose.project=$P" --format '{{.Names}} {{.Status}}' | sort
free -m | head -2

# 입력: 공개 얼굴 사진 + FLEURS 한국어(CC BY 4.0) → 16kHz WAV, webm 녹화본
curl -sfL -A "perf-test/1.0" -o "$D/data/face.jpg" https://upload.wikimedia.org/wikipedia/commons/8/8d/President_Barack_Obama.jpg || exit 6
curl -sfL https://huggingface.co/datasets/google/fleurs/resolve/main/data/ko_kr/audio/dev.tar.gz | tar -xz -C "$D/data" || exit 6
mkdir -p "$D/s"; cp "$SRC"/perf02_*.py "$SRC"/perf03_e2e_load.py "$D/s/"; chmod -R a+rX "$D"
SECS=120; [ "$MODE" = smoke ] && SECS=30 && LEVELS=1
RUN() { sudo docker run --rm --network "$NET" -u 0 --cap-add SYS_NICE -e PYTHONPATH=/srv/vision:/s \
  -v "$D/data:/data" -v "$D/s:/s:ro" -v "$D/out:/out" -w /srv/vision "$IMG_VI" "$@"; }
RUN python /s/perf02_prep_wav.py /data/dev /data/speech.wav 300 > /dev/null || exit 7
RUN python /s/perf03_e2e_load.py --make-webm /data/answer.webm --face /data/face.jpg --wav /data/speech.wav --seconds $SECS || exit 7

# 컨테이너별 CPU·메모리를 5초마다 남긴다
( while true; do sudo docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' \
    | sed "s/^/$(date -u +%T) /" >> "$D/out/stats.txt"; sleep 5; done ) &
STATS=$!
for n in $LEVELS; do
  guard  # 단계마다 운영에 진행 중 라운드가 없는지 다시 본다
  log "run $MODE users=$n seconds=$SECS"
  RUN nice -n -10 python /s/perf03_e2e_load.py --base http://gateway --face /data/face.jpg --wav /data/speech.wav \
    --webm /data/answer.webm --seconds $SECS --users $n --stop-on-fail --complete-after-vision --out /out/perf03-$MODE-$n.json > "$D/out/client-$n.txt" 2>&1
  rc=$?; grep -v Warning "$D/out/client-$n.txt" | tail -5
  [ $rc = 0 ] || { log "stop: level $n failed or over 120 s (rc=$rc)"; break; }
done
kill $STATS 2>/dev/null

log "LLM_EVALUATE jobs (seconds)"
C exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "
  SELECT LEFT(j.round_id,8) round, j.status, j.attempt,
    ROUND(TIMESTAMPDIFF(MICROSECOND, r.ended_at, j.created_at)/1e6,1) end_to_job,
    ROUND(TIMESTAMPDIFF(MICROSECOND, j.created_at, j.started_at)/1e6,1) queue_wait,
    ROUND(TIMESTAMPDIFF(MICROSECOND, j.started_at, j.finished_at)/1e6,1) llm_run, j.error_code,
    t.model_version transcript_model
  FROM analysis_jobs j JOIN rounds r ON r.id=j.round_id
  LEFT JOIN transcript_revisions t ON t.id=JSON_UNQUOTE(j.payload_ref->\"$.transcript_revision_id\")
  WHERE j.stage=\"LLM_EVALUATE\" ORDER BY j.created_at"' | tee "$D/out/jobs-$MODE.txt"
C logs --no-color ai-worker 2>&1 | grep -E "평가 끝|LLM 평가 실패" | cut -c1-200 > "$D/out/worker-$MODE.txt"
log "worker evaluations: $(grep -c '평가 끝' "$D/out/worker-$MODE.txt"), mock results: $(C exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT COUNT(*) FROM analysis_jobs WHERE lease_owner=\"mock-local\" OR error_code LIKE \"MOCK%\""')"
C logs --no-color vision 2>&1 | grep -E "SERVER_BUSY|frames round=|Traceback|gemini" | cut -c1-220 > "$D/out/vision-$MODE.txt"
cp "$D"/out/* "$OUT"/ 2>/dev/null; sudo chmod 644 "$OUT"/* 2>/dev/null
guard
log "done"
