#!/usr/bin/env bash
# Resilience check: switches off one component at a time and shows what keeps working.
#
#   ./scripts/resilience-check.sh                          # every component (~20-25 min)
#   ./scripts/resilience-check.sh --only payment-service   # one component (~1-2 min)
#   ./scripts/resilience-check.sh --quick                  # only the 6 services + redis, no recovery probes
#
# Needs: docker compose, curl, and jq (or python3 when jq is missing). Works with the bash 3.2 of macOS.
# The stack must already run and be healthy (docker compose up -d --build --wait).
#
# For each component: docker compose stop <c> -> wait STOP_WAIT s -> probes through the gateway and the web site ->
# docker compose start <c> -> wait until healthy -> probes again until everything answers (recovery) -> next one.
# Probes: list events, event details, free seats, seat summary, login, refresh, /users/me with an existing token,
# create booking, pay (tok_success), my tickets, check a QR code (organizer), home page, /api through the web site.
# Each probe: HTTP code + latency; cell = OK | SLOW | 503 | DOWN (no connection) | TIMEOUT | FAIL <code> | - (skipped).
# A payment that got an error during the outage is followed after the restart until it ends (paid with a ticket,
# not charged, or refunded); "НЕ завершилась" = money or seat left in between.
# Verdict per component: a probe outside the expected impact must stay OK; an affected probe must fail fast with a
# 503 problem (code field), never 500/504/401 or after more than HANG_MS.
#
# Test data: a user and an organizer are registered at the start (the administrator from ./.env is logged in once,
# only to give the ORGANIZER role; the password is never printed), the organizer publishes the event
# "Resilience Check <n>" with seats. On exit (also on Ctrl-C or a failure) every stopped component is started again,
# the script waits until the whole stack is healthy and cancels its event (paid bookings are refunded by the
# booking-service job). Leftovers of an aborted run: ./scripts/cleanup-test-events.sh.
#
# Environment: BASE_URL (default http://localhost:$GATEWAY_HOST_PORT from .env), WEB_URL (default
# http://localhost:$WEB_HOST_PORT), ADMIN_EMAIL / ADMIN_PASSWORD (default IDENTITY_ADMIN_* from .env),
# STOP_WAIT (5), SLOW_MS (2000), HANG_MS (6000), MAX_TIME (15),
# REPORT (docs/resilience-report.md for a complete run, docs/resilience-report.partial.md for --only / --quick).
set -euo pipefail

cd "$(dirname "$0")/.."

PROJECT=ticket-booking
ALL_COMPONENTS="identity-service event-service seat-service booking-service payment-service ticket-service redis \
postgres-identity postgres-event postgres-seat postgres-booking postgres-payment postgres-ticket web"
QUICK_COMPONENTS="identity-service event-service seat-service booking-service payment-service ticket-service redis"
PROBES="events event seats summary login refresh me book pay tickets validate site site-api"

usage() { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; }

ONLY=""
QUICK=0
while (( $# > 0 )); do
  case "$1" in
    --only) [[ $# -ge 2 ]] || { usage; exit 2; }; ONLY="$2"; shift 2 ;;
    --only=*) ONLY="${1#--only=}"; shift ;;
    --quick) QUICK=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1"; usage; exit 2 ;;
  esac
done

if [[ -n "$ONLY" ]]; then
  case " $ALL_COMPONENTS " in
    *" $ONLY "*) COMPONENTS="$ONLY" ;;
    *) echo "Unknown component '$ONLY'. One of: $ALL_COMPONENTS"; exit 2 ;;
  esac
elif (( QUICK )); then
  COMPONENTS="$QUICK_COMPONENTS"
else
  COMPONENTS="$ALL_COMPONENTS"
fi

