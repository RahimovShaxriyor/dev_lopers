#!/bin/sh
# Creates one database + one login role per microservice. Every service can connect
# only to its own database (CONNECT is revoked from PUBLIC), so no service can read another's data.
#
# PostgreSQL runs this automatically only on the first start of an empty volume. The script is
# idempotent, so after adding a new service it can be run again on an existing volume:
#   docker compose up -d postgres   # recreate the container so it gets the new *_DB_PASSWORD
#   docker compose exec postgres sh /docker-entrypoint-initdb.d/01-create-databases.sh
set -eu

create_service_db() {
  db_name="$1"
  db_user="$2"
  db_password="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db_name="$db_name" -v db_user="$db_user" -v db_password="$db_password" <<'EOSQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'db_user', :'db_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'db_user') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'db_name', :'db_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db_name') \gexec
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
EOSQL
  echo "Database ${db_name} owned by ${db_user} is ready"
}

create_service_db event_db    event_user    "${EVENT_DB_PASSWORD:?EVENT_DB_PASSWORD is required}"
create_service_db seat_db     seat_user     "${SEAT_DB_PASSWORD:?SEAT_DB_PASSWORD is required}"
create_service_db booking_db  booking_user  "${BOOKING_DB_PASSWORD:?BOOKING_DB_PASSWORD is required}"
create_service_db payment_db  payment_user  "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD is required}"
create_service_db ticket_db   ticket_user   "${TICKET_DB_PASSWORD:?TICKET_DB_PASSWORD is required}"
create_service_db identity_db identity_user "${IDENTITY_DB_PASSWORD:?IDENTITY_DB_PASSWORD is required}"
