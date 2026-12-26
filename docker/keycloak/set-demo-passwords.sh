#!/usr/bin/env bash
# Sets the passwords of the realm's demo users (viewer, reviewer, admin) in the running Keycloak container.
# The realm file deliberately has no passwords, so this runs once after each fresh Keycloak start.
#
# Run from the repo root, after:  docker compose -f docker-compose.yml -f docker-compose.keycloak.yml up -d keycloak
#
#   bash docker/keycloak/set-demo-passwords.sh
#
# Reads from the environment, or from the repo-root .env (gitignored):
#   KEYCLOAK_ADMIN_USERNAME, KEYCLOAK_ADMIN_PASSWORD               the bootstrap admin of the master realm
#   KEYCLOAK_DEMO_VIEWER_PASSWORD, KEYCLOAK_DEMO_REVIEWER_PASSWORD,
#   KEYCLOAK_DEMO_ADMIN_PASSWORD                                   the demo users' passwords
set -euo pipefail

# Git Bash on Windows rewrites arguments that look like paths (/opt/..., /tmp/...) into Windows paths, which breaks
# docker exec. This switches that off; it does nothing on Linux, macOS or WSL.
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
if [ -f "$ROOT/.env" ]; then
  set -a
  # shellcheck disable=SC1091
  . "$ROOT/.env"
  set +a
fi

: "${KEYCLOAK_ADMIN_USERNAME:?set KEYCLOAK_ADMIN_USERNAME in .env}"
: "${KEYCLOAK_ADMIN_PASSWORD:?set KEYCLOAK_ADMIN_PASSWORD in .env}"
: "${KEYCLOAK_DEMO_VIEWER_PASSWORD:?set KEYCLOAK_DEMO_VIEWER_PASSWORD in .env}"
: "${KEYCLOAK_DEMO_REVIEWER_PASSWORD:?set KEYCLOAK_DEMO_REVIEWER_PASSWORD in .env}"
: "${KEYCLOAK_DEMO_ADMIN_PASSWORD:?set KEYCLOAK_DEMO_ADMIN_PASSWORD in .env}"

CONTAINER="${KEYCLOAK_CONTAINER:-reconiq-keycloak}"
KCADM=(docker exec "$CONTAINER" /opt/keycloak/bin/kcadm.sh)
CONFIG=(--config /tmp/kcadm.config)

# Keycloak takes a few seconds to accept logins after the container starts.
for attempt in $(seq 1 30); do
  if "${KCADM[@]}" config credentials "${CONFIG[@]}" --server http://localhost:8080 --realm master \
      --user "$KEYCLOAK_ADMIN_USERNAME" --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null 2>&1; then
    break
  fi
  if [ "$attempt" -eq 30 ]; then
    echo "Could not sign in to Keycloak in $CONTAINER as $KEYCLOAK_ADMIN_USERNAME" >&2
    exit 1
  fi
  sleep 2
done

set_password() {
  "${KCADM[@]}" set-password "${CONFIG[@]}" -r reconiq --username "$1" --new-password "$2"
  echo "Password set for $1"
}

set_password viewer "$KEYCLOAK_DEMO_VIEWER_PASSWORD"
set_password reviewer "$KEYCLOAK_DEMO_REVIEWER_PASSWORD"
set_password admin "$KEYCLOAK_DEMO_ADMIN_PASSWORD"