env_value() { # read KEY from ./.env without executing the file (surrounding quotes removed, like docker compose)
  local v
  v=$( [[ -f .env ]] && grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true)
  v="${v%$'\r'}"                                   # CRLF line endings
  [[ "$v" == [\"\']* ]] || v="${v%% #*}"             # unquoted value: inline comment
  v="${v%\"}"; v="${v#\"}"; v="${v%\'}"; v="${v#\'}"
  printf '%s' "$v"
}
GATEWAY_PORT="$(env_value GATEWAY_HOST_PORT)"
WEB_PORT="$(env_value WEB_HOST_PORT)"
BASE_URL="${BASE_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
WEB_URL="${WEB_URL:-http://localhost:${WEB_PORT:-3000}}"
ADMIN_EMAIL="${ADMIN_EMAIL:-$(env_value IDENTITY_ADMIN_EMAIL)}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-$(env_value IDENTITY_ADMIN_PASSWORD)}"
STOP_WAIT="${STOP_WAIT:-5}"
SLOW_MS="${SLOW_MS:-2000}"
HANG_MS="${HANG_MS:-6000}"
MAX_TIME="${MAX_TIME:-15}"
# only a complete run replaces the committed report; --only / --quick write next to it (ignored by git)
if [[ -z "$ONLY" ]] && (( ! QUICK )); then DEFAULT_REPORT=docs/resilience-report.md; else DEFAULT_REPORT=docs/resilience-report.partial.md; fi
REPORT="${REPORT:-$DEFAULT_REPORT}"
HEALTH_TIMEOUT=240   # seconds for a component to become healthy again
RECOVERY_TIMEOUT=90  # seconds for all probes to answer again after it is healthy
SETTLE_TIMEOUT=200   # seconds for a payment that got 503 to end in a final state (recovery job: 30 s, 1 min, 2 min...)

compose() { docker compose -p "$PROJECT" "$@"; }

# ---------- JSON: jq, or python3 when jq is missing ----------
if command -v jq >/dev/null 2>&1; then
  JSON=jq
elif command -v python3 >/dev/null 2>&1; then
  JSON=python3
else
  echo "Needs jq (brew install jq) or python3"; exit 1
fi

json_get() { # file path (.a.b, .items[0].id) -> value, empty when missing or not JSON
  if [[ "$JSON" == jq ]]; then
    jq -rc "($2) | select(. != null)" "$1" 2>/dev/null || true
  else
    python3 -I -c '
import json, re, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    sys.exit(0)
for key, idx in re.findall(r"\.([A-Za-z_][A-Za-z0-9_]*)|\[(\d+)\]", sys.argv[2]):
    try:
        d = d[key] if key else d[int(idx)]
    except Exception:
        sys.exit(0)
if d is None:
    sys.exit(0)
print(json.dumps(d) if isinstance(d, (dict, list)) else str(d).lower() if isinstance(d, bool) else d)
' "$1" "$2" 2>/dev/null || true
  fi
}
json_ids() { # file with a JSON array of objects -> one .id per line
  if [[ "$JSON" == jq ]]; then
    jq -r '.[].id' "$1"
  else
    python3 -I -c 'import json, sys; [print(x["id"]) for x in json.load(open(sys.argv[1]))]' "$1"
  fi
}
json_quote() { # string -> JSON string literal
  if [[ "$JSON" == jq ]]; then
    jq -n --arg s "$1" '$s'
  else
    python3 -I -c 'import json, sys; print(json.dumps(sys.argv[1]))' "$1"
  fi
}

# ---------- preconditions ----------
command -v curl >/dev/null || { echo "Needs curl"; exit 1; }
command -v docker >/dev/null || { echo "Needs docker"; exit 1; }
[[ -n "$ADMIN_EMAIL" && -n "$ADMIN_PASSWORD" ]] || { echo "Set ADMIN_EMAIL and ADMIN_PASSWORD (or IDENTITY_ADMIN_* in .env)"; exit 1; }

container_state() { # component -> healthy | unhealthy | starting | running | exited | missing
  local id
  id=$(compose ps -a -q "$1" 2>/dev/null | head -1)
  [[ -n "$id" ]] || { echo missing; return; }
  docker inspect -f '{{if .State.Running}}{{if .State.Health}}{{.State.Health.Status}}{{else}}running{{end}}{{else}}{{.State.Status}}{{end}}' "$id" 2>/dev/null || echo missing
}
is_up() { local s; s=$(container_state "$1"); [[ "$s" == healthy || "$s" == running ]]; }

wait_healthy() { # component timeout_s -> 0 when healthy; prints the seconds it took
  local c="$1" limit="$2" start now
  start=$(date +%s)
  while :; do
    is_up "$c" && { now=$(date +%s); echo $((now - start)); return 0; }
    now=$(date +%s)
    (( now - start >= limit )) && { echo $((now - start)); return 1; }
    sleep 2
  done
}

TMP_DIR="$(mktemp -d)"
RESULTS="$TMP_DIR/results.tsv"   # component \t phase(during|after) \t probe \t cell \t http \t problem code \t ms
RECOVERY="$TMP_DIR/recovery.tsv" # component \t health seconds \t recovery text
: > "$RESULTS"; : > "$RECOVERY"
STOPPED=""          # component that is stopped right now (started again by the exit handler)
EVENT_ID=""
REPORT_DONE=0
INTERRUPTED=0
RUN_ID="$(date +%s)"
PASSWORD="rc-$RUN_ID-Pass!x9"
USER_EMAIL="resilience-user-$RUN_ID@example.com"
ORG_EMAIL="resilience-org-$RUN_ID@example.com"
STARTS_AT="$(date -u -v+7d +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -d '+7 days' +%Y-%m-%dT%H:%M:%SZ)"
EVENT_TITLE="Resilience Check $RUN_ID"

# ---------- HTTP ----------
# http METHOD URL [BODY] [TOKEN] [extra curl args] -> sets CODE, MS, PCODE (problem "code"); body in $TMP_DIR/body
http() {
  local method="$1" url="$2" body="${3:-}" token="${4:-}" out
  shift 4 2>/dev/null || shift $#
  local args=(-s -o "$TMP_DIR/body" -w '%{http_code} %{time_total}' --max-time "$MAX_TIME" -X "$method" "$url"
    -H 'Content-Type: application/json')
  [[ -n "$body" ]] && args+=(-d "$body")
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  : > "$TMP_DIR/body"
  out=$(curl "${args[@]}" "$@" 2>/dev/null) || true
  CODE="${out%% *}"; [[ -n "$CODE" ]] || CODE=000
  MS=$(awk -v t="${out#* }" 'BEGIN { printf "%d", t * 1000 }')
  PCODE=$(json_get "$TMP_DIR/body" .code)
}
api() { local m="$1" p="$2"; shift 2; http "$m" "$BASE_URL$p" "$@"; }

login_body() { printf '{"email":%s,"password":%s}' "$(json_quote "$1")" "$(json_quote "$2")"; }

die() { echo "ERROR: $*"; [[ -s "$TMP_DIR/body" ]] && echo "  response: $(head -c 300 "$TMP_DIR/body")"; exit 1; }

login_as() { # email password -> sets LOGIN_ACCESS and LOGIN_REFRESH
  api POST /api/auth/login "$(login_body "$1" "$2")"
  [[ "$CODE" == 200 ]] || die "login $1: HTTP $CODE"
  LOGIN_ACCESS=$(json_get "$TMP_DIR/body" .accessToken)
  LOGIN_REFRESH=$(json_get "$TMP_DIR/body" .refreshToken)
}

# ---------- seats for bookings ----------
SEAT_FILE="$TMP_DIR/seats"
SEAT_INDEX=1
next_seat() { sed -n "${SEAT_INDEX}p" "$SEAT_FILE"; }

# books the next free seat as the user (token) -> sets BOOKING_ID ("" on failure) plus CODE/MS/PCODE
book_seat() {
  local seat
  seat=$(next_seat)
  [[ -n "$seat" ]] || die "no seats left for bookings"
  api POST /api/bookings "{\"seatId\":$seat}" "$1"
  BOOKING_ID=""
  if [[ "$CODE" == 201 ]]; then
    BOOKING_ID=$(json_get "$TMP_DIR/body" .id)
  fi
  # a used seat (booked now, or taken by a booking that was saved although the answer was lost) is not tried again
  [[ "$CODE" == 201 || "$PCODE" == SEAT_NOT_AVAILABLE || "$PCODE" == SEAT_ALREADY_BOOKED || "$CODE" == 5* || "$CODE" == 000 ]] \
    && SEAT_INDEX=$((SEAT_INDEX + 1))
  return 0
}

# Cancels the user's unpaid bookings of the test event (also those saved although the answer was a 5xx): every user
# may keep only 10 unpaid seats of one event (BOOKING_LIMIT_REACHED), so leftovers would make the next rounds fail.
cancel_round_bookings() { # [booking id to keep]
  local id keep="${1:-}"
  api GET "/api/bookings?page=0&size=100" "" "$USER_TOKEN"
  [[ "$CODE" == 200 ]] || return 0
  if [[ "$JSON" == jq ]]; then
    jq -r --argjson e "$EVENT_ID" '.items[] | select(.eventId == $e and .status == "PENDING" and .paymentId == null) | .id' \
      "$TMP_DIR/body" > "$TMP_DIR/pending"
  else
    python3 -I -c '
import json, sys
for b in json.load(open(sys.argv[1]))["items"]:
    if b.get("eventId") == int(sys.argv[2]) and b.get("status") == "PENDING" and b.get("paymentId") is None:
        print(b["id"])
' "$TMP_DIR/body" "$EVENT_ID" > "$TMP_DIR/pending"
  fi
  while IFS= read -r id; do
    [[ -n "$id" && "$id" != "$keep" ]] && api POST "/api/bookings/$id/cancel" "" "$USER_TOKEN"
  done < "$TMP_DIR/pending"
  return 0
}

# ---------- probes ----------
classify() { # expected_code -> sets CELL
  if [[ "$CODE" == "$1" ]]; then
    if (( MS >= SLOW_MS )); then CELL=SLOW; else CELL=OK; fi
  elif [[ "$CODE" == 000 ]]; then
    if (( MS >= MAX_TIME * 1000 - 100 )); then CELL=TIMEOUT; else CELL=DOWN; fi
  elif [[ "$CODE" == 503 ]]; then
    CELL=503
  else
    CELL="FAIL $CODE"
  fi
}
record() { # component phase probe ("-" for an empty problem code: read would merge two tabs into one separator)
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$CELL" "$CODE" "${PCODE:--}" "$MS" >> "$RESULTS"
}
skip() { CELL=-; CODE=-; PCODE=""; MS=0; record "$1" "$2" "$3"; }

# run_probes component phase -> appends to $RESULTS; returns 0 when every probe is OK (SLOW counts as OK)
# during: me/validate use the tokens of before the stop, pay uses the booking made before the stop (PRE_BOOKING)
# after:  fresh tokens (identity may have a new signing key), pay uses the booking of the book probe
run_probes() {
  local c="$1" phase="$2" user_token="$USER_TOKEN" refresh="$USER_REFRESH" pay_booking all_ok=0 probe
  local before; before=$(wc -l < "$RESULTS")

  api GET "/api/events?page=0&size=5"; classify 200; record "$c" "$phase" events
  api GET "/api/events/$EVENT_ID"; classify 200; record "$c" "$phase" event
  api GET "/api/seats?eventId=$EVENT_ID&availableOnly=true"; classify 200; record "$c" "$phase" seats
  api GET "/api/seats/summary?eventIds=$EVENT_ID"; classify 200; record "$c" "$phase" summary

  api POST /api/auth/login "$(login_body "$USER_EMAIL" "$PASSWORD")"; classify 200; record "$c" "$phase" login
  if [[ "$CODE" == 200 ]]; then
    refresh=$(json_get "$TMP_DIR/body" .refreshToken)
    [[ "$phase" == after ]] && user_token=$(json_get "$TMP_DIR/body" .accessToken)
  fi
  api POST /api/auth/refresh "{\"refreshToken\":$(json_quote "$refresh")}"; classify 200; record "$c" "$phase" refresh
  if [[ "$CODE" == 200 ]]; then
    USER_REFRESH=$(json_get "$TMP_DIR/body" .refreshToken)
  else
    USER_REFRESH="$refresh"
  fi
  api GET /api/users/me "" "$user_token"; classify 200; record "$c" "$phase" me

  book_seat "$user_token"; classify 201; record "$c" "$phase" book
  if [[ "$phase" == during ]]; then pay_booking="$PRE_BOOKING"; else pay_booking="$BOOKING_ID"; fi
  if [[ -n "$pay_booking" ]]; then
    api POST /api/payments "{\"bookingId\":$pay_booking,\"cardToken\":\"tok_success\"}" "$user_token" \
      -H "Idempotency-Key: resilience-$RUN_ID-$pay_booking"
    classify 201; record "$c" "$phase" pay
  else
    skip "$c" "$phase" pay
  fi

  api GET "/api/tickets?page=0&size=5" "" "$user_token"; classify 200; record "$c" "$phase" tickets
  # 200 for a valid and for an already used ticket (valid=false, TICKET_ALREADY_USED): both mean the check works
  api POST /api/tickets/validate "{\"qrToken\":$(json_quote "$QR_TOKEN"),\"eventId\":$EVENT_ID}" "$ORG_TOKEN"
  classify 200; record "$c" "$phase" validate

  http GET "$WEB_URL/"
  classify 200
  [[ "$CELL" == OK || "$CELL" == SLOW ]] && ! grep -q 'id="root"' "$TMP_DIR/body" && CELL="FAIL html"
  record "$c" "$phase" site
  http GET "$WEB_URL/api/events?page=0&size=1"; classify 200; record "$c" "$phase" site-api

  while IFS=$'\t' read -r _ _ probe cell _; do
    [[ "$cell" == OK || "$cell" == SLOW ]] || all_ok=1
  done < <(tail -n +"$((before + 1))" "$RESULTS")
  return "$all_ok"
}

# fresh tokens for the user and the organizer and a booking for the pay probe, made while everything is up
prepare_round() {
  login_as "$USER_EMAIL" "$PASSWORD"; USER_TOKEN="$LOGIN_ACCESS"; USER_REFRESH="$LOGIN_REFRESH"
  login_as "$ORG_EMAIL" "$PASSWORD"; ORG_TOKEN="$LOGIN_ACCESS"
  book_seat "$USER_TOKEN"
  [[ -n "$BOOKING_ID" ]] || die "booking before the stop failed: HTTP $CODE $PCODE"
  PRE_BOOKING="$BOOKING_ID"
}

# A payment that failed during the outage must not stay half-done after the restart: the booking ends either
# unpaid (nothing charged, can be paid again) or CONFIRMED with a ticket (the recovery job finished it) or refunded.
settle_text() { # booking id -> text; "НЕ завершилась" when it is still in between after SETTLE_TIMEOUT
  local id="$1" start status payment ticket
  start=$(date +%s)
  while :; do
    api GET "/api/bookings/$id" "" "$USER_TOKEN"
    status=$(json_get "$TMP_DIR/body" .status)
    payment=$(json_get "$TMP_DIR/body" .paymentId)
    ticket=$(json_get "$TMP_DIR/body" .ticketId)
    if [[ "$status" == CONFIRMED && -n "$ticket" ]]; then
      echo "оплата завершена job'ом после старта: CONFIRMED, билет выпущен ($(( $(date +%s) - start )) с)"; return
    elif [[ "$status" == PENDING && -z "$payment" ]]; then
      echo "деньги не списаны, бронь можно оплатить снова"; return
    elif [[ "$status" == REFUNDED || "$status" == CANCELLED || "$status" == EXPIRED ]]; then
      echo "бронь $status (деньги не списаны или возвращены)"; return
    fi
    if (( $(date +%s) - start >= SETTLE_TIMEOUT )); then
      echo "оплата НЕ завершилась за ${SETTLE_TIMEOUT} с: бронь ${status:-HTTP $CODE}, платёж ${payment:-нет}"; return
    fi
    sleep 5
  done
}

# ---------- expectations ----------
affected() { # component -> probes that may fail while it is down (everything else must stay OK)
  case "$1" in
    identity-service|postgres-identity) echo "login refresh me" ;;
    event-service|postgres-event) echo "events event seats summary book pay validate site-api" ;;
    seat-service|postgres-seat) echo "seats summary book pay" ;;
    booking-service|postgres-booking) echo "book pay" ;;
    payment-service|postgres-payment) echo "pay" ;;
    ticket-service|postgres-ticket) echo "tickets validate pay" ;;
    redis) echo "" ;;
    web) echo "site site-api" ;;
  esac
}
expected_text() { # component -> what should happen (Russian, for the report)
  case "$1" in
    identity-service) echo "Вход, refresh и /users/me — 503. Уже выданные access-токены работают (JWKS в кэше gateway и сервисов), бронь/оплата/билеты работают (сервисные токены в кэше)." ;;
    postgres-identity) echo "Как identity-service, но 503 DATABASE_UNAVAILABLE от identity (≤5 с, таймаут Hikari)." ;;
    event-service) echo "Афиша и карточка — 503. Места, сводка, новая бронь и оплата тоже 503: seat-service проверяет у event-service, что событие не отменено (оплата отказывает до списания денег). Проверка QR может работать (владелец события в кэше ticket-service). Мои билеты, вход — работают." ;;
    postgres-event) echo "Как event-service, ответы 503 за ≤5 с." ;;
    seat-service) echo "Места, сводка, новая бронь и оплата (продление/продажа места) — 503. Афиша, вход, билеты, QR — работают." ;;
    postgres-seat) echo "Как seat-service, ответы 503 за ≤5 с." ;;
    booking-service) echo "Новая бронь и оплата — 503 (payment спрашивает booking). Афиша, места, вход, билеты, QR — работают." ;;
    postgres-booking) echo "Как booking-service, ответы 503 за ≤5 с." ;;
    payment-service) echo "Только оплата — быстрый 503. Просмотр, вход, бронь, билеты, QR — работают." ;;
    postgres-payment) echo "Только оплата — 503 за ≤5 с." ;;
    ticket-service) echo "Мои билеты и проверка QR — 503; оплата: деньги списаны, место продано, ответ 503 (билет выпустит job после старта). Остальное работает." ;;
    postgres-ticket) echo "Как ticket-service, ответы 503 за ≤5 с." ;;
    redis) echo "Ничего не ломается: лимиты gateway пропускают запросы (fail-open), для /api/auth/** — локальный лимит в памяти." ;;
    web) echo "Сайт недоступен (нет соединения), API через gateway ($BASE_URL) работает полностью." ;;
  esac
}

