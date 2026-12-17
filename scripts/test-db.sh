#!/usr/bin/env sh
# Applies migrations, CDC setup, dev seed and the O2C smoke test to an EMPTY
# database given by standard libpq env vars (PGHOST, PGPORT, PGUSER, PGDATABASE).
#   PGDATABASE=o2c_test ./scripts/test-db.sh
set -eu
cd "$(dirname "$0")/.."
for f in db/migration/V*.sql; do
  echo "migrate: $f"
  psql -q -X -v ON_ERROR_STOP=1 -1 -f "$f" >/dev/null
done
psql -q -X -v ON_ERROR_STOP=1 -v cdc_password="${CDC_PASSWORD:-dev-only}" -f db/cdc/01_logical_replication.sql >/dev/null 2>&1
psql -q -X -v ON_ERROR_STOP=1 -f db/seed/dev_master.sql
psql -q -X -v ON_ERROR_STOP=1 -f db/tests/smoke_o2c.sql
