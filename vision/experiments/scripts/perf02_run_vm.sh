#!/usr/bin/env bash
# PERF-01 2nd: run perf02_stream_load.py on the production VM against a ONE-OFF vision container
# (same image as production, --network none, test-only ticket secret). Production DB/queue/GCS untouched.
#
# usage (on the VM, with perf02_stream_load.py and perf02_prep_wav.py copied to /tmp/perf02/):
#   bash perf02_run_vm.sh smoke                 # 10 s answers, 1 2 streams
#   bash perf02_run_vm.sh full                  # 120 s answers, 1..5 streams
#   bash perf02_run_vm.sh fix 3 30 4            # MAX_LIVE_STREAMS=3, 30 s answers, 4 streams (cap check)
#   bash perf02_run_vm.sh fix 10 120 "3 4 5"    # cap lifted
# optional: APP_DIR=/tmp/perf02/app mounts a branch's vision/app over the image (measure a PR before deploy)
#           EXCLUDE_ROUND=<round id> ignores one stuck round in the active-round guard
# Long runs: nohup setsid bash perf02_run_vm.sh full > /tmp/perf02.log 2>&1 &   (SSH drops lose output)
set -uo pipefail
MODE=${1:-smoke}; MAXS=${2:-3}; SECS=${3:-120}; LEVELS=${4:-"3 4 5"}
SRC=${SRC:-/tmp/perf02}; OUT=${OUT:-/tmp/perf02-out}
D=$(mktemp -d "$HOME/perf02.XXXX"); mkdir -p "$OUT"; chmod 755 "$OUT"
trap 'sudo rm -rf "$D"' EXIT
log() { echo "[$(date -u +%T)] $*"; }

# refuse to load the VM while someone is recording or waiting for a report
act() { sudo docker exec ai-interview-gce-mysql-1 sh -c "MYSQL_PWD=\"\$MYSQL_PASSWORD\" mysql -N -u \"\$MYSQL_USER\" \"\$MYSQL_DATABASE\" -e \"SELECT COUNT(*) FROM rounds WHERE status IN ('RECORDING','FINALIZING','ANALYZING') AND id <> '${EXCLUDE_ROUND:-none}'\"" 2>/dev/null; }
a=$(act); log "active rounds: $a"; [ "$a" = "0" ] || { log "ABORT: active rounds"; exit 3; }

mkdir -p "$D/s" "$D/data" "$D/out"; chmod 777 "$D/out"
cp "$SRC"/perf02_*.py "$D/s/"
MOUNT=""
if [ -n "${APP_DIR:-}" ]; then cp -r "$APP_DIR" "$D/app"; MOUNT="-v $D/app:/srv/vision/app:ro"; fi
# public-domain face photo + FLEURS Korean dev speech (CC BY 4.0)
curl -sfL -A "perf-test/1.0" -o "$D/data/face.jpg" https://upload.wikimedia.org/wikipedia/commons/8/8d/President_Barack_Obama.jpg || { log "face download failed"; exit 4; }
curl -sfL https://huggingface.co/datasets/google/fleurs/resolve/main/data/ko_kr/audio/dev.tar.gz | tar -xz -C "$D/data" || { log "fleurs failed"; exit 4; }
chmod 755 "$D"; chmod -R a+rX "$D"
IMG=$(sudo docker inspect -f '{{.Config.Image}}' ai-interview-gce-vision-1)
SEC=$(openssl rand -hex 16)
sudo docker run --rm --network none -u 0 -v "$D/data:/data" -v "$D/s:/s:ro" -w /srv/vision "$IMG" \
  python /s/perf02_prep_wav.py /data/dev /data/speech.wav 300 || exit 5

case "$MODE" in
  smoke) ARGS="--seconds 10 --streams 1 2 --warmup 0" ;;
  fix)   ARGS="--seconds $SECS --streams $LEVELS --warmup 15" ;;
  *)     ARGS="--seconds 120 --streams 1 2 3 4 5" ;;
esac
log "run $MODE max=$MAXS: $ARGS"
# client runs in the same container with higher priority so it never sends late
sudo docker run --rm --network none --memory 6g -u 0 --cap-add SYS_NICE \
  -e VISION_TICKET_SECRET="$SEC" -e STT_GEMINI_FIX=false -e MAX_LIVE_STREAMS="$MAXS" $MOUNT \
  -v "$D/data:/data:ro" -v "$D/s:/s:ro" -v "$D/out:/out" -w /srv/vision "$IMG" sh -c "
  uvicorn app.main:app --host 127.0.0.1 --port 8100 --log-level info > /out/server.log 2>&1 &
  for i in \$(seq 1 60); do python -c 'import socket;socket.create_connection((\"127.0.0.1\",8100),1)' 2>/dev/null && break; sleep 1; done
  PYTHONPATH=/srv/vision nice -n -10 python /s/perf02_stream_load.py --url ws://127.0.0.1:8100/ws/video --secret $SEC \
    --face /data/face.jpg --wav /data/speech.wav $ARGS --out /out/perf02-$MODE-$MAXS.json" 2>&1 \
  | grep -v Warning | grep -E "^\{|Error|error" | tail -12
grep -iE "traceback|SERVER_BUSY|frames round=|keepalive" "$D/out/server.log" | cut -c1-200 | head -20
cp "$D"/out/perf02-*.json "$OUT"/ 2>/dev/null; chmod 644 "$OUT"/*.json 2>/dev/null
log "done; vision prod health: $(sudo docker inspect -f '{{.State.Health.Status}}' ai-interview-gce-vision-1)"