# Known limitation (docs/resilience-report.md): with only postgres-seat down a new booking waits for that database twice
# (hold, then the compensating release), so its 503 comes after ~10 s instead of ~5 s.
known_hang_ms() { # component probe -> longest accepted 503 in ms
  case "$1/$2" in
    postgres-seat/book) echo 12000 ;;
    *) echo "$HANG_MS" ;;
  esac
}

# verdict for one cell: ok | known (accepted known limitation) | survived (affected but still OK) | slow | bug
cell_verdict() { # component probe cell http problem ms
  local c="$1" probe="$2" cell="$3" ms="$6" aff
  aff=" $(affected "$c") "
  if [[ "$aff" != *" $probe "* ]]; then
    case "$cell" in OK) echo ok ;; SLOW) echo slow ;; *) echo bug ;; esac
    return
  fi
  case "$cell" in
    OK|SLOW) echo survived ;;
    -) echo ok ;;
    503) if [[ -z "$5" ]]; then echo bug; elif (( ms <= HANG_MS )); then echo ok
         elif (( ms <= $(known_hang_ms "$c" "$probe") )); then echo known; else echo bug; fi ;;
    DOWN) if [[ "$c" == web ]]; then echo ok; else echo bug; fi ;;
    *) echo bug ;;
  esac
}

