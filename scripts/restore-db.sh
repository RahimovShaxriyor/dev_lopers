#!/usr/bin/env bash
# Restores ONE service database from a dump made by backup-db.sh (or migrate-to-db-per-service.sh).
#
#   ./scripts/restore-db.sh payment backups/payment/payment_db-20261129T120000Z.dump
#   ./scripts/restore-db.sh payment <file> --yes      # without the question (scripts)
#
# The current data of that database is REPLACED. Steps: check that the dump is of <service>_db -> pg_restore into a
# temporary database <service>_db_restore (owner <service>_user; the live database is untouched, so a broken dump
# changes nothing) -> stop <service>-service -> swap the databases -> start the service and wait until it is healthy.
# The other services keep running; calls that need the stopped service get 503 for those seconds.
set -Eeuo pipefail

SVC="${1:-}"
FILE="${2:-}"
YES="${3:-}"
[[ -n "$FILE" && -f "$FILE" ]] || { echo "usage: $0 <service> <dump file> [--yes]  (file not found: '$FILE')"; exit 2; }
FILE="$(cd "$(dirname "$FILE")" && pwd)/$(basename "$FILE")" # absolute: lib/db.sh changes to the repository root

source "$(dirname "$0")/lib/db.sh"
is_db_service "$SVC" || { echo "usage: $0 <${DB_SERVICES[*]// /|}> <dump file> [--yes]"; exit 2; }
[[ -z "$YES" || "$YES" == --yes ]] || { echo "unknown option $YES"; exit 2; }

if [[ "$YES" != --yes ]]; then
  [[ -t 0 ]] || { echo "Not a terminal: add --yes to confirm"; exit 2; }
  read -r -p "Replace ALL data of ${SVC}_db with $FILE? Type the service name to confirm: " answer
  [[ "$answer" == "$SVC" ]] || { echo "Cancelled, nothing changed"; exit 1; }
fi

wait_healthy "postgres-$SVC"
dump_db="$(dump_db_name "$SVC" "$FILE")" || { echo "$FILE is not a readable dump. Nothing changed."; exit 1; }
[[ "$dump_db" == "${SVC}_db" ]] || { echo "$FILE is a dump of '${dump_db:-?}', not of ${SVC}_db. Nothing changed."; exit 1; }

echo "== Restoring $FILE into ${SVC}_db_restore (the live ${SVC}_db is not touched yet)"
restore_into_temp_db "$SVC" "$FILE" || { echo "pg_restore failed: nothing changed, $SVC-service still runs on its data"; exit 1; }
row_counts "postgres-$SVC" "${SVC}_db_restore" | sed 's/^/   /'
echo "== Stopping $SVC-service, swapping in the restored database"
docker compose stop "$SVC-service"
trap 'echo "FAILED after $SVC-service was stopped: check postgres-$SVC (databases ${SVC}_db, ${SVC}_db_restore), then: docker compose up -d $SVC-service"' ERR
swap_in_temp_db "$SVC"
echo "== Starting $SVC-service"
wait_healthy "$SVC-service"
echo "Done: ${SVC}_db restored, $SVC-service is healthy"
