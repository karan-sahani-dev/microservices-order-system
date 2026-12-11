#!/usr/bin/env bash
# Order system demo: one order that is CONFIRMED and one that is CANCELLED.
#
# Usage:
#   scripts/demo.sh                                  # gateway at http://localhost:8080
#   BASE_URL=http://localhost:18080 scripts/demo.sh  # other port
#   BASE_URL=https://xyz.trycloudflare.com DEMO_USER=demo DEMO_PASSWORD=... scripts/demo.sh
#   COMPOSE_PROJECT=microservices-day16 scripts/demo.sh  # Compose project for the log lines
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
PRODUCT_ID="${PRODUCT_ID:-9001}"
AUTH=()
if [[ -n "${DEMO_USER:-}" ]]; then
  AUTH=(-u "${DEMO_USER}:${DEMO_PASSWORD:?Set DEMO_PASSWORD}")
fi

post() { curl -fsS "${AUTH[@]}" -X POST "$BASE_URL$1" -H 'Content-Type: application/json' -d "$2"; }
get()  { curl -fsS "$BASE_URL$1"; }
json_value() { sed -n "s/.*\"$1\":\"\{0,1\}\([A-Za-z0-9_]*\).*/\1/p"; }

echo "== Gateway: $BASE_URL"
echo "== 1. Add 5 units of stock to product $PRODUCT_ID"
post /api/inventory "{\"productId\":$PRODUCT_ID,\"quantity\":5}"; echo

echo "== 2. Place a normal order (1 unit) and a too-large order (9999 units)"
normal=$(post /api/orders "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":1}" | json_value id)
large=$(post /api/orders "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":9999}" | json_value id)
echo "   order $normal (1 unit), order $large (9999 units): both start as PENDING"

echo "== 3. Wait for Kafka to process both orders"
for order in "$normal" "$large"; do
  status=PENDING
  for _ in $(seq 1 30); do
    status=$(get "/api/orders/$order" | json_value status)
    [[ "$status" != PENDING ]] && break
    sleep 1
  done
  echo "   order $order -> $status"
done

echo "== 4. Stock now"
get "/api/inventory/$PRODUCT_ID"; echo

if command -v docker > /dev/null 2>&1; then
  echo "== 5. Notification log lines"
  project=()
  [[ -n "${COMPOSE_PROJECT:-}" ]] && project=(-p "$COMPOSE_PROJECT")
  docker compose "${project[@]}" logs --no-log-prefix notification-service 2>/dev/null \
    | grep -E "orderId=($normal|$large) " | sed -E 's/^.*NotificationService +: //' \
    || echo "   (no log lines found; run from the repo folder or set COMPOSE_PROJECT)"
fi
