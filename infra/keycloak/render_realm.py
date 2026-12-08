#!/usr/bin/env python3
"""Render clinic-realm.json with env secrets (JSON-safe substitution)."""
from __future__ import annotations

import json
import os
import re
import sys
from pathlib import Path

REQUIRED = (
    "CLINIC_GATEWAY_CLIENT_SECRET",
    "CLINIC_NOTIFY_CLIENT_SECRET",
    "CLINIC_DEMO_USER_PASSWORD",
)
PLACEHOLDER = re.compile(
    r"\$\{(" + "|".join(re.escape(n) for n in REQUIRED) + r")\}"
)


def load_dotenv_preserve_existing(path: Path) -> None:
    if not path.is_file():
        return
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if "=" not in line:
            continue
        key, _, value = line.partition("=")
        key = key.strip()
        if not key or key in os.environ:
            continue
        value = value.strip().strip("\r")
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        os.environ[key] = value


def substitute_placeholders(text: str, values: dict[str, str]) -> str:
    def repl(match: re.Match[str]) -> str:
        name = match.group(1)
        # Embed as JSON string content (escaped quotes, unicode, etc.)
        return json.dumps(values[name])[1:-1]

    out = PLACEHOLDER.sub(repl, text)
    if "${" in out:
        raise SystemExit("unexpanded placeholders remain in rendered realm")
    return out


def apply_probe_gateway_port(doc: dict, port: int) -> None:
    if port == 8088:
        return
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


def main() -> int:
    if len(sys.argv) < 3:
        print(
            "usage: render_realm.py <template.json> <out.json> [gateway_probe_port]",
            file=sys.stderr,
        )
        return 2
    root = Path(__file__).resolve().parents[2]
    load_dotenv_preserve_existing(root / ".env")

    missing = [n for n in REQUIRED if not os.environ.get(n)]
    if missing:
        print(f"missing env: {' '.join(missing)}", file=sys.stderr)
        return 1

    src, dst = Path(sys.argv[1]), Path(sys.argv[2])
    probe_port = int(sys.argv[3]) if len(sys.argv) > 3 else None

    values = {n: os.environ[n] for n in REQUIRED}
    text = substitute_placeholders(src.read_text(encoding="utf-8"), values)
    doc = json.loads(text)
    if probe_port is not None:
        apply_probe_gateway_port(doc, probe_port)

    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(json.dumps(doc, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())