# ---------- report ----------
cell_of() { # component phase probe -> cell
  awk -F'\t' -v c="$1" -v p="$2" -v n="$3" '$1 == c && $2 == p && $3 == n { cell = $4 } END { print cell }' "$RESULTS"
}

write_report() {
  local out="$1" now sha c probe cell line verdict v bad slow surv rec health
  now=$(date '+%Y-%m-%d %H:%M %Z')
  sha=$(git describe --always --dirty 2>/dev/null || echo "?")
  {
    echo "# Проверка отказоустойчивости"
    echo
    echo "Дата: $now · коммит \`$sha\` · gateway \`$BASE_URL\` · сайт \`$WEB_URL\`"
    echo "Запуск: \`./scripts/resilience-check.sh${ONLY:+ --only $ONLY}$( (( QUICK )) && echo ' --quick')\`$( (( INTERRUPTED )) && echo ' · **прерван**')"
    echo
    echo "Для каждого компонента: \`docker compose stop\` → ${STOP_WAIT} с → пробы → \`start\` → ожидание healthy →"
    echo "пробы, пока всё не ответит. Ячейка: **OK**; **SLOW** — ответ верный, но ≥ ${SLOW_MS} мс; **503** — отказ"
    echo "в формате Problem; **DOWN** — нет соединения; **TIMEOUT** — нет ответа за ${MAX_TIME} с; **FAIL n** — другой код;"
    echo "**-** — проба пропущена. **Жирная ячейка с !** — неожиданно (баг), \`+\` — ожидался отказ, но работает,"
    echo "\`~\` — известное ограничение (медленный, но корректный 503). Разбор и ограничения — [testing.md](testing.md), раздел 4."
    echo
    printf '| остановлен |'; for probe in $PROBES; do printf ' %s |' "$probe"; done; echo ' вердикт | восстановление |'
    printf '|---|'; for probe in $PROBES; do printf -- '---|'; done; echo '---|---|'
    for c in baseline $COMPONENTS final; do
      grep -q "^$c	during	" "$RESULTS" || continue
      bad=0; slow=0; surv=0; known=0
      printf '| %s |' "$c"
      for probe in $PROBES; do
        line=$(awk -F'\t' -v c="$c" -v n="$probe" '$1 == c && $2 == "during" && $3 == n' "$RESULTS" | tail -1)
        [[ -n "$line" ]] || { printf ' |'; continue; }
        IFS=$'\t' read -r _ _ _ cell code pcode ms <<< "$line"
        [[ "$pcode" == - ]] && pcode=""
        if [[ "$c" == baseline || "$c" == final ]]; then
          case "$cell" in OK) v=ok ;; SLOW) v=slow ;; *) v=bug ;; esac
        else
          v=$(cell_verdict "$c" "$probe" "$cell" "$code" "$pcode" "$ms")
        fi
        case "$v" in bug) bad=$((bad + 1)); printf ' **%s !** |' "$cell" ;; survived) surv=$((surv + 1)); printf ' %s+ |' "$cell" ;;
          slow) slow=$((slow + 1)); printf ' %s |' "$cell" ;; known) known=$((known + 1)); printf ' %s~ |' "$cell" ;;
          *) printf ' %s |' "$cell" ;; esac
      done
      if (( bad > 0 )); then verdict="**ПРОБЛЕМА ($bad)**"; elif (( known > 0 )); then verdict="известное ограничение ($known)"; elif (( slow > 0 )); then verdict="медленно ($slow)"; else verdict="как ожидалось"; fi
      rec=$(awk -F'\t' -v c="$c" '$1 == c { print $3 }' "$RECOVERY" | tail -1)
      printf ' %s | %s |\n' "$verdict" "${rec:--}"
    done
    echo
    echo "## Ожидание и подробности"
    echo
    for c in $COMPONENTS; do
      grep -q "^$c	during	" "$RESULTS" || continue
      echo "### $c"
      echo
      echo "- Ожидание: $(expected_text "$c")"
      health=$(awk -F'\t' -v c="$c" '$1 == c { print $2 }' "$RECOVERY" | tail -1)
      echo "- Восстановление: $(awk -F'\t' -v c="$c" '$1 == c { print $3 }' "$RECOVERY" | tail -1)${health:+ (healthy через ${health} с после start)}"
      echo "- Не OK во время остановки:"
      awk -F'\t' -v c="$c" '$1 == c && $2 == "during" && $4 != "OK"' "$RESULTS" | while IFS=$'\t' read -r _ _ probe cell code pcode ms; do
        [[ "$pcode" == - ]] && pcode=""
        v=$(cell_verdict "$c" "$probe" "$cell" "$code" "$pcode" "$ms")
        echo "  - \`$probe\`: $cell (HTTP $code${pcode:+ $pcode}, ${ms} мс)$( [[ "$v" == bug ]] && echo ' — **неожиданно**'; [[ "$v" == known ]] && echo ' — известное ограничение')"
      done
      echo
    done
  } > "$out"
}

