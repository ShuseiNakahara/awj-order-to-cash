#!/usr/bin/env sh
# 2 つの Debezium コネクタを、ローカルの Kafka Connect に登録する。
set -eu
cd "$(dirname "$0")"
for f in o2c-cdc.json o2c-outbox.json; do
  curl -fsS -X POST -H 'Content-Type: application/json' --data @"$f" http://localhost:8083/connectors
  echo
done
