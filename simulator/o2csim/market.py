"""需要のモデル。得意先の区分、季節性、受注の発生、注文の内容を決める。"""

from __future__ import annotations

import math
import random
from datetime import date
from typing import Any, TypedDict

from o2csim import jpcal
from o2csim.model import Customer
from o2csim.sim import Sim
from o2csim.values import at


class Segment(TypedDict):
    n: int
    min: int
    pl: str
    terms: dict[str, int]
    rate: float
    channels: dict[str, int]


SEGMENTS: dict[str, Segment] = {
    # 規模 1 での件数、最小件数、価格表、支払条件 (重み)、営業日あたりの受注数、チャネル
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


# 自転車の需要: 春に最大となり、3月の年度末に押し込みがある。冬と休日は少ない。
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


# 区分ごとの (受注あたりの明細数の範囲、カテゴリー別の数量の範囲)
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


CATEGORY_PREF = {  # 商品の需要に対する、区分ごとの倍率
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


def _season(sim: Sim, d: date) -> float:
    f = MONTH_FACTOR[d.month]
    if d.month == 3 and d >= jpcal.COMPANY.get_nth_working_day(jpcal.month_end(d), -5):
        f *= 1.3  # 期末の押し込み
    return f


def arrivals(sim: Sim, d: date) -> None:
    rng = sim.rng
    bday = jpcal.COMPANY.is_working_day(d)
    for code, c in sim.s["customers"].items():
        if not c["active"] or c["wind_down"] is not None or c["ready"] > d.isoformat():
            continue
        seg = c["segment"]
        if seg == "ECOMMERCE":
            day_f = 1.0 if bday else 0.7
        elif seg == "MASS_RETAILER":
            day_f = 1.0 if bday else (0.4 if d.weekday() == 5 else 0.0)
        else:
            day_f = 1.0 if bday else 0.0
        n = poisson(rng, c["rate"] * _season(sim, d) * day_f)
        for i in range(n):
            if c["channel"] == "EDI":  # EDI は 06:00 と 13:00 にまとめて届く
                hh, mm = rng.choice([6, 13]), rng.randint(0, 20)
            elif c["channel"] == "WEB" and not bday:
                hh, mm = rng.randint(7, 22), rng.randint(0, 59)
            else:
                hh, mm = rng.randint(9, 17), rng.randint(0, 59)
            sim.push(at(d, hh, mm), "order", customer=code, n=i)


def basket(sim: Sim, c: Customer, d: date) -> list[dict[str, Any]]:
    rng = sim.rng
    seg = c["segment"]
    lo, hi = BASKET[seg][0]
    pref = CATEGORY_PREF[seg]
    avail = [
        (s, p)
        for s, p in sim.s["products"].items()
        if p["start"] <= d.isoformat()
        and (p["end"] is None or d.isoformat() <= p["end"])
    ]
    bike_boost = 1.0 + 0.4 * (
        MONTH_FACTOR[d.month] - 1
    )  # 自転車は部品より季節変動が大きい
    weights = [
        p["demand"]
        * pref[p["category"]]
        * (bike_boost if p["category"] == "BIKES" else 1.0)
        for _, p in avail
    ]
    n = min(len(avail), max(1, round(rng.triangular(lo, hi, lo + (hi - lo) / 3))))
    chosen: dict[str, dict[str, Any]] = {}
    while len(chosen) < n:
        sku, p = rng.choices(avail, weights=weights)[0]
        if sku in chosen:
            continue
        q = _quantity(sim, c, p["category"])
        line: dict[str, Any] = {"product": sku, "quantity": {"value": str(q)}}
        if seg == "OVERSEAS_DISTRIBUTOR":
            line["location"] = "locations/WH-KANTO"  # 横浜経由で輸出する
        if c["price_off"] and rng.random() < (0.5 if d.month == 3 else 0.2):
            line["discountRate"] = {
                "value": rng.choice(["0.03", "0.05", "0.08", "0.10"])
            }  # 営業値引き: 特売の割引の代わりに適用する
        chosen[sku] = line
    return list(chosen.values())


def _quantity(sim: Sim, c: Customer, category: str) -> int:
    seg = c["segment"]
    qlo, qhi = BASKET[seg][1][category]
    q: int = max(
        1, round(sim.rng.triangular(qlo, qhi, qlo) * min(3.0, c["size"]) ** 0.5)
    )
    if (
        seg in ("MASS_RETAILER", "ECOMMERCE", "OVERSEAS_DISTRIBUTOR")
        and category != "BIKES"
        and q >= 10
    ):
        q = q // 5 * 5  # ケース単位
    return q
