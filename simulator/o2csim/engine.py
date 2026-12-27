"""Discrete-event simulation of AWJ's order-to-cash activity, driven only through the API.

Each simulated day:
  1. begin_day() puts that day's exogenous events on the queue: orders arriving,
     the morning FX rate, billing runs after closing dates, fiscal close,
     launches, price revisions, territory realignment, onboarding and closures.
  2. Events run in time order. Handlers act as a business desk (one OAuth2 client
     each) and may schedule follow-ups: confirm → ship in N business days →
     deliver → maybe return; invoice → customer pays around the due date → AR
     identifies and applies the receipt.
  3. end_day() saves the state file.

Randomness comes from one RNG per simulated day, seeded with (seed, date), and
every creating POST carries a deterministic Idempotency-Key, so re-running a day
after a crash reproduces the same calls and the API replays the earlier results.
"""

from __future__ import annotations

import heapq
import json
import logging
import math
import os
import random
import time
from collections import Counter
from collections.abc import Callable
from datetime import date, datetime, timedelta, timezone
from decimal import ROUND_DOWN, Decimal
from pathlib import Path
from typing import Any, TypedDict, cast

from o2csim import catalog, jpcal, names
from o2csim.api import Api, ApiError
from o2csim.model import (
    BillingRun,
    Customer,
    CustomerDoc,
    Employee,
    FiscalPeriod,
    Invoice,
    OpenItem,
    PayProfile,
    ProductDoc,
    Receipt,
    SalesOrder,
    SalesReturn,
    Shipment,
    State,
    StateProvince,
    Territory,
)

log = logging.getLogger(__name__)
JST = timezone(timedelta(hours=9))
D = Decimal

# ------------------------------------------------------------------ economics


class Segment(TypedDict):
    n: int
    min: int
    pl: str
    terms: dict[str, int]
    rate: float
    channels: dict[str, int]


SEGMENTS: dict[str, Segment] = {
    # count at scale 1, min count, price list, payment terms (weights), orders per active day, channel(s)
    "SPECIALTY_DEALER": {
        "n": 1200,
        "min": 8,
        "pl": "PL-JP-DEALER",
        "terms": {"EOM_NEXT_EOM": 70, "D20_NEXT_D10": 15, "NET30": 15},
        "rate": 0.30,
        "channels": {"SALES_REP": 45, "EMAIL_FAX": 35, "WEB": 20},
    },
    "MASS_RETAILER": {
        "n": 25,
        "min": 2,
        "pl": "PL-JP-MASS",
        "terms": {"D20_NEXT_D10": 60, "EOM_NEXT2_D10": 40},
        "rate": 1.0,
        "channels": {"EDI": 100},
    },
    "ECOMMERCE": {
        "n": 15,
        "min": 1,
        "pl": "PL-JP-EC",
        "terms": {"EOM_NEXT_EOM": 70, "PREPAID": 30},
        "rate": 0.8,
        "channels": {"WEB": 60, "EDI": 40},
    },
    "CORPORATE": {
        "n": 80,
        "min": 2,
        "pl": "PL-JP-CORP",
        "terms": {"EOM_NEXT_EOM": 60, "NET30": 40},
        "rate": 0.05,
        "channels": {"SALES_REP": 70, "EMAIL_FAX": 30},
    },
    "OVERSEAS_DISTRIBUTOR": {
        "n": 8,
        "min": 1,
        "pl": "PL-US-DIST",
        "terms": {"NET30": 60, "EOM_NEXT2_D10": 40},
        "rate": 0.05,
        "channels": {"EMAIL_FAX": 100},
    },
}

# Bicycle demand: spring peak, March fiscal-year-end push, quiet winter and holidays.
MONTH_FACTOR = {
    1: 0.70,
    2: 0.85,
    3: 1.35,
    4: 1.30,
    5: 1.15,
    6: 1.00,
    7: 0.95,
    8: 0.80,
    9: 0.95,
    10: 1.00,
    11: 0.85,
    12: 0.90,
}

# (lines per order range, qty ranges by category) per segment
BASKET = {
    "SPECIALTY_DEALER": (
        (1, 6),
        {
            "BIKES": (1, 3),
            "COMPONENTS": (2, 10),
            "CLOTHING": (2, 8),
            "ACCESSORIES": (2, 12),
            "NUTRITION": (3, 12),
        },
    ),
    "MASS_RETAILER": (
        (6, 20),
        {
            "BIKES": (4, 24),
            "COMPONENTS": (10, 60),
            "CLOTHING": (10, 40),
            "ACCESSORIES": (20, 120),
            "NUTRITION": (20, 80),
        },
    ),
    "ECOMMERCE": (
        (3, 12),
        {
            "BIKES": (2, 8),
            "COMPONENTS": (10, 40),
            "CLOTHING": (10, 40),
            "ACCESSORIES": (10, 80),
            "NUTRITION": (30, 150),
        },
    ),
    "CORPORATE": (
        (1, 4),
        {
            "BIKES": (10, 60),
            "COMPONENTS": (5, 20),
            "CLOTHING": (10, 60),
            "ACCESSORIES": (10, 60),
            "NUTRITION": (10, 40),
        },
    ),
    "OVERSEAS_DISTRIBUTOR": (
        (10, 30),
        {
            "BIKES": (20, 80),
            "COMPONENTS": (50, 200),
            "CLOTHING": (30, 120),
            "ACCESSORIES": (50, 200),
            "NUTRITION": (40, 160),
        },
    ),
}
CATEGORY_PREF = {  # multiplier on product demand by segment
    "SPECIALTY_DEALER": {
        "BIKES": 1.6,
        "COMPONENTS": 1.5,
        "CLOTHING": 1.0,
        "ACCESSORIES": 1.0,
        "NUTRITION": 0.6,
    },
    "MASS_RETAILER": {
        "BIKES": 1.2,
        "COMPONENTS": 0.3,
        "CLOTHING": 0.6,
        "ACCESSORIES": 1.4,
        "NUTRITION": 1.0,
    },
    "ECOMMERCE": {
        "BIKES": 0.5,
        "COMPONENTS": 1.2,
        "CLOTHING": 1.2,
        "ACCESSORIES": 1.3,
        "NUTRITION": 1.6,
    },
    "CORPORATE": {
        "BIKES": 4.0,
        "COMPONENTS": 0.1,
        "CLOTHING": 0.4,
        "ACCESSORIES": 1.0,
        "NUTRITION": 0.1,
    },
    "OVERSEAS_DISTRIBUTOR": {
        "BIKES": 2.0,
        "COMPONENTS": 1.5,
        "CLOTHING": 0.5,
        "ACCESSORIES": 0.8,
        "NUTRITION": 0.1,
    },
}
LEAD_BDAYS = {
    "SPECIALTY_DEALER": (1, 3),
    "MASS_RETAILER": (2, 4),
    "ECOMMERCE": (1, 2),
    "CORPORATE": (5, 15),
    "OVERSEAS_DISTRIBUTOR": (8, 20),
}


class Realignment(TypedDict):
    states: list[str]
    to: str


# Territory realignments run on 4/1 of successive fiscal years after the start.
REALIGNMENTS: list[Realignment] = [
    {"states": ["JP-15", "JP-20"], "to": "JP-EAST"},  # 新潟・長野を東日本へ
    {"states": ["JP-24"], "to": "JP-WEST"},  # 三重を西日本へ
    {"states": ["JP-16", "JP-17", "JP-18"], "to": "JP-WEST"},  # 北陸を西日本へ
]


VOLUME_OFFER = "VOL-BIKE-20"


def at(d: date, hh: int, mm: int = 0) -> str:
    return f"{d.isoformat()}T{hh:02d}:{mm:02d}"


