"""締め請求と、請求書に対する得意先の支払。"""

from __future__ import annotations

from datetime import date, datetime, timedelta
from decimal import Decimal

from o2c.types import Invoice

from o2csim import jpcal, names
from o2csim.model import Customer
from o2csim.sim import Sim
from o2csim.values import D, amount_of, at, money


def on_billing_run(sim: Sim, when: str, closing: str) -> None:
    run = sim.desks.billing.billing_runs.create(
        {"closingDate": closing},
        idempotency_key=sim.desks.key(f"billing:{closing}"),
    )
    since = (
        datetime.fromisoformat(run["startTime"]) - timedelta(seconds=5)
    ).isoformat()
    invoices = sim.desks.ar.invoices.list(filter=f'updateTime >= "{since}"')
    # API は更新日時順に返すため、入金の状況によって順序が変わらないように並べ替える
    for inv in sorted(invoices, key=lambda i: i["name"]):
        if inv.get("billingRun") != run["name"]:
            continue
        if inv["invoiceType"] == "CREDIT_MEMO":
            credit_memo_issued(sim, inv["customer"], inv["name"], inv)
        else:
            invoice_issued(sim, inv["name"], inv)


def credit_memo_issued(
    sim: Sim, customer: str, name: str, inv: Invoice | None = None
) -> None:
    inv = inv or sim.desks.ar.invoices.get(name)
    sim.s["customers"][customer]["cms"].append([name, str(amount_of(inv["totalDue"]))])


def invoice_issued(sim: Sim, name: str, inv: Invoice | None = None) -> None:
    """支払の時期と金額を、得意先の行動特性に基づいて決める。"""
    rng = sim.rng
    inv = inv or sim.desks.ar.invoices.get(name)
    if amount_of(inv["totalDue"]) <= 0:
        return
    c = sim.s["customers"][inv["customer"]]
    due = date.fromisoformat(inv["dueDate"])
    if not jpcal.is_bank_business_day(due):
        due = (
            jpcal.previous_business_day(due, bank=True)
            if c["pay"]["prev_bday"]
            else jpcal.next_business_day(due, bank=True)
        )
    pay = c["pay"]
    when = due
    if pay["late"] and rng.random() < 0.6:
        when = due + timedelta(days=rng.randint(3, pay["late_days"]))
    elif rng.random() < 0.08:
        when = due - timedelta(days=rng.randint(1, 7))
    when = max(when, date.fromisoformat(inv["invoiceDate"]))
    when = jpcal.next_business_day(when, bank=True)
    amount = amount_of(inv["totalDue"])
    if pay["chronic"] and rng.random() < 0.5:
        first = (amount * D(str(rng.uniform(0.5, 0.9)))).quantize(
            D("1") if c["currency"] == "JPY" else D("0.01")
        )
        _plan_payment(sim, inv["customer"], when, name, first)
        if rng.random() < 0.85:
            later = jpcal.next_business_day(
                when + timedelta(days=rng.randint(20, 60)), bank=True
            )
            _plan_payment(sim, inv["customer"], later, name, amount - first)
        return
    _plan_payment(sim, inv["customer"], when, name, amount)


def _plan_payment(
    sim: Sim, customer: str, when: date, invoice: str, amount: Decimal
) -> None:
    key = f"{customer}|{when.isoformat()}"
    p = sim.s["payments"].get(key)
    if p is None:
        sim.s["payments"][key] = {"items": [[invoice, str(amount)]]}
        sim.push(at(when, 9, 15), "pay", key=key)
    else:
        p["items"].append([invoice, str(amount)])


def on_pay(sim: Sim, when: str, key: str) -> None:
    rng, d = sim.rng, sim.today
    plan = sim.s["payments"].pop(key)
    customer = key.split("|")[0]
    c = sim.s["customers"][customer]
    cur = c["currency"]
    amount = sum((D(a) for _, a in plan["items"]), D(0))
    amount = _deduct_credit_memos(c, amount)
    if c["pay"]["fee"]:
        amount -= (
            D("20") if cur == "USD" else (D("440") if amount < 30000 else D("660"))
        )
    if amount <= 0:
        return
    payer = _transfer_name(sim, c)
    method = (
        "ELECTRONIC_RECORD"
        if c["pay"]["electronic"] and amount > 1_000_000
        else "BANK_TRANSFER"
    )
    sim.s["seq"] += 1
    rc = sim.desks.ar.receipts.create(
        {
            "receiptDate": d.isoformat(),
            "paymentMethod": method,
            "bankAccountCode": "USD-001"
            if cur == "USD"
            else rng.choice(["MAIN-001", "MAIN-001", "SUB-002"]),
            "bankStatementReference": f"{d:%Y%m%d}-{sim.s['seq'] % 100000:05d}",
            "payer": payer,
            "amount": money(amount, cur),
        },
        # 前払いの得意先は、1 日に 2 回支払うことがある
        idempotency_key=sim.desks.key(f"receipt:{key}:{plan['items'][0][0]}"),
    ).body
    work_day = jpcal.next_business_day(d)
    if rc.get("customer") is not None:
        sim.push(
            at(work_day, 11, rng.randint(0, 59)),
            "apply",
            receipt=rc["name"],
            customer=customer,
        )
    else:
        # 入金不明: 担当者が得意先に電話して支払元を特定し、次回のために名義を登録する
        later = jpcal.add_business_days(work_day, rng.randint(0, 3))
        sim.push(
            at(later, 14, rng.randint(0, 59)),
            "identify",
            receipt=rc["name"],
            customer=customer,
            register=not payer.startswith("ﾀﾞｲﾋﾖｳ"),
        )


def _deduct_credit_memos(c: Customer, amount: Decimal) -> Decimal:
    """赤伝相殺: 支払額が正である範囲で、得意先が受け取った赤伝の額を差し引く。"""
    keep = []
    for cm, cm_amt in c["cms"]:
        if amount + D(cm_amt) > 0:
            amount += D(cm_amt)
        else:
            keep.append([cm, cm_amt])
    c["cms"] = keep
    return amount


def _transfer_name(sim: Sim, c: Customer) -> str:
    """銀行の入出金明細に記載される振込名義。登録された名義と異なることがある。"""
    rng = sim.rng
    payer = c["payer"]
    if rng.random() < c["pay"]["mismatch"]:
        variants = [
            payer.replace("ｶ)", "")
            .replace("(ｶ", "")
            .replace("ﾕ)", "")
            .replace("(ﾕ", ""),
            payer + " ｼﾃﾝ",
            payer[:12],
            "ﾀﾞｲﾋﾖｳ " + names.to_bank_kana(rng.choice(names.SURNAMES)[1]),
        ]
        payer = rng.choice(variants)
        # 短縮された名義は、似た名称の得意先と一致することがある (信濃スポーツ㈱ / ㈱信濃スポーツ)
        if any(
            o is not c and names.payer_stem(o["payer"]) == names.payer_stem(c["payer"])
            for o in sim.s["customers"].values()
        ):
            payer = variants[-1]
    return payer
