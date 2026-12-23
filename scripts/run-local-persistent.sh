#!/usr/bin/env bash
# Persistent local preview data; never loads .env or connects to shared PostgreSQL.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p tmp
exec bash scripts/run-local-standalone.sh \
  "--spring.datasource.url=jdbc:h2:file:$PWD/tmp/local-preview;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1" \
  --spring.jpa.hibernate.ddl-auto=update "$@"
