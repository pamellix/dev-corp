#!/usr/bin/env bash
# Throwaway Keycloak on :18083 — does not touch docker-compose.lab9 volumes.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"
"$ROOT/infra/keycloak/render-realm.sh"
NAME=clinic-kc-verify-$$
PORT=18083
REDIR='http://127.0.0.1:8088/login/oauth2/code/keycloak'
KC_BASE="http://127.0.0.1:${PORT}"
cleanup() { docker rm -f "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT

docker rm -f "$NAME" >/dev/null 2>&1 || true
docker run -d --name "$NAME" -p "${PORT}:8080" \
  -e KEYCLOAK_ADMIN=admin -e "KEYCLOAK_ADMIN_PASSWORD=${CLINIC_KEYCLOAK_ADMIN_PASSWORD}" \
  -v "$ROOT/.run/clinic-realm.json:/opt/keycloak/data/import/clinic-realm.json:ro" \
  quay.io/keycloak/keycloak:26.0 start-dev --import-realm >/dev/null

for _ in $(seq 1 90); do
  curl -sf "$KC_BASE/realms/clinic" >/dev/null && break
  sleep 2
done

python3 - "$KC_BASE" "$REDIR" <<'PY'
import base64, json, os, re, sys, urllib.parse, subprocess, tempfile

base, redirect = sys.argv[1:3]
demo = os.environ["CLINIC_DEMO_USER_PASSWORD"]
tmp = tempfile.mkdtemp()
cj = f"{tmp}/cj"

def curl(args):
    subprocess.run(["curl", "-s", "-c", cj, "-b", cj, *args], check=True)

curl(["-o", f"{tmp}/login.html", f"{base}/realms/clinic/protocol/openid-connect/auth?"
      + urllib.parse.urlencode({"client_id":"clinic-gateway","response_type":"code","scope":"openid","redirect_uri":redirect})])
html = open(f"{tmp}/login.html").read()
action = re.search(r'action="([^"]+)"', html).group(1).replace("&amp;", "&")
out = subprocess.check_output(["curl", "-s", "-c", cj, "-b", cj, "-o", "/dev/null", "-w", "%{redirect_url}",
    "-X", "POST", "--data-urlencode", "username=receptionist", "--data-urlencode", f"password={demo}", action], text=True)
assert redirect in out and "code=" in out, f"bad redirect: {out}"

notify_secret = os.environ["CLINIC_NOTIFY_CLIENT_SECRET"]
gateway_secret = os.environ["CLINIC_GATEWAY_CLIENT_SECRET"]
service = json.loads(subprocess.check_output([
    "curl", "-s", "-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
    "-d", "grant_type=client_credentials", "-d", "client_id=clinic-notify",
    "-d", f"client_secret={notify_secret}"], text=True))

def claims(token):
    payload = token.split(".")[1]
    payload += "=" * ((4 - len(payload) % 4) % 4)
    return json.loads(base64.urlsafe_b64decode(payload))

svc = claims(service["access_token"])
assert "notify-service" in (svc["aud"] if isinstance(svc["aud"], list) else [svc["aud"]])
assert "NOTIFY_CALLER" in svc.get("realm_access", {}).get("roles", [])
assert svc.get("preferred_username") == "service-account-clinic-notify"

code = urllib.parse.parse_qs(urllib.parse.urlparse(out).query)["code"][0]
user = json.loads(subprocess.check_output([
    "curl", "-s", "-X", "POST", f"{base}/realms/clinic/protocol/openid-connect/token",
    "-d", "grant_type=authorization_code", "-d", "client_id=clinic-gateway",
    "-d", f"client_secret={gateway_secret}", "-d", f"redirect_uri={redirect}",
    "-d", f"code={code}"], text=True))
usr = claims(user["access_token"])
assert "repair-service" in (usr["aud"] if isinstance(usr["aud"], list) else [usr["aud"]])
roles = usr.get("realm_access", {}).get("roles", [])
assert "RECEPTIONIST" in roles and "NOTIFY_CALLER" not in roles
print("ok: service aud/role, user aud/role, redirect", redirect)
PY