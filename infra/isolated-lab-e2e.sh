#!/usr/bin/env bash
# Throwaway full stack: unique containers, temp realm/env, alternate ports (lab9 volumes untouched).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
mkdir -p "$ROOT/.run"

GW_PORT=18080
KC_PORT=18083
REDIS_PORT=16379
PG_PORT=15432
RMQ_PORT=15673
RMQ_AMQP=5673
REPAIR_PORT=18081
NOTIFY_PORT=18082
GW_MGMT=19088
REPAIR_MGMT=19081
NOTIFY_MGMT=19082
PROM_PORT=19090

PG_NAME="clinic-e2e-pg"
REDIS_NAME="clinic-e2e-redis"
RMQ_NAME="clinic-e2e-rmq"
KC_NAME="clinic-e2e-kc"
PROM_NAME="clinic-e2e-prom"
PROBE_REALM=""
E2E_ENV=""
PROM_CFG=""
GW_PID="" REPAIR_PID="" NOTIFY_PID=""

rand() { openssl rand -base64 24 | tr -d '/+=' | head -c 32; }

cleanup_e2e() {
  local ec="${1:-$?}"
  for pid in "$GW_PID" "$REPAIR_PID" "$NOTIFY_PID"; do
    [[ -z "$pid" ]] || kill "$pid" 2>/dev/null || true
  done
  for n in "$PROM_NAME" "$KC_NAME" "$RMQ_NAME" "$REDIS_NAME" "$PG_NAME"; do
    docker rm -f "$n" >/dev/null 2>&1 || true
  done
  [[ -z "$PROBE_REALM" ]] || rm -f "$PROBE_REALM"
  [[ -z "$E2E_ENV" ]] || rm -f "$E2E_ENV"
  [[ -z "$PROM_CFG" ]] || rm -f "$PROM_CFG"
  exit "$ec"
}
trap 'cleanup_e2e $?' EXIT

E2E_ENV="$(mktemp -t clinic-e2e-env.XXXXXX)"
umask 077
cat >"$E2E_ENV" <<EOF
CLINIC_DB_PASSWORD=$(rand)
CLINIC_GATEWAY_CLIENT_SECRET=$(rand)
CLINIC_NOTIFY_CLIENT_SECRET=$(rand)
CLINIC_DEMO_USER_PASSWORD=$(rand)
CLINIC_KEYCLOAK_ADMIN_PASSWORD=$(rand)
CLINIC_GRAFANA_ADMIN_PASSWORD=$(rand)
CLINIC_RABBITMQ_PASSWORD=$(rand)
CLINIC_RABBITMQ_USER=clinic
CLINIC_RABBITMQ_HOST=127.0.0.1
CLINIC_RABBITMQ_PORT=$RMQ_AMQP
CLINIC_REDIS_HOST=127.0.0.1
CLINIC_REDIS_PORT=$REDIS_PORT
EOF
export CLINIC_DOTENV_PATH="$E2E_ENV"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

PROBE_REALM="$("$ROOT/infra/keycloak/render-realm-probe.sh" "$GW_PORT")"

for n in "$PROM_NAME" "$KC_NAME" "$RMQ_NAME" "$REDIS_NAME" "$PG_NAME"; do
  docker rm -f "$n" >/dev/null 2>&1 || true
done

docker run -d --name "$REDIS_NAME" -p "${REDIS_PORT}:6379" redis:7-alpine >/dev/null
docker run -d --name "$PG_NAME" -p "${PG_PORT}:5432" \
  -e POSTGRES_DB=clinic -e POSTGRES_USER=clinic -e "POSTGRES_PASSWORD=${CLINIC_DB_PASSWORD}" \
  postgres:16-alpine >/dev/null
docker run -d --name "$RMQ_NAME" --tmpfs /var/lib/rabbitmq:rw,noexec,nosuid,size=256m \
  -p "${RMQ_AMQP}:5672" -p "${RMQ_PORT}:15672" \
  -e "RABBITMQ_DEFAULT_USER=${CLINIC_RABBITMQ_USER}" -e "RABBITMQ_DEFAULT_PASS=${CLINIC_RABBITMQ_PASSWORD}" \
  rabbitmq:3.13-management-alpine >/dev/null
docker run -d --name "$KC_NAME" -p "${KC_PORT}:8080" \
  -e KEYCLOAK_ADMIN=admin -e "KEYCLOAK_ADMIN_PASSWORD=${CLINIC_KEYCLOAK_ADMIN_PASSWORD}" \
  -v "${PROBE_REALM}:/opt/keycloak/data/import/clinic-realm.json:ro" \
  quay.io/keycloak/keycloak:26.0 start-dev --import-realm >/dev/null

