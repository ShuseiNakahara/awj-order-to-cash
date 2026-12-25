#!/usr/bin/env bash
# Starts the whole compose stack, simulates one month, and checks that CDC and
# outbox events reached Kafka. Needs .env and EMPTY volumes. Leaves the stack up.
set -euo pipefail
shopt -s inherit_errexit
cd "$(dirname "$0")/.."

sql() { docker compose exec -T postgres psql -U o2c_owner -d o2c -Atc "$1"; }
# number of messages in all topics matching a regex
messages() {
  docker compose exec -T kafka /opt/kafka/bin/kafka-get-offsets.sh --bootstrap-server localhost:9092 \
    --topic-partitions "$1" | awk -F: '{ s += $3 } END { print s + 0 }'
}
ready() {
  if ! curl -fsS -o /dev/null --retry 90 --retry-delay 2 --retry-all-errors "$1" 2>/dev/null; then
    echo "not ready: $1"
    exit 1
  fi
}
# retry "command" "what": until it succeeds, for up to about 2 minutes
retry() {
  for _ in $(seq 60); do
    if "$1"; then return; fi
    sleep 2
  done
  echo "timed out: $2"; exit 1
}

docker compose up -d --build
ready http://localhost:8081/actuator/health
ready http://localhost:8180/realms/awj/.well-known/openid-configuration
ready http://localhost:8083/connectors

./infra/debezium/register.sh >/dev/null
# the outbox connector takes no snapshot: events written before its slot exists are lost
slots_active() {
  local slots
  slots=$(sql "SELECT count(*) FROM pg_replication_slots WHERE active")
  [ "$slots" = 2 ]
}
retry slots_active "replication slots"

out=$(docker compose --profile sim run --rm -T --build --entrypoint sh simulator -ec '
  o2csim --state /tmp/s.json init --start 2025-04-01
  o2csim --state /tmp/s.json backfill --until 2025-04-30
  o2csim --state /tmp/s.json status')
echo "$out"
if grep -q 'rejected:' <<<"$out"; then
  echo "the API rejected simulated events"; exit 1
fi

# the status history is insert-only, so one row = one CDC message
delivered() {
  local db kafka history events
  db=$(sql "SELECT (SELECT count(*) FROM sales.sales_order_status_history), (SELECT count(*) FROM integration.outbox_event)")
  history=$(messages 'awj.o2c.sales.sales_order_status_history')
  events=$(messages 'awj.o2c.events.*')
  kafka="$history|$events"
  echo "status history|outbox events: db=$db kafka=$kafka"
  [ "$db" = "$kafka" ] && [[ $db != 0* && $db != *'|0' ]]
}
retry delivered "CDC delivery"
echo "e2e: OK"
