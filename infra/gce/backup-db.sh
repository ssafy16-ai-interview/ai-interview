#!/usr/bin/env bash
# 운영 MySQL 을 덤프해 VM 의 백업 폴더에 둔다. 매일 cron 으로 부른다.
#   crontab: 30 18 * * * $HOME/intemyu-gce/bin/backup-db.sh >> $HOME/intemyu-gce/backup/backup.log 2>&1   (KST 03:30)
# BACKUP_GCS_URI(gs://버킷/경로)를 주면 같은 파일을 VM 밖에도 올린다. VM 디스크를 잃으면 로컬 백업도 같이 사라진다.
# 복구: gunzip -c db-<시각>.sql.gz | sudo docker exec -i ai-interview-gce-mysql-1 sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER" "$MYSQL_DATABASE"'
set -euo pipefail
umask 077

dir="${BACKUP_DIR:-$HOME/intemyu-gce/backup}"
keep_days="${BACKUP_KEEP_DAYS:-14}"
container="${MYSQL_CONTAINER:-ai-interview-gce-mysql-1}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
out="$dir/db-$stamp.sql.gz"

mkdir -p "$dir"
# 비밀번호는 컨테이너 안의 환경 변수로만 쓴다(명령줄·로그에 남기지 않음)
sudo docker exec "$container" sh -c \
  'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump -u"$MYSQL_USER" --single-transaction --triggers --routines --no-tablespaces "$MYSQL_DATABASE"' \
  | gzip > "$out.part"
gzip -t "$out.part"
mv "$out.part" "$out"

if [ -n "${BACKUP_GCS_URI:-}" ]; then
  gsutil -q cp "$out" "${BACKUP_GCS_URI%/}/"
fi

find "$dir" -maxdepth 1 -name 'db-*.sql.gz' -mtime +"$keep_days" -delete
echo "$(date -u +%FT%TZ) saved $(basename "$out") $(stat -c %s "$out") bytes"
