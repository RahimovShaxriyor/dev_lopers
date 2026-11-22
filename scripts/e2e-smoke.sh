#!/usr/bin/env bash
# End-to-end smoke test through the API gateway (requires curl and jq).
#
#   ./scripts/e2e-smoke.sh                      # gateway on http://localhost:8080
#   BASE_URL=http://localhost:8090 ./scripts/e2e-smoke.sh
#
# Scenario: event -> seats -> available seats -> booking -> payment -> confirmed booking
#           -> ticket -> QR validation, plus: idempotent payment replay, cancel,
#           and 10 users booking the same seat at the same moment (exactly one must win).
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

pass() { printf '  [OK]   %s\n' "$1"; }
fail() { printf '  [FAIL] %s\n' "$1"; exit 1; }
expect_eq() { # expected actual message
  if [[ "$1" == "$2" ]]; then pass "$3 ($2)"; else fail "$3: expected '$1', got '$2'"; fi
}

# request METHOD PATH [BODY] [extra curl args...] -> prints "<status>" and saves body to $TMP_DIR/body
request() {
  local method="$1" path="$2" body="${3:-}"
  shift 3 || shift $#
  local args=(-s -o "$TMP_DIR/body" -w '%{http_code}' -X "$method" "$BASE_URL$path" -H 'Content-Type: application/json')
  [[ -n "$body" ]] && args+=(-d "$body")
  curl "${args[@]}" "$@"
}
body() { cat "$TMP_DIR/body"; }

# ISO-8601 time 7 days ahead (BSD date on macOS, GNU date on Linux)
STARTS_AT="$(date -u -v+7d +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -d '+7 days' +%Y-%m-%dT%H:%M:%SZ)"
RUN_ID="$(date +%s)"

echo "Gateway: $BASE_URL"

echo "1. Create event"
status=$(request POST /api/events "{\"title\":\"Smoke Test Concert $RUN_ID\",\"description\":\"e2e\",\"venue\":\"Tashkent\",\"startsAt\":\"$STARTS_AT\",\"status\":\"PUBLISHED\"}")
expect_eq 201 "$status" "event created"
EVENT_ID=$(body | jq -r .id)

echo "2. Add 3 seats (150 000 UZS = 15000000 tiyin)"
status=$(request POST /api/seats "{\"eventId\":$EVENT_ID,\"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":15000000},{\"rowLabel\":\"A\",\"seatNumber\":2,\"priceMinor\":15000000},{\"rowLabel\":\"A\",\"seatNumber\":3,\"priceMinor\":15000000}]}")
expect_eq 201 "$status" "seats created"
SEAT_1=$(body | jq -r '.[0].id'); SEAT_2=$(body | jq -r '.[1].id'); SEAT_3=$(body | jq -r '.[2].id')

echo "3. List available seats"
status=$(request GET "/api/seats?eventId=$EVENT_ID&availableOnly=true")
expect_eq 200 "$status" "available seats listed"
expect_eq 3 "$(body | jq length)" "available seat count"

echo "4. Book seat A-1 as user alice"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_1}" -H 'X-User-Id: alice')
expect_eq 201 "$status" "booking created"
BOOKING_ID=$(body | jq -r .id)
expect_eq PENDING "$(body | jq -r .status)" "booking status"
expect_eq 15000000 "$(body | jq -r .amountMinor)" "booking amount"

echo "5. Pay (mock provider)"
PAY_KEY="smoke-$RUN_ID"
status=$(request POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" -H 'X-User-Id: alice' -H "Idempotency-Key: $PAY_KEY")
expect_eq 201 "$status" "payment created"
PAYMENT_ID=$(body | jq -r .id)
expect_eq SUCCESS "$(body | jq -r .status)" "payment status"
expect_eq true "$(body | jq -r .bookingConfirmed)" "booking confirmed by payment"

echo "   Same Idempotency-Key again -> same payment, no second charge"
status=$(request POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" -H 'X-User-Id: alice' -H "Idempotency-Key: $PAY_KEY")
expect_eq 200 "$status" "idempotent replay"
expect_eq "$PAYMENT_ID" "$(body | jq -r .id)" "same payment id"

echo "6. Booking is CONFIRMED"
status=$(request GET "/api/bookings/$BOOKING_ID" "" -H 'X-User-Id: alice')
expect_eq 200 "$status" "booking read"
expect_eq CONFIRMED "$(body | jq -r .status)" "booking status"
TICKET_ID=$(body | jq -r .ticketId)

echo "7-8. Ticket was issued and can be read"
status=$(request GET "/api/tickets/$TICKET_ID")
expect_eq 200 "$status" "ticket read"
expect_eq VALID "$(body | jq -r .status)" "ticket status"
QR_TOKEN=$(body | jq -r .qrToken)
status=$(request POST /api/tickets/validate "{\"qrToken\":\"$QR_TOKEN\"}")
expect_eq true "$(body | jq -r .valid)" "QR token is valid"
status=$(request GET "/api/seats/$SEAT_1")
expect_eq SOLD "$(body | jq -r .status)" "seat A-1 status"

echo "9. Cancel: book A-3 as bob and cancel"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_3}" -H 'X-User-Id: bob')
expect_eq 201 "$status" "booking created"
CANCEL_ID=$(body | jq -r .id)
status=$(request POST "/api/bookings/$CANCEL_ID/cancel" "" -H 'X-User-Id: bob')
expect_eq CANCELLED "$(body | jq -r .status)" "booking cancelled"
status=$(request GET "/api/seats/$SEAT_3/availability")
expect_eq true "$(body | jq -r .available)" "seat A-3 available again"

echo "10. 10 users book seat A-2 at the same moment"
for i in $(seq 1 10); do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/api/bookings" \
    -H 'Content-Type: application/json' -H "X-User-Id: racer-$i" -d "{\"seatId\":$SEAT_2}" >> "$TMP_DIR/race" &
done
wait
expect_eq 1 "$(grep -c '^201$' "$TMP_DIR/race" || true)" "successful bookings"
expect_eq 9 "$(grep -c '^409$' "$TMP_DIR/race" || true)" "rejected with 409"

echo "11. Errors use one JSON format"
status=$(request GET /api/events/999999999)
expect_eq 404 "$status" "unknown event"
expect_eq EVENT_NOT_FOUND "$(body | jq -r .code)" "error code"
status=$(request POST /internal/seats/1/hold "{}")
expect_eq 404 "$status" "internal API is not exposed by the gateway"

echo
echo "All checks passed. event=$EVENT_ID booking=$BOOKING_ID payment=$PAYMENT_ID ticket=$TICKET_ID"