print_matrix() {
  local c probe cell
  printf '\n%-18s' "stopped"
  for probe in $PROBES; do printf '%-9s' "$probe"; done
  printf 'recovery\n'
  for c in baseline $COMPONENTS final; do
    grep -q "^$c	during	" "$RESULTS" || continue
    printf '%-18s' "$c"
    for probe in $PROBES; do
      cell=$(cell_of "$c" during "$probe")
      printf '%-9s' "${cell// /}"
    done
    printf '%s\n' "$(awk -F'\t' -v c="$c" '$1 == c { print $3 }' "$RECOVERY" | tail -1)"
  done
  echo
}

# ---------- exit: start everything, clean up, report ----------
finish() {
  local exit_code=$? c token
  trap - EXIT INT TERM
  set +e
  if [[ -n "$STOPPED" ]]; then
    echo "Starting $STOPPED again..."
    compose start "$STOPPED" >/dev/null 2>&1
  fi
  for c in $ALL_COMPONENTS; do
    is_up "$c" || { echo "Starting $c..."; compose start "$c" >/dev/null 2>&1; }
  done
  for c in $ALL_COMPONENTS api-gateway; do
    wait_healthy "$c" "$HEALTH_TIMEOUT" >/dev/null || { echo "WARNING: $c is not healthy: $(container_state "$c")"; exit_code=1; }
  done
  if [[ -n "$EVENT_ID" ]]; then
    api POST /api/auth/login "$(login_body "$ORG_EMAIL" "$PASSWORD")"
    token=$(json_get "$TMP_DIR/body" .accessToken)
    api PUT "/api/events/$EVENT_ID" "{\"title\":$(json_quote "$EVENT_TITLE"),\"description\":\"resilience-check\",\"venue\":\"Tashkent\",\"startsAt\":\"$STARTS_AT\",\"status\":\"CANCELLED\"}" "$token"
    if [[ "$CODE" == 200 ]]; then
      echo "Cleanup: event #$EVENT_ID cancelled (its paid bookings are refunded by booking-service)"
    else
      echo "Cleanup FAILED: event #$EVENT_ID HTTP $CODE (run ./scripts/cleanup-test-events.sh)"; exit_code=1
    fi
  fi
  if (( ! REPORT_DONE )) && [[ -s "$RESULTS" ]]; then
    print_matrix
    REPORT="${REPORT/%resilience-report.md/resilience-report.partial.md}" # an aborted run never replaces the full report
    write_report "$REPORT" && echo "Report: $REPORT"
  fi
  rm -rf "$TMP_DIR"
  exit "$exit_code"
}
# ---------- start ----------
echo "Gateway: $BASE_URL · web: $WEB_URL · JSON via $JSON · components: $(echo $COMPONENTS | wc -w | tr -d ' ')"
# checked before the exit handler is set: it must not try to start (and wait for) a stack that was never up
for c in $ALL_COMPONENTS api-gateway; do
  is_up "$c" || { echo "ERROR: $c is $(container_state "$c"). Start the stack first: docker compose up -d --build --wait"
    rm -rf "$TMP_DIR"; exit 1; }
