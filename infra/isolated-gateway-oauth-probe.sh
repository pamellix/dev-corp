#!/usr/bin/env bash
# Isolated OAuth probe: Redis :16379, Keycloak :18083, gateway :18080 — no lab9 volumes.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

REDIS_PORT=16379
KC_PORT=18083
GW_PORT=18080
MGMT_PORT=19080
REDIR="http://127.0.0.1:${GW_PORT}/login/oauth2/code/keycloak"
REDIS_NAME="clinic-isolated-redis"
KC_NAME="clinic-isolated-kc"
GW_PIDFILE="$ROOT/.run/gateway-isolated.pid"
GW_LOG="$ROOT/.run/gateway-isolated.log"

CREATED_REDIS=0
CREATED_KC=0
PROBE_REALM=""

cleanup_probe() {
  local ec="${1:-$?}"
  if [[ -f "$GW_PIDFILE" ]]; then
    kill "$(cat "$GW_PIDFILE")" 2>/dev/null || true
    rm -f "$GW_PIDFILE"
  fi
  local had_redis="$CREATED_REDIS" had_kc="$CREATED_KC"
  if [[ "$CREATED_REDIS" == "1" ]]; then
    docker rm -f "$REDIS_NAME" >/dev/null 2>&1 || true
  fi
  if [[ "$CREATED_KC" == "1" ]]; then
    docker rm -f "$KC_NAME" >/dev/null 2>&1 || true
  fi
  [[ -z "$PROBE_REALM" ]] || rm -f "$PROBE_REALM"
  if [[ "$had_redis" == "1" ]] && docker ps -a --format '{{.Names}}' | grep -qx "$REDIS_NAME"; then
    echo "cleanup failed: $REDIS_NAME" >&2
    ec=1
  fi
  if [[ "$had_kc" == "1" ]] && docker ps -a --format '{{.Names}}' | grep -qx "$KC_NAME"; then
    echo "cleanup failed: $KC_NAME" >&2
    ec=1
  fi
  if [[ -f "$GW_PIDFILE" ]]; then
    echo "cleanup failed: gateway pidfile" >&2
    ec=1
  fi
  exit "$ec"
}

trap 'cleanup_probe $?' EXIT

PROBE_REALM="$("$ROOT/infra/keycloak/render-realm-probe.sh" "$GW_PORT")"

docker rm -f "$REDIS_NAME" >/dev/null 2>&1 || true
docker run -d --name "$REDIS_NAME" -p "${REDIS_PORT}:6379" redis:7-alpine >/dev/null
CREATED_REDIS=1

docker rm -f "$KC_NAME" >/dev/null 2>&1 || true
docker run -d --name "$KC_NAME" -p "${KC_PORT}:8080" \
  -e KEYCLOAK_ADMIN=admin -e "KEYCLOAK_ADMIN_PASSWORD=${CLINIC_KEYCLOAK_ADMIN_PASSWORD}" \
  -v "${PROBE_REALM}:/opt/keycloak/data/import/clinic-realm.json:ro" \
  quay.io/keycloak/keycloak:26.0 start-dev --import-realm >/dev/null
CREATED_KC=1

ready=0
for _ in $(seq 1 120); do
  if docker exec "$REDIS_NAME" redis-cli ping 2>/dev/null | grep -q PONG \
     && curl -sf "http://127.0.0.1:${KC_PORT}/realms/clinic" >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 2
done
[[ "$ready" == "1" ]] || { echo "redis/keycloak not ready" >&2; exit 1; }

if [[ ! -f "$ROOT/gateway/target/gateway.jar" ]]; then
  "$ROOT/mvnw" -q -pl gateway -am -DskipTests package
fi

export CLINIC_REDIS_HOST=127.0.0.1 CLINIC_REDIS_PORT="$REDIS_PORT"
export CLINIC_GATEWAY_CLIENT_SECRET SERVER_PORT="$GW_PORT" MANAGEMENT_SERVER_PORT="$MGMT_PORT"
export SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_KEYCLOAK_ISSUER_URI="http://127.0.0.1:${KC_PORT}/realms/clinic"

