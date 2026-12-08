#!/usr/bin/env bash
# Renders a probe-only realm import outside the repo (extra redirect for isolated gateway port).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"

GW_PORT="${1:?probe gateway port required}"
OUT="$(mktemp -t clinic-realm-probe.XXXXXX.json)"
trap 'rm -f "$OUT"' EXIT

python3 - "$ROOT/infra/keycloak/clinic-realm.json" "$OUT" "$GW_PORT" <<'PY'
import json, os, sys
src, dst, port = sys.argv[1:4]
text = open(src, encoding="utf-8").read()
for name in ("CLINIC_GATEWAY_CLIENT_SECRET", "CLINIC_NOTIFY_CLIENT_SECRET"):
    text = text.replace("${%s}" % name, os.environ[name])
if "${" in text:
    raise SystemExit("unexpanded placeholders remain in rendered realm")
doc = json.loads(text)
port = int(port)
if port != 8080:
    base = f"http://127.0.0.1:{port}"
    for client in doc.get("clients", []):
        if client.get("clientId") != "clinic-gateway":
            continue
        ru = client.setdefault("redirectUris", [])
        wu = client.setdefault("webOrigins", [])
        extra_r = f"{base}/login/oauth2/code/keycloak"
        if extra_r not in ru:
            ru.append(extra_r)
        if base not in wu:
            wu.append(base)
        break
open(dst, "w", encoding="utf-8").write(json.dumps(doc, indent=2) + "\n")
PY

trap - EXIT
echo "$OUT"