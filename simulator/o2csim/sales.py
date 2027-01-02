"""営業部門の業務。受注の登録、確定、取消を扱う。"""

from __future__ import annotations

from datetime import date, timedelta

from o2c import ApiError
from o2c.types import SalesOrder

from o2csim import jpcal, market
from o2csim.desks import change
from o2csim.market import LEAD_BDAYS
from o2csim.sim import Sim
from o2csim.values import D, amount_of, at


def on_order(sim: Sim, when: str, customer: str, n: int) -> None:
    rng, d, c = sim.rng, sim.today, sim.s["customers"][customer]
    if not c["active"]:
        return
    lead = rng.randint(*LEAD_BDAYS[c["segment"]])
    ship = jpcal.COMPANY.get_nth_working_day(d, lead)
    po = (
        f"PO{d:%y%m%d}{rng.randint(0, 99999):05d}"
        if c["channel"] in ("EDI", "WEB") or rng.random() < 0.6
        else None
    )
    body = {
        "customer": customer,
        "orderDate": d.isoformat(),
        "orderChannel": c["channel"],
        "purchaseOrderNumber": po,
        "shippingAddressCode": rng.choice(c["ship_to"]),
        "dueDate": (
            ship + timedelta(days=1 if c["currency"] == "JPY" else 14)
        ).isoformat(),
        "lines": market.basket(sim, c, d),
    }
    key = f"order:{customer}:{d}:{n}"
    orders = sim.desks.sales.sales_orders
    so = orders.create(body, idempotency_key=sim.desks.key(key)).body
    _confirm_and_route(sim, so, ship, when)
    if c["channel"] == "EDI" and rng.random() < 0.004:
        # EDI が同じ注文を再送した場合。先方注文番号は一意であるため、API は期待どおり拒否する
        try:
            orders.create(body, idempotency_key=sim.desks.key(key + ":resend"))
        except ApiError as e:
            if e.status != 409:
                raise
            sim.stats["edi_resend_blocked"] += 1
    elif c["channel"] == "EMAIL_FAX" and rng.random() < 0.006:
        # FAX が 2 回届き、注文番号なしで 2 回入力された場合。営業管理デスクが翌朝に重複を取り消す
        dup = orders.create(
            {**body, "purchaseOrderNumber": None},
            idempotency_key=sim.desks.key(key + ":dup"),
        ).body
        _confirm(sim, dup["name"])
        sim.push(
            at(jpcal.COMPANY.get_nth_working_day(d, 1), 9, 30),
            "cancel",
            order=dup["name"],
            reason="DUPLICATE",
        )
    elif rng.random() < 0.01:
        sim.push(
            at(jpcal.COMPANY.get_nth_working_day(d, 1), 9, 45),
            "cancel",
            order=so["name"],
            reason=rng.choice(
                ["CUSTOMER_REQUEST", "CUSTOMER_REQUEST", "PRICE_DISPUTE"]
            ),
        )


def _confirm(sim: Sim, order: str) -> SalesOrder:
    orders = sim.desks.sales.sales_orders
    return change(
        orders.get, orders.confirm, order, skip_if=lambda o: o["state"] != "DRAFT"
    )


def _confirm_and_route(sim: Sim, so: SalesOrder, ship: date, when: str) -> None:
    state = _confirm(sim, so["name"])["state"]
    c = sim.s["customers"][so["customer"]]
    month = so["orderDate"][:7]
    jpy = amount_of(so["totalDue"]) * D(so["jpyExchangeRate"]["value"])
    c["sales"][month] = c["sales"].get(month, 0) + int(jpy)
    if state == "CREDIT_HOLD":
        sim.s["holds"].append([so["name"], so["customer"], sim.today.isoformat()])
    elif state == "CONFIRMED":
        sim.push(
            at(ship, 13, sim.rng.randint(0, 59)),
            "fulfil",
            order=so["name"],
        )


def on_cancel(sim: Sim, when: str, order: str, reason: str) -> None:
    desk = sim.desks.credit if reason == "CREDIT_REJECTED" else sim.desks.sales
    change(
        desk.sales_orders.get,
        desk.sales_orders.cancel,
        order,
        {"reasonCode": reason},
        skip_if=lambda o: o["state"] not in ("DRAFT", "CREDIT_HOLD", "CONFIRMED"),
    )
    sim.s["holds"] = [h for h in sim.s["holds"] if h[0] != order]
