#!/usr/bin/env bash
# Proves exported CLINIC_* vars are not overwritten by dotenv (matches render_realm.py).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cat >"$TMP/.env" <<'EOF'
CLINIC_DB_PASSWORD=from_dotenv_file
CLINIC_GATEWAY_CLIENT_SECRET=from_dotenv_file
CLINIC_NOTIFY_CLIENT_SECRET=from_dotenv_file
CLINIC_DEMO_USER_PASSWORD=from_dotenv_file
CLINIC_KEYCLOAK_ADMIN_PASSWORD=from_dotenv_file
CLINIC_GRAFANA_ADMIN_PASSWORD=from_dotenv_file
CLINIC_RABBITMQ_PASSWORD=from_dotenv_file
EOF
export CLINIC_DB_PASSWORD=from_export
export CLINIC_DOTENV_PATH="$TMP/.env"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"
[[ "$CLINIC_DB_PASSWORD" == "from_export" ]] || { echo "export was overwritten" >&2; exit 1; }
[[ "$CLINIC_GATEWAY_CLIENT_SECRET" == "from_dotenv_file" ]] || { echo "dotenv fill failed" >&2; exit 1; }
echo "dev-env precedence test: OK"