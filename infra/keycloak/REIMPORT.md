# Realm reimport caveat (for docs)

`render-realm.sh` writes `.run/clinic-realm.json` with `CLINIC_GATEWAY_CLIENT_SECRET`,
`CLINIC_NOTIFY_CLIENT_SECRET`, and `CLINIC_DEMO_USER_PASSWORD`. Keycloak applies those values
only on a **fresh** realm import (`start-dev --import-realm` on an empty data directory) or an
explicit realm reimport.

Changing secrets or the demo password in `.env` does **not** update an already-running Keycloak
that was started from older rendered JSON or persistent volumes. Re-render, then reimport the
realm or update clients/users via admin tools.

Verification scripts (`infra/keycloak/verify-realm-import.sh`) use **throwaway** Docker
containers and ports; they do not remove or replace existing lab Keycloak volumes.