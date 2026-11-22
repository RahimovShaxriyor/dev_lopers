#!/bin/sh
# Runs once, on the first start of an empty PostgreSQL volume.
# Creates one database + one login role per microservice. Every service can connect
# only to its own database (CONNECT is revoked from PUBLIC), so no service can read another's data.
set -eu

create_service_db() {
  db_name="$1"
  db_user="$2"
  db_password="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db_name="$db_name" -v db_user="$db_user" -v db_password="$db_password" <<'EOSQL'
CREATE ROLE :"db_user" LOGIN PASSWORD :'db_password';
CREATE DATABASE :"db_name" OWNER :"db_user";
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
EOSQL
  echo "Created database ${db_name} owned by ${db_user}"
}

create_service_db event_db   event_user   "${EVENT_DB_PASSWORD:?EVENT_DB_PASSWORD is required}"
create_service_db seat_db    seat_user    "${SEAT_DB_PASSWORD:?SEAT_DB_PASSWORD is required}"
create_service_db booking_db booking_user "${BOOKING_DB_PASSWORD:?BOOKING_DB_PASSWORD is required}"
create_service_db payment_db payment_user "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD is required}"
create_service_db ticket_db  ticket_user  "${TICKET_DB_PASSWORD:?TICKET_DB_PASSWORD is required}"
