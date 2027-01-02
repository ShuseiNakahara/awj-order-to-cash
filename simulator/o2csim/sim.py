"""シミュレーションの状態。全モジュールの関数が、最初の引数として受け取る。"""

from __future__ import annotations

import heapq
import json
import os
import random
from collections import Counter
from datetime import date
from pathlib import Path
from typing import cast

from o2csim.desks import Desks
from o2csim.model import State


class Sim:
    def __init__(self, desks: Desks, state_path: Path, state: State) -> None:
        self.desks = desks
        self.path = state_path
        self.s = state
        self.rng = random.Random()
        self.today = (
            date.min
        )  # シミュレーション上の日付。setup、begin_day、process_until が設定する
        self.stats: Counter[str] = Counter()

    @staticmethod
    def new_state(seed: int, scale: float, start: date) -> State:
        return {
            "run_id": f"{seed}-{scale}-{start}-{os.urandom(4).hex()}",
            "seed": seed,
            "scale": scale,
            "start": start.isoformat(),
            "day": "",
            "built_day": None,
            "seq": 0,
            "customers": {},
            "products": {},
            "families": {},
            "employees": {},
            "province_territory": {},
            "queue": [],
            "holds": [],
            "payments": {},
            "usd": 150.0,
            "next_customer": 100001,
            "next_launch": 0,
            "next_retire": 0,
            "realign_index": 0,
            "used_names": [],
            "totals": {},
        }

    @staticmethod
    def load(path: Path) -> State:
        return cast(State, json.loads(path.read_text(encoding="utf-8")))

    def save(self) -> None:
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(
            json.dumps(self.s, ensure_ascii=False, separators=(",", ":")),
            encoding="utf-8",
        )
        tmp.replace(self.path)

    def push(
        self, when: str, kind: str, **payload: str | int | list[list[str]]
    ) -> None:
        self.s["seq"] += 1
        heapq.heappush(self.s["queue"], [when, self.s["seq"], kind, payload])
