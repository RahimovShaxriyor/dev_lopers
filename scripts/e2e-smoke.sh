#!/usr/bin/env bash
# End-to-end smoke test through the API gateway (requires curl and jq).
#
#   ./scripts/e2e-smoke.sh                      # gateway on http://localhost:8080
#   BASE_URL=http://localhost:8090 ./scripts/e2e-smoke.sh
#
# The administrator is taken from ADMIN_EMAIL / ADMIN_PASSWORD, or from IDENTITY_ADMIN_* in ./.env.
# A fresh administrator that must change the password is handled only with E2E_ALLOW_ADMIN_RESET=1 (CI).
#
# Scenario: users register and log in -> admin makes two of them ORGANIZER -> organizer creates
#           an event and seats (the other organizer cannot change it, add seats or check its tickets; drafts
#           are hidden from others; status transitions are checked; poster fields, list filters and the card
#           summary of prices and free seats) -> user books, pays, gets a confirmed
#           booking and a ticket -> organizer checks the QR code (once: a second scan is refused). Plus security checks (401/403, other user's data, forged token,
#           refresh token rotation), idempotent payment replay, declined payment releases the booking,
#           per-user idempotency keys, cancel, refund (ticket cancelled, QR refused, seat back on sale), own lists,
#           10 parallel bookings of one seat (exactly one must win), event cancellation (unpaid bookings cancelled,
#           paid ones refunded, the 11th unpaid seat refused), account protection (block/unblock, lockout after
#           5 wrong passwords with the same answer for an unknown e-mail, common password, change-password ends
#           other sessions, audit log), the forced password change of a fresh first administrator, X-Request-Id
#           and the login rate limit. On exit (also after a failure) it cancels the events it published, so they
#           do not stay on the site; old leftovers: ./scripts/cleanup-test-events.sh.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
TMP_DIR="$(mktemp -d)"
CREATED_EVENTS=() # published by this run: cancelled on exit, so test events never stay on the live site

