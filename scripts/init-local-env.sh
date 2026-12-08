#!/usr/bin/env bash
# Creates gitignored .env with random secrets (mode 600). Never overwrites.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${CLINIC_ENV_FILE:-$ROOT/.env}"
if [[ -f "$ENV_FILE" ]]; then
  echo "refusing to overwrite $ENV_FILE (remove manually to regenerate)" >&2
  exit 1
fi
rand() { openssl rand -base64 24 | tr -d '/+=' | head -c 32; }
umask 077
cat >"$ENV_FILE" <<EOF
CLINIC_DB_PASSWORD=$(rand)
CLINIC_GATEWAY_CLIENT_SECRET=$(rand)
CLINIC_NOTIFY_CLIENT_SECRET=$(rand)
CLINIC_DEMO_USER_PASSWORD=$(rand)
CLINIC_KEYCLOAK_ADMIN_PASSWORD=$(rand)
CLINIC_GRAFANA_ADMIN_PASSWORD=$(rand)
CLINIC_RABBITMQ_PASSWORD=$(rand)
CLINIC_RABBITMQ_USER=clinic
CLINIC_RABBITMQ_HOST=127.0.0.1
CLINIC_RABBITMQ_PORT=5672
CLINIC_REDIS_HOST=127.0.0.1
CLINIC_REDIS_PORT=6379
EOF
chmod 600 "$ENV_FILE"
echo "created $ENV_FILE (secrets not printed). Sync Keycloak demo user password with CLINIC_DEMO_USER_PASSWORD before OAuth demos."