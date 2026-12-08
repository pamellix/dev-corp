#!/usr/bin/env bash
# Throwaway Keycloak: proves render-realm.sh + --import-realm honors env secrets (no admin sync).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REDIR='http://127.0.0.1:8088/login/oauth2/code/keycloak'
NAME="clinic-kc-import-verify-$$"
PORT=$((19000 + RANDOM % 1000))
KC_BASE="http://127.0.0.1:${PORT}"
PASS=0
FAIL=0

cleanup() { docker rm -f "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT

run_case() {
  local label="$1"
  shift
  export CLINIC_GATEWAY_CLIENT_SECRET="$1"
  export CLINIC_NOTIFY_CLIENT_SECRET="$2"
  export CLINIC_DEMO_USER_PASSWORD="$3"
  if python3 "$ROOT/infra/keycloak/render_realm.py" \
    "$ROOT/infra/keycloak/clinic-realm.json" "$ROOT/.run/clinic-realm.json" \
    && python3 - "$ROOT/.run/clinic-realm.json" <<'PY'
import json, sys
json.load(open(sys.argv[1]))
PY
  then
    :
  else
    echo "FAIL $label: render"
    FAIL=$((FAIL + 1))
    return
  fi

  docker rm -f "$NAME" >/dev/null 2>&1 || true
  docker run -d --name "$NAME" -p "${PORT}:8080" \
    -e KEYCLOAK_ADMIN=admin -e KEYCLOAK_ADMIN_PASSWORD=admin \
    -v "$ROOT/.run/clinic-realm.json:/opt/keycloak/data/import/clinic-realm.json:ro" \
    quay.io/keycloak/keycloak:26.0 start-dev --import-realm >/dev/null

  for _ in $(seq 1 60); do
    curl -sf "$KC_BASE/realms/clinic" >/dev/null && break
    sleep 2
  done

  if ! python3 - "$KC_BASE" "$REDIR" <<'PY'
import base64, json, os, re, subprocess, sys, tempfile, urllib.parse

base, redirect = sys.argv[1:3]
gw = os.environ["CLINIC_GATEWAY_CLIENT_SECRET"]
notify = os.environ["CLINIC_NOTIFY_CLIENT_SECRET"]
demo = os.environ["CLINIC_DEMO_USER_PASSWORD"]
tmp = tempfile.mkdtemp()
cj = f"{tmp}/cj"

def curl_json(args):
    raw = subprocess.check_output(["curl", "-s", *args], text=True)
    return json.loads(raw)

cc = subprocess.check_output(
    ["curl", "-s", "-o", "/dev/null", "-w", "%{http_code}",
     "-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
     "-d", "grant_type=client_credentials", "-d", "client_id=clinic-notify",
     "-d", f"client_secret={notify}"],
    text=True)
assert cc.strip() == "200", f"cc status {cc}"
cc_bad = subprocess.check_output(
    ["curl", "-s", "-o", "/dev/null", "-w", "%{http_code}",
     "-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
     "-d", "grant_type=client_credentials", "-d", "client_id=clinic-notify",
     "-d", "client_secret=definitely-wrong"],
    text=True)
assert cc_bad.strip() == "401", f"cc_bad status {cc_bad}"

svc = curl_json(["-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
    "-d", "grant_type=client_credentials", "-d", "client_id=clinic-notify",
    "-d", f"client_secret={notify}"])

def claims(token):
    payload = token.split(".")[1]
    payload += "=" * ((4 - len(payload) % 4) % 4)
    return json.loads(base64.urlsafe_b64decode(payload))

svc_c = claims(svc["access_token"])
aud = svc_c["aud"] if isinstance(svc_c["aud"], list) else [svc_c["aud"]]
assert "notify-service" in aud
assert "NOTIFY_CALLER" in svc_c.get("realm_access", {}).get("roles", [])

subprocess.run(["curl", "-s", "-c", cj, "-b", cj, "-o", f"{tmp}/login.html",
    f"{base}/realms/clinic/protocol/openid-connect/auth?"
    + urllib.parse.urlencode({"client_id": "clinic-gateway", "response_type": "code",
                              "scope": "openid", "redirect_uri": redirect})],
    check=True)
html = open(f"{tmp}/login.html").read()
action = re.search(r'action="([^"]+)"', html).group(1).replace("&amp;", "&")
out = subprocess.check_output(
    ["curl", "-s", "-c", cj, "-b", cj, "-o", "/dev/null", "-w", "%{redirect_url}",
     "-X", "POST", "--data-urlencode", "username=receptionist", "--data-urlencode", f"password={demo}", action],
    text=True)
assert redirect in out and "code=" in out, f"login redirect {out!r}"
code = urllib.parse.parse_qs(urllib.parse.urlparse(out).query)["code"][0]

tok_bad = subprocess.check_output(
    ["curl", "-s", "-o", "/dev/null", "-w", "%{http_code}",
     "-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
     "-d", "grant_type=authorization_code", "-d", "client_id=clinic-gateway",
     "-d", "client_secret=wrong-secret", "-d", f"redirect_uri={redirect}",
     "-d", f"code={code}"],
    text=True)
assert tok_bad.strip() == "401", f"gw_wrong status {tok_bad}"

user = curl_json(["-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
    "-d", "grant_type=authorization_code", "-d", "client_id=clinic-gateway",
    "-d", f"client_secret={gw}", "-d", f"redirect_uri={redirect}", "-d", f"code={code}"])
usr = claims(user["access_token"])
aud_u = usr["aud"] if isinstance(usr["aud"], list) else [usr["aud"]]
assert "repair-service" in aud_u
roles = usr.get("realm_access", {}).get("roles", [])
assert "RECEPTIONIST" in roles and "NOTIFY_CALLER" not in roles
PY
  then
    echo "FAIL $label: oauth"
    FAIL=$((FAIL + 1))
  else
    echo "OK $label"
    PASS=$((PASS + 1))
  fi
}

GW="gw-$(date +%s)-$RANDOM"
NT="notify-$(date +%s)-$RANDOM"
DM="demo-$(date +%s)-$RANDOM"
run_case ascii "$GW" "$NT" "$DM"

# JSON-special characters must render and import
run_case special 'gw-"quote\back' 'notify-ü-🔑' 'demo pw with spaces & sym'

echo "verify-realm-import: pass=$PASS fail=$FAIL"
[[ "$FAIL" -eq 0 ]]