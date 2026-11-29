# Shared helpers of the database scripts (migrate-to-db-per-service.sh, backup-db.sh, restore-db.sh).
# Sourced, not executed. Every service has its own PostgreSQL server postgres-<service> with the database
# <service>_db owned by <service>_user (docker-compose.yml). The superuser is POSTGRES_USER inside the container,
# so nothing here reads passwords from .env.

DB_SERVICES=(event seat booking payment ticket identity)

cd "$(dirname "${BASH_SOURCE[0]}")/../.." # repository root: docker compose finds docker-compose.yml and .env

is_db_service() {
  local s
  for s in "${DB_SERVICES[@]}"; do [[ "$s" == "$1" ]] && return 0; done
  return 1
}

# psql as the superuser on a compose service: psql_on <compose service> <database> [psql args...]; SQL from stdin
psql_on() {
  local service="$1" db="$2"
  shift 2
  docker compose exec -T "$service" sh -c 'db="$1"; shift; exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$db" "$@"' \
    sh "$db" "$@"
}

# "<schema>.<table> <exact row count>" for every table of a database, sorted
row_counts() {
  psql_on "$1" "$2" -tA -F ' ' <<'EOSQL'
SELECT table_schema || '.' || table_name,
       (xpath('/row/c/text()',
              query_to_xml(format('SELECT count(*) AS c FROM %I.%I', table_schema, table_name), false, true, '')))[1]::text
FROM information_schema.tables
WHERE table_schema NOT IN ('pg_catalog', 'information_schema') AND table_type = 'BASE TABLE'
ORDER BY 1;
EOSQL
}

# number of tables in a database (0 = empty, safe to restore into)
table_count() {
  psql_on "$1" "$2" -tA <<'EOSQL'
SELECT count(*) FROM information_schema.tables
WHERE table_schema NOT IN ('pg_catalog', 'information_schema');
EOSQL
}

# Drops the service database on its own server and creates it again, empty, owned by the service role
# (the server's init script; it reads APP_DB_* from the container environment).
recreate_service_db() {
  local svc="$1"
  docker compose exec -T "postgres-$svc" sh -c \
    'PGOPTIONS="-c client_min_messages=warning" psql -X -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres -c "DROP DATABASE IF EXISTS \"$APP_DB_NAME\" WITH (FORCE)" \
     && sh /docker-entrypoint-initdb.d/01-create-app-db.sh' >/dev/null
}

# Restores a custom-format dump (stdin) into the service database: every object is owned by the service role,
# not by the superuser and not by the owner recorded in the dump.
restore_service_db() {
  local svc="$1"
  docker compose exec -T "postgres-$svc" sh -c \
    'exec pg_restore -U "$POSTGRES_USER" -d "$APP_DB_NAME" --no-owner --no-privileges --role="$APP_DB_USER" --exit-on-error'
}

# Restores a dump into a NEW database <db>_restore next to the live one (same owner and privileges). The live
# database is not touched; when pg_restore fails, the temporary database is dropped again.
restore_into_temp_db() {
  local svc="$1" file="$2"
  docker compose exec -T "postgres-$svc" sh -c \
    'PGOPTIONS="-c client_min_messages=warning" psql -X -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres \
       -c "DROP DATABASE IF EXISTS \"${APP_DB_NAME}_restore\" WITH (FORCE)" \
       -c "CREATE DATABASE \"${APP_DB_NAME}_restore\" OWNER \"$APP_DB_USER\"" \
       -c "REVOKE ALL ON DATABASE \"${APP_DB_NAME}_restore\" FROM PUBLIC"' >/dev/null
  if ! docker compose exec -T "postgres-$svc" sh -c \
      'exec pg_restore -U "$POSTGRES_USER" -d "${APP_DB_NAME}_restore" --no-owner --no-privileges --role="$APP_DB_USER" --exit-on-error' \
      < "$file"; then
    docker compose exec -T "postgres-$svc" sh -c \
      'psql -X -q -U "$POSTGRES_USER" -d postgres -c "DROP DATABASE IF EXISTS \"${APP_DB_NAME}_restore\" WITH (FORCE)"' >/dev/null || true
    return 1
  fi
}

# Replaces the live database with <db>_restore (drop + rename: one quick step)
swap_in_temp_db() {
  local svc="$1"
  docker compose exec -T "postgres-$svc" sh -c \
    'PGOPTIONS="-c client_min_messages=warning" psql -X -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres \
       -c "DROP DATABASE IF EXISTS \"$APP_DB_NAME\" WITH (FORCE)" \
       -c "ALTER DATABASE \"${APP_DB_NAME}_restore\" RENAME TO \"$APP_DB_NAME\""' >/dev/null
}

# Name of the database a custom-format dump was made from (its header), read by pg_restore of that server
dump_db_name() {
  local svc="$1" file="$2"
  # header line ";     dbname: payment_db"; reads the whole listing (no early exit: pipefail would see SIGPIPE)
  docker compose exec -T "postgres-$svc" pg_restore -l < "$file" |
    awk '!found && tolower($0) ~ /^;[[:space:]]*dbname:/ { sub(/^;[[:space:]]*[A-Za-z]+:[[:space:]]*/, ""); print; found = 1 }'
}

# Custom-format dump of the service database (stdout)
dump_service_db() {
  local svc="$1"
  docker compose exec -T "postgres-$svc" sh -c 'exec pg_dump -U "$POSTGRES_USER" -d "$APP_DB_NAME" -Fc'
}

# Prints two row-count lists side by side; returns 1 when they differ
compare_counts() {
  local before="$1" after="$2"
  printf '  %-36s %10s %10s\n' table before after
  join -a1 -a2 -e '-' -o 0,1.2,2.2 <(sort "$before") <(sort "$after") |
    while read -r table b a; do
      printf '  %-36s %10s %10s%s\n' "$table" "$b" "$a" "$([[ "$b" == "$a" ]] || echo '   <-- DIFFERENT')"
    done
  cmp -s <(sort "$before") <(sort "$after")
}

# Marker in the data directory of a new server: its data was copied from the old single server and checked.
# db-upgrade-check (docker-compose.yml) starts the system only when every new server has it (or the old volume is empty).
MIGRATED_MARKER=.migrated-from-legacy
mark_migrated() {
  docker compose exec -T -u postgres "postgres-$1" sh -c "touch \"\$PGDATA/$MIGRATED_MARKER\""
}

wait_healthy() { # waits for compose services to be healthy
  docker compose up -d --no-deps --wait --wait-timeout 300 "$@"
}
