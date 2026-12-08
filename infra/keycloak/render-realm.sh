#!/usr/bin/env bash
# Renders dev realm import with secrets from the environment (never commit .run/clinic-realm.json).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
mkdir -p "$ROOT/.run"
python3 "$ROOT/infra/keycloak/render_realm.py" \
  "$ROOT/infra/keycloak/clinic-realm.json" \
  "$ROOT/.run/clinic-realm.json"
echo "rendered $ROOT/.run/clinic-realm.json"