done
trap finish EXIT
trap 'INTERRUPTED=1; echo; echo "Interrupted: restoring the stack..."; exit 130' INT TERM

echo "Setup: test user, organizer, event with seats"
api POST /api/auth/register "$(login_body "$USER_EMAIL" "$PASSWORD")"; [[ "$CODE" == 201 ]] || die "register user: HTTP $CODE"
api POST /api/auth/register "$(login_body "$ORG_EMAIL" "$PASSWORD")"; [[ "$CODE" == 201 ]] || die "register organizer: HTTP $CODE"
ORG_ID=$(json_get "$TMP_DIR/body" .id)
api POST /api/auth/login "$(login_body "$ADMIN_EMAIL" "$ADMIN_PASSWORD")"
[[ "$CODE" == 200 ]] || die "administrator login (IDENTITY_ADMIN_EMAIL from .env): HTTP $CODE $PCODE"
ADMIN_TOKEN=$(json_get "$TMP_DIR/body" .accessToken)
[[ "$(json_get "$TMP_DIR/body" .mustChangePassword)" == true ]] && \
  die "the administrator must change the password first (log in on the site), then put the new one into ADMIN_PASSWORD"
api PUT "/api/users/$ORG_ID/roles" '{"roles":["ORGANIZER"]}' "$ADMIN_TOKEN"; [[ "$CODE" == 200 ]] || die "give ORGANIZER role: HTTP $CODE"
ADMIN_TOKEN=""
login_as "$ORG_EMAIL" "$PASSWORD"; ORG_TOKEN="$LOGIN_ACCESS"
api POST /api/events "{\"title\":$(json_quote "$EVENT_TITLE"),\"description\":\"resilience-check\",\"venue\":\"Tashkent\",\"startsAt\":\"$STARTS_AT\",\"status\":\"PUBLISHED\"}" "$ORG_TOKEN"
[[ "$CODE" == 201 ]] || die "create event: HTTP $CODE"
EVENT_ID=$(json_get "$TMP_DIR/body" .id)
seats=""
# 500 = most seats per request; every probe attempt books one
for n in $(seq 1 500); do seats="$seats{\"rowLabel\":\"R\",\"seatNumber\":$n,\"priceMinor\":5000000},"; done
api POST /api/seats "{\"eventId\":$EVENT_ID,\"seats\":[${seats%,}]}" "$ORG_TOKEN"
[[ "$CODE" == 201 ]] || die "create seats: HTTP $CODE"
json_ids "$TMP_DIR/body" > "$SEAT_FILE"

