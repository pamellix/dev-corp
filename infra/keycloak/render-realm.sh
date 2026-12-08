#!/usr/bin/env bash
# Renders dev realm import with secrets from infra/dev-env.sh (never commit .run/clinic-realm.json).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=infra/dev-env.sh
source "$ROOT/infra/dev-env.sh"
mkdir -p "$ROOT/.run"
python3 - "$ROOT/infra/keycloak/clinic-realm.json" "$ROOT/.run/clinic-realm.json" <<'PY'
import os, sys
src, dst = sys.argv[1:3]
text = open(src, encoding="utf-8").read()
for name in ("CLINIC_GATEWAY_CLIENT_SECRET", "CLINIC_NOTIFY_CLIENT_SECRET"):
    text = text.replace("${%s}" % name, os.environ[name])
if "${" in text:
    raise SystemExit("unexpanded placeholders remain in rendered realm")
open(dst, "w", encoding="utf-8").write(text)
PY
echo "rendered $ROOT/.run/clinic-realm.json"