#!/usr/bin/env bash
# Cancels PUBLISHED events left behind by the end-to-end scripts (requires curl and jq).
#
#   BASE_URL=http://localhost:8090 ./scripts/cleanup-test-events.sh            # cancel
#   DRY_RUN=1 BASE_URL=http://localhost:8090 ./scripts/cleanup-test-events.sh  # only list
#
# Only titles made by scripts/e2e-smoke.sh ("Smoke Test Concert <n>", "Smoke Cancelled <n>") and
# frontend/scripts/e2e.mjs ("E2E Concert <n>") and scripts/resilience-check.sh ("Resilience Check <n>") are touched;
# demo and real events are never changed.
# Cancelling an event refunds its paid bookings (booking-service job), like any other cancellation.
# The administrator is taken from ADMIN_EMAIL / ADMIN_PASSWORD, or from IDENTITY_ADMIN_* in ./.env.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
TITLES='^(Smoke Test Concert|Smoke Cancelled|E2E Concert|Resilience Check) [0-9]+$'
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

env_value() { # read KEY from ./.env without executing the file
  [[ -f .env ]] && grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true
}
ADMIN_EMAIL="${ADMIN_EMAIL:-$(env_value IDENTITY_ADMIN_EMAIL)}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-$(env_value IDENTITY_ADMIN_PASSWORD)}"
[[ -n "$ADMIN_EMAIL" && -n "$ADMIN_PASSWORD" ]] || { echo "Set ADMIN_EMAIL and ADMIN_PASSWORD"; exit 1; }

: > "$TMP_DIR/login" # a lost connection leaves the file empty, not with an older answer
status=$(curl -s -o "$TMP_DIR/login" -w '%{http_code}' -X POST "$BASE_URL/api/auth/login" -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg e "$ADMIN_EMAIL" --arg p "$ADMIN_PASSWORD" '{email: $e, password: $p}')") || true # 000 = no connection
[[ "$status" == 200 ]] || { echo "admin login: HTTP $status $(cat "$TMP_DIR/login")"; exit 1; }
TOKEN=$(jq -r .accessToken "$TMP_DIR/login")

# collect first, then cancel: cancelling while paging would shift the pages
: > "$TMP_DIR/found"
page=0
while :; do
  : > "$TMP_DIR/page"
  status=$(curl -s -o "$TMP_DIR/page" -w '%{http_code}' "$BASE_URL/api/events?status=PUBLISHED&page=$page&size=100" \
    -H "Authorization: Bearer $TOKEN") || true
  [[ "$status" == 200 ]] || { echo "list events: HTTP $status $(cat "$TMP_DIR/page")"; exit 1; }
  jq -c --arg re "$TITLES" '.items[] | select(.title | test($re))' "$TMP_DIR/page" >> "$TMP_DIR/found"
  (( page + 1 >= $(jq -r .totalPages "$TMP_DIR/page") )) && break
  page=$((page + 1))
done

cancelled=0
failed=0
while IFS= read -r event; do
  [[ -n "$event" ]] || continue
  id=$(jq -r .id <<< "$event")
  if [[ "${DRY_RUN:-}" == 1 ]]; then
    echo "would cancel #$id $(jq -r .title <<< "$event")"
    continue
  fi
  : > "$TMP_DIR/put"
  status=$(curl -s -o "$TMP_DIR/put" -w '%{http_code}' -X PUT "$BASE_URL/api/events/$id" -H 'Content-Type: application/json' \
    -H "Authorization: Bearer $TOKEN" -d "$(jq -c '{title, description, venue, startsAt, status: "CANCELLED"}' <<< "$event")") || true
  if [[ "$status" == 200 ]]; then
    echo "cancelled #$id $(jq -r .title <<< "$event")"
    cancelled=$((cancelled + 1))
  else
    echo "NOT cancelled #$id: HTTP $status $(cat "$TMP_DIR/put")"
    failed=$((failed + 1))
  fi
done < "$TMP_DIR/found"
echo "Found $(grep -c . "$TMP_DIR/found" || true) test event(s), cancelled $cancelled, failed $failed"
(( failed == 0 ))
