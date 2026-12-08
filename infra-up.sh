#!/usr/bin/env bash
# Redis, Postgres, Keycloak (docker-compose.lab9.yml). Does not remove volumes or stop other containers.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"
"$ROOT/infra/keycloak/render-realm.sh"

docker compose -f docker-compose.lab9.yml up -d redis postgres keycloak

echo "ожидаю Redis :6379, Postgres :5432, Keycloak :8085 (issuer http://127.0.0.1:8085/realms/clinic)"
for i in $(seq 1 90); do
  redis_ok=0
  pg_ok=0
  kc_ok=0
  redis-cli -h "$CLINIC_REDIS_HOST" -p "$CLINIC_REDIS_PORT" ping 2>/dev/null | grep -q PONG && redis_ok=1
  docker compose -f docker-compose.lab9.yml exec -T postgres pg_isready -U clinic -d clinic -q 2>/dev/null && pg_ok=1
  curl -sf "http://127.0.0.1:8085/realms/clinic" >/dev/null 2>&1 && kc_ok=1
  if [[ "$redis_ok" == 1 && "$pg_ok" == 1 && "$kc_ok" == 1 ]]; then
    cat <<EOF
готово:
  Redis   ${CLINIC_REDIS_HOST}:${CLINIC_REDIS_PORT}
  Postgres 127.0.0.1:5432  db/user clinic  password from .env
  Keycloak http://127.0.0.1:8085  realm clinic
Дальше: ./infra/obs-up.sh && ./run.sh
EOF
    exit 0
  fi
  sleep 1
done
echo "таймаут: docker compose -f docker-compose.lab9.yml ps" >&2
exit 1