# Cancel this run's events that are still PUBLISHED (also after a failed check); cancelling refunds their bookings.
cleanup() {
  local exit_code=$? token id code state cancelled=0 left=()
  set +e # a failing call must not end the cleanup early
  if (( ${#CREATED_EVENTS[@]} > 0 )); then
    # a fresh admin token: the one from the start of the run may have expired (15 min)
    token=$(curl -s -X POST "$BASE_URL/api/auth/login" -H 'Content-Type: application/json' \
      -d "$(jq -nc --arg e "${ADMIN_EMAIL:-}" --arg p "${ADMIN_PASSWORD:-}" '{email: $e, password: $p}')" | jq -r '.accessToken // empty')
    token="${token:-${ADMIN:-${ORGANIZER:-}}}"
    for id in "${CREATED_EVENTS[@]}"; do
      code=$(curl -s -o "$TMP_DIR/cleanup" -w '%{http_code}' "$BASE_URL/api/events/$id" -H "Authorization: Bearer $token")
      state=$(jq -r '.status // empty' "$TMP_DIR/cleanup" 2>/dev/null)
      [[ "$code" == 200 && -n "$state" && "$state" != PUBLISHED ]] && continue
      if [[ "$code" == 200 && "$state" == PUBLISHED ]]; then
        code=$(curl -s -o /dev/null -w '%{http_code}' -X PUT "$BASE_URL/api/events/$id" \
          -H 'Content-Type: application/json' -H "Authorization: Bearer $token" \
          -d "$(jq -c '{title, description, venue, startsAt, status: "CANCELLED"}' "$TMP_DIR/cleanup")")
      fi
      if [[ "$code" == 200 && "$state" == PUBLISHED ]]; then cancelled=$((cancelled + 1)); else left+=("$id (HTTP $code)"); fi
    done
    echo "Cleanup: $cancelled test event(s) of this run cancelled"
    if (( ${#left[@]} > 0 )); then
      echo "Cleanup FAILED, maybe still published: ${left[*]} (run ./scripts/cleanup-test-events.sh)"
      (( exit_code != 0 )) || exit_code=1
    fi
  fi
  rm -rf "$TMP_DIR"
  exit "$exit_code"
}
trap cleanup EXIT

env_value() { # read KEY from ./.env without executing the file
  [[ -f .env ]] && grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true
}
ADMIN_EMAIL="${ADMIN_EMAIL:-$(env_value IDENTITY_ADMIN_EMAIL)}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-$(env_value IDENTITY_ADMIN_PASSWORD)}"
[[ -n "$ADMIN_EMAIL" && -n "$ADMIN_PASSWORD" ]] || { echo "Set ADMIN_EMAIL and ADMIN_PASSWORD"; exit 1; }

pass() { printf '  [OK]   %s\n' "$1"; }
fail() { printf '  [FAIL] %s\n' "$1"; printf '         response: %s\n' "$(cat "$TMP_DIR/body" 2>/dev/null)"; exit 1; }
expect_eq() { # expected actual message
  if [[ "$1" == "$2" ]]; then pass "$3 ($2)"; else fail "$3: expected '$1', got '$2'"; fi
}

# request METHOD PATH [BODY] [TOKEN] [extra curl args...] -> prints "<status>" and saves body to $TMP_DIR/body
request() {
  local method="$1" path="$2" body="${3:-}" token="${4:-}"
  shift 4 || shift $#
  local args=(-s -o "$TMP_DIR/body" -w '%{http_code}' -X "$method" "$BASE_URL$path" -H 'Content-Type: application/json')
  [[ -n "$body" ]] && args+=(-d "$body")
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  curl "${args[@]}" "$@"
}
body() { cat "$TMP_DIR/body"; }

register() { # email -> user id
  local status
  status=$(request POST /api/auth/register "{\"email\":\"$1\",\"password\":\"smoke-password-1\"}")
  [[ "$status" == 201 ]] || fail "register $1: HTTP $status"
  body | jq -r .id
}
login() { # email password -> saves tokens to $TMP_DIR/tokens, prints the access token
  local status
  status=$(request POST /api/auth/login "{\"email\":\"$1\",\"password\":\"$2\"}")
  [[ "$status" == 200 ]] || fail "login $1: HTTP $status"
  cp "$TMP_DIR/body" "$TMP_DIR/tokens"
  body | jq -r .accessToken
}

# ISO-8601 time 7 days ahead (BSD date on macOS, GNU date on Linux)
STARTS_AT="$(date -u -v+7d +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -d '+7 days' +%Y-%m-%dT%H:%M:%SZ)"
RUN_ID="$(date +%s)"

echo "Gateway: $BASE_URL"

echo "00. Correlation id"
request_id=$(curl -s -o /dev/null -D - -H 'X-Request-Id: smoke-'"$RUN_ID" "$BASE_URL/api/events?page=0&size=1" \
  | tr -d '\r' | awk -F': ' 'tolower($1) == "x-request-id" {print $2}')
expect_eq "smoke-$RUN_ID" "$request_id" "the gateway returns the X-Request-Id it was given"
request_id=$(curl -s -o /dev/null -D - "$BASE_URL/api/bookings/1" | tr -d '\r' | awk -F': ' 'tolower($1) == "x-request-id" {print $2}')
[[ "$request_id" =~ ^[0-9a-f-]{36}$ ]] && pass "without one it makes one, also for its own 401 ($request_id)" || fail "no X-Request-Id on a 401: '$request_id'"

echo "0. Users and roles"
ALICE_EMAIL="alice-$RUN_ID@example.com"
ALICE_ID=$(register "$ALICE_EMAIL"); pass "alice registered"
BOB_ID=$(register "bob-$RUN_ID@example.com"); pass "bob registered"
ORG_ID=$(register "organizer-$RUN_ID@example.com"); pass "organizer registered"
ORG2_ID=$(register "organizer2-$RUN_ID@example.com"); pass "second organizer registered"
ALICE=$(login "$ALICE_EMAIL" smoke-password-1); cp "$TMP_DIR/tokens" "$TMP_DIR/alice-tokens"
BOB=$(login "bob-$RUN_ID@example.com" smoke-password-1)
ADMIN=$(login "$ADMIN_EMAIL" "$ADMIN_PASSWORD"); pass "admin logged in"
if [[ "$(jq -r '.mustChangePassword // false' "$TMP_DIR/tokens")" == true ]]; then
  # Changing the password back to the known .env value would cancel the forced change: only on a throwaway system.
  [[ "${E2E_ALLOW_ADMIN_RESET:-}" == 1 ]] || { echo "The administrator must change the password first. On a throwaway" \
    "test system run with E2E_ALLOW_ADMIN_RESET=1 (the script then changes it and back)."; exit 1; }
  # A fresh system (CI): the first administrator must replace the password from .env before anything else.
  # The script changes it and then changes it back, so the value in .env keeps working for the next runs.
  status=$(request GET "/api/bookings?page=0" "" "$ADMIN")
  expect_eq "403 PASSWORD_CHANGE_REQUIRED" "$status $(body | jq -r .code)" "the first administrator must change the password first"
  status=$(request GET /api/users/me "" "$ADMIN")
  expect_eq "200 true" "$status $(body | jq -r .mustChangePassword)" "/api/users/me works and shows the flag"
  change_body() { jq -nc --arg c "$1" --arg n "$2" '{currentPassword: $c, newPassword: $n}'; }
  status=$(request POST /api/auth/change-password "$(change_body "$ADMIN_PASSWORD" "$ADMIN_PASSWORD")" "$ADMIN")
  expect_eq PASSWORD_UNCHANGED "$(body | jq -r .code)" "the password from .env cannot be kept ($status)"
  status=$(request POST /api/auth/change-password "$(change_body "$ADMIN_PASSWORD" "$ADMIN_PASSWORD-smoke")" "$ADMIN")
  expect_eq "200 false" "$status $(body | jq -r .mustChangePassword)" "the administrator changed the password"
  status=$(request POST /api/auth/change-password "$(change_body "$ADMIN_PASSWORD-smoke" "$ADMIN_PASSWORD")" "$(body | jq -r .accessToken)")
  expect_eq 200 "$status" "... and changed it back to the value in .env (test only)"
  ADMIN=$(body | jq -r .accessToken)
fi
status=$(request PUT "/api/users/$ORG_ID/roles" '{"roles":["ORGANIZER"]}' "$ALICE")
expect_eq 403 "$status" "a USER cannot give roles"
status=$(request PUT "/api/users/$ORG_ID/roles" '{"roles":["ORGANIZER"]}' "$ADMIN")
expect_eq 200 "$status" "admin made the organizer"
ORGANIZER=$(login "organizer-$RUN_ID@example.com" smoke-password-1)
status=$(request PUT "/api/users/$ORG2_ID/roles" '{"roles":["ORGANIZER"]}' "$ADMIN")
expect_eq 200 "$status" "admin made the second organizer"
ORGANIZER2=$(login "organizer2-$RUN_ID@example.com" smoke-password-1)
status=$(request GET /api/users/me "" "$ALICE")
expect_eq "$ALICE_ID" "$(body | jq -r .id)" "/api/users/me"

echo "1. Create event"
event_body="{\"title\":\"Smoke Test Concert $RUN_ID\",\"description\":\"e2e\",\"venue\":\"Tashkent\",\"startsAt\":\"$STARTS_AT\",\"status\":\"PUBLISHED\"}"
status=$(request POST /api/events "$event_body")
expect_eq 401 "$status" "without a token"
status=$(request POST /api/events "$event_body" "$ALICE")
expect_eq 403 "$status" "a USER cannot create events"
status=$(request POST /api/events "$event_body" "$ORGANIZER")
expect_eq 201 "$status" "event created by the organizer"
EVENT_ID=$(body | jq -r .id); CREATED_EVENTS+=("$EVENT_ID")
status=$(request PUT "/api/events/$EVENT_ID" "${event_body/Smoke Test Concert/Hijacked}" "$ORGANIZER2")
expect_eq 404 "$status" "another organizer cannot change the event"
expect_eq EVENT_NOT_FOUND "$(body | jq -r .code)" "error code"
status=$(request PUT "/api/events/$EVENT_ID" "${event_body/\"PUBLISHED\"/\"DRAFT\"}" "$ORGANIZER")
expect_eq 409 "$status" "PUBLISHED cannot go back to DRAFT"
expect_eq EVENT_STATUS_TRANSITION_INVALID "$(body | jq -r .code)" "error code"
status=$(request PUT "/api/events/$EVENT_ID" "${event_body/\"PUBLISHED\"/\"COMPLETED\"}" "$ORGANIZER")
expect_eq EVENT_NOT_STARTED "$(body | jq -r .code)" "COMPLETED only after the start ($status)"
status=$(request POST /api/events "${event_body/\"PUBLISHED\"/\"CANCELLED\"}" "$ORGANIZER")
expect_eq 409 "$status" "a new event cannot start CANCELLED"
status=$(request PUT "/api/events/$EVENT_ID" "$event_body" "$ADMIN")
expect_eq 200 "$status" "an admin can change any event"

echo "1b. Draft is visible only to its organizer"
status=$(request POST /api/events "${event_body/\"PUBLISHED\"/\"DRAFT\"}" "$ORGANIZER")
expect_eq 201 "$status" "draft created"
DRAFT_ID=$(body | jq -r .id); CREATED_EVENTS+=("$DRAFT_ID")
status=$(request GET "/api/events/$DRAFT_ID")
expect_eq 404 "$status" "anonymous visitor does not see the draft"
status=$(request GET "/api/events/$DRAFT_ID" "" "$ORGANIZER2")
expect_eq 404 "$status" "another organizer does not see the draft"
status=$(request GET "/api/events/$DRAFT_ID" "" "$ORGANIZER")
expect_eq DRAFT "$(body | jq -r .status)" "the organizer sees own draft ($status)"
status=$(request GET "/api/events?status=DRAFT&size=100")
expect_eq 0 "$(body | jq "[.items[] | select(.id == $DRAFT_ID)] | length")" "draft is not listed for anonymous visitors"
status=$(request POST /api/seats "{\"eventId\":$DRAFT_ID,\"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":100}]}" "$ORGANIZER")
expect_eq 201 "$status" "the organizer adds seats to own draft"
status=$(request GET "/api/seats?eventId=$DRAFT_ID")
expect_eq 404 "$status" "anonymous visitor does not see the draft's seats"
status=$(request GET "/api/seats?eventId=$DRAFT_ID" "" "$ORGANIZER")
expect_eq 1 "$(body | jq length)" "the organizer sees own draft's seats ($status)"
status=$(request PUT "/api/events/$DRAFT_ID" "$event_body" "$ORGANIZER")
expect_eq PUBLISHED "$(body | jq -r .status)" "draft published ($status)"
status=$(request GET "/api/events/$DRAFT_ID")
expect_eq 200 "$status" "published event is public"

echo "2. Add 3 seats (150 000 UZS = 15000000 tiyin)"
status=$(request POST /api/seats "{\"eventId\":$EVENT_ID,\"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":15000000},{\"rowLabel\":\"A\",\"seatNumber\":2,\"priceMinor\":15000000},{\"rowLabel\":\"A\",\"seatNumber\":3,\"priceMinor\":15000000}]}" "$ORGANIZER")
expect_eq 201 "$status" "seats created"
SEAT_1=$(body | jq -r '.[0].id'); SEAT_2=$(body | jq -r '.[1].id'); SEAT_3=$(body | jq -r '.[2].id')

status=$(request POST /api/seats "{\"eventId\":$EVENT_ID,\"seats\":[{\"rowLabel\":\"Z\",\"seatNumber\":1,\"priceMinor\":100}]}" "$ORGANIZER2")
expect_eq 404 "$status" "another organizer cannot add seats"

echo "3. List available seats"
status=$(request GET "/api/seats?eventId=$EVENT_ID&availableOnly=true")
expect_eq 200 "$status" "available seats listed"
expect_eq 3 "$(body | jq length)" "available seat count"

echo "3b. Poster fields, list filters and the price/seat summary of cards"
POSTER_CITY="SmokeCity$RUN_ID"
poster_body=$(jq -nc --arg t "Smoke Poster $RUN_ID" --arg s "$STARTS_AT" --arg c "$POSTER_CITY" --arg a "Smoke DJ $RUN_ID" \
  '{title: $t, venue: "Club", startsAt: $s, status: "PUBLISHED", imageUrl: "/images/events/smoke.webp",
    category: "CLUB", lineup: [$a, "Guest"], ageLimit: 18, city: $c, tags: ["Techno"]}')
status=$(request POST /api/events "$(jq -c '.imageUrl = "javascript:alert(1)"' <<<"$poster_body")" "$ORGANIZER")
expect_eq "400 true" "$status $(body | jq '.errors.imageUrl != null')" "an image URL other than /path or https:// is refused"
status=$(request POST /api/events "$(jq -c '.lineup = [range(21) | "Artist \(.)"]' <<<"$poster_body")" "$ORGANIZER")
expect_eq "400 true" "$status $(body | jq '.errors.lineup != null')" "more than 20 artists are refused"
status=$(request POST /api/events "$poster_body" "$ORGANIZER")
expect_eq "201 CLUB 18 techno" "$status $(body | jq -r '"\(.category) \(.ageLimit) \(.tags[0])"')" "event with poster fields created"
POSTER_ID=$(body | jq -r .id); CREATED_EVENTS+=("$POSTER_ID")
status=$(request POST /api/events "$(jq -c '.status = "DRAFT"' <<<"$poster_body")" "$ORGANIZER")
POSTER_DRAFT=$(body | jq -r .id); CREATED_EVENTS+=("$POSTER_DRAFT")
expect_eq 201 "$status" "a draft in the same city"
status=$(request GET "/api/events?city=$POSTER_CITY&category=CLUB,JAZZ&upcoming=true")
expect_eq "200 $POSTER_ID" "$status $(body | jq -r '[.items[].id] | join(",")')" "filter by city + category + upcoming (the draft is hidden)"
status=$(request GET "/api/events?city=$POSTER_CITY&category=JAZZ")
expect_eq 0 "$(body | jq .totalElements)" "another category finds nothing ($status)"
status=$(request GET "/api/events?q=smoke%20dj%20$RUN_ID")
expect_eq "$POSTER_ID" "$(body | jq -r '[.items[].id] | join(",")')" "text search finds the event by an artist name ($status)"
FROM_AT="$(date -u -v+8d +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -d '+8 days' +%Y-%m-%dT%H:%M:%SZ)"
status=$(request GET "/api/events?city=$POSTER_CITY&from=$FROM_AT")
expect_eq 0 "$(body | jq .totalElements)" "an event before 'from' is not listed ($status)"
status=$(request GET "/api/events?from=$FROM_AT&to=$STARTS_AT")
expect_eq "400 INVALID_DATE_RANGE" "$status $(body | jq -r .code)" "'from' must be before 'to'"
status=$(request POST /api/seats "{\"eventId\":$POSTER_ID,\"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":20000000},{\"rowLabel\":\"A\",\"seatNumber\":2,\"priceMinor\":30000000}]}" "$ORGANIZER")
expect_eq 201 "$status" "two seats with different prices"
status=$(request POST /api/seats "{\"eventId\":$POSTER_DRAFT,\"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":100}]}" "$ORGANIZER")
expect_eq 201 "$status" "a seat in the draft"
status=$(request GET "/api/seats/summary?eventIds=$POSTER_ID,$EVENT_ID,$POSTER_DRAFT")
expect_eq "200 2" "$status $(body | jq length)" "summary of three events: the draft is left out for a visitor"
expect_eq "20000000 30000000 UZS 2 2" "$(body | jq -r ".[] | select(.eventId == $POSTER_ID) | \"\(.minPriceMinor) \(.maxPriceMinor) \(.currency) \(.totalSeats) \(.availableSeats)\"")" "prices and free seats of the poster event"
expect_eq "3 3" "$(body | jq -r ".[] | select(.eventId == $EVENT_ID) | \"\(.totalSeats) \(.availableSeats)\"")" "free seats of the main event"
status=$(request GET "/api/seats/summary?eventIds=$POSTER_ID,$POSTER_DRAFT" "" "$ORGANIZER")
expect_eq "200 2" "$status $(body | jq length)" "the organizer also gets the summary of own draft"

