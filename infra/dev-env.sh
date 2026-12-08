# DEV-ONLY defaults for local clinic stack. Override via environment before ./infra-up.sh or ./run.sh.
# repair-service application.yml uses the same CLINIC_DB_PASSWORD default (clinic).

: "${CLINIC_DB_PASSWORD:=clinic}"
: "${CLINIC_GATEWAY_CLIENT_SECRET:=clinic-gateway-secret}"
: "${CLINIC_NOTIFY_CLIENT_SECRET:=clinic-notify-secret}"
: "${CLINIC_REDIS_HOST:=127.0.0.1}"
: "${CLINIC_REDIS_PORT:=6379}"

export CLINIC_DB_PASSWORD
export CLINIC_GATEWAY_CLIENT_SECRET
export CLINIC_NOTIFY_CLIENT_SECRET
export CLINIC_REDIS_HOST
export CLINIC_REDIS_PORT