# a ticket for the QR probe
login_as "$USER_EMAIL" "$PASSWORD"; USER_TOKEN="$LOGIN_ACCESS"; USER_REFRESH="$LOGIN_REFRESH"
book_seat "$USER_TOKEN"; [[ -n "$BOOKING_ID" ]] || die "first booking: HTTP $CODE $PCODE"
api POST /api/payments "{\"bookingId\":$BOOKING_ID,\"cardToken\":\"tok_success\"}" "$USER_TOKEN" -H "Idempotency-Key: resilience-$RUN_ID-$BOOKING_ID"
[[ "$CODE" == 201 && "$(json_get "$TMP_DIR/body" .bookingConfirmed)" == true ]] || die "first payment: HTTP $CODE $PCODE"
api GET "/api/bookings/$BOOKING_ID" "" "$USER_TOKEN"
TICKET_ID=$(json_get "$TMP_DIR/body" .ticketId)
api GET "/api/tickets/$TICKET_ID" "" "$USER_TOKEN"
QR_TOKEN=$(json_get "$TMP_DIR/body" .qrToken)
[[ -n "$QR_TOKEN" ]] || die "ticket of the first booking: HTTP $CODE"
echo "  event #$EVENT_ID, $(wc -l < "$SEAT_FILE" | tr -d ' ') seats, ticket #$TICKET_ID"