echo "4. Book seat A-1 as alice"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_1}")
expect_eq 401 "$status" "booking without a token"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_1}" "$ALICE")
expect_eq 201 "$status" "booking created"
BOOKING_ID=$(body | jq -r .id)
expect_eq PENDING "$(body | jq -r .status)" "booking status"
expect_eq 15000000 "$(body | jq -r .amountMinor)" "booking amount"

echo "5. Pay (mock provider)"
PAY_KEY="smoke-$RUN_ID"
status=$(request POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" "$BOB" -H "Idempotency-Key: bob-$PAY_KEY")
expect_eq 404 "$status" "bob cannot pay for alice's booking"
status=$(request POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" "$ALICE" -H "Idempotency-Key: $PAY_KEY")
expect_eq 201 "$status" "payment created"
PAYMENT_ID=$(body | jq -r .id)
expect_eq SUCCESS "$(body | jq -r .status)" "payment status"
expect_eq true "$(body | jq -r .bookingConfirmed)" "booking confirmed by payment"

echo "   Same Idempotency-Key again -> same payment, no second charge"
status=$(request POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" "$ALICE" -H "Idempotency-Key: $PAY_KEY")
expect_eq 200 "$status" "idempotent replay"
expect_eq "$PAYMENT_ID" "$(body | jq -r .id)" "same payment id"

echo "6. Booking is CONFIRMED"
status=$(request GET "/api/bookings/$BOOKING_ID" "" "$BOB" -H "X-User-Id: $ALICE_ID")
expect_eq 404 "$status" "bob cannot read alice's booking, even with a forged X-User-Id"
status=$(request GET "/api/bookings/$BOOKING_ID" "" "$ALICE")
expect_eq 200 "$status" "booking read"
expect_eq CONFIRMED "$(body | jq -r .status)" "booking status"
TICKET_ID=$(body | jq -r .ticketId)

echo "7-8. Ticket was issued and can be read"
status=$(request GET "/api/tickets/$TICKET_ID" "" "$BOB")
expect_eq 404 "$status" "bob cannot read alice's ticket"
status=$(request GET "/api/tickets/$TICKET_ID" "" "$ALICE")
expect_eq 200 "$status" "ticket read"
expect_eq VALID "$(body | jq -r .status)" "ticket status"
QR_TOKEN=$(body | jq -r .qrToken)
SCAN="{\"qrToken\":\"$QR_TOKEN\",\"eventId\":$EVENT_ID}"
status=$(request POST /api/tickets/validate "$SCAN" "$ALICE")
expect_eq 403 "$status" "a USER cannot check tickets"
status=$(request POST /api/tickets/validate "$SCAN" "$ORGANIZER2")
expect_eq 403 "$status" "another organizer cannot check (and use up) this ticket"
status=$(request POST /api/tickets/validate "{\"qrToken\":\"$QR_TOKEN\",\"eventId\":$DRAFT_ID}" "$ORGANIZER")
expect_eq WRONG_EVENT "$(body | jq -r .reason)" "ticket of the organizer's other event is refused"
status=$(request POST /api/tickets/validate "$SCAN" "$ORGANIZER")
expect_eq 200 "$status" "first scan"
expect_eq true "$(body | jq -r .valid)" "first scan lets the ticket in"
FIRST_USED_AT=$(body | jq -r .usedAt)
status=$(request POST /api/tickets/validate "$SCAN" "$ORGANIZER")
expect_eq false "$(body | jq -r .valid)" "second scan is refused"
expect_eq TICKET_ALREADY_USED "$(body | jq -r .reason)" "second scan reason"
expect_eq "$FIRST_USED_AT" "$(body | jq -r .usedAt)" "second scan reports the first scan time"
status=$(request GET "/api/tickets/$TICKET_ID" "" "$ALICE")
expect_eq USED "$(body | jq -r .status)" "ticket status after the scan"
expect_eq "$QR_TOKEN" "$(body | jq -r .qrToken)" "owner still sees the same QR"
status=$(request GET "/api/seats/$SEAT_1")
expect_eq SOLD "$(body | jq -r .status)" "seat A-1 status"

echo "9. Cancel: book A-3 as bob and cancel"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_3}" "$BOB")
expect_eq 201 "$status" "booking created"
CANCEL_ID=$(body | jq -r .id)
status=$(request POST "/api/bookings/$CANCEL_ID/cancel" "" "$ALICE")
expect_eq 404 "$status" "alice cannot cancel bob's booking"
status=$(request POST "/api/bookings/$CANCEL_ID/cancel" "" "$BOB")
expect_eq CANCELLED "$(body | jq -r .status)" "booking cancelled"
status=$(request GET "/api/seats/$SEAT_3/availability")
expect_eq true "$(body | jq -r .available)" "seat A-3 available again"

echo "9b. Declined card: payment FAILED, the booking is released again (cancel works); keys are per user"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_3}" "$BOB")
expect_eq 201 "$status" "booking created"
DECLINED_BOOKING=$(body | jq -r .id)
# bob sends the same Idempotency-Key as alice: a different user's key never returns or blocks her payment
status=$(request POST /api/payments "{\"bookingId\":$DECLINED_BOOKING,\"cardToken\":\"tok_fail\"}" "$BOB" -H "Idempotency-Key: $PAY_KEY")
expect_eq 201 "$status" "same key from another user creates a new payment"
expect_eq FAILED "$(body | jq -r .status)" "declined payment status"
expect_eq CARD_DECLINED "$(body | jq -r .failureReason)" "declined payment reason"
[[ "$(body | jq -r .id)" != "$PAYMENT_ID" ]] && pass "not alice's payment" || fail "bob got alice's payment"
status=$(request GET "/api/bookings/$DECLINED_BOOKING" "" "$BOB")
expect_eq PENDING "$(body | jq -r .status)" "booking still payable after the decline"
expect_eq null "$(body | jq -r .paymentId)" "failed payment released from the booking"
status=$(request POST "/api/bookings/$DECLINED_BOOKING/cancel" "" "$BOB")
expect_eq CANCELLED "$(body | jq -r .status)" "booking cancelled after the declined payment"

echo "9c. Refund: a used ticket cannot be refunded; bob buys A-3 and gets the money back"
status=$(request POST "/api/bookings/$BOOKING_ID/refund" "" "$BOB")
expect_eq 404 "$status" "bob cannot refund alice's booking"
status=$(request POST "/api/bookings/$BOOKING_ID/refund" "" "$ALICE")
expect_eq TICKET_ALREADY_USED "$(body | jq -r .code)" "a ticket used at the entrance is not refunded ($status)"
status=$(request GET "/api/bookings/$BOOKING_ID" "" "$ALICE")
expect_eq CONFIRMED "$(body | jq -r .status)" "alice's booking stays CONFIRMED"
status=$(request POST /api/bookings "{\"seatId\":$SEAT_3}" "$BOB")
expect_eq 201 "$status" "bob books A-3"
REFUND_BOOKING=$(body | jq -r .id)
status=$(request POST "/api/bookings/$REFUND_BOOKING/refund" "" "$BOB")
expect_eq BOOKING_NOT_REFUNDABLE "$(body | jq -r .code)" "an unpaid booking cannot be refunded ($status)"
status=$(request POST /api/payments "{\"bookingId\":$REFUND_BOOKING,\"cardToken\":\"tok_success\"}" "$BOB" -H "Idempotency-Key: refund-$RUN_ID")
expect_eq SUCCESS "$(body | jq -r .status)" "bob paid ($status)"
REFUND_PAYMENT=$(body | jq -r .id)
status=$(request GET "/api/bookings/$REFUND_BOOKING" "" "$BOB")
REFUND_TICKET=$(body | jq -r .ticketId)
status=$(request GET "/api/tickets/$REFUND_TICKET" "" "$BOB")
REFUND_QR=$(body | jq -r .qrToken)
status=$(request POST "/api/bookings/$REFUND_BOOKING/refund" "" "$BOB")
expect_eq 200 "$status" "refund accepted"
expect_eq REFUNDED "$(body | jq -r .status)" "booking status after the refund"
expect_eq USER_REQUEST "$(body | jq -r .refundReason)" "refund reason"
status=$(request POST "/api/bookings/$REFUND_BOOKING/refund" "" "$BOB")
expect_eq REFUNDED "$(body | jq -r .status)" "a second refund request changes nothing ($status)"
status=$(request GET "/api/payments/$REFUND_PAYMENT" "" "$BOB")
expect_eq REFUNDED "$(body | jq -r .status)" "payment refunded"
status=$(request GET "/api/tickets/$REFUND_TICKET" "" "$BOB")
expect_eq CANCELLED "$(body | jq -r .status)" "ticket cancelled"
status=$(request POST /api/tickets/validate "{\"qrToken\":\"$REFUND_QR\",\"eventId\":$EVENT_ID}" "$ORGANIZER")
expect_eq TICKET_CANCELLED "$(body | jq -r .reason)" "the refunded ticket's QR is refused ($status)"
status=$(request GET "/api/seats/$SEAT_3/availability")
expect_eq true "$(body | jq -r .available)" "seat A-3 is on sale again"

echo "9d. Own lists (paged, newest first, only own)"
status=$(request GET "/api/bookings?size=100" "" "$BOB")
expect_eq 200 "$status" "bob's bookings listed"
expect_eq 0 "$(body | jq --arg bob "$BOB_ID" '[.items[] | select(.userId != $bob)] | length')" "only bob's own bookings"
expect_eq "$REFUND_BOOKING" "$(body | jq '.items[0].id')" "newest booking first"
status=$(request GET "/api/tickets?size=100" "" "$BOB")
expect_eq 1 "$(body | jq "[.items[] | select(.id == \"$REFUND_TICKET\")] | length")" "bob's ticket listed ($status)"
status=$(request GET "/api/tickets?size=100" "" "$ALICE")
expect_eq 0 "$(body | jq "[.items[] | select(.id == \"$REFUND_TICKET\")] | length")" "alice does not see bob's ticket"
status=$(request GET "/api/payments?size=100" "" "$BOB")
expect_eq 1 "$(body | jq "[.items[] | select(.id == $REFUND_PAYMENT)] | length")" "bob's payment listed ($status)"
status=$(request GET "/api/bookings?size=101" "" "$BOB")
expect_eq 400 "$status" "page size is limited to 100"

echo "10. 10 parallel bookings of seat A-2 (alice and bob, 5 each)"
for i in $(seq 1 10); do
  token=$([[ $((i % 2)) == 0 ]] && echo "$ALICE" || echo "$BOB")
  curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/api/bookings" -H 'Content-Type: application/json' \
    -H "Authorization: Bearer $token" -d "{\"seatId\":$SEAT_2}" >> "$TMP_DIR/race" &
done
wait
expect_eq 1 "$(grep -c '^201$' "$TMP_DIR/race" || true)" "successful bookings"
expect_eq 9 "$(grep -c '^409$' "$TMP_DIR/race" || true)" "rejected with 409"

echo "11. Errors use one JSON format"
status=$(request GET /api/events/999999999)
expect_eq 404 "$status" "unknown event"
expect_eq EVENT_NOT_FOUND "$(body | jq -r .code)" "error code"
status=$(request POST /internal/seats/1/hold "{}" "$ADMIN")
expect_eq 404 "$status" "internal API is not exposed by the gateway"

echo "12. Token checks"
FORGED="$(printf '%s' "$ALICE" | cut -d. -f1-2).c2lnbmF0dXJl"
status=$(request GET "/api/bookings/$BOOKING_ID" "" "$FORGED")
expect_eq 401 "$status" "token with a forged signature"
expect_eq INVALID_TOKEN "$(body | jq -r .code)" "error code"
OLD_REFRESH=$(jq -r .refreshToken "$TMP_DIR/alice-tokens")
status=$(request POST /api/auth/refresh "{\"refreshToken\":\"$OLD_REFRESH\"}")
expect_eq 200 "$status" "refresh gives new tokens"
NEW_REFRESH=$(body | jq -r .refreshToken)
status=$(request GET "/api/bookings/$BOOKING_ID" "" "$(body | jq -r .accessToken)")
expect_eq 200 "$status" "new access token works"
echo "   waiting 6 s: a reuse within 5 s counts as a parallel refresh of the same browser (two tabs)"
sleep 6
status=$(request POST /api/auth/refresh "{\"refreshToken\":\"$OLD_REFRESH\"}")
expect_eq 401 "$status" "old refresh token used again (theft)"
status=$(request POST /api/auth/refresh "{\"refreshToken\":\"$NEW_REFRESH\"}")
expect_eq 401 "$status" "after theft the whole token family is revoked"

echo "13. Event cancellation: unpaid bookings cancelled, paid ones refunded, at most 10 unpaid seats per user"
status=$(request POST /api/events "${event_body/Smoke Test Concert/Smoke Cancelled}" "$ORGANIZER")
expect_eq 201 "$status" "event to cancel created"
CANCEL_EVENT=$(body | jq -r .id); CREATED_EVENTS+=("$CANCEL_EVENT")
cancel_seats=$(seq 1 12 | jq -sc 'map({rowLabel: "C", seatNumber: ., priceMinor: 5000000})')
status=$(request POST /api/seats "{\"eventId\":$CANCEL_EVENT,\"seats\":$cancel_seats}" "$ORGANIZER")
expect_eq 201 "$status" "12 seats created"
CANCEL_SEATS=($(body | jq -r '.[].id'))
for i in $(seq 0 9); do
  status=$(request POST /api/bookings "{\"seatId\":${CANCEL_SEATS[$i]}}" "$BOB")
  [[ "$status" == 201 ]] || fail "bob's unpaid booking $((i + 1)) ($status)"
done
pass "bob holds 10 unpaid seats"
status=$(request POST /api/bookings "{\"seatId\":${CANCEL_SEATS[10]}}" "$BOB")
expect_eq 409 "$status" "the 11th unpaid seat of one event is refused"
expect_eq BOOKING_LIMIT_REACHED "$(body | jq -r .code)" "error code"
BOB_PENDING=$(request GET "/api/bookings?size=1" "" "$BOB" >/dev/null; body | jq -r '.items[0].id')
status=$(request POST /api/bookings "{\"seatId\":${CANCEL_SEATS[11]}}" "$ALICE")
expect_eq 201 "$status" "alice books the last seat"
PAID_BOOKING=$(body | jq -r .id)
status=$(request POST /api/payments "{\"bookingId\":$PAID_BOOKING,\"cardToken\":\"tok_success\"}" "$ALICE" -H "Idempotency-Key: cancel-$RUN_ID")
expect_eq SUCCESS "$(body | jq -r .status)" "alice paid ($status)"
PAID_PAYMENT=$(body | jq -r .id)
status=$(request GET "/api/bookings/$PAID_BOOKING" "" "$ALICE")
PAID_TICKET=$(body | jq -r .ticketId)
status=$(request GET "/api/tickets/$PAID_TICKET" "" "$ALICE")
PAID_QR=$(body | jq -r .qrToken)
status=$(request PUT "/api/events/$CANCEL_EVENT" "${event_body/\"PUBLISHED\"/\"CANCELLED\"}" "$ORGANIZER")
expect_eq CANCELLED "$(body | jq -r .status)" "organizer cancelled the event ($status)"
echo "   waiting for booking-service to close the bookings (job every 30 s)"
for attempt in $(seq 1 40); do
  request GET "/api/bookings/$PAID_BOOKING" "" "$ALICE" >/dev/null
  [[ "$(body | jq -r .status)" == REFUNDED ]] && break
  sleep 2
done
expect_eq REFUNDED "$(body | jq -r .status)" "alice's paid booking refunded"
expect_eq EVENT_CANCELLED "$(body | jq -r .refundReason)" "refund reason"
status=$(request GET "/api/bookings/$BOB_PENDING" "" "$BOB")
expect_eq CANCELLED "$(body | jq -r .status)" "bob's unpaid booking cancelled"
status=$(request GET "/api/payments/$PAID_PAYMENT" "" "$ALICE")
expect_eq REFUNDED "$(body | jq -r .status)" "alice's money refunded"
status=$(request GET "/api/tickets/$PAID_TICKET" "" "$ALICE")
expect_eq CANCELLED "$(body | jq -r .status)" "alice's ticket cancelled"
status=$(request POST /api/tickets/validate "{\"qrToken\":\"$PAID_QR\",\"eventId\":$CANCEL_EVENT}" "$ORGANIZER")
expect_eq TICKET_CANCELLED "$(body | jq -r .reason)" "the cancelled event's ticket is refused at the entrance ($status)"
status=$(request POST /api/bookings "{\"seatId\":${CANCEL_SEATS[0]}}" "$ALICE")
expect_eq EVENT_NOT_BOOKABLE "$(body | jq -r .code)" "seats of a cancelled event cannot be booked ($status)"

echo "13b. Account protection: block, lockout, common password, change-password, audit log"
echo "   waiting 10 s so the login limit (per IP) has room for the next checks"
sleep 10
CAROL_EMAIL="carol-$RUN_ID@example.com"
CAROL_ID=$(register "$CAROL_EMAIL"); pass "carol registered"
CAROL=$(login "$CAROL_EMAIL" smoke-password-1); cp "$TMP_DIR/tokens" "$TMP_DIR/carol-tokens"
status=$(request POST "/api/users/$CAROL_ID/block" "" "$ALICE")
expect_eq 403 "$status" "a USER cannot block"
status=$(request POST "/api/users/$CAROL_ID/block" "" "$ADMIN")
expect_eq BLOCKED "$(body | jq -r .status)" "admin blocked carol ($status)"
status=$(request POST /api/auth/login "{\"email\":\"$CAROL_EMAIL\",\"password\":\"smoke-password-1\"}")
expect_eq ACCOUNT_BLOCKED "$(body | jq -r .code)" "a blocked user cannot log in ($status)"
status=$(request POST /api/auth/refresh "{\"refreshToken\":\"$(jq -r .refreshToken "$TMP_DIR/carol-tokens")\"}")
expect_eq 401 "$status" "the block ended carol's session"
status=$(request POST "/api/users/$CAROL_ID/unblock" "" "$ADMIN")
expect_eq ACTIVE "$(body | jq -r .status)" "admin unblocked carol ($status)"
CAROL=$(login "$CAROL_EMAIL" smoke-password-1); cp "$TMP_DIR/tokens" "$TMP_DIR/carol-tokens"; pass "carol logs in again"

status=$(request POST /api/auth/change-password '{"currentPassword":"smoke-password-1","newPassword":"password1"}' "$CAROL")
expect_eq PASSWORD_TOO_COMMON "$(body | jq -r .code)" "a common password is refused ($status)"
status=$(request POST /api/auth/change-password '{"currentPassword":"smoke-password-1","newPassword":"smoke-password-1"}' "$CAROL")
expect_eq PASSWORD_UNCHANGED "$(body | jq -r .code)" "the new password must differ from the current one ($status)"
status=$(request POST /api/auth/change-password '{"currentPassword":"smoke-password-1","newPassword":"smoke-password-2"}' "$CAROL")
expect_eq 200 "$status" "carol changed her password"
status=$(request POST /api/auth/refresh "{\"refreshToken\":\"$(jq -r .refreshToken "$TMP_DIR/carol-tokens")\"}")
expect_eq 401 "$status" "the password change ended carol's other session"

for i in 1 2 3 4 5; do
  request POST /api/auth/login "{\"email\":\"$CAROL_EMAIL\",\"password\":\"wrong-$i\"}" > /dev/null
done
status=$(request POST /api/auth/login "{\"email\":\"$CAROL_EMAIL\",\"password\":\"smoke-password-2\"}")
expect_eq ACCOUNT_LOCKED "$(body | jq -r .code)" "after 5 wrong passwords even the right one is refused ($status)"
LOCKED_DETAIL="$(body | jq -r .detail)"
echo "   waiting 5 s (login limit per IP)"
sleep 5
GHOST_EMAIL="ghost-$RUN_ID@example.com"
for i in 1 2 3 4 5; do
  status=$(request POST /api/auth/login "{\"email\":\"$GHOST_EMAIL\",\"password\":\"wrong-$i\"}")
done
expect_eq INVALID_CREDENTIALS "$(body | jq -r .code)" "unknown e-mail: wrong password ($status)"
status=$(request POST /api/auth/login "{\"email\":\"$GHOST_EMAIL\",\"password\":\"wrong-6\"}")
expect_eq "ACCOUNT_LOCKED $LOCKED_DETAIL" "$(body | jq -r '.code + " " + .detail')" "an unknown e-mail gets exactly the same lock answer ($status)"

ADMIN_ID=$(request GET /api/users/me "" "$ADMIN" > /dev/null; body | jq -r .id)
status=$(request GET "/api/admin/audit?actor=$ADMIN_ID&action=USER_BLOCKED&size=5" "" "$ADMIN")
expect_eq "$CAROL_ID" "$(body | jq -r '.items[0].targetId')" "audit log: admin blocked carol ($status)"
status=$(request GET "/api/admin/audit?actor=$CAROL_ID&action=PASSWORD_CHANGED" "" "$ADMIN")
expect_eq 1 "$(body | jq -r '.totalElements')" "audit log: carol changed her password ($status)"
status=$(request GET "/api/admin/audit?action=ROLES_CHANGED&size=100" "" "$ADMIN")
expect_eq "$ORG_ID" "$(body | jq -r --arg id "$ORG_ID" '[.items[] | select(.targetId == $id)][0].targetId')" "audit log: the organizer role ($status)"
status=$(request GET /api/admin/audit "" "$ALICE")
expect_eq 403 "$status" "the audit log is only for admins"
status=$(request GET "/api/admin/audit?actor=not-a-uuid" "" "$ADMIN")
expect_eq "400 A request parameter has an invalid value" "$status $(body | jq -r .detail)" "a bad filter gets a fixed text"

echo "14. Login rate limit (per IP)"
echo "   waiting 10 s so the login limit refills"
sleep 10
LIMIT_EMAIL="limit-$RUN_ID@example.com" # its own e-mail: the account lockout must not be mistaken for the IP limit
for i in $(seq 1 40); do
  curl -s -o "$TMP_DIR/limit-body" -w '%{http_code}\n' -X POST "$BASE_URL/api/auth/login" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$LIMIT_EMAIL\",\"password\":\"wrong-password\"}" >> "$TMP_DIR/limit"
  jq -r .code "$TMP_DIR/limit-body" >> "$TMP_DIR/limit-codes" 2>/dev/null || true
done
limited=$(grep -c '^RATE_LIMITED$' "$TMP_DIR/limit-codes" || true)
if (( limited > 0 )); then pass "too many logins are rejected with 429 RATE_LIMITED ($limited of 40)"; else fail "no RATE_LIMITED after 40 logins"; fi
echo "   waiting 10 s so the login limit refills for the next run"
sleep 10

echo
echo "All checks passed. event=$EVENT_ID booking=$BOOKING_ID payment=$PAYMENT_ID ticket=$TICKET_ID"
