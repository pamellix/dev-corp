#!/usr/bin/env bash
# H2 file (read-only) → PostgreSQL via RepairH2ToPostgresMigration. No row payloads logged.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
H2_FILE="${CLINIC_H2_FILE:-$ROOT/data/repair}"
PGHOST="${CLINIC_PG_HOST:-127.0.0.1}"
PGPORT="${CLINIC_PG_PORT:-5432}"
PGDB="${CLINIC_PG_DB:-clinic}"
PGUSER="${CLINIC_PG_USER:-clinic}"

ephemeral_rehearse_password() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex 16
    return
  fi
  LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 32
}

resolve_db_password() {
  local mode="$1"
  if [[ -n "${CLINIC_DB_PASSWORD:-}" ]]; then
    PGPASSWORD="$CLINIC_DB_PASSWORD"
    return
  fi
  if [[ "$mode" == rehearse ]]; then
    PGPASSWORD="$(ephemeral_rehearse_password)"
    return
  fi
  echo "CLINIC_DB_PASSWORD must be set for import mode" >&2
  exit 1
}

usage() {
  cat <<'EOF'
Usage (from repo root):
  ./repair-service/scripts/import-h2-to-postgres.sh rehearse
      Throwaway Docker Postgres on port 55432; full verify + repeat-run guard.

  ./repair-service/scripts/import-h2-to-postgres.sh import --confirm-target=DBNAME
      Import into explicit target (must match CLINIC_PG_* / jdbc database name).
      Refuses if repair_request already has rows. Requires empty application DB.

  Environment:
    CLINIC_H2_FILE          H2 path prefix (default: data/repair)
    CLINIC_DB_PASSWORD      PostgreSQL password (required for import; rehearse generates ephemeral if unset)
    CLINIC_PG_HOST/PORT/DB/USER   Target for import mode (defaults match application.yml)
EOF
}

build_cp() {
  mvn -q -f "$ROOT/repair-service/pom.xml" compile
  local deps
  deps="$(mvn -q -f "$ROOT/repair-service/pom.xml" dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile=/dev/stdout | tail -1)"
  mkdir -p "$ROOT/repair-service/target/test-classes"
  javac -d "$ROOT/repair-service/target/test-classes" \
    -cp "$ROOT/repair-service/target/classes:$deps" \
    "$ROOT/repair-service/src/test/java/ru/clinic/repairs/repair/migrate/"*.java
  echo "$ROOT/repair-service/target/test-classes:$ROOT/repair-service/target/classes:$deps"
}

run_migrate() {
  local cp="$1" confirm="${2:-}" url="$3" user="$4" pass="$5"
  local args=(
    --h2-file="$H2_FILE"
    --jdbc-url="$url"
    --jdbc-user="$user"
    --jdbc-password="$pass"
  )
  if [[ -n "$confirm" ]]; then
    args+=(--confirm-target="$confirm")
  fi
  java -cp "$cp" ru.clinic.repairs.repair.migrate.RepairH2ToPostgresMigration "${args[@]}"
}

mode="${1:-rehearse}"
shift || true

case "$mode" in
  -h|--help|help)
    usage
    exit 0
    ;;
  rehearse)
  resolve_db_password rehearse
  PORT="${CLINIC_MIGRATE_PG_PORT:-55432}"
    DB="clinic_h2_migrate"
    CONTAINER="clinic-h2-migrate-$$"
    export PGPASSWORD
    cleanup() { docker rm -f "$CONTAINER" >/dev/null 2>&1 || true; }
    trap cleanup EXIT
    docker run -d --name "$CONTAINER" \
      -e "POSTGRES_DB=$DB" -e "POSTGRES_USER=$PGUSER" -e "POSTGRES_PASSWORD=$PGPASSWORD" \
      -p "$PORT:5432" postgres:16-alpine >/dev/null
    for _ in $(seq 1 40); do docker exec "$CONTAINER" pg_isready -U "$PGUSER" -q && break; sleep 1; done
    CP="$(build_cp)"
    URL="jdbc:postgresql://127.0.0.1:$PORT/$DB"
    if ! run_migrate "$CP" "" "$URL" "$PGUSER" "$PGPASSWORD" 2>&1 | tee /dev/stderr | grep -q MIGRATE_OK; then
      echo "first migration failed" >&2
      exit 1
    fi
    if run_migrate "$CP" "" "$URL" "$PGUSER" "$PGPASSWORD" 2>/dev/null; then
      echo "repeat-run guard failed" >&2
      exit 1
    fi
    echo "REHEARSAL_OK"
    ;;
  import)
    CONFIRM=""
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --confirm-target=*) CONFIRM="${1#*=}" ;;
        --confirm-target) shift; CONFIRM="${1:-}" ;;
        *) echo "unknown argument: $1" >&2; usage; exit 1 ;;
      esac
      shift
    done
    if [[ -z "$CONFIRM" ]]; then
      echo "--confirm-target=DBNAME is required for import" >&2
      usage
      exit 1
    fi
    if [[ "$CONFIRM" != "$PGDB" ]]; then
      echo "--confirm-target must equal CLINIC_PG_DB ($PGDB)" >&2
      exit 1
    fi
    resolve_db_password import
    export PGPASSWORD
    CP="$(build_cp)"
    URL="jdbc:postgresql://$PGHOST:$PGPORT/$PGDB"
    if ! run_migrate "$CP" "$CONFIRM" "$URL" "$PGUSER" "$PGPASSWORD" 2>&1 | tee /dev/stderr | grep -q MIGRATE_OK; then
      echo "import failed" >&2
      exit 1
    fi
    echo "IMPORT_OK"
    ;;
  *)
    usage
    exit 1
    ;;
esac