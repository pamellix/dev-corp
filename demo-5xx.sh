#!/usr/bin/env bash
# Показать 5xx в Grafana: остановить заявки и постучаться в дверь.
# Дверь отвечает 502, это тоже 5xx. Настоящей 500 в этом сценарии нет.
# Вернуть заявки: ./demo-5xx.sh restore
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

gateway_login() {
  local jar="$1"
  local loc action loc2
  loc="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
    "http://127.0.0.1:8080/oauth2/authorization/keycloak")"
  curl -s -c "$jar" -b "$jar" -o "$ROOT/.run/demo-kc-login.html" "$loc"
  action="$(python3 -c "import re; h=open('$ROOT/.run/demo-kc-login.html').read(); print(re.search(r'action=\"([^\"]+)\"',h).group(1).replace('&amp;','&'))")"
  loc2="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
    -X POST -d 'username=receptionist&password=desk123' "$action")"
  curl -s -c "$jar" -b "$jar" -o /dev/null -L "$loc2"
  local me
  me="$(curl -sf -b "$jar" http://127.0.0.1:8080/api/me)"
  python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m.get('role')=='RECEPTIONIST', m" "$me"
}

restore_repair() {
  if lsof -nP -iTCP:8081 -sTCP:LISTEN >/dev/null 2>&1; then
    echo "заявки уже слушают 8081"
    exit 0
  fi
  local jar="$ROOT/repair-service/target/repair-service.jar"
  if [[ ! -f "$jar" ]]; then
    echo "нет $jar — сначала ./run.sh" >&2
    exit 1
  fi
  mkdir -p "$ROOT/.run"
  java -Dfile.encoding=UTF-8 -jar "$jar" >> "$ROOT/.run/repair.log" 2>&1 &
  echo $! > "$ROOT/.run/repair.pid"
  local i
  for i in $(seq 1 60); do
    if curl -sf http://127.0.0.1:8081/readyz >/dev/null; then
      echo "заявки снова готовы, pid $(cat "$ROOT/.run/repair.pid")"
      exit 0
    fi
    sleep 1
  done
  echo "заявки не ответили на /readyz, журнал $ROOT/.run/repair.log" >&2
  exit 1
}

if [[ "${1:-}" == "restore" ]]; then
  restore_repair
fi

for url in \
  http://127.0.0.1:8080/livez \
  http://127.0.0.1:8080/readyz \
  http://127.0.0.1:8083/realms/clinic/.well-known/openid-configuration \
  http://127.0.0.1:9090/-/ready
do
  if ! curl -sf "$url" >/dev/null; then
    echo "не отвечает $url" >&2
    echo "нужны ./infra-up.sh и ./run.sh" >&2
    exit 1
  fi
done

pid=""
if [[ -f "$ROOT/.run/repair.pid" ]]; then
  pid="$(cat "$ROOT/.run/repair.pid")"
fi
if [[ -z "$pid" ]] || ! kill -0 "$pid" 2>/dev/null; then
  pid="$(lsof -nP -iTCP:8081 -sTCP:LISTEN -t 2>/dev/null | head -1 || true)"
fi
if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
  kill "$pid" 2>/dev/null || true
  for _ in $(seq 1 25); do
    kill -0 "$pid" 2>/dev/null || break
    sleep 0.2
  done
  echo "остановил заявки, pid $pid"
else
  echo "заявки уже не слушают 8081"
fi
rm -f "$ROOT/.run/repair.pid"

mkdir -p "$ROOT/.run"
jar="$(mktemp)"
trap 'rm -f "$jar"' EXIT
gateway_login "$jar"
echo "вход через Keycloak OAuth: роль RECEPTIONIST, сессия в cookie SESSION"

codes=""
for _ in $(seq 1 15); do
  code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 3 -b "$jar" http://127.0.0.1:8080/api/repairs || echo "000")"
  codes="$codes $code"
done
echo "коды двери:$codes"
bad=0
for code in $codes; do
  if [[ "$code" != "502" ]]; then
    bad=1
  fi
done
if [[ "$bad" == "1" ]]; then
  echo "ждали только 502: дверь зовёт заявки и не дожидается их" >&2
  exit 1
fi

sleep 6
increase="$(curl -sf -G http://127.0.0.1:9090/api/v1/query \
  --data-urlencode 'query=sum(increase(http_server_requests_seconds_count{job="gateway",status="502"}[2m]))' \
  | python3 -c 'import json,sys; r=json.load(sys.stdin)["data"]["result"]; print(r[0]["value"][1] if r else "0")')"
echo "Prometheus видит прирост 502 у двери за 2 минуты: $increase"
echo "Grafana: http://127.0.0.1:3000  (admin / admin), доска Clinic HTTP / 5xx"
echo "Смотри «5xx by service»: ряд gateway. Это 502, не 500."
echo "Заявки всё ещё остановлены. На странице 8080 кнопка списка тоже даст 502."
echo "Вернуть их: ./demo-5xx.sh restore"