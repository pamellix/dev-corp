#!/usr/bin/env bash
# Одна команда: собрать три сервиса и запустить их.
set -euo pipefail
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

stop_one gateway
stop_one repair
stop_one notify

start_one() {
  local name="$1"
  local jar="$2"
  nohup java -Dfile.encoding=UTF-8 -jar "$jar" > "$ROOT/.run/${name}.log" 2>&1 &
  echo $! > "$ROOT/.run/${name}.pid"
  echo "стартовал ${name}, pid $(cat "$ROOT/.run/${name}.pid"), журнал $ROOT/.run/${name}.log"
}

export CLINIC_DB="$ROOT/data/repair"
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
Дверь для сотрудников: http://127.0.0.1:8080
Учётные записи: receptionist/desk123, lead/lead123, technician/tech123, admin/admin123
Остановить: $ROOT/stop.sh
EOF
