#!/usr/bin/env sh
# マイグレーション、CDC の設定、ロール、組織の初期データを「空の」データベースに適用する。
# WITH_SAMPLE=0 を指定しない限り、開発用サンプルの登録と SQL スモークテストも実行する。
# 接続先は libpq の標準の環境変数 (PGHOST, PGPORT, PGUSER, PGDATABASE) で指定する。
#   PGDATABASE=o2c_test ./scripts/test-db.sh
#   PGDATABASE=o2c_sim WITH_SAMPLE=0 ./scripts/test-db.sh   # シミュレータ用
set -eu
cd "$(dirname "$0")/.."
for f in db/migration/V*.sql; do
  echo "migrate: $f"
  psql -q -X -v ON_ERROR_STOP=1 -1 -f "$f" >/dev/null
done
psql -q -X -v ON_ERROR_STOP=1 -v cdc_password="${CDC_PASSWORD:-dev-only}" -f db/cdc/01_logical_replication.sql >/dev/null 2>&1
psql -q -X -v ON_ERROR_STOP=1 -v app_password="${APP_PASSWORD:-dev-only}" -v readonly_password="${READONLY_PASSWORD:-dev-only}" -f db/roles/01_app_roles.sql >/dev/null
psql -q -X -v ON_ERROR_STOP=1 -f db/seed/bootstrap_org.sql
if [ "${WITH_SAMPLE:-1}" = "1" ]; then
  psql -q -X -v ON_ERROR_STOP=1 -f db/seed/dev_sample.sql
  psql -q -X -v ON_ERROR_STOP=1 -f db/tests/smoke_o2c.sql
fi