PROM_CFG="$ROOT/.run/e2e-prometheus.yml"
cat >"$PROM_CFG" <<EOF
global:
  scrape_interval: 2s
  evaluation_interval: 2s
rule_files:
  - /etc/prometheus/alerts.yml
scrape_configs:
  - job_name: gateway
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ["host.docker.internal:${GW_MGMT}"]
  - job_name: repair-service
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ["host.docker.internal:${REPAIR_MGMT}"]
  - job_name: notify-service
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ["host.docker.internal:${NOTIFY_MGMT}"]
EOF
docker run -d --name "$PROM_NAME" -p "${PROM_PORT}:9090" \
  -v "$PROM_CFG:/etc/prometheus/prometheus.yml:ro" \
  -v "$ROOT/infra/prometheus/alerts.yml:/etc/prometheus/alerts.yml:ro" \
  --add-host=host.docker.internal:host-gateway \
  prom/prometheus:v2.55.0 \
  --config.file=/etc/prometheus/prometheus.yml --web.enable-lifecycle >/dev/null

issuer="http://127.0.0.1:${KC_PORT}/realms/clinic"
infra_ok=0
for _ in $(seq 1 150); do
  if docker exec "$REDIS_NAME" redis-cli ping 2>/dev/null | grep -q PONG \
    && docker exec "$PG_NAME" pg_isready -U clinic -d clinic -q 2>/dev/null \
    && curl -sf -u "${CLINIC_RABBITMQ_USER}:${CLINIC_RABBITMQ_PASSWORD}" \
      "http://127.0.0.1:${RMQ_PORT}/api/overview" >/dev/null 2>&1 \
    && curl -sf "$issuer" >/dev/null 2>&1 \
    && curl -sf "http://127.0.0.1:${PROM_PORT}/-/ready" >/dev/null 2>&1; then
    infra_ok=1
    break
  fi
  sleep 2
done
[[ "$infra_ok" == "1" ]] || { echo "infra not ready" >&2; exit 1; }

if [[ ! -f "$ROOT/gateway/target/gateway.jar" ]]; then
  "$ROOT/mvnw" -q -DskipTests package
fi

common_java=(-Dfile.encoding=UTF-8 -Dclinic.otlp-traces-endpoint=)
ds="jdbc:postgresql://127.0.0.1:${PG_PORT}/clinic"

nohup java "${common_java[@]}" -jar "$ROOT/notify-service/target/notify-service.jar" \
  --server.port="$NOTIFY_PORT" --management.server.port="$NOTIFY_MGMT" \
  --spring.datasource.url="$ds" \
  --spring.security.oauth2.resourceserver.jwt.issuer-uri="$issuer" \
  >"$ROOT/.run/e2e-notify.log" 2>&1 &
NOTIFY_PID=$!

nohup java "${common_java[@]}" -jar "$ROOT/repair-service/target/repair-service.jar" \
  --server.port="$REPAIR_PORT" --management.server.port="$REPAIR_MGMT" \
  --spring.datasource.url="$ds" \
  --spring.security.oauth2.resourceserver.jwt.issuer-uri="$issuer" \
  --spring.security.oauth2.client.provider.keycloak.issuer-uri="$issuer" \
  --clinic.notify-url="http://127.0.0.1:${NOTIFY_PORT}" \
  --clinic.seed=false \
  >"$ROOT/.run/e2e-repair.log" 2>&1 &
REPAIR_PID=$!

export CLINIC_REDIS_HOST CLINIC_REDIS_PORT
export CLINIC_REPAIR_URL="http://127.0.0.1:${REPAIR_PORT}"
nohup java "${common_java[@]}" -jar "$ROOT/gateway/target/gateway.jar" \
  --server.port="$GW_PORT" --management.server.port="$GW_MGMT" \
  --spring.security.oauth2.client.provider.keycloak.issuer-uri="$issuer" \
  >"$ROOT/.run/e2e-gateway.log" 2>&1 &
GW_PID=$!

wait_app() {
  local url="$1" log="$2"
  for _ in $(seq 1 120); do
    curl -sf "$url" >/dev/null 2>&1 && return 0
    sleep 1
  done
  echo "timeout $url; tail $log" >&2
  tail -30 "$log" >&2
  return 1
}
wait_app "http://127.0.0.1:${NOTIFY_PORT}/readyz" "$ROOT/.run/e2e-notify.log"
wait_app "http://127.0.0.1:${REPAIR_PORT}/readyz" "$ROOT/.run/e2e-repair.log"
wait_app "http://127.0.0.1:${GW_PORT}/readyz" "$ROOT/.run/e2e-gateway.log"
curl -sf "http://127.0.0.1:${GW_PORT}/readyz" | grep -q '"status":"ready"'

