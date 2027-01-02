import copy
from datetime import date
from pathlib import Path
from types import SimpleNamespace
from typing import Any, cast

import pytest
from o2c import AuthenticationError, Resource

from o2csim import engine
from o2csim.desks import Desks
from o2csim.sim import Sim

ORDER = "salesOrders/1"
CUSTOMER = "customers/C1"


class Backend:
    """受注 1 件と、その出荷を保持する API の代役。部門と操作の種類は区別しない。"""

    def __init__(self, state: str) -> None:
        self.state = state
        self.shipments: dict[str, dict[str, Any]] = {}
        self.updates: list[dict[str, Any]] = []
        self.sales_orders = SimpleNamespace(
            get=lambda _: Resource(self.order(), "1"), release_credit_hold=self.release
        )
        self.shipments_service = SimpleNamespace(
            create=self.plan,
            get=lambda name: Resource(self.shipments[name], "1"),
            ship=self.ship,
        )
        self.customers = SimpleNamespace(
            get=lambda _: Resource({}, "1"), update=self.update
        )

    def desks(self) -> Desks:
        desk = SimpleNamespace(
            sales_orders=self.sales_orders,
            shipments=self.shipments_service,
            customers=self.customers,
        )
        return cast(
            Desks,
            SimpleNamespace(
                warehouse=desk, credit=desk, sales=desk, key=lambda key: key
            ),
        )

    def order(self) -> dict[str, Any]:
        lines = [
            {"lineNumber": n, "quantity": {"value": "10"}, "location": "locations/A"}
            for n in range(1, 101)
        ]
        total = {"currencyCode": "JPY", "units": "1", "nanos": 0}
        return {"name": ORDER, "state": self.state, "lines": lines, "totalDue": total}

    def release(self, name: str, *, etag: str) -> Resource[dict[str, Any]]:
        self.state = "CONFIRMED"
        return Resource(self.order(), "2")

    def plan(
        self, body: dict[str, Any], *, idempotency_key: str
    ) -> Resource[dict[str, Any]]:
        new = {**body, "name": idempotency_key, "state": "PLANNED"}
        stored = self.shipments.setdefault(idempotency_key, new)
        assert stored["lines"] == body["lines"]  # 異なる要求は、API が 422 で拒否する
        return Resource(stored, None)

    def ship(
        self, name: str, body: dict[str, Any], *, etag: str
    ) -> Resource[dict[str, Any]]:
        self.shipments[name]["state"] = "SHIPPED"
        self.state = "PARTIALLY_SHIPPED"
        return Resource(self.shipments[name], "2")

    def update(
        self, name: str, patch: dict[str, Any], *, etag: str
    ) -> Resource[dict[str, Any]]:
        self.updates.append(patch)
        return Resource({}, "2")


def simulation(backend: Backend) -> Sim:
    state = Sim.new_state(1, 0.01, date(2025, 4, 1))
    state["customers"][CUSTOMER] = cast(
        Any,
        {
            "name": "有限会社山田",
            "legal_form": "有限会社",
            "payer": "ﾕ)ﾔﾏﾀﾞ",
            "segment": "SPECIALTY_DEALER",
            "active": True,
            "limit": 1_000_000,
            "pay": {"chronic": False},
            "sales": {},
        },
    )
    return Sim(backend.desks(), Path("unused.json"), state)


def rerun(sim: Sim, limit: str) -> None:
    """イベントを実行し、保存前に異常終了したものとして、同じ状態から再実行する。"""
    before = copy.deepcopy(sim.s)
    engine.process_until(sim, limit)
    first = sim.s
    sim.s = before
    engine.process_until(sim, limit)
    assert sim.s == first


def test_a_rerun_schedules_the_same_deliveries_and_backorder() -> None:
    backend = Backend("CONFIRMED")
    sim = simulation(backend)
    sim.push("2025-04-02T13:00", "fulfil", order=ORDER)
    rerun(sim, "2025-04-02T23:59")
    (backorder,) = [e[3] for e in sim.s["queue"] if e[2] == "fulfil"]
    assert "deliver" in {e[2] for e in sim.s["queue"]}

    (shipped,) = backend.shipments.values()
    quantity = sum(int(x["quantity"]["value"]) for x in shipped["lines"])
    assert quantity + sum(int(q) for _, q in backorder["backorder"]) == 1000


def test_a_rerun_schedules_the_shipment_of_a_released_order() -> None:
    sim = simulation(Backend("CREDIT_HOLD"))
    sim.s["holds"] = [[ORDER, CUSTOMER, "2025-04-01"]]
    sim.push("2025-04-02T10:00", "credit_desk")
    rerun(sim, "2025-04-02T10:00")
    assert [e[2] for e in sim.s["queue"]] == ["fulfil"]


def test_a_rerun_renames_the_customer_once() -> None:
    backend = Backend("CONFIRMED")
    sim = simulation(backend)
    sim.push("2025-04-02T10:15", "rename", customer=CUSTOMER)
    rerun(sim, "2025-04-02T23:59")
    assert backend.updates == [{"title": "株式会社山田"}] * 2


def test_the_credit_review_uses_the_last_three_months() -> None:
    backend = Backend("CONFIRMED")
    sim = simulation(backend)
    sim.s["customers"][CUSTOMER]["sales"] = {
        "2024-12": 90_000_000,
        "2025-01": 1_000_000,
        "2025-02": 4_000_000,
        "2025-03": 1_000_000,
    }
    sim.push("2025-04-01T15:00", "credit_review")
    engine.process_until(sim, "2025-04-01T23:59")
    assert sim.s["customers"][CUSTOMER]["limit"] == 5_000_000


def test_an_authentication_failure_stops_the_simulation(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    def fail(sim: Sim, when: str) -> None:
        raise AuthenticationError("no realm")

    monkeypatch.setitem(engine.HANDLERS, "fx", fail)
    sim = simulation(Backend("CONFIRMED"))
    sim.push("2025-04-02T08:30", "fx")
    with pytest.raises(AuthenticationError):
        engine.process_until(sim, "2025-04-02T23:59")
