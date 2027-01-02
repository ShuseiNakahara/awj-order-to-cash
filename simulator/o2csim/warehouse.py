"""物流部門の業務。出荷、配達、返品を扱う。"""

from __future__ import annotations

from datetime import timedelta
from decimal import ROUND_DOWN
from typing import Any

from o2csim import jpcal, payments
from o2csim.desks import change
from o2csim.sim import Sim
from o2csim.values import D, at, ts


def on_fulfil(
    sim: Sim, when: str, order: str, backorder: list[list[str]] | None = None
) -> None:
    """受注を出荷する。backorder は、前回の欠品で残った [明細番号, 数量] である。

    再実行では出荷済みの場合があるため、残数を API の出荷済数量から計算しない。
    """
    rng, d = sim.rng, sim.today
    so = sim.desks.warehouse.sales_orders.get(order).body
    if so["state"] == "CANCELLED":
        return
    due = None if backorder is None else {int(n): D(q) for n, q in backorder}
    shipments = sim.desks.warehouse.shipments
    by_wh: dict[str, list[dict[str, Any]]] = {}
    rest: list[list[str]] = []
    for ln in so["lines"]:
        if due is None:
            open_q = D(ln["quantity"]["value"])
        elif ln["lineNumber"] in due:
            open_q = due[ln["lineNumber"]]
        else:
            continue
        q = open_q
        if rng.random() < 0.02:  # 欠品: 一部を先に出荷し、残りを後日出荷する
            q = (open_q * D(str(rng.choice([0, 0.5, 0.7])))).to_integral_value(
                ROUND_DOWN
            )
            rest.append([str(ln["lineNumber"]), str(open_q - q)])
        if q > 0:
            by_wh.setdefault(ln["location"], []).append(
                {"orderLineNumber": ln["lineNumber"], "quantity": {"value": str(q)}}
            )
    for wh, lines in sorted(by_wh.items()):
        sh = shipments.create(
            {
                "salesOrder": order,
                "location": wh,
                "plannedShipDate": d.isoformat(),
                "lines": lines,
            },
            idempotency_key=sim.desks.key(f"shipment:{order}:{wh}:{d}"),
        ).body
        picked = (rng.randint(13, 15), rng.randint(0, 59))
        shipped = (picked[0] + rng.randint(1, 3), rng.randint(0, 59))
        carrier = (
            "FORWARDER"
            if so["totalDue"]["currencyCode"] != "JPY"
            else rng.choice(
                ["CARRIER_A", "CARRIER_A", "CARRIER_B", "CARRIER_C", "OWN_FLEET"]
            )
        )
        shipping = {
            "shipDate": d.isoformat(),
            "pickTime": ts(d, *picked),
            "shipTime": ts(d, *shipped),
            "shipMethod": f"shipMethods/{carrier}",
            "trackingNumber": f"{rng.randint(10**11, 10**12 - 1)}",
        }
        doc = change(
            shipments.get,
            shipments.ship,
            sh["name"],
            shipping,
            skip_if=lambda s: s["state"] != "PLANNED",
        )
        transit = (
            rng.randint(1, 2)
            if so["totalDue"]["currencyCode"] == "JPY"
            else rng.randint(10, 18)
        )
        arrive = d + timedelta(days=transit)
        sim.push(
            at(arrive, rng.randint(9, 19), rng.randint(0, 59)),
            "deliver",
            shipment=sh["name"],
        )
        if rng.random() < 0.015:
            sim.push(
                at(
                    jpcal.COMPANY.get_nth_working_day(
                        arrive + timedelta(days=rng.randint(2, 20)), 0
                    ),
                    11,
                    rng.randint(0, 59),
                ),
                "return_request",
                shipment=sh["name"],
            )
        invoice = doc.get("invoice")
        if invoice is not None:
            payments.invoice_issued(sim, invoice)
    if rest:
        sim.push(
            at(
                jpcal.COMPANY.get_nth_working_day(d, rng.randint(3, 8)),
                13,
                rng.randint(0, 59),
            ),
            "fulfil",
            order=order,
            backorder=rest,
        )


def on_deliver(sim: Sim, when: str, shipment: str) -> None:
    shipments = sim.desks.warehouse.shipments
    delivery = {"deliverTime": ts(sim.today, int(when[11:13]), int(when[14:16]))}
    change(
        shipments.get,
        shipments.deliver,
        shipment,
        delivery,
        skip_if=lambda s: s["state"] != "SHIPPED",
    )


def on_return_request(sim: Sim, when: str, shipment: str) -> None:
    rng, d = sim.rng, sim.today
    sh = sim.desks.warehouse.shipments.get(shipment).body
    ln = rng.choice(sh["lines"])
    q = max(
        1,
        int(D(ln["quantity"]["value"]) * D(str(rng.choice([0.1, 0.2, 0.5, 1.0])))),
    )
    reason = rng.choices(
        ["DEFECTIVE", "DAMAGED_IN_TRANSIT", "WRONG_ITEM", "EXCESS_STOCK", "OTHER"],
        weights=[40, 25, 15, 15, 5],
    )[0]
    ret = sim.desks.sales.sales_returns.create(
        {
            "shipment": shipment,
            "reasonCode": reason,
            "requestedDate": d.isoformat(),
            "lines": [
                {
                    "shipmentLineNumber": ln["lineNumber"],
                    "quantity": {"value": str(q)},
                }
            ],
        },
        idempotency_key=sim.desks.key(f"return:{shipment}:{d}"),
    ).body
    nxt = jpcal.COMPANY.get_nth_working_day(d, rng.randint(2, 7))
    kind = "return_reject" if rng.random() < 0.08 else "return_receive"
    sim.push(
        at(nxt, 15, rng.randint(0, 59)),
        kind,
        ret=ret["name"],
        reason=reason,
    )


def on_return_receive(sim: Sim, when: str, ret: str, reason: str) -> None:
    disposition = {
        "DEFECTIVE": "RETURN_TO_VENDOR",
        "DAMAGED_IN_TRANSIT": "SCRAP",
    }.get(reason, "RESTOCK")
    returns = sim.desks.warehouse.sales_returns
    receipt = {"receivedDate": sim.today.isoformat(), "disposition": disposition}
    doc = change(
        returns.get,
        returns.receive,
        ret,
        receipt,
        skip_if=lambda x: x["state"] != "REQUESTED",
    )
    credit_memo = doc.get("creditMemoInvoice")
    if credit_memo is not None:
        payments.credit_memo_issued(sim, doc["customer"], credit_memo)


def on_return_reject(sim: Sim, when: str, ret: str, reason: str) -> None:
    returns = sim.desks.warehouse.sales_returns
    change(
        returns.get,
        returns.reject,
        ret,
        skip_if=lambda x: x["state"] != "REQUESTED",
    )