nohup java -Dfile.encoding=UTF-8 -Dclinic.otlp-traces-endpoint= -jar "$ROOT/gateway/target/gateway.jar" >"$GW_LOG" 2>&1 &
echo $! >"$GW_PIDFILE"

gw_ready=0
for _ in $(seq 1 90); do
  if curl -sf "http://127.0.0.1:${GW_PORT}/livez" >/dev/null 2>&1 \
     && curl -sf "http://127.0.0.1:${GW_PORT}/readyz" | grep -q '"status":"ready"'; then
    gw_ready=1
    break
  fi
  sleep 1
done
[[ "$gw_ready" == "1" ]] || { echo "gateway not ready; log $GW_LOG" >&2; tail -20 "$GW_LOG" >&2; exit 1; }

jar="$(mktemp)"
loc="$(curl -s -D - -o /dev/null -c "$jar" -b "$jar" \
  "http://127.0.0.1:${GW_PORT}/oauth2/authorization/keycloak" \
  | tr -d '\r' | awk -F': ' 'tolower($1)=="location" {print $2; exit}')"
[[ -n "$loc" ]] || { echo "no Keycloak redirect from gateway" >&2; exit 1; }
curl -s -c "$jar" -b "$jar" -o "$ROOT/.run/probe-kc.html" "$loc"
action="$(python3 -c "import re; h=open('$ROOT/.run/probe-kc.html').read(); print(re.search(r'action=\"([^\"]+)\"',h).group(1).replace('&amp;','&'))")"
loc2="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
  -X POST --data-urlencode "username=receptionist" --data-urlencode "password=${CLINIC_DEMO_USER_PASSWORD}" "$action")"
[[ "$loc2" == *"$REDIR"* ]] || { echo "bad redirect: $loc2" >&2; exit 1; }
curl -s -c "$jar" -b "$jar" -o /dev/null -L "$loc2"
me="$(curl -sf -b "$jar" "http://127.0.0.1:${GW_PORT}/api/me")"
python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m['role']=='RECEPTIONIST', m; print('login_ok', m)" "$me"
grep -q SESSION "$jar"

me2="$(curl -sf -b "$jar" "http://127.0.0.1:${GW_PORT}/api/me")"
python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m['role']=='RECEPTIONIST'" "$me2"
echo "reload_ok"

csrf="$(curl -sf -c "$jar" -b "$jar" "http://127.0.0.1:${GW_PORT}/api/csrf")"
hdr="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["headerName"])' "$csrf")"
tok="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["token"])' "$csrf")"
code="$(curl -s -o /dev/null -w '%{http_code}' -c "$jar" -b "$jar" -X POST \
  -H "$hdr: $tok" "http://127.0.0.1:${GW_PORT}/api/logout")"
[[ "$code" == "204" ]]
me_after="$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" "http://127.0.0.1:${GW_PORT}/api/me")"
[[ "$me_after" == "401" ]] || { echo "expected 401 after logout, got $me_after" >&2; exit 1; }
echo "logout_ok"

docker stop "$REDIS_NAME" >/dev/null
sleep 2
ready_code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${GW_PORT}/readyz")"
[[ "$ready_code" == "503" ]] || { echo "expected readyz 503 without redis, got $ready_code" >&2; exit 1; }
echo "readyz_redis_down_ok"

docker start "$REDIS_NAME" >/dev/null
redis_up=0
for _ in $(seq 1 60); do
  docker exec "$REDIS_NAME" redis-cli ping 2>/dev/null | grep -q PONG || continue
  if curl -sf "http://127.0.0.1:${GW_PORT}/readyz" | grep -q '"status":"ready"'; then
    redis_up=1
    break
  fi
  sleep 1
done
[[ "$redis_up" == "1" ]] || { echo "readyz not ready after redis restart" >&2; exit 1; }
echo "readyz_redis_up_ok"

echo "PROBE_PASS isolated OAuth on ports ${GW_PORT}/${KC_PORT}/${REDIS_PORT} (curl; not browser UI)"