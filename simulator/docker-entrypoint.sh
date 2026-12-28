#!/bin/sh
# 初回の起動時は SIM_START 時点で初期設定を行い、昨日までを一括生成してから、実時間に追従する。
set -eu
STATE=/state/o2csim-state.json
if [ ! -f "$STATE" ]; then
  o2csim --state "$STATE" init --start "${SIM_START:?set SIM_START}" --scale "${SIM_SCALE:-0.01}" --seed "${SIM_SEED:-42}"
fi
exec o2csim --state "$STATE" live --speed "${SIM_SPEED:-1}"