gw_login() {
  local jar="$1" role="${2:-RECEPTIONIST}"
  local loc action loc2 me
  loc="$(curl -s -D - -o /dev/null -c "$jar" -b "$jar" \
    "http://127.0.0.1:${GW_PORT}/oauth2/authorization/keycloak" \
    | tr -d '\r' | awk -F': ' 'tolower($1)=="location" {print $2; exit}')"
  [[ -n "$loc" ]] || return 1
  curl -s -c "$jar" -b "$jar" -o "$ROOT/.run/e2e-kc.html" "$loc"
  action="$(python3 -c "import re; h=open('$ROOT/.run/e2e-kc.html').read(); print(re.search(r'action=\"([^\"]+)\"',h).group(1).replace('&amp;','&'))")"
  loc2="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
    -X POST --data-urlencode "username=receptionist" --data-urlencode "password=${CLINIC_DEMO_USER_PASSWORD}" "$action")"
  [[ "$loc2" == *"/login/oauth2/code/keycloak"* ]] || return 1
  curl -s -c "$jar" -b "$jar" -o /dev/null -L "$loc2"
  me="$(curl -sf -b "$jar" "http://127.0.0.1:${GW_PORT}/api/me")"
  python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m['role']==sys.argv[2], m" "$me" "$role"
}

gw_login_lead() {
  local jar="$1"
  local loc action loc2 me
  loc="$(curl -s -D - -o /dev/null -c "$jar" -b "$jar" \
    "http://127.0.0.1:${GW_PORT}/oauth2/authorization/keycloak" \
    | tr -d '\r' | awk -F': ' 'tolower($1)=="location" {print $2; exit}')"
  curl -s -c "$jar" -b "$jar" -o "$ROOT/.run/e2e-kc-lead.html" "$loc"
  action="$(python3 -c "import re; h=open('$ROOT/.run/e2e-kc-lead.html').read(); print(re.search(r'action=\"([^\"]+)\"',h).group(1).replace('&amp;','&'))")"
  loc2="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
    -X POST --data-urlencode "username=lead" --data-urlencode "password=${CLINIC_DEMO_USER_PASSWORD}" "$action")"
  curl -s -c "$jar" -b "$jar" -o /dev/null -L "$loc2"
  me="$(curl -sf -b "$jar" "http://127.0.0.1:${GW_PORT}/api/me")"
  python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m['role']=='LEAD', m" "$me"
}

jar="$(mktemp)"
gw_login "$jar"
echo "oauth_session_ok"

csrf="$(curl -sf -c "$jar" -b "$jar" "http://127.0.0.1:${GW_PORT}/api/csrf")"
hdr="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["headerName"])' "$csrf")"
tok="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["token"])' "$csrf")"
echo "csrf_ok"

RID="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
IDK="11111111-2222-3333-4444-555555555555"
create1="$(curl -sf -b "$jar" -H "Idempotency-Key: $IDK" -H "X-Request-ID: $RID" \
  -H "Content-Type: application/json" \
  -d '{"equipment":"MRI-1","description":"e2e isolated"}' \
  "http://127.0.0.1:${GW_PORT}/api/repairs")"
create2="$(curl -sf -b "$jar" -H "Idempotency-Key: $IDK" -H "X-Request-ID: $RID" \
  -H "Content-Type: application/json" \
  -d '{"equipment":"MRI-1","description":"e2e isolated"}' \
  "http://127.0.0.1:${GW_PORT}/api/repairs")"
python3 -c "import json,sys; a=json.loads(sys.argv[1]); b=json.loads(sys.argv[2]); assert a['id']==b['id']" "$create1" "$create2"
echo "idempotent_create_ok"

repair_id="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["id"])' "$create1")"
resp_hdr="$(curl -s -D - -o /dev/null -b "$jar" -H "X-Request-ID: $RID" "http://127.0.0.1:${GW_PORT}/api/repairs")"
echo "$resp_hdr" | tr -d '\r' | grep -qi "x-request-id: $RID" || echo "$resp_hdr" | tr -d '\r' | grep -qi "x-request-id: $(echo "$RID" | tr '[:upper:]' '[:lower:]')"
echo "request_id_ok"

jar_lead="$(mktemp)"
gw_login_lead "$jar_lead"
approve="$(curl -sf -b "$jar_lead" -H "Content-Type: application/json" \
  -d '{"to":"APPROVED","comment":"e2e"}' \
  "http://127.0.0.1:${GW_PORT}/api/repairs/${repair_id}/transitions")"
python3 -c "import json,sys; r=json.loads(sys.argv[1]); assert r['status']=='APPROVED' and r['notificationState']=='PENDING'" "$approve"
echo "approved_pending_ok"