echo "Baseline (everything up)"
prepare_round
run_probes baseline during || echo "  WARNING: not every probe is OK with the whole stack up (see the baseline row)"
cancel_round_bookings

for c in $COMPONENTS; do
  echo "== $c"
  prepare_round
  echo "  stop"
  STOPPED="$c"
  compose stop "$c" >/dev/null 2>&1 || die "docker compose stop $c failed"
  sleep "$STOP_WAIT"
  run_probes "$c" during || true
  printf '  during: '; awk -F'\t' -v c="$c" '$1 == c && $2 == "during" { printf "%s=%s ", $3, $4 } END { print "" }' "$RESULTS"
  echo "  start"
  compose start "$c" >/dev/null 2>&1 || echo "  WARNING: docker compose start $c failed"
  if health=$(wait_healthy "$c" "$HEALTH_TIMEOUT"); then
    STOPPED=""
    recovered=""
    if (( QUICK )); then
      api POST /api/auth/login "$(login_body "$USER_EMAIL" "$PASSWORD")"
      if [[ "$CODE" == 200 ]]; then
        USER_TOKEN=$(json_get "$TMP_DIR/body" .accessToken) # identity may have a new signing key now
        recovered="healthy через ${health} с"
      else recovered="НЕ восстановлен: вход HTTP $CODE"; fi
    else
      start=$(date +%s)
      while :; do
        # identity may have restarted with a new signing key (dev: no JWT key file): log in again first
        api POST /api/auth/login "$(login_body "$USER_EMAIL" "$PASSWORD")"
        if [[ "$CODE" == 200 ]]; then
          USER_TOKEN=$(json_get "$TMP_DIR/body" .accessToken); USER_REFRESH=$(json_get "$TMP_DIR/body" .refreshToken)
          api POST /api/auth/login "$(login_body "$ORG_EMAIL" "$PASSWORD")"
          [[ "$CODE" == 200 ]] && ORG_TOKEN=$(json_get "$TMP_DIR/body" .accessToken)
        fi
        # keep only the last attempt of this component's recovery probes
        awk -F'\t' -v c="$c" '!($1 == c && $2 == "after")' "$RESULTS" > "$RESULTS.tmp" && mv "$RESULTS.tmp" "$RESULTS"
        if run_probes "$c" after; then
          recovered="OK через $(( $(date +%s) - start + health )) с"; break
        fi
        if (( $(date +%s) - start >= RECOVERY_TIMEOUT )); then
          recovered="НЕ восстановлен: $(awk -F'\t' -v c="$c" '$1 == c && $2 == "after" && $4 != "OK" && $4 != "SLOW" { printf "%s=%s ", $3, $4 }' "$RESULTS")"
          break
        fi
        cancel_round_bookings "$PRE_BOOKING" # unpaid bookings of the failed attempt must not hit the limit of 10
        # 10 s: a paid booking still waiting for its ticket also counts toward that limit until the payment job
        # (every 30 s) finishes it, so at most ~4 such attempts are in flight
        sleep 10
      done
    fi
  else
    recovered="НЕ healthy за ${HEALTH_TIMEOUT} с ($(container_state "$c"))"
    health=""
  fi
  pay_cell=$(cell_of "$c" during pay)
  if (( ! QUICK )) && [[ "$pay_cell" != OK && "$pay_cell" != SLOW && "$pay_cell" != - && -z "$STOPPED" ]]; then
    recovered="$recovered; $(settle_text "$PRE_BOOKING")"
  fi
  printf '%s\t%s\t%s\n' "$c" "${health:-}" "$recovered" >> "$RECOVERY"
  echo "  recovery: $recovered"
  cancel_round_bookings
done

echo "Final (everything up again)"
prepare_round
run_probes final during || echo "  WARNING: not every probe is OK after the run (see the final row)"
cancel_round_bookings

print_matrix
write_report "$REPORT"
REPORT_DONE=1
echo "Report: $REPORT"
if grep -q 'ПРОБЛЕМА\|НЕ восстановлен\|НЕ healthy\|НЕ завершилась' "$REPORT"; then
  echo "Result: some components behave unexpectedly (see the report)"
  exit 1
fi
echo "Result: every outage stayed within its expected impact"
