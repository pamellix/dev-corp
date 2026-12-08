#!/usr/bin/env bash
# Real OAuth via gateway — needs gateway :8088, Keycloak :8085, Redis.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

jar="$(mktemp)"
trap 'rm -f "$jar"' EXIT

curl -sf http://127.0.0.1:8088/livez >/dev/null
curl -sf http://127.0.0.1:8085/realms/clinic >/dev/null

loc="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
  "http://127.0.0.1:8088/oauth2/authorization/keycloak")"
[[ -n "$loc" ]]

curl -s -c "$jar" -b "$jar" -o "$ROOT/.run/gw-login.html" "$loc"
action="$(python3 -c "import re; h=open('$ROOT/.run/gw-login.html').read(); print(re.search(r'action=\"([^\"]+)\"',h).group(1).replace('&amp;','&'))")"
loc2="$(curl -s -c "$jar" -b "$jar" -o /dev/null -w '%{redirect_url}' \
  -X POST --data-urlencode "username=receptionist" --data-urlencode "password=${CLINIC_DEMO_USER_PASSWORD}" "$action")"
[[ "$loc2" == *"/login/oauth2/code/keycloak"* ]]

curl -s -c "$jar" -b "$jar" -o /dev/null -L "$loc2"
me="$(curl -sf -b "$jar" http://127.0.0.1:8088/api/me)"
python3 -c "import json,sys; m=json.loads(sys.argv[1]); assert m.get('role')=='RECEPTIONIST', m; print('ok /api/me', m)" "$me"
grep -q SESSION "$jar" || { echo "нет cookie SESSION в $jar" >&2; exit 1; }
echo "ok gateway OAuth session + RECEPTIONIST"