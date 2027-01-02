"""与信部門の業務。保留の審査と、与信限度額の見直しを扱う。"""

from __future__ import annotations

from datetime import timedelta

from o2csim import jpcal
from o2csim.desks import change
from o2csim.market import LEAD_BDAYS
from o2csim.sim import Sim
from o2csim.values import D, at, money


def set_credit_limit(sim: Sim, customer: str, limit: int) -> None:
    customers = sim.desks.credit.customers
    patch = {"creditLimit": money(D(limit), "JPY")}
    change(customers.get, customers.update, customer, patch)


def on_credit_desk(sim: Sim, when: str) -> None:
    rng, d = sim.rng, sim.today
    orders = sim.desks.credit.sales_orders
    keep = []
    for order, cust, since in sim.s["holds"]:
        if since >= d.isoformat():
            keep.append([order, cust, since])
            continue
        c = sim.s["customers"][cust]
        roll = rng.random()
        if roll < 0.08 or c["pay"]["chronic"] and roll < 0.4:
            sim.push(
                at(d, 10, rng.randint(5, 50)),
                "cancel",
                order=order,
                reason="CREDIT_REJECTED",
            )
            continue
        if roll > 0.85:
            new_limit = int(c["limit"] * 1.5 // 100000 * 100000)
            set_credit_limit(sim, cust, new_limit)
            c["limit"] = new_limit
        released = change(
            orders.get,
            orders.release_credit_hold,
            order,
            skip_if=lambda o: o["state"] != "CREDIT_HOLD",
        )
        if released["state"] == "CONFIRMED":
            lead = rng.randint(*LEAD_BDAYS[c["segment"]])
            sim.push(
                at(
                    jpcal.COMPANY.get_nth_working_day(d, max(1, lead - 1)),
                    13,
                    rng.randint(0, 59),
                ),
                "fulfil",
                order=order,
            )
    sim.s["holds"] = keep


def on_credit_review(sim: Sim, when: str) -> None:
    """四半期ごとに、直近 3 か月の購入額に応じて与信限度額を見直す (2.5 か月分)。"""
    d = sim.today
    months, first = [], d.replace(day=1)
    for _ in range(3):
        first = (first - timedelta(days=1)).replace(day=1)
        months.append(first.strftime("%Y-%m"))
    for code, c in sim.s["customers"].items():
        if not c["active"]:
            continue
        avg = sum(c["sales"].get(m, 0) for m in months) / 3
        if avg <= 0:
            continue
        target = max(300000, int(avg * 2.5 // 100000 * 100000))
        if abs(target - c["limit"]) / c["limit"] > 0.25:
            set_credit_limit(sim, code, target)
            c["limit"] = target
