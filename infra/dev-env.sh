# Load optional repo-root .env without overriding already-exported variables
# (same rule as infra/keycloak/render_realm.py load_dotenv_preserve_existing).
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

clinic_load_dotenv_preserve() {
  local envfile="$1"
  [[ -f "$envfile" ]] || return 0
  local line key value
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%%$'\r'}"
    [[ -z "$line" || "$line" =~ ^[[:space:]]*# ]] && continue
    [[ "$line" != *"="* ]] && continue
    key="${line%%=*}"
    key="${key//[[:space:]]/}"
    [[ -z "$key" ]] && continue
    if [[ -n "${!key+x}" ]]; then
      continue
    fi
    value="${line#*=}"
    value="${value#"${value%%[![:space:]]*}"}"
    value="${value%"${value##*[![:space:]]}"}"
    if [[ ${#value} -ge 2 && ( "${value:0:1}" == "'" && "${value: -1}" == "'" || "${value:0:1}" == '"' && "${value: -1}" == '"' ) ]]; then
      value="${value:1:-1}"
    fi
    export "$key=$value"
  done <"$envfile"
}

clinic_load_dotenv_preserve "${CLINIC_DOTENV_PATH:-$ROOT/.env}"

clinic_require_vars() {
  local missing=()
  for v in "$@"; do
    if [[ -z "${!v:-}" ]]; then
      missing+=("$v")
    fi
  done
  if ((${#missing[@]})); then
    echo "missing env: ${missing[*]} — run ./scripts/init-local-env.sh or export explicitly" >&2
    exit 1
  fi
}

clinic_require_vars \
  CLINIC_DB_PASSWORD \
  CLINIC_GATEWAY_CLIENT_SECRET \
  CLINIC_NOTIFY_CLIENT_SECRET \
  CLINIC_DEMO_USER_PASSWORD \
  CLINIC_KEYCLOAK_ADMIN_PASSWORD \
  CLINIC_GRAFANA_ADMIN_PASSWORD \
  CLINIC_RABBITMQ_PASSWORD

: "${CLINIC_REDIS_HOST:=127.0.0.1}"
: "${CLINIC_REDIS_PORT:=6379}"
: "${CLINIC_RABBITMQ_USER:=clinic}"

export CLINIC_DB_PASSWORD
export CLINIC_GATEWAY_CLIENT_SECRET
export CLINIC_NOTIFY_CLIENT_SECRET
export CLINIC_DEMO_USER_PASSWORD
export CLINIC_KEYCLOAK_ADMIN_PASSWORD
export CLINIC_GRAFANA_ADMIN_PASSWORD
export CLINIC_RABBITMQ_PASSWORD
export CLINIC_REDIS_HOST
export CLINIC_REDIS_PORT
export CLINIC_RABBITMQ_USER