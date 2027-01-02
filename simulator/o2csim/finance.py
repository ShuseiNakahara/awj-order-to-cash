"""経理部門の業務。為替レートの登録と、月次締めを扱う。"""

from __future__ import annotations

import math
import random
from datetime import date, timedelta

from o2c import ApiError

from o2csim.sim import Sim


def put_fx(sim: Sim, d: date) -> None:
    close = sim.s["usd"] * (
        1 + random.Random(f"{sim.s['seed']}:fx:{d}").gauss(0, 0.002)
    )
    rate = {
        "name": f"currencyRates/usd-jpy-{d}",
        "averageRate": {"value": f"{sim.s['usd']:.4f}"},
        "endOfDayRate": {"value": f"{close:.4f}"},
    }
    sim.desks.finance.currency_rates.batch_update(
        {"allowMissing": True, "requests": [{"currencyRate": rate}]}
    )


def on_fx(sim: Sim, when: str) -> None:
    r = sim.s["usd"]
    r = r * math.exp(
        sim.rng.gauss(0, 0.005) + 0.02 * math.log(150.0 / r)
    )  # 150 の前後でランダムウォークする
    sim.s["usd"] = round(r, 2)
    put_fx(sim, sim.today)


def _close_period(sim: Sim, period: str) -> None:
    try:
        sim.desks.finance.fiscal_periods.close(period)
    except ApiError as e:
        if e.status not in (409, 422):
            raise


def close_past_periods(sim: Sim, start: date) -> None:
    """稼働開始: 開始日より前の期間を締める。"""
    for p in list(sim.desks.finance.fiscal_periods.list()):
        if p["state"] == "OPEN" and date.fromisoformat(p["lastDate"]) < start:
            _close_period(sim, p["name"])


def on_fiscal_close(sim: Sim, when: str) -> None:
    prev_end = date(sim.today.year, sim.today.month, 1) - timedelta(days=1)
    for p in list(sim.desks.finance.fiscal_periods.list()):
        if p["lastDate"] == prev_end.isoformat() and p["state"] == "OPEN":
            _close_period(sim, p["name"])
