#!/usr/bin/env bash
# Optional live check: repair mgmt :9081 must expose GET uri templates and le=0.5 bucket.
set -euo pipefail
MGMT_URL="${CLINIC_REPAIR_MGMT_URL:-http://127.0.0.1:9081/actuator/prometheus}"
body="$(curl -sf --max-time 3 "$MGMT_URL" || true)"
if [[ -z "$body" ]]; then
  echo "repair metrics: SKIP (no listener on ${MGMT_URL})"
  exit 0
fi
echo "$body" | grep -q 'http_server_requests_seconds_count{.*method="GET".*uri="/api/repairs"' \
  || echo "$body" | grep -q 'uri="/api/repairs",method="GET"' \
  || { echo "missing GET /api/repairs count series" >&2; exit 1; }
echo "$body" | grep -q 'uri="/api/repairs/{id}"' \
  || echo "repair metrics: note — no GET /api/repairs/{id} traffic yet (template still valid when used)"
echo "$body" | grep -q 'http_server_requests_seconds_bucket{.*method="GET".*uri="/api/repairs".*le="0.5"' \
  || { echo "missing le=0.5 bucket for GET /api/repairs" >&2; exit 1; }
echo "repair metrics: OK"