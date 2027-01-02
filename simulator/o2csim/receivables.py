"""債権担当者の業務。名義不明の入金の特定と、入金の消込を扱う。"""

from __future__ import annotations

from datetime import date
from decimal import Decimal
from typing import Any

from o2c.types import OpenItem

from o2csim.desks import change
from o2csim.sim import Sim
from o2csim.values import D, amount_of, money


def exact_match(
    invs: list[OpenItem], cm_total: Decimal, cash: Decimal, tol: Decimal
) -> tuple[list[OpenItem], Decimal, Decimal] | None:
    """振込手数料を除き、入金額で完済できる請求書: (請求書、使用した赤伝、手数料)。"""
    groups = [[i] for i in invs] + [invs[:k] for k in range(2, len(invs) + 1)]
    for cm_use in [cm_total, D(0)] if cm_total else [D(0)]:
        for g in groups:
            diff = sum(amount_of(i["openAmount"]) for i in g) - cm_use - cash
            if D(0) <= diff <= tol:
                return g, cm_use, diff
    return None


class Applications:
    """入金の消込を行う 1 回の要求の明細。"""

    def __init__(self, currency: str, applied: date) -> None:
        self.currency, self.applied = currency, applied
        self.lines: list[dict[str, Any]] = []

    def add(self, invoice: str | None, amount: Decimal, kind: str = "INVOICE") -> None:
        if amount <= 0:
            return
        line: dict[str, Any] = {} if invoice is None else {"invoice": invoice}
        line["applicationType"] = kind
        line["appliedAmount"] = money(amount, self.currency)
        line["appliedDate"] = self.applied.isoformat()
        self.lines.append(line)

    def use_credit_memos(self, cms: list[OpenItem], total: Decimal) -> None:
        for cm in cms:
            if total <= 0:
                break
            take = min(total, -amount_of(cm["openAmount"]))
            self.add(cm["invoice"], take, "CREDIT_MEMO")
            total -= take

    def settle_exactly(self, invs: list[OpenItem], fee: Decimal) -> None:
        """すべての請求書を完済する。振込手数料は最後の請求書から差し引く。"""
        for i in invs[:-1]:
            self.add(i["invoice"], amount_of(i["openAmount"]))
        last = invs[-1]
        self.add(last["invoice"], amount_of(last["openAmount"]) - fee)
        self.add(last["invoice"], fee, "BANK_FEE")

    def settle_oldest_first(
        self, invs: list[OpenItem], pool: Decimal, tol: Decimal, chronic: bool
    ) -> Decimal:
        """原資を請求書に順に充当し、残額を返す。"""
        for i in invs:
            if pool <= 0:
                break
            open_amt = amount_of(i["openAmount"])
            take = min(open_amt, pool)
            self.add(i["invoice"], take)
            pool -= take
            rest = open_amt - take
            if 0 < rest <= tol:
                self.add(i["invoice"], rest, "BANK_FEE")
            elif self.currency == "JPY" and 0 < rest <= 10000 and chronic:
                self.add(i["invoice"], rest, "WRITE_OFF")
        return pool


def on_identify(
    sim: Sim, when: str, receipt: str, customer: str, register: bool
) -> None:
    receipts = sim.desks.ar.receipts
    payer = {"customer": customer, "registerPayerAlias": register}
    change(
        receipts.get,
        receipts.identify,
        receipt,
        payer,
        skip_if=lambda r: r.get("customer") is not None,
    )
    on_apply(sim, when, receipt, customer)


def on_apply(sim: Sim, when: str, receipt: str, customer: str) -> None:
    """API で参照できる情報だけを使用し、債権担当者と同じ手順で入金と未消込の請求書を照合する。"""
    d = sim.today
    rc = sim.desks.ar.receipts.get(receipt).body
    cash = amount_of(rc["unappliedAmount"])
    if cash <= 0:
        return
    cur = rc["unappliedAmount"]["currencyCode"]
    items = list(
        sim.desks.ar.open_items.list(
            filter=f'customer = "{customer}"', as_of=d.isoformat()
        )
    )
    invs = sorted(
        [
            i
            for i in items
            if i["invoiceType"] == "INVOICE" and amount_of(i["openAmount"]) > 0
        ],
        key=lambda i: (i["dueDate"], i["invoice"]),
    )
    cms = sorted(
        [
            i
            for i in items
            if i["invoiceType"] == "CREDIT_MEMO" and amount_of(i["openAmount"]) < 0
        ],
        key=lambda i: i["invoice"],
    )
    cm_total = -sum((amount_of(i["openAmount"]) for i in cms), D(0))
    tol = D("1000") if cur == "JPY" else D("30")
    apps = Applications(cur, d)

    plan = exact_match(invs, cm_total, cash, tol)
    if plan:  # 完全一致 (手数料差引を含む)
        group, cm_use, fee = plan
        apps.settle_exactly(group, fee)
        apps.use_credit_memos(cms, cm_use)
        sim.stats["apply:exact"] += 1
    else:  # 一部入金: 古い請求書から順に充当する
        cm_use = min(cm_total, sum((amount_of(i["openAmount"]) for i in invs), D(0)))
        chronic = sim.s["customers"][customer]["pay"]["chronic"]
        left = apps.settle_oldest_first(invs, cash + cm_use, tol, chronic)
        apps.use_credit_memos(cms, cm_use)
        # 過入金の目的は、得意先に確認するまで不明である
        apps.add(None, left, "SUSPENSE")
        sim.stats["apply:fifo"] += 1
    if apps.lines:
        sim.desks.ar.receipts.apply(
            receipt,
            {"applications": apps.lines},
            idempotency_key=sim.desks.key(f"apply:{receipt}:{d}"),
        )
