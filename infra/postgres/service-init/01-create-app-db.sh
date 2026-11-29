#!/bin/sh
# Every microservice has its own PostgreSQL server (postgres-event, postgres-seat, ...). This script creates the
# service's database and its login role on that server, so the service never connects as the superuser:
#   APP_DB_NAME owned by APP_DB_USER (password APP_DB_PASSWORD); CONNECT is revoked from PUBLIC.
#
# PostgreSQL runs it automatically only on the first start of an empty volume. It is idempotent, so it can be run
# again on an existing server (the role password is then updated to the current APP_DB_PASSWORD):
#   docker compose exec postgres-event sh /docker-entrypoint-initdb.d/01-create-app-db.sh
set -eu

: "${APP_DB_NAME:?APP_DB_NAME is required}"
: "${APP_DB_USER:?APP_DB_USER is required}"
: "${APP_DB_PASSWORD:?APP_DB_PASSWORD is required}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
     -v db_name="$APP_DB_NAME" -v db_user="$APP_DB_USER" -v db_password="$APP_DB_PASSWORD" <<'EOSQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'db_user', :'db_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'db_user') \gexec
SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', :'db_user', :'db_password') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'db_name', :'db_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db_name') \gexec
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
REVOKE ALL ON DATABASE postgres FROM PUBLIC;
EOSQL
echo "Database ${APP_DB_NAME} owned by ${APP_DB_USER} is ready"
