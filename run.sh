#!/usr/bin/env bash
# Собрать три сервиса, показать их журналы в этом терминале.
# Ctrl+C останавливает все три. Закрытие окна терминала тоже.
set -euo pipefail
set -m
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"
mkdir -p "$ROOT/.run" "$ROOT/data"

"$ROOT/mvnw" -q -DskipTests package

stop_one() {
  local name="$1"
  local pidfile="$ROOT/.run/${name}.pid"
  if [[ -f "$pidfile" ]]; then
    local pid
    pid="$(cat "$pidfile")"
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
    fi
    rm -f "$pidfile"
  fi
}

cleanup() {
  trap - EXIT INT TERM HUP
  echo
  echo "останавливаю дверь, заявки и письма"
  stop_one gateway
  stop_one repair
  stop_one notify
}

trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

stop_one gateway
stop_one repair
stop_one notify

start_one() {
  local name="$1"
  local jar="$2"
  java -Dfile.encoding=UTF-8 -jar "$jar" > "$ROOT/.run/${name}.log" 2>&1 &
  echo $! > "$ROOT/.run/${name}.pid"
  echo "стартовал ${name}, pid $(cat "$ROOT/.run/${name}.pid"), журнал $ROOT/.run/${name}.log"
}

export CLINIC_DB="$ROOT/data/repair"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

if ! redis-cli -h "$CLINIC_REDIS_HOST" -p "$CLINIC_REDIS_PORT" ping 2>/dev/null | grep -q PONG; then
  echo "Redis недоступен на $CLINIC_REDIS_HOST:$CLINIC_REDIS_PORT — сначала ./infra-up.sh" >&2
  exit 1
fi

if ! docker compose -f "$ROOT/docker-compose.lab9.yml" exec -T postgres pg_isready -U clinic -d clinic -q 2>/dev/null; then
  echo "Postgres недоступен (127.0.0.1:5432, user clinic, password из CLINIC_DB_PASSWORD) — сначала ./infra-up.sh" >&2
  exit 1
fi

start_one notify "$ROOT/notify-service/target/notify-service.jar"
start_one repair "$ROOT/repair-service/target/repair-service.jar"
start_one gateway "$ROOT/gateway/target/gateway.jar"

wait_url() {
  local url="$1"
  local i
  for i in $(seq 1 60); do
    if curl -sf "$url" >/dev/null; then
      echo "готов $url"
      return 0
    fi
    sleep 1
  done
  echo "не дождались $url" >&2
  echo "последние строки журналов:" >&2
  tail -n 30 "$ROOT/.run/notify.log" "$ROOT/.run/repair.log" "$ROOT/.run/gateway.log" >&2 || true
  exit 1
}

wait_url http://127.0.0.1:8082/livez
wait_url http://127.0.0.1:8081/readyz
wait_url http://127.0.0.1:8080/livez

cat <<EOF
Система запущена.
Дверь: http://127.0.0.1:8080 | Keycloak: http://127.0.0.1:8083 | Postgres: clinic@127.0.0.1:5432 (пароль CLINIC_DB_PASSWORD, dev-default clinic)
Вход Keycloak: receptionist/desk123, lead/lead123, technician/tech123, admin/admin123
Журналы: .run/notify.log, .run/repair.log, .run/gateway.log | Ctrl+C останавливает все три.
EOF

tail -n 20 -F "$ROOT/.run/notify.log" "$ROOT/.run/repair.log" "$ROOT/.run/gateway.log"