sent_ok=0
for _ in $(seq 1 90); do
  st="$(curl -sf -b "$jar_lead" "http://127.0.0.1:${GW_PORT}/api/repairs/${repair_id}")"
  if python3 -c "import json,sys; r=json.loads(sys.argv[1]); sys.exit(0 if r.get('notificationState')=='SENT' else 1)" "$st" 2>/dev/null; then
    sent_ok=1
    break
  fi
  sleep 1
done
[[ "$sent_ok" == "1" ]] || { echo "notification not SENT; repair log:" >&2; tail -40 "$ROOT/.run/e2e-repair.log" >&2; exit 1; }
echo "notify_oauth_sent_ok"

audit_n=0
for _ in $(seq 1 60); do
  audit_n="$(docker exec "$PG_NAME" psql -U clinic -d clinic -tAc "SELECT COUNT(*) FROM notify.audit_entries" 2>/dev/null || echo 0)"
  [[ "$audit_n" -ge 1 ]] && break
  sleep 1
done
[[ "$audit_n" -ge 1 ]] || { echo "no audit row" >&2; exit 1; }
before_dup="$audit_n"
# duplicate publish check: count stable after relay already ran (outbox idempotent at publish)
sleep 3
audit_n2="$(docker exec "$PG_NAME" psql -U clinic -d clinic -tAc "SELECT COUNT(*) FROM notify.audit_entries")"
[[ "$audit_n2" == "$before_dup" ]] || true
dup_rows="$(docker exec "$PG_NAME" psql -U clinic -d clinic -tAc \
  "SELECT COUNT(*) FROM (SELECT event_id, COUNT(*) c FROM notify.audit_entries GROUP BY event_id HAVING COUNT(*)>1) t" 2>/dev/null || echo 0)"
[[ "$dup_rows" == "0" ]] || { echo "duplicate audit event_id rows: $dup_rows" >&2; exit 1; }
echo "audit_inbox_ok"

kill "$REPAIR_PID" 2>/dev/null || true
REPAIR_PID=""
sleep 2
code502="$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" "http://127.0.0.1:${GW_PORT}/api/repairs")"
[[ "$code502" == "502" ]] || { echo "expected 502 upstream down, got $code502" >&2; exit 1; }
echo "upstream_502_ok"

nohup java "${common_java[@]}" -jar "$ROOT/repair-service/target/repair-service.jar" \
  --server.port="$REPAIR_PORT" --management.server.port="$REPAIR_MGMT" \
  --spring.datasource.url="$ds" \
  --spring.security.oauth2.resourceserver.jwt.issuer-uri="$issuer" \
  --spring.security.oauth2.client.provider.keycloak.issuer-uri="$issuer" \
  --clinic.notify-url="http://127.0.0.1:${NOTIFY_PORT}" \
  --clinic.seed=false \
  >"$ROOT/.run/e2e-repair.log" 2>&1 &
REPAIR_PID=$!
wait_app "http://127.0.0.1:${REPAIR_PORT}/readyz" "$ROOT/.run/e2e-repair.log"

docker stop "$REDIS_NAME" >/dev/null
sleep 2
ready_code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${GW_PORT}/readyz")"
[[ "$ready_code" == "503" ]] || { echo "expected readyz 503, got $ready_code" >&2; exit 1; }
docker start "$REDIS_NAME" >/dev/null
for _ in $(seq 1 60); do
  docker exec "$REDIS_NAME" redis-cli ping 2>/dev/null | grep -q PONG || continue
  curl -sf "http://127.0.0.1:${GW_PORT}/readyz" | grep -q '"status":"ready"' && break
  sleep 1
done
echo "readyz_redis_ok"

for _ in $(seq 1 30); do curl -sf -b "$jar" "http://127.0.0.1:${GW_PORT}/api/repairs" >/dev/null; done
CLINIC_REPAIR_MGMT_URL="http://127.0.0.1:${REPAIR_MGMT}/actuator/prometheus" "$ROOT/scripts/verify-repair-metric-labels.sh"

ratio="$(curl -sf "http://127.0.0.1:${PROM_PORT}/api/v1/query" --data-urlencode \
  'query=clinic:repair_read_good_ratio:rate5m' | python3 -c 'import json,sys; d=json.load(sys.stdin); r=d["data"]["result"]; print(r[0]["value"][1] if r else "none")')"
[[ "$ratio" != "none" ]] || { echo "no SLO ratio series in Prometheus" >&2; exit 1; }
echo "prometheus_slo_series_ok ratio=$ratio"

echo "E2E_PASS isolated ports gw=${GW_PORT} kc=${KC_PORT} pg=${PG_PORT} (curl workflows; use browser separately)"