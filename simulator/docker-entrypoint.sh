#!/bin/sh
# First start: go-live set-up at SIM_START, backfill to yesterday, then follow the clock.
set -eu
STATE=/state/o2csim-state.json
if [ ! -f "$STATE" ]; then
  o2csim --state "$STATE" init --start "${SIM_START:?set SIM_START}" --scale "${SIM_SCALE:-0.01}" --seed "${SIM_SEED:-42}"
fi
exec o2csim --state "$STATE" live --speed "${SIM_SPEED:-1}"
