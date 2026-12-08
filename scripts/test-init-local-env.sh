#!/usr/bin/env bash
# Proves init-local-env in an isolated temp file (never touches repo .env).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
export CLINIC_ENV_FILE="$TMP/.env"
OUT="$("$ROOT/scripts/init-local-env.sh" 2>&1)"
echo "$OUT" | grep -q 'created' && echo "$OUT" | grep -qv 'CLINIC_DB_PASSWORD='
test -f "$TMP/.env"
mode="$(stat -f '%OLp' "$TMP/.env" 2>/dev/null || stat -c '%a' "$TMP/.env")"
[[ "$mode" == *600* ]] || [[ "$mode" == "600" ]]
if CLINIC_ENV_FILE="$TMP/.env" "$ROOT/scripts/init-local-env.sh" 2>/dev/null; then
  echo "expected second init to fail" >&2
  exit 1
fi
echo "init-local-env isolated test: OK"