def ts(d: date, hh: int, mm: int, ss: int = 0) -> str:
    return datetime(d.year, d.month, d.day, hh, mm, ss, tzinfo=JST).isoformat()


def money(x: Decimal, currency: str) -> str:
    return str(x.quantize(D("1") if currency == "JPY" else D("0.01")))


def poisson(rng: random.Random, lam: float) -> int:
    if lam <= 0:
        return 0
    if lam > 30:
        return max(0, round(rng.gauss(lam, math.sqrt(lam))))
    l, k, p = math.exp(-lam), 0, 1.0
    while True:
        p *= rng.random()
        if p <= l:
            return k
        k += 1


def exact_match(
    invs: list[OpenItem], cm_total: Decimal, cash: Decimal, tol: Decimal
) -> tuple[list[OpenItem], Decimal, Decimal] | None:
    """Invoices that the cash settles, up to a bank fee: (invoices, credit memos used, fee)."""
    groups = [[i] for i in invs] + [invs[:k] for k in range(2, len(invs) + 1)]
    for cm_use in [cm_total, D(0)] if cm_total else [D(0)]:
        for g in groups:
            diff = sum(D(i["openAmount"]) for i in g) - cm_use - cash
            if D(0) <= diff <= tol:
                return g, cm_use, diff
    return None


class Applications:
    """The lines of one request that applies a receipt."""

    def __init__(self, currency: str, applied: date) -> None:
        self.currency, self.applied = currency, applied
        self.lines: list[dict[str, str]] = []

    def add(self, invoice: str | None, amount: Decimal, kind: str = "INVOICE") -> None:
        if amount <= 0:
            return
        line = {} if invoice is None else {"invoiceNumber": invoice}
        line["applicationType"] = kind
        line["appliedAmount"] = money(amount, self.currency)
        line["appliedDate"] = self.applied.isoformat()
        self.lines.append(line)

    def use_credit_memos(self, cms: list[OpenItem], total: Decimal) -> None:
        for cm in cms:
            if total <= 0:
                break
            take = min(total, -D(cm["openAmount"]))
            self.add(cm["invoiceNumber"], take, "CREDIT_MEMO")
            total -= take

    def settle_exactly(self, invs: list[OpenItem], fee: Decimal) -> None:
        """Close every invoice; the bank fee comes off the last one."""
        for i in invs[:-1]:
            self.add(i["invoiceNumber"], D(i["openAmount"]))
        last = invs[-1]
        self.add(last["invoiceNumber"], D(last["openAmount"]) - fee)
        self.add(last["invoiceNumber"], fee, "BANK_FEE")

    def settle_oldest_first(
        self, invs: list[OpenItem], pool: Decimal, tol: Decimal, chronic: bool
    ) -> Decimal:
        """Spend the pool on the invoices in order and return what is left."""
        for i in invs:
            if pool <= 0:
                break
            open_amt = D(i["openAmount"])
            take = min(open_amt, pool)
            self.add(i["invoiceNumber"], take)
            pool -= take
            rest = open_amt - take
            if 0 < rest <= tol:
                self.add(i["invoiceNumber"], rest, "BANK_FEE")
            elif self.currency == "JPY" and 0 < rest <= 10000 and chronic:
                self.add(i["invoiceNumber"], rest, "WRITE_OFF")
        return pool


