#!/usr/bin/env bash
# Observability + RabbitMQ only; never removes volumes or stops unrelated containers.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

SERVICES=(rabbitmq prometheus alertmanager loki tempo alloy grafana)
docker compose -f docker-compose.lab9.yml up -d "${SERVICES[@]}"

echo "ожидаю Prometheus :9090, Alertmanager :9093, Grafana :3000, RabbitMQ UI :15672"
for i in $(seq 1 90); do
  prom_ok=0 am_ok=0 graf_ok=0 rmq_ok=0
  curl -sf http://127.0.0.1:9090/-/ready >/dev/null 2>&1 && prom_ok=1
  curl -sf http://127.0.0.1:9093/-/healthy >/dev/null 2>&1 && am_ok=1
  curl -sf http://127.0.0.1:3000/api/health >/dev/null 2>&1 && graf_ok=1
  curl -sf http://127.0.0.1:15672 >/dev/null 2>&1 && rmq_ok=1
  if [[ "$prom_ok" == 1 && "$am_ok" == 1 && "$graf_ok" == 1 && "$rmq_ok" == 1 ]]; then
    cat <<EOF
готово (observability):
  Prometheus     http://127.0.0.1:9090
  Alertmanager   http://127.0.0.1:9093
  Grafana        http://127.0.0.1:3000  (admin + CLINIC_GRAFANA_ADMIN_PASSWORD)
  RabbitMQ mgmt  http://127.0.0.1:15672  user \$CLINIC_RABBITMQ_USER
Scrape: gateway :9088, repair :9081, notify :9082 → /actuator/prometheus
EOF
    exit 0
  fi
  sleep 1
done
echo "таймаут observability — docker compose -f docker-compose.lab9.yml ps" >&2
exit 1