#!/usr/bin/env bash
# Isolated promtool + compose checks (does not start/stop running services or volumes).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PROM_IMAGE="${PROM_IMAGE:-prom/prometheus:v2.55.0}"

echo "== promtool check config"
promtool_docker() {
  docker run --rm --entrypoint promtool \
    -v "$ROOT/infra/prometheus/prometheus.yml:/etc/prometheus/prometheus.yml:ro" \
    -v "$ROOT/infra/prometheus/alerts.yml:/etc/prometheus/alerts.yml:ro" \
    -v "$ROOT/infra/prometheus:/work:ro" \
    "$PROM_IMAGE" "$@"
}

promtool_docker check config /etc/prometheus/prometheus.yml

echo "== promtool check rules"
promtool_docker check rules /work/alerts.yml

echo "== promtool test rules"
promtool_docker test rules /work/rules-test.yml

echo "== docker compose config"
if [[ -n "${VALIDATE_OBS_DUMMY_ENV:-}" ]]; then
  export CLINIC_DB_PASSWORD=dummy_db_pw
  export CLINIC_GATEWAY_CLIENT_SECRET=dummy_gw_secret
  export CLINIC_NOTIFY_CLIENT_SECRET=dummy_notify_secret
  export CLINIC_DEMO_USER_PASSWORD=dummy_demo_pw
  export CLINIC_KEYCLOAK_ADMIN_PASSWORD=dummy_kc_pw
  export CLINIC_GRAFANA_ADMIN_PASSWORD=dummy_grafana_pw
  export CLINIC_RABBITMQ_PASSWORD=dummy_rmq_pw
  export CLINIC_RABBITMQ_USER=clinic
else
  # shellcheck source=infra/dev-env.sh
  source "$ROOT/infra/dev-env.sh"
fi
docker compose -f docker-compose.lab9.yml config >/dev/null

if [[ -x "$ROOT/scripts/verify-repair-metric-labels.sh" ]]; then
  echo "== repair metric labels (live if up)"
  "$ROOT/scripts/verify-repair-metric-labels.sh"
fi

echo "Status=OK"