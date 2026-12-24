#!/usr/bin/env bash
# Default local API and persistent PostgreSQL. Never falls back to H2.
set -euo pipefail
cd "$(dirname "$0")/.."
docker compose --env-file .env.dev -f compose.dev.yaml up -d --build db backend
for attempt in {1..60}; do
  if curl -fsS http://127.0.0.1:11080/api/auth/test; then
    printf '\nLocal PostgreSQL API ready: http://localhost:11080\n'
    exit 0
  fi
  sleep 2
done
printf 'Backend did not become ready; inspect docker compose logs backend.\n' >&2
exit 1
