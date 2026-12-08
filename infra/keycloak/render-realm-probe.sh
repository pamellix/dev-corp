#!/usr/bin/env bash
# Renders a probe-only realm import outside the repo (extra redirect for isolated gateway port).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
GW_PORT="${1:?probe gateway port required}"
OUT="$(mktemp -t clinic-realm-probe.XXXXXX.json)"
trap 'rm -f "$OUT"' EXIT
python3 "$ROOT/infra/keycloak/render_realm.py" \
  "$ROOT/infra/keycloak/clinic-realm.json" \
  "$OUT" \
  "$GW_PORT"
trap - EXIT
echo "$OUT"