class Sim:
    def __init__(self, api: Api, state_path: Path, state: State) -> None:
        self.api = api
        self.path = state_path
        self.s = state
        self.rng = random.Random()
        self.today = (
            date.min
        )  # the simulated date; setup, begin_day and process_until set it
        self.stats: Counter[str] = Counter()

    # ============================================================ persistence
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

    # ============================================================ queue
    def push(self, when: str, kind: str, **payload: str | int) -> None:
        self.s["seq"] += 1
        heapq.heappush(self.s["queue"], [when, self.s["seq"], kind, payload])

    def process_until(
        self,
        limit: str,
        wait: Callable[[str], None] | None = None,
        save_each: bool = False,
    ) -> None:
        q = self.s["queue"]
        while q and q[0][0] <= limit:
            when, _, kind, payload = q[0]
            if wait:
                wait(when)
            heapq.heappop(q)
            self.today = date.fromisoformat(when[:10])
            try:
                getattr(self, f"on_{kind}")(when, **payload)
                self.stats[kind] += 1
            except ApiError as e:
                if e.status >= 500 or e.status in (401, 403):
                    raise
                self.stats[f"rejected:{kind}:{e.status}"] += 1
                log.warning("%s %s rejected: %s", when, kind, e)
            if save_each:
                self.save()

    # ============================================================ setup
    def setup(self, start: date) -> None:
        """One-time go-live: reference checks, period close, catalog, prices, customers."""
        api, rng = self.api, random.Random(f"{self.s['seed']}:setup")
        self.today = start
        self._load_organisation()
        self._close_past_periods(start)

        self.s["usd"] = round(rng.uniform(140, 155), 2)
        self._put_fx(jpcal.previous_business_day(start, inclusive=False, bank=True))

        launched = start - timedelta(days=400)
        for fam in catalog.BASE_FAMILIES:
            self._create_family(fam, launched, rng)
        self._post_prices(list(self.s["products"]), start - timedelta(days=30), "setup")
        self._create_offer(
            VOLUME_OFFER,
            "自転車 20台以上の数量値引",
            "0.05",
            "Volume Discount",
            start - timedelta(days=30),
            date(2099, 12, 31),
            [n for n, p in self.s["products"].items() if p["category"] == "BIKES"],
            min_qty=20,
        )

        scale = self.s["scale"]
        for seg, conf in SEGMENTS.items():
            for _ in range(max(conf["min"], round(conf["n"] * scale))):
                onboarded = start - timedelta(days=rng.randint(60, 3650))
                self._onboard(seg, rng, onboarded, initial=True)
        self.s["day"] = (start - timedelta(days=1)).isoformat()
        self.save()
        log.info(
            "setup done: %d products, %d customers, %d API calls",
            len(self.s["products"]),
            len(self.s["customers"]),
            api.calls,
        )

    def _load_organisation(self) -> None:
        """Check the reference data and remember the sales people and territories."""
        territories = self.api.get("product", "/sales-territories").items(Territory)
        missing = {"JP-EAST", "JP-CENTRAL", "JP-WEST", "APAC"} - {
            t["territoryCode"] for t in territories
        }
        if missing:
            raise SystemExit(
                f"bootstrap_org.sql has not been loaded (missing territories {missing})"
            )
        employees = self.api.pages("product", "/employees", Employee)
        for e in employees:
            territory = e.get("territoryCode")
            if territory is not None and e["currentFlag"]:
                self.s["employees"].setdefault(territory, []).append(
                    e["employeeNumber"]
                )

        provinces = self.api.get("product", "/state-provinces").items(StateProvince)
        self.s["province_territory"] = {
            p["stateProvinceKey"]: p["territoryCode"] for p in provinces
        }

    def _close_past_periods(self, start: date) -> None:
        """Go-live: periods before the start date are closed."""
        for fy in range(start.year - 6, start.year + 1):
            periods = self.api.get("finance", "/fiscal-periods", fiscalYear=fy).items(
                FiscalPeriod
            )
            for p in periods:
                if p["status"] == "OPEN" and date.fromisoformat(p["endDate"]) < start:
                    self._close_period(p["fiscalYear"], p["fiscalPeriod"])

    # ============================================================ day loop
    def begin_day(self, d: date) -> None:
        if self.s["built_day"] == d.isoformat():
            return
        self.rng = random.Random(f"{self.s['seed']}:{d.isoformat()}")
        self.today = d
        bday, bank = jpcal.is_business_day(d), jpcal.is_bank_business_day(d)
        if bank:
            self.push(at(d, 8, 30), "fx")
        if bday:
            self._schedule_billing_runs(d)
            self._schedule_desk_work(d)
            self._customer_churn(d)
        self._arrivals(d)
        self.s["built_day"] = d.isoformat()

    def _schedule_billing_runs(self, d: date) -> None:
        """One run for each closing date whose next business day is today."""
        for back in range(1, 10):
            c = d - timedelta(days=back)
            if jpcal.next_business_day(c, inclusive=False) != d:
                break
            if c.day == 20 or c == jpcal.month_end(c):
                self.push(at(d, 9, 0), "billing_run", closing=c.isoformat())

    def _schedule_desk_work(self, d: date) -> None:
        """The monthly, quarterly and yearly routines that fall on this business day."""
        if d == jpcal.nth_business_day(d.year, d.month, 3):
            self.push(at(d, 17, 0), "fiscal_close")
        self.push(at(d, 10, 0), "credit_desk")
        if d.month in (1, 4, 7, 10) and d == jpcal.nth_business_day(d.year, d.month, 1):
            self.push(at(d, 15, 0), "credit_review")
        if d.month in (2, 8) and d == jpcal.nth_business_day(d.year, d.month, 1):
            self.push(at(d, 10, 0), "launch")
        if d.month == 3 and d == jpcal.nth_business_day(d.year, 3, 1):
            self.push(at(d, 10, 30), "price_revision")
        if d.month == 4 and d == jpcal.nth_business_day(d.year, 4, 1):
            self.push(at(d, 8, 0), "list_price_update")
            self.push(at(d, 9, 0), "realign")

    def end_day(self, d: date) -> None:
        self.s["day"] = d.isoformat()
        for k, v in self.stats.items():
            self.s["totals"][k] = self.s["totals"].get(k, 0) + v
        log.info(
            "%s %s calls=%d %s",
            d.isoformat(),
            "B" if jpcal.is_business_day(d) else "-",
            self.api.calls,
            " ".join(f"{k}={v}" for k, v in sorted(self.stats.items())),
        )
        self.stats.clear()
        self.save()

    def run_backfill(self, until: date) -> None:
        d = date.fromisoformat(self.s["day"]) + timedelta(days=1)
        while d <= until:
            self.begin_day(d)
            self.process_until(at(d, 23, 59))
            self.end_day(d)
            d += timedelta(days=1)

    def run_live(self, speed: float = 1.0) -> None:
        """Follow the wall clock (JST); with speed > 1 the simulated clock runs faster than real time."""
        anchor_wall = time.time()
        anchor_sim = datetime.now(JST).replace(tzinfo=None)
        last = date.fromisoformat(self.s["day"])
        if last < anchor_sim.date() - timedelta(days=1):
            log.info("catching up from %s with backfill", last)
            self.run_backfill(anchor_sim.date() - timedelta(days=1))

        def sim_now() -> datetime:
            return anchor_sim + timedelta(seconds=(time.time() - anchor_wall) * speed)

        def wait(when: str) -> None:
            target = datetime.fromisoformat(when)
            while (lag := (target - sim_now()).total_seconds()) > 0:
                time.sleep(min(lag / speed, 5))

        while True:
            d = date.fromisoformat(self.s["day"]) + timedelta(days=1)
            self.begin_day(d)
            self.save()
            self.process_until(at(d, 23, 59), wait=wait, save_each=True)
            while sim_now() < datetime(d.year, d.month, d.day) + timedelta(days=1):
                time.sleep(
                    min(
                        5,
                        max(
                            0.1,
                            (
                                (datetime(d.year, d.month, d.day) + timedelta(days=1))
                                - sim_now()
                            ).total_seconds()
                            / speed,
                        ),
                    )
                )
            self.end_day(d)

    # ============================================================ arrivals
    def _season(self, d: date) -> float:
        f = MONTH_FACTOR[d.month]
        if d.month == 3 and d >= jpcal.add_business_days(jpcal.month_end(d), -5):
            f *= 1.3  # 期末の押し込み
        return f

    def _arrivals(self, d: date) -> None:
        rng = self.rng
        bday = jpcal.is_business_day(d)
        for code, c in self.s["customers"].items():
            if (
                not c["active"]
                or c["wind_down"] is not None
                or c["ready"] > d.isoformat()
            ):
                continue
            seg = c["segment"]
            if seg == "ECOMMERCE":
                day_f = 1.0 if bday else 0.7
            elif seg == "MASS_RETAILER":
                day_f = 1.0 if bday else (0.4 if d.weekday() == 5 else 0.0)
            else:
                day_f = 1.0 if bday else 0.0
            n = poisson(rng, c["rate"] * self._season(d) * day_f)
            for i in range(n):
                if c["channel"] == "EDI":  # EDI batches at 06:00 and 13:00
                    hh, mm = rng.choice([6, 13]), rng.randint(0, 20)
                elif c["channel"] == "WEB" and not bday:
                    hh, mm = rng.randint(7, 22), rng.randint(0, 59)
                else:
                    hh, mm = rng.randint(9, 17), rng.randint(0, 59)
                self.push(at(d, hh, mm), "order", customer=code, n=i)

    def _customer_churn(self, d: date) -> None:
        """New customers, wind-downs and renames, at yearly rates spread over business days.

        Rates have a floor that does not shrink with scale, so that even a small
        simulation produces dimension history (SCD material) every year.
        """
        rng = self.rng
        self._schedule_onboarding(d)
        live = [
            (code, c)
            for code, c in self.s["customers"].items()
            if c["active"] and c["wind_down"] is None
        ]
        dealers = sum(1 for _, c in live if c["segment"] == "SPECIALTY_DEALER") or 1
        limited = sum(1 for _, c in live if c["legal_form"] == "有限会社") or 1
        p_wind = max(0.035, 2.0 / dealers) / 245  # 廃業・取引縮小: at least ~2 a year
        p_rename = max(0.02, 1.0 / limited) / 245  # 組織変更: at least ~1 a year
        for code, c in live:
            if c["segment"] == "SPECIALTY_DEALER" and rng.random() < p_wind:
                c["wind_down"] = (
                    d.isoformat()
                )  # orders stop now, the account is closed later
                self.push(
                    at(d + timedelta(days=rng.randint(90, 150)), 10, 0),
                    "deactivate",
                    customer=code,
                )
            elif c["legal_form"] == "有限会社" and rng.random() < p_rename:
                self.push(at(d, 10, 15), "rename", customer=code)

    def _schedule_onboarding(self, d: date) -> None:
        rng, scale = self.rng, self.s["scale"]
        for seg, conf in SEGMENTS.items():
            share = 0.06 if seg != "OVERSEAS_DISTRIBUTOR" else 0.1
            yearly_new = max(
                conf["n"] * scale * share, 4.0 if seg == "SPECIALTY_DEALER" else 0.5
            )
            for _ in range(poisson(rng, yearly_new / 245)):
                self.push(at(d, 11, rng.randint(0, 59)), "onboard", segment=seg)

    # ============================================================ catalog and customers
    def _create_family(
        self, fam: catalog.Family, sell_start: date, rng: random.Random
    ) -> list[str]:
        skus: list[str] = []
        for p in catalog.expand(fam):
            sku = p["productNumber"]
            cost = catalog.standard_cost(rng, fam.list_price)
            body = {k: v for k, v in p.items() if not k.startswith("_")}
            self.s["next_jan"] = self.s.get("next_jan", 0) + 1
            body.update(
                standardCost=str(cost),
                sellStartDate=sell_start.isoformat(),
                janCode=names.jan_code("4599999", self.s["next_jan"]),
            )
            product = self.api.create(
                "product", "/products", body, f"product:{sku}"
            ).read(ProductDoc)
            self.s["products"][sku] = {
                "family": fam.code,
                "category": product["categoryCode"],
                "list": fam.list_price,
                "start": sell_start.isoformat(),
                "end": None,
                "demand": p["_demand"],
            }
            skus.append(sku)
        self.s["families"][fam.code] = skus
        return skus

    def _post_prices(
        self,
        skus: list[str],
        start_date: date,
        tag: str,
        factor: dict[str, float] | None = None,
    ) -> None:
        for pl in catalog.PRICE_LIST_FACTOR:
            items = [
                {
                    "productNumber": s,
                    "unitPrice": catalog.price_for(
                        pl,
                        self.s["products"][s]["list"] * (factor or {}).get(s, 1.0),
                        self.s["usd"],
                    ),
                }
                for s in skus
            ]
            for i in range(0, len(items), 200):
                self.api.create(
                    "sales",
                    f"/price-lists/{pl}/prices",
                    {"startDate": start_date.isoformat(), "items": items[i : i + 200]},
                    f"prices:{pl}:{start_date}:{tag}:{i}",
                )

    def _create_offer(
        self,
        code: str,
        description: str,
        pct: str,
        kind: str,
        start: date,
        end: date,
        numbers: list[str],
        min_qty: int = 0,
    ) -> None:
        self.api.create(
            "sales",
            "/special-offers",
            {
                "specialOfferCode": code,
                "description": description,
                "discountPct": pct,
                "type": kind,
                "category": "Reseller",
                "startDate": start.isoformat(),
                "endDate": end.isoformat(),
                "minQty": min_qty,
                "productNumbers": numbers,
            },
            f"offer:{code}",
        )

    def _put_fx(self, d: date) -> None:
        close = self.s["usd"] * (
            1 + random.Random(f"{self.s['seed']}:fx:{d}").gauss(0, 0.002)
        )
        self.api.put(
            "finance",
            "/currency-rates",
            {
                "items": [
                    {
                        "currencyRateDate": d.isoformat(),
                        "fromCurrencyCode": "USD",
                        "toCurrencyCode": "JPY",
                        "averageRate": f"{self.s['usd']:.4f}",
                        "endOfDayRate": f"{close:.4f}",
                    }
                ]
            },
        )

    def _onboard(
        self, seg: str, rng: random.Random, onboarded: date, initial: bool = False
    ) -> str:
        conf = SEGMENTS[seg]
        code = f"C{self.s['next_customer']:06d}"
        self.s["next_customer"] += 1
        name, kana, payer = self._unused_name(seg, rng)
        legal = next((f for f in names.LEGAL_FORMS if f in name), None)
        term = rng.choices(list(conf["terms"]), weights=list(conf["terms"].values()))[0]
        channel = rng.choices(
            list(conf["channels"]), weights=list(conf["channels"].values())
        )[0]
        overseas = next((o for o in names.OVERSEAS if o[0] == name), None)
        addresses, contact, state = self._addresses(seg, rng, code, overseas)
        territory = self.s["province_territory"][state]
        sales_person = rng.choice(self.s["employees"].get(territory, [None]))
        size = rng.lognormvariate(0, 0.6)  # how big this customer's orders are
        rate = conf["rate"] * rng.lognormvariate(0, 0.5)
        body = {
            "accountNumber": code,
            "name": name,
            "nameKana": kana or None,
            "corporateNumber": names.corporate_number(rng)
            if seg != "OVERSEAS_DISTRIBUTOR"
            else None,
            "customerSegment": seg,
            "territoryCode": territory,
            "salesPersonNumber": sales_person,
            "priceListCode": conf["pl"],
            "paymentTermCode": term,
            "currencyCode": "USD" if seg == "OVERSEAS_DISTRIBUTOR" else "JPY",
            "taxTreatment": "EXPORT" if seg == "OVERSEAS_DISTRIBUTOR" else "DOMESTIC",
            "invoiceDeliveryMethod": {
                "MASS_RETAILER": "EDI",
                "ECOMMERCE": "PORTAL",
                "OVERSEAS_DISTRIBUTOR": "EMAIL",
            }.get(seg, rng.choice(["EMAIL", "EMAIL", "POST"])),
            "onboardedOn": onboarded.isoformat(),
            "payerAliases": [payer],
            "addresses": addresses,
            "contacts": [contact],
        }
        self.api.create("sales", "/customers", body, f"customer:{code}")
        limit = self._credit_limit(seg, rng, size, rate)
        self.api.patch("credit", f"/customers/{code}", {"creditLimitJpy": str(limit)})
        late = rng.random() < (0.12 if seg == "SPECIALTY_DEALER" else 0.05)
        self.s["customers"][code] = {
            "name": name,
            "legal_form": legal,
            "segment": seg,
            "territory": territory,
            "state": state,
            "sales_person": sales_person,
            "term": term,
            "currency": body["currencyCode"],
            "channel": channel,
            "ship_to": [
                a["addressCode"] for a in addresses if "Shipping" in a["addressTypes"]
            ],
            "payer": payer,
            "rate": rate,
            "size": size,
            "limit": limit,
            "active": True,
            "wind_down": None,
            "ready": (
                onboarded if initial else onboarded + timedelta(days=rng.randint(7, 30))
            ).isoformat(),
            "pay": self._pay_profile(seg, rng, late),
            "sales": {},
            "cms": [],
            "price_off": rng.random() < 0.15,
        }
        return code

    def _unused_name(self, seg: str, rng: random.Random) -> tuple[str, str, str]:
        """Name, kana and payer name of a company that is not a customer yet."""
        for _ in range(20):
            name, kana, payer = names.company(rng, seg)
            if name not in self.s["used_names"]:
                break
        else:
            name = f"{name} 第{self.s['next_customer'] % 100}"
        self.s["used_names"].append(name)
        return name, kana, payer

    @staticmethod
    def _credit_limit(seg: str, rng: random.Random, size: float, rate: float) -> int:
        """About two to three months of expected purchases; some deliberately tight."""
        monthly = (
            {
                "SPECIALTY_DEALER": 1.2e6,
                "MASS_RETAILER": 6e7,
                "ECOMMERCE": 1.5e7,
                "CORPORATE": 8e6,
                "OVERSEAS_DISTRIBUTOR": 3e7,
            }[seg]
            * size
            * rate
            / SEGMENTS[seg]["rate"]
        )
        return (
            int(monthly * rng.choice([1.2, 2.5, 2.5, 3, 3.5]) // 100000 * 100000)
            or 300000
        )

    @staticmethod
    def _pay_profile(seg: str, rng: random.Random, late: bool) -> PayProfile:
        return {
            "late": late,
            "late_days": rng.randint(5, 40),
            "chronic": late and rng.random() < 0.4,
            "fee": seg in ("SPECIALTY_DEALER", "CORPORATE")
            and rng.random() < 0.45
            or seg == "OVERSEAS_DISTRIBUTOR"
            and rng.random() < 0.5,
            "prev_bday": rng.random() < 0.7,
            "mismatch": rng.choice([0.0, 0.0, 0.02, 0.05, 0.15]),
            "electronic": seg in ("MASS_RETAILER", "CORPORATE") and rng.random() < 0.3,
        }

    def _addresses(
        self,
        seg: str,
        rng: random.Random,
        code: str,
        overseas: tuple[str, str, str, str] | None,
    ) -> tuple[list[dict[str, Any]], dict[str, str | None], str]:
        """Addresses, one contact, and the state (e.g. JP-13) that decides the territory."""

        def address(
            suffix: str,
            types: list[str],
            label: str,
            pref: tuple[str, str, str] | None = None,
        ) -> dict[str, Any]:
            a = {
                "addressCode": f"{code}-{suffix}",
                "addressTypes": types,
                "addressName": label,
                "addressLine2": None,
            }
            if overseas is not None:
                return {
                    **a,
                    "postalCode": None,
                    "countryRegionCode": overseas[1],
                    "stateProvinceCode": overseas[2],
                    "city": overseas[3],
                    "addressLine1": f"{rng.randint(10, 9999)} Harbor Blvd",
                }
            p = pref or names.weighted_prefecture(rng)
            return {
                **a,
                "postalCode": names.postal_code(rng, p[0]),
                "countryRegionCode": "JP",
                "stateProvinceCode": p[0],
                "city": p[2],
                "addressLine1": names.address(rng),
            }

        if overseas is not None:
            contact: dict[str, str | None] = {
                "contactType": "Purchasing Manager",
                "lastName": rng.choice(["Smith", "Chen", "Lee", "Brown"]),
                "firstName": rng.choice(["Alex", "Kim", "Jordan", "Robin"]),
                "emailAddress": f"ap@{code.lower()}.example.com",
                "phoneNumber": None,
            }
        else:
            contact = {
                "contactType": "Owner"
                if seg == "SPECIALTY_DEALER"
                else "Accounting Manager",
                "lastName": rng.choice(names.SURNAMES)[0],
                "firstName": rng.choice(["太郎", "花子", "健", "美咲", "誠"]),
                "emailAddress": f"keiri@{code.lower()}.example.jp",
                "phoneNumber": f"0{rng.randint(3, 99)}-0{rng.randint(100, 999)}-{rng.randint(0, 9999):04d}",
            }
        if seg == "MASS_RETAILER":
            out = [address("HQ", ["Billing"], "本社経理部")]
            out += [
                address(
                    f"DC-{i:02d}",
                    ["Shipping"],
                    f"{['東日本', '西日本', '中部', '九州'][i - 1]}物流センター",
                    pref=next(
                        p
                        for p in names.PREFECTURES
                        if p[0] == ["11", "27", "23", "40"][i - 1]
                    ),
                )
                for i in range(1, rng.randint(2, 4) + 1)
            ]
        elif seg == "ECOMMERCE":
            out = [
                address("HQ", ["Billing"], "本社"),
                address("FC-01", ["Shipping"], "フルフィルメントセンター"),
            ]
        else:
            out = [
                address(
                    "HQ",
                    ["Billing", "Shipping"],
                    "本社" if seg != "SPECIALTY_DEALER" else "本店",
                )
            ]
        return (
            out,
            contact,
            f"{out[0]['countryRegionCode']}-{out[0]['stateProvinceCode']}",
        )

    # ============================================================ handlers: finance
    def on_fx(self, when: str) -> None:
        r = self.s["usd"]
        r = r * math.exp(
            self.rng.gauss(0, 0.005) + 0.02 * math.log(150.0 / r)
        )  # random walk around 150
        self.s["usd"] = round(r, 2)
        self._put_fx(self.today)

    def _close_period(self, fy: int, period: int) -> None:
        try:
            self.api.request(
                "finance", "POST", f"/fiscal-periods/{fy}/{period}:close", json={}
            )
        except ApiError as e:
            if e.status not in (409, 422):
                raise

    def on_fiscal_close(self, when: str) -> None:
        prev_end = date(self.today.year, self.today.month, 1) - timedelta(days=1)
        fy = prev_end.year if prev_end.month >= 4 else prev_end.year - 1
        for cand in (fy, fy + 1, fy - 1):
            periods = self.api.get("finance", "/fiscal-periods", fiscalYear=cand).items(
                FiscalPeriod
            )
            for p in periods:
                if p["endDate"] == prev_end.isoformat():
                    if p["status"] == "OPEN":
                        self._close_period(p["fiscalYear"], p["fiscalPeriod"])
                    return

    # ============================================================ handlers: sales
    def _basket(self, c: Customer, d: date) -> list[dict[str, str]]:
        rng = self.rng
        seg = c["segment"]
        lo, hi = BASKET[seg][0]
        pref = CATEGORY_PREF[seg]
        avail = [
            (s, p)
            for s, p in self.s["products"].items()
            if p["start"] <= d.isoformat()
            and (p["end"] is None or d.isoformat() <= p["end"])
        ]
        bike_boost = 1.0 + 0.4 * (
            MONTH_FACTOR[d.month] - 1
        )  # bikes are more seasonal than parts
        weights = [
            p["demand"]
            * pref[p["category"]]
            * (bike_boost if p["category"] == "BIKES" else 1.0)
            for _, p in avail
        ]
        n = min(len(avail), max(1, round(rng.triangular(lo, hi, lo + (hi - lo) / 3))))
        chosen: dict[str, dict[str, str]] = {}
        while len(chosen) < n:
            sku, p = rng.choices(avail, weights=weights)[0]
            if sku in chosen:
                continue
            q = self._quantity(c, p["category"])
            line = {"productNumber": sku, "quantity": str(q)}
            if seg == "OVERSEAS_DISTRIBUTOR":
                line["locationCode"] = "WH-KANTO"  # export via Yokohama
            if c["price_off"] and rng.random() < (0.5 if d.month == 3 else 0.2):
                line["unitPriceDiscount"] = rng.choice(
                    ["0.03", "0.05", "0.08", "0.10"]
                )  # 営業値引き: replaces any special offer
            chosen[sku] = line
        return list(chosen.values())

    def _quantity(self, c: Customer, category: str) -> int:
        seg = c["segment"]
        qlo, qhi = BASKET[seg][1][category]
        q: int = max(
            1, round(self.rng.triangular(qlo, qhi, qlo) * min(3.0, c["size"]) ** 0.5)
        )
        if (
            seg in ("MASS_RETAILER", "ECOMMERCE", "OVERSEAS_DISTRIBUTOR")
            and category != "BIKES"
            and q >= 10
        ):
            q = q // 5 * 5  # case packs
        return q

    def on_order(self, when: str, customer: str, n: int) -> None:
        rng, d, c = self.rng, self.today, self.s["customers"][customer]
        if not c["active"]:
            return
        lead = rng.randint(*LEAD_BDAYS[c["segment"]])
        ship = jpcal.add_business_days(d, lead)
        po = (
            f"PO{d:%y%m%d}{rng.randint(0, 99999):05d}"
            if c["channel"] in ("EDI", "WEB") or rng.random() < 0.6
            else None
        )
        body = {
            "accountNumber": customer,
            "orderDate": d.isoformat(),
            "orderChannel": c["channel"],
            "purchaseOrderNumber": po,
            "shipToAddressCode": rng.choice(c["ship_to"]),
            "dueDate": (
                ship + timedelta(days=1 if c["currency"] == "JPY" else 14)
            ).isoformat(),
            "lines": self._basket(c, d),
        }
        key = f"order:{customer}:{d}:{n}"
        so = self.api.create("sales", "/sales-orders", body, key).read(SalesOrder)
        self._confirm_and_route(so, ship, when)
        if c["channel"] == "EDI" and rng.random() < 0.004:
            # EDI resend of the same PO: the API refuses it (unique customer PO), as it should
            try:
                self.api.create("sales", "/sales-orders", body, key + ":resend")
            except ApiError as e:
                if e.status != 409:
                    raise
                self.stats["edi_resend_blocked"] += 1
        elif c["channel"] == "EMAIL_FAX" and rng.random() < 0.006:
            # the fax is sent twice and keyed twice without a PO; the sales desk cancels the duplicate next morning
            dup = self.api.create(
                "sales",
                "/sales-orders",
                {**body, "purchaseOrderNumber": None},
                key + ":dup",
            ).read(SalesOrder)
            self.api.act(
                "sales",
                f"/sales-orders/{dup['salesOrderNumber']}",
                "confirm",
                skip_if=lambda o: o["status"] != "DRAFT",
            )
            self.push(
                at(jpcal.next_business_day(d, inclusive=False), 9, 30),
                "cancel",
                order=dup["salesOrderNumber"],
                reason="DUPLICATE",
            )
        elif rng.random() < 0.01:
            self.push(
                at(jpcal.next_business_day(d, inclusive=False), 9, 45),
                "cancel",
                order=so["salesOrderNumber"],
                reason=rng.choice(
                    ["CUSTOMER_REQUEST", "CUSTOMER_REQUEST", "PRICE_DISPUTE"]
                ),
            )

    def _confirm_and_route(self, so: SalesOrder, ship: date, when: str) -> None:
        r = self.api.act(
            "sales",
            f"/sales-orders/{so['salesOrderNumber']}",
            "confirm",
            skip_if=lambda o: o["status"] != "DRAFT",
        )
        confirmed = (
            r or self.api.get("sales", f"/sales-orders/{so['salesOrderNumber']}")
        ).read(SalesOrder)
        status = confirmed["status"]
        c = self.s["customers"][so["accountNumber"]]
        month = so["orderDate"][:7]
        jpy = D(so["totalDue"]) * D(so["exchangeRateToJpy"])
        c["sales"][month] = c["sales"].get(month, 0) + int(jpy)
        if status == "CREDIT_HOLD":
            self.s["holds"].append(
                [so["salesOrderNumber"], so["accountNumber"], self.today.isoformat()]
            )
        elif status == "CONFIRMED":
            self.push(
                at(ship, 13, self.rng.randint(0, 59)),
                "fulfil",
                order=so["salesOrderNumber"],
            )

    def on_cancel(self, when: str, order: str, reason: str) -> None:
        self.api.act(
            "sales" if reason != "CREDIT_REJECTED" else "credit",
            f"/sales-orders/{order}",
            "cancel",
            {"reasonCode": reason},
            skip_if=lambda o: o["status"] not in ("DRAFT", "CREDIT_HOLD", "CONFIRMED"),
        )
        self.s["holds"] = [h for h in self.s["holds"] if h[0] != order]

    def on_onboard(self, when: str, segment: str) -> None:
        self._onboard(segment, self.rng, self.today)

    def on_deactivate(self, when: str, customer: str) -> None:
        self.api.patch("sales", f"/customers/{customer}", {"isActive": False})
        self.s["customers"][customer]["active"] = False

    def on_rename(self, when: str, customer: str) -> None:
        """有限会社 → 株式会社 (組織変更). The bank name changes; the payer alias is not registered yet."""
        c = self.s["customers"][customer]
        cur = self.api.get("sales", f"/customers/{customer}").read(CustomerDoc)
        core = cur["name"].replace("有限会社", "")
        prefix = cur["name"].startswith("有限会社")
        new = ("株式会社" + core) if prefix else (core + "株式会社")
        self.api.patch("sales", f"/customers/{customer}", {"name": new})
        c["name"], c["legal_form"] = new, "株式会社"
        c["payer"] = c["payer"].replace("ﾕ)", "ｶ)").replace("(ﾕ", "(ｶ")

    def on_realign(self, when: str) -> None:
        """4/1 territory realignment plus sales person rotation (SCD type 2 material)."""
        rng = self.rng
        idx = self.s["realign_index"]
        move = REALIGNMENTS[idx] if idx < len(REALIGNMENTS) else None
        if move:
            self.s["realign_index"] += 1
            for state in move["states"]:
                self.api.patch(
                    "sales", f"/state-provinces/{state}", {"territoryCode": move["to"]}
                )
                self.s["province_territory"][state] = move["to"]
        for code, c in self.s["customers"].items():
            if not c["active"] or c["segment"] == "OVERSEAS_DISTRIBUTOR":
                continue
            patch: dict[str, str] = {}
            if move and c["state"] in move["states"] and c["territory"] != move["to"]:
                patch["territoryCode"] = move["to"]
                patch["salesPersonNumber"] = rng.choice(self.s["employees"][move["to"]])
            elif rng.random() < 0.1:
                others = [
                    e
                    for e in self.s["employees"].get(c["territory"], [])
                    if e != c["sales_person"]
                ]
                if others:
                    patch["salesPersonNumber"] = rng.choice(others)
            if patch:
                self.api.patch("sales", f"/customers/{code}", patch)
                c["territory"] = patch.get("territoryCode", c["territory"])
                c["sales_person"] = patch.get("salesPersonNumber", c["sales_person"])

    def on_price_revision(self, when: str) -> None:
        """Registered in March, effective 4/1: bikes +2-5%, others 0-3%."""
        rng, d = self.rng, self.today
        eff = date(d.year, 4, 1)
        factor: dict[str, float] = {}
        for sku, p in self.s["products"].items():
            if p["end"] is None or p["end"] >= eff.isoformat():
                factor[sku] = 1 + (
                    rng.uniform(0.02, 0.05)
                    if p["category"] == "BIKES"
                    else rng.uniform(0.0, 0.03)
                )
        fam_factor: dict[str, float] = {}
        for (
            sku,
            f,
        ) in factor.items():  # one factor per family, so sizes and colours stay aligned
            fam = self.s["products"][sku]["family"]
            factor[sku] = fam_factor.setdefault(fam, f)
        self.s["pending_list"] = {
            sku: round(self.s["products"][sku]["list"] * f / 100) * 100
            for sku, f in factor.items()
        }
        self._post_prices(
            list(factor),
            eff,
            f"rev{eff.year}",
            {
                s: self.s["pending_list"][s] / self.s["products"][s]["list"]
                for s in factor
            },
        )

    def on_list_price_update(self, when: str) -> None:
        pending = self.s.pop("pending_list", {})
        eff = date(self.today.year, 4, 1)
        for sku, lp in pending.items():
            p = self.s["products"][sku]
            cost = int(lp * self.rng.uniform(0.42, 0.58) // 10 * 10)
            self.api.patch(
                "product",
                f"/products/{sku}",
                {
                    "listPrice": str(lp),
                    "standardCost": str(cost),
                    "effectiveDate": eff.isoformat(),
                },
            )
            p["list"] = lp

    def on_launch(self, when: str) -> None:
        d = self.today
        start = jpcal.month_end(d) + timedelta(days=1)
        if self.s["next_launch"] < len(catalog.LAUNCH_POOL):
            for _ in range(
                2
            ):  # a bike and an accessory/nutrition item per launch, while the pool lasts
                if self.s["next_launch"] >= len(catalog.LAUNCH_POOL):
                    break
                fam = catalog.LAUNCH_POOL[self.s["next_launch"]]
                self.s["next_launch"] += 1
                skus = self._create_family(fam, start, self.rng)
                self._post_prices(skus, start, f"launch:{fam.code}")
                if self.s["products"][skus[0]]["category"] == "BIKES":
                    self.api.create(
                        "sales",
                        f"/special-offers/{VOLUME_OFFER}/products",
                        {"productNumbers": skus},
                        f"offer:{VOLUME_OFFER}:{fam.code}",
                    )
        if self.s["next_retire"] < len(catalog.RETIRE_ORDER):
            fam = catalog.RETIRE_ORDER[self.s["next_retire"]]
            self.s["next_retire"] += 1
            end = start + timedelta(days=60)
            for sku in self.s["families"].get(fam, []):
                self.api.patch(
                    "product", f"/products/{sku}", {"sellEndDate": end.isoformat()}
                )
                self.s["products"][sku]["end"] = end.isoformat()
            self._create_offer(
                f"CLR-{fam}",
                f"販売終了品の処分 ({fam})",
                "0.20",
                "Discontinued Product",
                start,
                end,
                self.s["families"][fam],
            )

    # ============================================================ handlers: credit
    def on_credit_desk(self, when: str) -> None:
        rng, d = self.rng, self.today
        keep = []
        for order, cust, since in self.s["holds"]:
            if since >= d.isoformat():
                keep.append([order, cust, since])
                continue
            c = self.s["customers"][cust]
            roll = rng.random()
            if roll < 0.08 or c["pay"]["chronic"] and roll < 0.4:
                self.push(
                    at(d, 10, rng.randint(5, 50)),
                    "cancel",
                    order=order,
                    reason="CREDIT_REJECTED",
                )
                continue
            if roll > 0.85:
                new_limit = int(c["limit"] * 1.5 // 100000 * 100000)
                self.api.patch(
                    "credit", f"/customers/{cust}", {"creditLimitJpy": str(new_limit)}
                )
                c["limit"] = new_limit
            r = self.api.act(
                "credit",
                f"/sales-orders/{order}",
                "release-credit-hold",
                skip_if=lambda o: o["status"] != "CREDIT_HOLD",
            )
            if r:
                lead = rng.randint(*LEAD_BDAYS[c["segment"]])
                self.push(
                    at(
                        jpcal.add_business_days(d, max(1, lead - 1)),
                        13,
                        rng.randint(0, 59),
                    ),
                    "fulfil",
                    order=order,
                )
        self.s["holds"] = keep

    def on_credit_review(self, when: str) -> None:
        """Quarterly: limits follow the last three months' purchases (2.5 months of exposure)."""
        d = self.today
        months = [
            (d.replace(day=1) - timedelta(days=30 * i)).strftime("%Y-%m")
            for i in range(1, 4)
        ]
        for code, c in self.s["customers"].items():
            if not c["active"]:
                continue
            avg = sum(c["sales"].get(m, 0) for m in months) / 3
            if avg <= 0:
                continue
            target = max(300000, int(avg * 2.5 // 100000 * 100000))
            if abs(target - c["limit"]) / c["limit"] > 0.25:
                self.api.patch(
                    "credit", f"/customers/{code}", {"creditLimitJpy": str(target)}
                )
                c["limit"] = target

    # ============================================================ handlers: warehouse
    def on_fulfil(self, when: str, order: str) -> None:
        rng, d = self.rng, self.today
        so = self.api.get("warehouse", f"/sales-orders/{order}").read(SalesOrder)
        if so["status"] not in ("CONFIRMED", "PARTIALLY_SHIPPED"):
            return
        by_wh: dict[str, list[dict[str, str | int]]] = {}
        backorder = False
        for ln in so["lines"]:
            open_q = D(ln["orderQty"]) - D(ln["shippedQty"]) - D(ln["cancelledQty"])
            if open_q <= 0:
                continue
            q = open_q
            if rng.random() < 0.02:  # 欠品: ship part now, the rest later
                q = (open_q * D(str(rng.choice([0, 0.5, 0.7])))).to_integral_value(
                    ROUND_DOWN
                )
                backorder = True
            if q > 0:
                by_wh.setdefault(ln["locationCode"], []).append(
                    {"orderLineNumber": ln["lineNumber"], "quantity": str(q)}
                )
        for wh, lines in sorted(by_wh.items()):
            sh = self.api.create(
                "warehouse",
                "/shipments",
                {
                    "salesOrderNumber": order,
                    "locationCode": wh,
                    "plannedShipDate": d.isoformat(),
                    "lines": lines,
                },
                f"shipment:{order}:{wh}:{d}",
            ).read(Shipment)
            picked = (rng.randint(13, 15), rng.randint(0, 59))
            shipped = (picked[0] + rng.randint(1, 3), rng.randint(0, 59))
            carrier = (
                "FORWARDER"
                if so["currencyCode"] != "JPY"
                else rng.choice(
                    ["CARRIER_A", "CARRIER_A", "CARRIER_B", "CARRIER_C", "OWN_FLEET"]
                )
            )
            done = self.api.act(
                "warehouse",
                f"/shipments/{sh['shipmentNumber']}",
                "ship",
                {
                    "shipDate": d.isoformat(),
                    "pickedAt": ts(d, *picked),
                    "shippedAt": ts(d, *shipped),
                    "shipMethodCode": carrier,
                    "trackingNumber": f"{rng.randint(10**11, 10**12 - 1)}",
                },
                skip_if=lambda s: s["status"] != "PLANNED",
            )
            doc = (
                done or self.api.get("warehouse", f"/shipments/{sh['shipmentNumber']}")
            ).read(Shipment)
            transit = (
                rng.randint(1, 2)
                if so["currencyCode"] == "JPY"
                else rng.randint(10, 18)
            )
            arrive = d + timedelta(days=transit)
            self.push(
                at(arrive, rng.randint(9, 19), rng.randint(0, 59)),
                "deliver",
                shipment=sh["shipmentNumber"],
            )
            if rng.random() < 0.015:
                self.push(
                    at(
                        jpcal.next_business_day(
                            arrive + timedelta(days=rng.randint(2, 20))
                        ),
                        11,
                        rng.randint(0, 59),
                    ),
                    "return_request",
                    shipment=sh["shipmentNumber"],
                )
            invoice = doc.get("invoiceNumber")
            if invoice is not None:
                self._invoice_issued(invoice)
        if backorder:
            self.push(
                at(
                    jpcal.add_business_days(d, rng.randint(3, 8)),
                    13,
                    rng.randint(0, 59),
                ),
                "fulfil",
                order=order,
            )

    def on_deliver(self, when: str, shipment: str) -> None:
        self.api.act(
            "warehouse",
            f"/shipments/{shipment}",
            "deliver",
            {"deliveredAt": ts(self.today, int(when[11:13]), int(when[14:16]))},
            skip_if=lambda s: s["status"] != "SHIPPED",
        )

    def on_return_request(self, when: str, shipment: str) -> None:
        rng, d = self.rng, self.today
        sh = self.api.get("warehouse", f"/shipments/{shipment}").read(Shipment)
        ln = rng.choice(sh["lines"])
        q = max(1, int(D(ln["quantity"]) * D(str(rng.choice([0.1, 0.2, 0.5, 1.0])))))
        reason = rng.choices(
            ["DEFECTIVE", "DAMAGED_IN_TRANSIT", "WRONG_ITEM", "EXCESS_STOCK", "OTHER"],
            weights=[40, 25, 15, 15, 5],
        )[0]
        ret = self.api.create(
            "sales",
            "/sales-returns",
            {
                "shipmentNumber": shipment,
                "reasonCode": reason,
                "requestedDate": d.isoformat(),
                "lines": [{"shipmentLineNumber": ln["lineNumber"], "quantity": str(q)}],
            },
            f"return:{shipment}:{d}",
        ).read(SalesReturn)
        nxt = jpcal.add_business_days(d, rng.randint(2, 7))
        kind = "return_reject" if rng.random() < 0.08 else "return_receive"
        self.push(
            at(nxt, 15, rng.randint(0, 59)),
            kind,
            ret=ret["returnNumber"],
            reason=reason,
        )

    def on_return_receive(self, when: str, ret: str, reason: str) -> None:
        disposition = {
            "DEFECTIVE": "RETURN_TO_VENDOR",
            "DAMAGED_IN_TRANSIT": "SCRAP",
        }.get(reason, "RESTOCK")
        r = self.api.act(
            "warehouse",
            f"/sales-returns/{ret}",
            "receive",
            {"receivedDate": self.today.isoformat(), "disposition": disposition},
            skip_if=lambda x: x["status"] != "REQUESTED",
        )
        doc = (r or self.api.get("warehouse", f"/sales-returns/{ret}")).read(
            SalesReturn
        )
        credit_memo = doc.get("creditMemoNumber")
        if credit_memo is not None:
            self._credit_memo_issued(doc["accountNumber"], credit_memo)

    def on_return_reject(self, when: str, ret: str, reason: str) -> None:
        self.api.act(
            "warehouse",
            f"/sales-returns/{ret}",
            "reject",
            skip_if=lambda x: x["status"] != "REQUESTED",
        )

    # ============================================================ handlers: billing
    def on_billing_run(self, when: str, closing: str) -> None:
        run = self.api.create(
            "billing", "/billing-runs", {"closingDate": closing}, f"billing:{closing}"
        ).read(BillingRun)
        since = (
            datetime.fromisoformat(run["startedAt"]) - timedelta(seconds=5)
        ).isoformat()
        invoices = self.api.pages("ar", "/invoices", Invoice, updatedSince=since)
        for inv in invoices:
            if inv.get("billingRunNumber") != run["runNumber"]:
                continue
            if inv["invoiceType"] == "CREDIT_MEMO":
                self._credit_memo_issued(
                    inv["accountNumber"], inv["invoiceNumber"], inv
                )
            else:
                self._invoice_issued(inv["invoiceNumber"], inv)

    def _credit_memo_issued(
        self, customer: str, number: str, inv: Invoice | None = None
    ) -> None:
        inv = inv or self.api.get("ar", f"/invoices/{number}").read(Invoice)
        self.s["customers"][customer]["cms"].append([number, inv["totalDue"]])

    def _invoice_issued(self, number: str, inv: Invoice | None = None) -> None:
        """The customer decides when and how much to pay (behaviour profile)."""
        rng = self.rng
        inv = inv or self.api.get("ar", f"/invoices/{number}").read(Invoice)
        if D(inv["totalDue"]) <= 0:
            return
        c = self.s["customers"][inv["accountNumber"]]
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
        amount = D(inv["totalDue"])
        if pay["chronic"] and rng.random() < 0.5:
            first = (amount * D(str(rng.uniform(0.5, 0.9)))).quantize(
                D("1") if c["currency"] == "JPY" else D("0.01")
            )
            self._plan_payment(inv["accountNumber"], when, number, first)
            if rng.random() < 0.85:
                later = jpcal.next_business_day(
                    when + timedelta(days=rng.randint(20, 60)), bank=True
                )
                self._plan_payment(inv["accountNumber"], later, number, amount - first)
            return
        self._plan_payment(inv["accountNumber"], when, number, amount)

    def _plan_payment(
        self, customer: str, when: date, invoice: str, amount: Decimal
    ) -> None:
        key = f"{customer}|{when.isoformat()}"
        p = self.s["payments"].get(key)
        if p is None:
            self.s["payments"][key] = {"items": [[invoice, str(amount)]]}
            self.push(at(when, 9, 15), "pay", key=key)
        else:
            p["items"].append([invoice, str(amount)])

    # ============================================================ handlers: customers paying, AR
    def on_pay(self, when: str, key: str) -> None:
        rng, d = self.rng, self.today
        plan = self.s["payments"].pop(key)
        customer = key.split("|")[0]
        c = self.s["customers"][customer]
        cur = c["currency"]
        amount = sum((D(a) for _, a in plan["items"]), D(0))
        amount = self._deduct_credit_memos(c, amount)
        if c["pay"]["fee"]:
            amount -= (
                D("20") if cur == "USD" else (D("440") if amount < 30000 else D("660"))
            )
        if amount <= 0:
            return
        payer = self._transfer_name(c)
        method = (
            "ELECTRONIC_RECORD"
            if c["pay"]["electronic"] and amount > 1_000_000
            else "BANK_TRANSFER"
        )
        self.s["seq"] += 1
        rc = self.api.create(
            "ar",
            "/receipts",
            {
                "receiptDate": d.isoformat(),
                "paymentMethod": method,
                "bankAccountCode": "USD-001"
                if cur == "USD"
                else rng.choice(["MAIN-001", "MAIN-001", "SUB-002"]),
                "bankStatementRef": f"{d:%Y%m%d}-{self.s['seq'] % 100000:05d}",
                "payerName": payer,
                "currencyCode": cur,
                "amount": money(amount, cur),
            },
            f"receipt:{key}:{plan['items'][0][0]}",
        ).read(Receipt)  # a prepaying customer may pay twice a day
        work_day = jpcal.next_business_day(d)
        if rc.get("accountNumber") is not None:
            self.push(
                at(work_day, 11, rng.randint(0, 59)),
                "apply",
                receipt=rc["receiptNumber"],
                customer=customer,
            )
        else:
            # 入金不明: the clerk finds the payer (calls the customer) and learns the name for next time
            later = jpcal.add_business_days(work_day, rng.randint(0, 3))
            self.push(
                at(later, 14, rng.randint(0, 59)),
                "identify",
                receipt=rc["receiptNumber"],
                customer=customer,
                register=not payer.startswith("ﾀﾞｲﾋﾖｳ"),
            )

    @staticmethod
    def _deduct_credit_memos(c: Customer, amount: Decimal) -> Decimal:
        """赤伝相殺: deduct credit memos the customer has received, while the payment stays positive."""
        keep = []
        for cm, cm_amt in c["cms"]:
            if amount + D(cm_amt) > 0:
                amount += D(cm_amt)
            else:
                keep.append([cm, cm_amt])
        c["cms"] = keep
        return amount

    def _transfer_name(self, c: Customer) -> str:
        """The payer name on the bank statement, which sometimes differs from the registered one."""
        rng = self.rng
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
            # a shortened name could match a similarly named customer (信濃スポーツ㈱ / ㈱信濃スポーツ)
            if any(
                o is not c
                and names.payer_stem(o["payer"]) == names.payer_stem(c["payer"])
                for o in self.s["customers"].values()
            ):
                payer = variants[-1]
        return payer

    def on_identify(
        self, when: str, receipt: str, customer: str, register: bool
    ) -> None:
        self.api.act(
            "ar",
            f"/receipts/{receipt}",
            "identify",
            {"accountNumber": customer, "registerPayerAlias": register},
            skip_if=lambda r: r.get("accountNumber") is not None,
        )
        self.on_apply(when, receipt, customer)

    def on_apply(self, when: str, receipt: str, customer: str) -> None:
        """Match the receipt against open items the way an AR clerk would, using only what the API shows."""
        d = self.today
        rc = self.api.get("ar", f"/receipts/{receipt}").read(Receipt)
        cash = D(rc["unappliedAmount"])
        if cash <= 0:
            return
        cur = rc["currencyCode"]
        items = list(
            self.api.pages(
                "ar",
                "/receivables/open-items",
                OpenItem,
                accountNumber=customer,
                asOf=d.isoformat(),
            )
        )
        invs = sorted(
            [
                i
                for i in items
                if i["invoiceType"] == "INVOICE" and D(i["openAmount"]) > 0
            ],
            key=lambda i: (i["dueDate"], i["invoiceNumber"]),
        )
        cms = sorted(
            [
                i
                for i in items
                if i["invoiceType"] == "CREDIT_MEMO" and D(i["openAmount"]) < 0
            ],
            key=lambda i: i["invoiceNumber"],
        )
        cm_total = -sum((D(i["openAmount"]) for i in cms), D(0))
        tol = D("1000") if cur == "JPY" else D("30")
        apps = Applications(cur, d)

        plan = exact_match(invs, cm_total, cash, tol)
        if plan:  # 完全一致 (手数料差引を含む)
            group, cm_use, fee = plan
            apps.settle_exactly(group, fee)
            apps.use_credit_memos(cms, cm_use)
            self.stats["apply:exact"] += 1
        else:  # 一部入金: oldest first
            cm_use = min(cm_total, sum((D(i["openAmount"]) for i in invs), D(0)))
            chronic = self.s["customers"][customer]["pay"]["chronic"]
            left = apps.settle_oldest_first(invs, cash + cm_use, tol, chronic)
            apps.use_credit_memos(cms, cm_use)
            apps.add(None, left, "ON_ACCOUNT")
            self.stats["apply:fifo"] += 1
        if apps.lines:
            self.api.create(
                "ar",
                f"/receipts/{receipt}/applications",
                {"applications": apps.lines},
                f"apply:{receipt}:{d}",
            )
