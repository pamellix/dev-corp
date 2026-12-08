#!/usr/bin/env bash
# Stops only clinic Java apps from .run/*.pid — does not stop docker or other stacks.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
for name in gateway repair notify; do
  pidfile="$ROOT/.run/${name}.pid"
  if [[ -f "$pidfile" ]]; then
    pid="$(cat "$pidfile")"
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
      echo "остановлен $name ($pid)"
    fi
    rm -f "$pidfile"
  fi
done
