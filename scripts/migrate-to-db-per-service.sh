#!/usr/bin/env bash
# One-time move of the data from the old single PostgreSQL server (compose service "postgres", volume postgres-data,
# all six databases) to the per-service servers postgres-event, postgres-seat, ... (docker-compose.yml).
#
#   ./scripts/migrate-to-db-per-service.sh            # refuses a target database that already has tables
#   ./scripts/migrate-to-db-per-service.sh --force    # empties such a target first (its data is replaced)
#
# Steps: stop the application services (no writes during the copy) -> start the old server (compose profile
# "legacy") and the new servers -> for every database: row counts, pg_dump (custom format, superuser), pg_restore
# into the new server with every object owned by <service>_user -> row counts again, compared table by table.
# The dumps stay in backups/migration-<UTC time>/. The old volume is never deleted: the script prints the commands
# for that, to run once the system has been checked on the new servers.
# Afterwards start everything:  docker compose up -d --build --wait
set -Eeuo pipefail
source "$(dirname "$0")/lib/db.sh"

FORCE=0
case "${1:-}" in
  --force) FORCE=1 ;;
  "") ;;
  *) echo "usage: $0 [--force]"; exit 2 ;;
esac

APP_SERVICES=(web api-gateway payment-service booking-service ticket-service seat-service event-service identity-service)
NEW_SERVERS=()
for svc in "${DB_SERVICES[@]}"; do NEW_SERVERS+=("postgres-$svc"); done

# compose project name (also from COMPOSE_PROJECT_NAME in .env), without jq
PROJECT="$(docker compose config --format json | awk '!f && /^ *"name": *"/ { sub(/^ *"name": *"/, ""); sub(/".*/, ""); print; f = 1 }')"
LEGACY_VOLUME="${PROJECT:?cannot read the compose project name}_postgres-data"
docker volume inspect "$LEGACY_VOLUME" >/dev/null 2>&1 || { echo "No old volume $LEGACY_VOLUME: nothing to migrate"; exit 1; }

echo "== Starting the new servers"
wait_healthy "${NEW_SERVERS[@]}"

# check every target before stopping or copying anything
for svc in "${DB_SERVICES[@]}"; do
  tables="$(table_count "postgres-$svc" "${svc}_db")"
  if [[ "$tables" != 0 ]]; then
    if [[ "$FORCE" == 1 ]]; then
      echo "   ${svc}_db on postgres-$svc has $tables tables: --force, it will be replaced"
    else
      echo "${svc}_db on postgres-$svc already has $tables tables. Nothing was changed."
      echo "Run again with --force to replace it with the data of the old server."
      exit 1
    fi
  fi
done

echo "== Stopping the application services (no writes during the copy)"
docker compose stop "${APP_SERVICES[@]}"

echo "== Starting the old server (profile legacy)"
docker compose --profile legacy up -d --no-deps --wait --wait-timeout 300 postgres

OUT_DIR="backups/migration-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT_DIR"
failed=0
done_dbs=()
# a failing step stops the script (set -e): say where it stopped and how to go on
trap 'echo; echo "MIGRATION STOPPED by an error (copied: ${done_dbs[*]:-none}). The old volume is untouched; the application services are stopped."
      echo "Fix the cause and run again with --force (copied databases are replaced), or go back to the old layout:"
      echo "  docker compose --profile legacy stop postgres; git checkout <previous commit>; docker compose up -d --build --wait"' ERR
for svc in "${DB_SERVICES[@]}"; do
  db="${svc}_db"
  echo "== $db: postgres -> postgres-$svc"
  row_counts postgres "$db" > "$OUT_DIR/$db.before"
  docker compose exec -T postgres sh -c 'exec pg_dump -U "$POSTGRES_USER" -d "$1" -Fc' sh "$db" > "$OUT_DIR/$db.dump"
  if [[ "$(table_count "postgres-$svc" "$db")" != 0 ]]; then
    recreate_service_db "$svc"
  fi
  restore_service_db "$svc" < "$OUT_DIR/$db.dump"
  row_counts "postgres-$svc" "$db" > "$OUT_DIR/$db.after"
  done_dbs+=("$db")
  if compare_counts "$OUT_DIR/$db.before" "$OUT_DIR/$db.after"; then
    echo "   OK: same row count in every table"
  else
    echo "   ROW COUNTS DIFFER"
    failed=1
  fi
done

trap - ERR
if [[ "$failed" == 0 ]]; then
  # only now: db-upgrade-check lets the system start on the new servers (see docker-compose.yml)
  for svc in "${DB_SERVICES[@]}"; do mark_migrated "$svc"; done
fi
echo "== Stopping the old server (its volume $LEGACY_VOLUME is kept)"
docker compose --profile legacy stop postgres

echo
echo "Dumps and row counts: $OUT_DIR"
if [[ "$failed" == 1 ]]; then
  echo "MIGRATION FAILED: row counts differ (see above). The old volume is untouched."
  exit 1
fi
cat <<EOF
Migration done. Start the system on the new servers:
  docker compose up -d --build --wait
After checking that everything works, the old server and its volume can be removed (this deletes the old data):
  docker compose --profile legacy rm -f postgres
  docker volume rm $LEGACY_VOLUME
EOF
