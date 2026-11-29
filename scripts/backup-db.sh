#!/usr/bin/env bash
# Backup of the service databases (pg_dump, custom format) from their own PostgreSQL servers.
#
#   ./scripts/backup-db.sh               # all six databases
#   ./scripts/backup-db.sh payment       # one: event | seat | booking | payment | ticket | identity
#   KEEP=14 ./scripts/backup-db.sh all   # keep the 14 newest dumps per database (default 7)
#
# Files: backups/<service>/<service>_db-<UTC time>.dump (backups/ is in .gitignore). Restore one database with
# ./scripts/restore-db.sh <service> <file>. The services keep running: pg_dump reads a consistent snapshot.
set -euo pipefail
source "$(dirname "$0")/lib/db.sh"

TARGET="${1:-all}"
KEEP="${KEEP:-7}"
[[ "$KEEP" =~ ^[1-9][0-9]*$ ]] || { echo "KEEP must be a positive number"; exit 2; }
if [[ "$TARGET" == all ]]; then
  services=("${DB_SERVICES[@]}")
elif is_db_service "$TARGET"; then
  services=("$TARGET")
else
  echo "usage: $0 [all|${DB_SERVICES[*]// /|}]"; exit 2
fi

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
for svc in "${services[@]}"; do
  dir="backups/$svc"
  file="$dir/${svc}_db-$stamp.dump"
  mkdir -p "$dir"
  # written under a temporary name: an interrupted dump never looks like a finished backup
  dump_service_db "$svc" > "$file.partial"
  mv "$file.partial" "$file"
  echo "$file ($(du -h "$file" | cut -f1))"
  # rotation: names sort by time, keep the newest KEEP
  ls -1 "$dir"/"${svc}"_db-*.dump | sort -r | tail -n +"$((KEEP + 1))" | while read -r old; do
    rm -f -- "$old"
    echo "  removed old $old"
  done
done
